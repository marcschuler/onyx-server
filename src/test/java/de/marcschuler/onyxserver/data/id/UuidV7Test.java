package de.marcschuler.onyxserver.data.id;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class UuidV7Test {

    @Test
    void isVersion7WithCurrentTimestamp() {
        var before = System.currentTimeMillis();
        var uuid = UuidV7.generate();
        var after = System.currentTimeMillis();

        assertEquals(7, uuid.version());
        assertEquals(2, uuid.variant(), "RFC 9562 variant");
        var timestamp = UuidV7.timestamp(uuid);
        // may be ahead of the clock if the counter overflowed in an earlier test, but never behind
        assertTrue(timestamp >= before, "timestamp " + timestamp + " before " + before);
        assertTrue(timestamp <= after + 1000, "timestamp " + timestamp + " far after " + after);
    }

    @Test
    void sortsInCreationOrderWithinTheSameMillisecond() {
        var previous = UuidV7.generate();
        // far more than fit into one millisecond's counter, so overflows are covered as well
        for (int i = 0; i < 100_000; i++) {
            var next = UuidV7.generate();
            assertTrue(next.compareTo(previous) > 0, previous + " is not before " + next);
            previous = next;
        }
    }

    @Test
    void timestampRejectsOtherVersions() {
        assertThrows(IllegalArgumentException.class, () -> UuidV7.timestamp(UUID.randomUUID()));
    }
}
