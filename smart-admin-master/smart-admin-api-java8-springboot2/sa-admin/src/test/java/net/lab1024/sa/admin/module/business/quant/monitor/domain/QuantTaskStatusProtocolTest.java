package net.lab1024.sa.admin.module.business.quant.monitor.domain;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

class QuantTaskStatusProtocolTest {

    private final LocalDateTime now = LocalDateTime.of(2026, 10, 29, 15, 0);

    @Test
    void shouldNormalizeStatusesFromDifferentTaskImplementations() {
        assertEquals("WAITING", normalize("CREATED", 0));
        assertEquals("WAITING", normalize("IDLE", 0));
        assertEquals("RUNNING", normalize("RETRYING", 5));
        assertEquals("SUCCESS", normalize("COMPLETED", 5));
        assertEquals("PARTIAL_SUCCESS", normalize("PARTIAL", 5));
        assertEquals("PAUSED", normalize("INTERRUPTED", 5));
        assertEquals("FAILED", normalize("ERROR", 5));
        assertEquals("UNKNOWN", normalize("CUSTOM_STATE", 5));
    }

    @Test
    void runningTaskBeyondThresholdShouldBecomeTimeout() {
        assertEquals("RUNNING", normalize("RUNNING", 30));
        assertEquals("TIMEOUT", normalize("RUNNING", 31));
        assertEquals("TIMEOUT", normalize("RETRYING", 90));
    }

    private String normalize(String status, int runningMinutes) {
        return QuantTaskStatusProtocol.normalize(status, now.minusMinutes(runningMinutes), null,
                now, Duration.ofMinutes(30));
    }
}
