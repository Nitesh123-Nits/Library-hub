package io.libraryhub.uniqueid;

import java.time.Clock;

/**
 * 41 bits of milliseconds since 2024, 10 bits of node ID and a 12-bit counter: up to 4096 IDs a millisecond on each of
 * 1024 nodes, until 2093. As text it is padded to 19 digits, so that it sorts correctly.
 */
public final class SnowflakeIdGenerator implements IdGenerator {

    static final int DIGITS = 19;
    static final int MAX_NODE = 1023;
    private static final long EPOCH = 1_704_067_200_000L; // 2024-01-01T00:00:00Z
    private static final int COUNTER_BITS = 12;
    private static final int NODE_BITS = 10;
    private static final long MAX_TIME = (1L << 41) - 1;
    private static final long MAX_CLOCK_STEP_BACK_MS = 2_000;

    private final String prefix;
    private final long node;
    private final Clock clock;
    private long lastTime = -1;
    private int counter;

    SnowflakeIdGenerator(String prefix, int nodeId, Clock clock) {
        if (nodeId < 0 || nodeId > MAX_NODE) {
            throw new IllegalArgumentException("nodeId must be from 0 to " + MAX_NODE + ": " + nodeId);
        }
        this.prefix = prefix;
        this.node = nodeId;
        this.clock = clock;
    }

    /** The bare number, for a BIGINT column. Send it to browsers as text: JavaScript numbers lose its last digits. */
    public synchronized long nextLong() {
        long time = clock.millis() - EPOCH;
        if (time < lastTime - MAX_CLOCK_STEP_BACK_MS) {
            throw new IllegalStateException("The clock went back by " + (lastTime - time) + " ms; refusing to risk repeated IDs");
        }
        time = Math.max(time, lastTime); // a small step back: carry on from the last time used
        if (time == lastTime) {
            counter++;
            if (counter == 1 << COUNTER_BITS) { // used up: wait for the next millisecond
                time = waitUntilAfter(lastTime);
                counter = 0;
            }
        } else {
            counter = 0;
        }
        if (time < 0 || time > MAX_TIME) {
            throw new IllegalStateException("The clock is outside the supported years, 2024 to 2093");
        }
        lastTime = time;
        return time << (NODE_BITS + COUNTER_BITS) | node << COUNTER_BITS | counter;
    }

    private long waitUntilAfter(long usedUp) {
        long time;
        do {
            Thread.onSpinWait();
            time = clock.millis() - EPOCH;
        } while (time <= usedUp);
        return time;
    }

    @Override
    public String nextId() {
        String number = Long.toString(nextLong());
        return prefix + "0".repeat(DIGITS - number.length()) + number;
    }

    @Override
    public int length() {
        return prefix.length() + DIGITS;
    }
}
