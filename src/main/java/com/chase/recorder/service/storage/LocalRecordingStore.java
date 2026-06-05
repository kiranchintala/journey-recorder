package com.chase.recorder.service.storage;

import com.chase.recorder.config.RecorderProperties;
import com.chase.recorder.model.WireMockStub;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Persists recordings to the local filesystem under {@code recorder.recordings-root}.
 * Default store, active when {@code recorder.storage.mode=local} or unset.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "recorder.storage.mode", havingValue = "local", matchIfMissing = true)
public class LocalRecordingStore implements RecordingStore {

    private final RecorderProperties props;
    private final ObjectMapper mapper;

    @Override
    public String describeLocation(RecordingId id) {
        return pathFor(id).toString();
    }

    @Override
    public void reserve(RecordingId id) {
        Path dir = pathFor(id);
        if (Files.exists(dir)) {
            throw new IllegalStateException(
                    "Recording directory already exists and would be overwritten: " + dir);
        }
    }

    @Override
    public SaveResult save(RecordingId id, List<WireMockStub> stubs) {
        Path outputDir = pathFor(id);
        List<String> written = new ArrayList<>();
        try {
            for (WireMockStub stub : stubs) {
                String callType = callTypeOf(stub);
                Path subDir = outputDir.resolve(callType);
                Files.createDirectories(subDir);
                Path filePath = subDir.resolve(stub.filename());
                mapper.writerWithDefaultPrettyPrinter().writeValue(filePath.toFile(), stub.mapping());
                written.add(filePath.toString());
            }
            writeMetadata(outputDir, id, stubs);
        } catch (IOException e) {
            throw new RuntimeException("Failed to write stubs: " + e.getMessage(), e);
        }
        return new SaveResult(outputDir.toString(), written);
    }

    @Override
    public Map<String, Object> listTree() {
        Path root = props.recordingsRootPath();
        Map<String, Object> tree = new LinkedHashMap<>();
        if (!Files.exists(root)) {
            return tree;
        }
        for (Path lobDir : sortedDirs(root)) {
            Map<String, Object> requesters = new LinkedHashMap<>();
            for (Path reqDir : sortedDirs(lobDir)) {
                Map<String, Object> sessions = new LinkedHashMap<>();
                for (Path sessionDir : sortedDirs(reqDir)) {
                    Map<String, Object> entry = new LinkedHashMap<>();
                    entry.put("metadata", readMetadata(sessionDir.resolve("_metadata.json")));
                    entry.put("stub_counts", stubCounts(sessionDir));
                    entry.put("path", sessionDir.toString());
                    sessions.put(sessionDir.getFileName().toString(), entry);
                }
                requesters.put(reqDir.getFileName().toString(), sessions);
            }
            tree.put(lobDir.getFileName().toString(), requesters);
        }
        return tree;
    }

    @Override
    public Optional<List<Map<String, Object>>> readStubs(RecordingId id) {
        Path sessionDir = pathFor(id);
        if (!Files.exists(sessionDir)) {
            return Optional.empty();
        }
        List<Map<String, Object>> stubs = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(sessionDir)) {
            List<Path> jsonFiles = walk
                    .filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".json"))
                    .filter(p -> !p.getFileName().toString().equals("_metadata.json"))
                    .sorted(Comparator.comparing(Path::toString))
                    .toList();
            for (Path jsonFile : jsonFiles) {
                Map<String, Object> stub = new LinkedHashMap<>();
                stub.put("filename", jsonFile.getFileName().toString());
                stub.put("type", jsonFile.getParent().getFileName().toString());
                stub.put("path", jsonFile.toString());
                stub.put("mapping", mapper.readValue(jsonFile.toFile(), Object.class));
                stubs.add(stub);
            }
        } catch (IOException e) {
            throw new RuntimeException("Failed to read recording stubs: " + e.getMessage(), e);
        }
        return Optional.of(stubs);
    }

    // ── helpers ───────────────────────────────────────────────────────────

    private Path pathFor(RecordingId id) {
        return props.recordingsRootPath()
                .resolve(id.lob())
                .resolve(id.requester())
                .resolve(id.sessionLabel());
    }

    @SuppressWarnings("unchecked")
    private String callTypeOf(WireMockStub stub) {
        Object meta = stub.mapping().get("metadata");
        if (meta instanceof Map<?, ?> m) {
            Object ct = ((Map<String, Object>) m).get("call_type");
            if (ct != null) {
                return ct.toString();
            }
        }
        return "other";
    }

    private void writeMetadata(Path outputDir, RecordingId id, List<WireMockStub> stubs) throws IOException {
        Files.createDirectories(outputDir);
        Map<String, Integer> byType = new LinkedHashMap<>();
        List<String> files = new ArrayList<>();
        for (WireMockStub stub : stubs) {
            String ct = callTypeOf(stub);
            byType.merge(ct, 1, Integer::sum);
            files.add(stub.filename());
        }
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("lob", id.lob());
        metadata.put("requester", id.requester());
        metadata.put("session_label", id.sessionLabel());
        metadata.put("total_stubs", stubs.size());
        metadata.put("by_type", byType);
        metadata.put("files", files);
        Path metaPath = outputDir.resolve("_metadata.json");
        mapper.writerWithDefaultPrettyPrinter().writeValue(metaPath.toFile(), metadata);
    }

    private List<Path> sortedDirs(Path parent) {
        try (Stream<Path> list = Files.list(parent)) {
            return list.filter(Files::isDirectory)
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .toList();
        } catch (IOException e) {
            return new ArrayList<>();
        }
    }

    private Map<String, Object> readMetadata(Path metaPath) {
        if (!Files.exists(metaPath)) {
            return new LinkedHashMap<>();
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> meta = mapper.readValue(metaPath.toFile(), Map.class);
            return meta;
        } catch (IOException e) {
            return new LinkedHashMap<>();
        }
    }

    private Map<String, Integer> stubCounts(Path sessionDir) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Path typeDir : sortedDirs(sessionDir)) {
            try (Stream<Path> files = Files.list(typeDir)) {
                int count = (int) files
                        .filter(p -> p.getFileName().toString().endsWith(".json"))
                        .count();
                counts.put(typeDir.getFileName().toString(), count);
            } catch (IOException e) {
                counts.put(typeDir.getFileName().toString(), 0);
            }
        }
        return counts;
    }
}
