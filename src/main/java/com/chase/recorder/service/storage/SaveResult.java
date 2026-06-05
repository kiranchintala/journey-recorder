package com.chase.recorder.service.storage;

import java.util.List;

/**
 * Outcome of {@link RecordingStore#save}.
 * {@code outputLocation} is a filesystem path for {@link LocalRecordingStore} and a
 * central-server URI for the remote implementation.
 */
public record SaveResult(String outputLocation, List<String> savedFilenames) {
}
