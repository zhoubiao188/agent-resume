package io.agentresume.core;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Local-filesystem lease. The OS releases the lock when the JVM dies, which is
 * exactly the crash-recovery semantic we want in the demo. The fencing token
 * (epoch) is persisted next to the journal, so a worker that wakes up late
 * cannot append with an old token.
 */
public class FileLeaseManager implements LeaseManager {

    private final Path baseDir;
    private final ConcurrentHashMap<String, RunLease> held = new ConcurrentHashMap<>();

    public FileLeaseManager(Path baseDir) {
        this.baseDir = baseDir.toAbsolutePath().normalize();
    }

    @Override
    public Optional<RunLease> tryAcquire(String runId, String owner) {
        Path dir = baseDir.resolve("runs").resolve(runId);
        if (!Files.isDirectory(dir)) {
            return Optional.empty();
        }
        FileChannel channel = null;
        try {
            channel = FileChannel.open(dir.resolve("lease.lock"),
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            FileLock lock;
            try {
                lock = channel.tryLock();
            } catch (OverlappingFileLockException e) {
                lock = null;
            }
            if (lock == null) {
                channel.close();
                return Optional.empty();
            }

            long epoch = incrementEpoch(dir.resolve("epoch"));
            writeLeaseInfo(dir.resolve("lease.json"), owner, epoch);
            FileRunLease lease = new FileRunLease(runId, owner, epoch, channel, lock,
                    () -> held.remove(runId));
            held.put(runId, lease);
            return Optional.of(lease);
        } catch (IOException e) {
            closeQuietly(channel);
            throw new JournalException("cannot acquire lease for " + runId, e);
        }
    }

    @Override
    public boolean isHeld(String runId) {
        RunLease lease = held.get(runId);
        return lease != null && lease.isValid();
    }

    @Override
    public String holder(String runId) {
        RunLease lease = held.get(runId);
        return lease == null ? null : lease.owner();
    }

    private static long incrementEpoch(Path epochPath) throws IOException {
        long current = 0;
        if (Files.exists(epochPath)) {
            try {
                current = Long.parseLong(Files.readString(epochPath).trim());
            } catch (NumberFormatException ignored) {
                current = 0;
            }
        }
        long next = current + 1;
        try (FileChannel epoch = FileChannel.open(epochPath,
                StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            byte[] bytes = String.valueOf(next).getBytes(StandardCharsets.UTF_8);
            epoch.truncate(0);
            epoch.position(0);
            epoch.write(java.nio.ByteBuffer.wrap(bytes));
            epoch.force(true);
        }
        return next;
    }

    private static void writeLeaseInfo(Path path, String owner, long epoch) throws IOException {
        String json = "{\"owner\":\"" + owner + "\",\"epoch\":" + epoch
                + ",\"acquiredAt\":\"" + Instant.now() + "\"}";
        Files.writeString(path, json, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE);
    }

    private static void closeQuietly(FileChannel channel) {
        if (channel != null) {
            try {
                channel.close();
            } catch (IOException ignored) {
                // best effort
            }
        }
    }

    private static final class FileRunLease implements RunLease {

        private final String runId;
        private final String owner;
        private final long epoch;
        private final FileChannel channel;
        private final FileLock lock;
        private final Runnable onClose;
        private volatile boolean closed;

        private FileRunLease(String runId, String owner, long epoch, FileChannel channel,
                             FileLock lock, Runnable onClose) {
            this.runId = runId;
            this.owner = owner;
            this.epoch = epoch;
            this.channel = channel;
            this.lock = lock;
            this.onClose = onClose;
        }

        @Override
        public String runId() {
            return runId;
        }

        @Override
        public String owner() {
            return owner;
        }

        @Override
        public long fencingToken() {
            return epoch;
        }

        @Override
        public boolean isValid() {
            return !closed && channel.isOpen() && lock.isValid();
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            try {
                if (lock.isValid()) {
                    lock.release();
                }
            } catch (IOException ignored) {
                // the lock may already be gone after an OS-level crash
            }
            closeQuietly(channel);
            onClose.run();
        }
    }
}
