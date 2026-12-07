package io.agentresume.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.channels.FileChannel;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * File-backed journal. Each run owns a directory:
 *
 * <pre>
 * runs/{runId}/meta.json      immutable input
 * runs/{runId}/steps.jsonl    INTENT / RESULT records, append + fsync
 * runs/{runId}/events.jsonl   SSE frames, append + fsync
 * runs/{runId}/epoch          fencing token, incremented on lease acquisition
 * </pre>
 *
 * <p>This is deliberately dependency-free so the crash demo is reproducible on
 * a laptop. The same contract maps to Postgres/Redis in production: append the
 * intent and the event in one transaction, and reject writes with a stale
 * fencing token.</p>
 */
public class FileRunStore implements JournalStore {

    private static final Logger log = LoggerFactory.getLogger(FileRunStore.class);
    private static final Pattern RUN_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{5,63}");

    private final Path baseDir;
    private final ConcurrentHashMap<String, Object> locks = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AtomicLong> sequences = new ConcurrentHashMap<>();

    public FileRunStore(Path baseDir) {
        this.baseDir = baseDir.toAbsolutePath().normalize();
    }

    @Override
    public void createRun(RunMeta meta) {
        String runId = validate(meta.runId());
        Path dir = runDir(runId);
        try {
            Files.createDirectories(dir);
            Path metaPath = dir.resolve("meta.json");
            if (Files.exists(metaPath)) {
                throw new JournalException("run already exists: " + runId);
            }
            atomicWrite(metaPath, JsonCodec.writeBytes(meta));
            ensureFile(dir.resolve("steps.jsonl"));
            ensureFile(dir.resolve("events.jsonl"));
            Path epoch = dir.resolve("epoch");
            if (Files.notExists(epoch)) {
                atomicWrite(epoch, "0".getBytes(StandardCharsets.UTF_8));
            }
            sequences.put(runId, new AtomicLong(1));
        } catch (IOException e) {
            throw new JournalException("cannot create run " + runId, e);
        }
    }

    @Override
    public boolean exists(String runId) {
        return Files.isRegularFile(runDir(runId).resolve("meta.json"));
    }

    @Override
    public RunMeta meta(String runId) {
        Path path = runDir(runId).resolve("meta.json");
        try {
            return JsonCodec.read(Files.readString(path), RunMeta.class);
        } catch (IOException e) {
            throw new JournalException("cannot read meta for " + runId, e);
        }
    }

    @Override
    public void appendStep(String runId, long fencingToken, StepRecord record) {
        synchronized (lock(runId)) {
            verifyFencing(runId, fencingToken);
            appendLine(runId, "steps.jsonl", JsonCodec.writeBytes(record));
        }
    }

    @Override
    public List<StepRecord> steps(String runId) {
        Path path = runDir(runId).resolve("steps.jsonl");
        if (Files.notExists(path)) {
            return List.of();
        }
        List<StepRecord> records = new ArrayList<>();
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                try {
                    records.add(JsonCodec.read(line, StepRecord.class));
                } catch (JournalException e) {
                    log.warn("ignoring malformed step line in run {}: {}", runId, line);
                }
            }
        } catch (IOException e) {
            throw new JournalException("cannot read steps for " + runId, e);
        }
        return records;
    }

    @Override
    public RunEvent appendEvent(String runId, long fencingToken, String type, String stepId,
                                String message, Map<String, Object> data) {
        synchronized (lock(runId)) {
            verifyFencing(runId, fencingToken);
            long seq = sequence(runId).getAndIncrement();
            RunEvent event = new RunEvent(seq, runId, type, stepId, message,
                    data == null ? Map.of() : data, Instant.now());
            appendLine(runId, "events.jsonl", JsonCodec.writeBytes(event));
            return event;
        }
    }

    @Override
    public List<RunEvent> eventsAfter(String runId, long afterSeq) {
        Path path = runDir(runId).resolve("events.jsonl");
        if (Files.notExists(path)) {
            return List.of();
        }
        List<RunEvent> events = new ArrayList<>();
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                try {
                    RunEvent event = JsonCodec.read(line, RunEvent.class);
                    if (event.seq() > afterSeq) {
                        events.add(event);
                    }
                } catch (JournalException e) {
                    log.warn("ignoring malformed event line in run {}: {}", runId, line);
                }
            }
        } catch (IOException e) {
            throw new JournalException("cannot read events for " + runId, e);
        }
        events.sort(Comparator.comparingLong(RunEvent::seq));
        return events;
    }

    @Override
    public long lastSeq(String runId) {
        List<RunEvent> events = eventsAfter(runId, 0);
        return events.isEmpty() ? 0 : events.get(events.size() - 1).seq();
    }

    @Override
    public long currentEpoch(String runId) {
        Path path = runDir(runId).resolve("epoch");
        try {
            if (Files.notExists(path)) {
                return 0;
            }
            return Long.parseLong(Files.readString(path).trim());
        } catch (IOException | NumberFormatException e) {
            throw new JournalException("cannot read epoch for " + runId, e);
        }
    }

    private AtomicLong sequence(String runId) {
        return sequences.computeIfAbsent(runId, id -> new AtomicLong(lastSeq(id) + 1));
    }

    private void verifyFencing(String runId, long fencingToken) {
        long current = currentEpoch(runId);
        if (fencingToken != current) {
            throw new StaleLeaseException(runId, fencingToken, current);
        }
    }

    private void appendLine(String runId, String fileName, byte[] bytes) {
        Path path = runDir(runId).resolve(fileName);
        ByteBuffer buffer = ByteBuffer.allocate(bytes.length + 1);
        buffer.put(bytes);
        buffer.put((byte) '\n');
        buffer.flip();
        try (FileChannel channel = FileChannel.open(path,
                StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {
            // A crash can leave a torn JSON line without a trailing newline.
            // Without this repair the next append would be glued onto the torn
            // line and both records would be unreadable.
            if (channel.size() > 0 && !endsWithNewline(path)) {
                channel.write(ByteBuffer.wrap(new byte[]{'\n'}));
            }
            while (buffer.hasRemaining()) {
                channel.write(buffer);
            }
            channel.force(true);
        } catch (IOException e) {
            throw new JournalException("cannot append to " + fileName + " for " + runId, e);
        }
    }

    private static boolean endsWithNewline(Path path) throws IOException {
        try (FileChannel reader = FileChannel.open(path, StandardOpenOption.READ)) {
            long size = reader.size();
            if (size == 0) {
                return true;
            }
            ByteBuffer last = ByteBuffer.allocate(1);
            reader.read(last, size - 1);
            last.flip();
            return last.get() == (byte) '\n';
        }
    }

    private Path runDir(String runId) {
        return baseDir.resolve("runs").resolve(validate(runId));
    }

    private Object lock(String runId) {
        return locks.computeIfAbsent(validate(runId), ignored -> new Object());
    }

    private static String validate(String runId) {
        if (runId == null || !RUN_ID.matcher(runId).matches()) {
            throw new IllegalArgumentException("invalid run id: " + runId);
        }
        return runId;
    }

    private static void ensureFile(Path path) throws IOException {
        if (Files.notExists(path)) {
            Files.createFile(path);
        }
    }

    private static void atomicWrite(Path target, byte[] bytes) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp-" + UUID.randomUUID());
        Files.write(tmp, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
