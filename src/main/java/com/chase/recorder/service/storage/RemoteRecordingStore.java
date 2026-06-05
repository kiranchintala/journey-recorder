package com.chase.recorder.service.storage;

import com.chase.recorder.config.RecorderProperties;
import com.chase.recorder.model.WireMockStub;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Persists recordings to a centralized mock server (e.g. WireMock cluster).
 * <p>
 * <strong>Placeholder.</strong> The actual central server choice is an open decision
 * (see {@code DESIGN.md} §11.2). This class wires up the {@link RestClient} pointed at
 * {@code recorder.central.url} and throws on every operation so misconfiguration fails
 * loudly. Fill in the methods during Phase P2 of the delivery plan.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "recorder.storage.mode", havingValue = "remote")
public class RemoteRecordingStore implements RecordingStore {

    private final RecorderProperties props;
    private RestClient client;

    @PostConstruct
    void init() {
        String baseUrl = props.getCentral().getUrl();
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalStateException(
                    "recorder.storage.mode=remote requires recorder.central.url to be set");
        }
        this.client = RestClient.builder().baseUrl(baseUrl).build();
        log.info("[RemoteRecordingStore] Configured against central server {}", baseUrl);
    }

    @Override
    public String describeLocation(RecordingId id) {
        return "central://" + props.getCentral().getUrl()
                + "/recordings/" + id.lob() + "/" + id.requester() + "/" + id.sessionLabel();
    }

    @Override
    public SaveResult save(RecordingId id, List<WireMockStub> stubs) {
        throw notImplemented("save");
    }

    @Override
    public Map<String, Object> listTree() {
        throw notImplemented("listTree");
    }

    @Override
    public Optional<List<Map<String, Object>>> readStubs(RecordingId id) {
        throw notImplemented("readStubs");
    }

    private UnsupportedOperationException notImplemented(String op) {
        return new UnsupportedOperationException(
                "RemoteRecordingStore." + op + " is a placeholder — implement against the chosen "
                        + "central server during Phase P2 (see DESIGN.md §11.2 and §13).");
    }
}
