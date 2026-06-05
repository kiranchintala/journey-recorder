package com.chase.recorder.controller;

import com.chase.recorder.exception.ApiException;
import com.chase.recorder.service.storage.RecordingId;
import com.chase.recorder.service.storage.RecordingStore;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Browse recordings via the {@link RecordingStore} — backing storage is local or remote. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class RecordingController {

    private final RecordingStore store;

    /** List all recordings as a tree: {@code lob → requester → sessionLabel → entry}. */
    @GetMapping("/recordings")
    public Map<String, Object> listRecordings() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("recordings", store.listTree());
        return result;
    }

    /** Get all stubs for one recording, or 404 if it does not exist in the store. */
    @GetMapping("/recordings/{lob}/{requester}/{sessionLabel}")
    public Map<String, Object> getRecordingStubs(@PathVariable String lob,
                                                 @PathVariable String requester,
                                                 @PathVariable("sessionLabel") String sessionLabel) {
        // Path variables come straight from the URL — pass through to the store,
        // which already knows how its ids are shaped.
        List<Map<String, Object>> stubs = store
                .readStubs(new RecordingId(lob, requester, sessionLabel))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Recording session not found"));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("stubs", stubs);
        result.put("total", stubs.size());
        return result;
    }
}
