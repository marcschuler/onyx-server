package de.marcschuler.onyxserver.data.id;

import java.security.SecureRandom;
import java.util.UUID;

/**
 * Creates version 7 UUIDs (RFC 9562): the first 48 bits are the unix time in milliseconds,
 * so ids sort by creation time, in Java ({@link UUID#compareTo}) as well as in the database.
 * <p>
 * Layout: 48 bit timestamp, 4 bit version (7), 12 bit counter, 2 bit variant, 62 random bits.
 * Within the same millisecond the counter counts up from a random start, so ids from this generator
 * stay in creation order. If it overflows, the timestamp is moved ahead by one millisecond.
 * If the clock goes back, the last timestamp is kept.
 * <p>
 * Use {@link #generate()} for ids assigned in code, {@link GeneratedUuidV7} for ids Hibernate assigns on insert.
 */
public final class UuidV7 {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int COUNTER_MAX = 0xFFF;
    // a random start in the lower half leaves room to count up within the millisecond
    private static final int COUNTER_START_BOUND = 1 << 11;

    private static long lastTimestamp = -1;
    private static int counter;

    private UuidV7() {
    }

    public static UUID generate() {
        long timestamp;
        int sequence;
        synchronized (UuidV7.class) {
            var now = System.currentTimeMillis();
            if (now > lastTimestamp) {
                lastTimestamp = now;
                counter = RANDOM.nextInt(COUNTER_START_BOUND);
            } else if (++counter > COUNTER_MAX) {
                lastTimestamp++;
                counter = RANDOM.nextInt(COUNTER_START_BOUND);
            }
            timestamp = lastTimestamp;
            sequence = counter;
        }

        var mostSignificant = ((timestamp & 0xFFFF_FFFF_FFFFL) << 16) | (0x7L << 12) | sequence;
        var leastSignificant = (RANDOM.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL) | 0x8000_0000_0000_0000L;
        return new UUID(mostSignificant, leastSignificant);
    }

    /**
     * @return the creation time in unix milliseconds of a version 7 UUID
     * @throws IllegalArgumentException if the UUID is not version 7
     */
    public static long timestamp(UUID uuid) {
        if (uuid.version() != 7)
            throw new IllegalArgumentException(uuid + " is not a version 7 UUID");
        return uuid.getMostSignificantBits() >>> 16;
    }
}
