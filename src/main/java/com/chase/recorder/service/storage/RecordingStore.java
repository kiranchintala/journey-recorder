package com.chase.recorder.service.storage;

import com.chase.recorder.model.WireMockStub;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Storage abstraction for recordings — local disk today, centralized mock server tomorrow.
 * <p>
 * Implementations are selected at startup via {@code recorder.storage.mode}
 * ({@code local} — default — or {@code remote}). See {@code DESIGN.md} for the centralized
 * architecture this seam is intended to enable.
 */
public interface RecordingStore {

    /**
     * Human-readable location string the recording will end up at — surfaced in
     * {@code SessionStatus.output_directory} during a session. Filesystem path for local,
     * URI for remote.
     */
    String describeLocation(RecordingId id);

    /**
     * Fail-fast validate that this recording id is available so a session doesn't run
     * for ten minutes only to fail on save. Default implementation is a no-op (suitable
     * for stores that mint unique server-side ids).
     */
    default void reserve(RecordingId id) {
    }

    /** Persist all stubs from a recording session. */
    SaveResult save(RecordingId id, List<WireMockStub> stubs);

    /**
     * Browse the catalogue — tree of {@code lob → requester → sessionLabel → entry}.
     * Empty map if there are no recordings.
     */
    Map<String, Object> listTree();

    /** Read all stubs for one recording, or {@link Optional#empty()} if it does not exist. */
    Optional<List<Map<String, Object>>> readStubs(RecordingId id);
}
