package io.agentresume.downstream;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Append-only JSONL file with fsync and torn-tail repair.
 */
final class JsonlLog<T> {

    private final Path path;
    private final ObjectMapper mapper;
    private final Class<T> type;
    private final Object lock = new Object();

    JsonlLog(Path path, ObjectMapper mapper, Class<T> type) {
        this.path = path;
        this.mapper = mapper;
        this.type = type;
    }

    List<T> readAll() {
        if (Files.notExists(path)) {
            return List.of();
        }
        List<T> values = new ArrayList<>();
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                try {
                    values.add(mapper.readValue(line, type));
                } catch (IOException ignored) {
                    // tolerate a torn final line left by a crash
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + path, e);
        }
        return values;
    }

    void append(T value) {
        synchronized (lock) {
            try {
                byte[] json = mapper.writeValueAsBytes(value);
                ByteBuffer buffer = ByteBuffer.allocate(json.length + 1);
                buffer.put(json);
                buffer.put((byte) '\n');
                buffer.flip();
                Files.createDirectories(path.getParent());
                try (FileChannel channel = FileChannel.open(path,
                        StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {
                    if (channel.size() > 0 && !endsWithNewline()) {
                        channel.write(ByteBuffer.wrap(new byte[]{'\n'}));
                    }
                    while (buffer.hasRemaining()) {
                        channel.write(buffer);
                    }
                    channel.force(true);
                }
            } catch (IOException e) {
                throw new IllegalStateException("cannot append " + path, e);
            }
        }
    }

    private boolean endsWithNewline() throws IOException {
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
}
