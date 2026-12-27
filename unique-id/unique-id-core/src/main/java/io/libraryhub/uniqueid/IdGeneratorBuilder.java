package io.libraryhub.uniqueid;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.Locale;
import java.util.Objects;

/**
 * Settings for one kind of ID. The defaults give 16 random characters, safe for a billion IDs.
 *
 * <p>With a length range, the shortest safe length in it is used for every ID. If even the longest is not safe,
 * {@link #build()} fails and says what would be.
 */
public final class IdGeneratorBuilder {

    /** Shortest and longest total length that can be asked for. */
    public static final int MIN_LENGTH = 4;
    public static final int MAX_LENGTH = 128;

    private IdStrategy strategy = IdStrategy.RANDOM;
    private Alphabet alphabet = Alphabet.BASE32;
    private String prefix = "";
    private int minLength = MIN_LENGTH;
    private int maxLength = MAX_LENGTH;
    private long expectedIds = 1_000_000_000L;
    private int peakPerSecond = 10_000;
    private boolean checkedByDatabase;
    private Integer nodeId;
    private Clock clock = Clock.systemUTC();

    IdGeneratorBuilder() {
    }

    public IdGeneratorBuilder strategy(IdStrategy strategy) {
        this.strategy = Objects.requireNonNull(strategy, "strategy");
        return this;
    }

    /** Ignored by SNOWFLAKE, which is always digits. */
    public IdGeneratorBuilder alphabet(Alphabet alphabet) {
        this.alphabet = Objects.requireNonNull(alphabet, "alphabet");
        return this;
    }

    /** Counts towards the length. */
    public IdGeneratorBuilder prefix(String prefix) {
        if (!prefix.matches("[A-Za-z0-9_-]{0,20}")) {
            throw new IllegalArgumentException("A prefix may have up to 20 letters, digits, '-' and '_': '" + prefix + "'");
        }
        this.prefix = prefix;
        return this;
    }

    /** Exactly this many characters, prefix included. */
    public IdGeneratorBuilder length(int length) {
        return length(length, length);
    }

    /** Between these many characters, prefix included: for example what your column or partner accepts. */
    public IdGeneratorBuilder length(int min, int max) {
        if (min < MIN_LENGTH || max > MAX_LENGTH || min > max) {
            throw new IllegalArgumentException("Length must be from " + MIN_LENGTH + " to " + MAX_LENGTH + ", smallest first: " + min + " to " + max);
        }
        this.minLength = min;
        this.maxLength = max;
        return this;
    }

    /** How many IDs will ever be made with these settings, by all instances together. */
    public IdGeneratorBuilder expectedIds(long expectedIds) {
        if (expectedIds < 1) {
            throw new IllegalArgumentException("expectedIds must be positive");
        }
        this.expectedIds = expectedIds;
        return this;
    }

    /** Busiest second, by all instances together. Used by TIME_ORDERED only. */
    public IdGeneratorBuilder peakPerSecond(int peakPerSecond) {
        if (peakPerSecond < 1) {
            throw new IllegalArgumentException("peakPerSecond must be positive");
        }
        this.peakPerSecond = peakPerSecond;
        return this;
    }

    /**
     * Allows shorter IDs, because you promise two things: a unique constraint on the column, and a retry with a new ID
     * when it refuses one (see {@link IdGenerator#nextId(java.util.function.Predicate)}).
     */
    public IdGeneratorBuilder checkedByDatabase(boolean checkedByDatabase) {
        this.checkedByDatabase = checkedByDatabase;
        return this;
    }

    /** 0 to 1023. Required by SNOWFLAKE, and must differ between instances running at the same time. */
    public IdGeneratorBuilder nodeId(int nodeId) {
        this.nodeId = nodeId;
        return this;
    }

    IdGeneratorBuilder clock(Clock clock) {
        this.clock = clock;
        return this;
    }

    public IdGenerator build() {
        return strategy == IdStrategy.SNOWFLAKE ? buildSnowflake() : buildRandom();
    }

    private IdGenerator buildSnowflake() {
        if (nodeId == null) {
            throw new IllegalArgumentException("SNOWFLAKE needs a nodeId that differs on every running instance");
        }
        int length = prefix.length() + SnowflakeIdGenerator.DIGITS;
        if (length < minLength || length > maxLength) {
            throw new IllegalArgumentException("SNOWFLAKE IDs always have " + length + " characters here (prefix included), which is outside "
                    + minLength + " to " + maxLength);
        }
        return new SnowflakeIdGenerator(prefix, nodeId, clock);
    }

    private IdGenerator buildRandom() {
        boolean timed = strategy == IdStrategy.TIME_ORDERED;
        int fixed = prefix.length() + (timed ? Sizing.timeCharacters(RandomIdGenerator.LAST_MILLIS, alphabet.size()) : 0);
        double sameMillisecond = Math.max(1, peakPerSecond / 1000.0);
        int needed = fixed + Sizing.randomCharacters(expectedIds, timed ? sameMillisecond : expectedIds, checkedByDatabase, alphabet.size());
        if (needed > maxLength) {
            throw new IllegalArgumentException(tooShort(fixed, needed, sameMillisecond));
        }
        int length = Math.max(needed, minLength);
        return new RandomIdGenerator(prefix, timed, alphabet, length, new SecureRandom(), clock);
    }

    private String tooShort(int fixed, int needed, double sameMillisecond) {
        int randomCharacters = maxLength - fixed;
        String safeFor = randomCharacters < 1 ? "" : String.format(Locale.ROOT, "%d characters are safe for about %,.0f IDs. ", maxLength,
                Math.floor(Sizing.safeIds(randomCharacters, sameMillisecond, strategy, checkedByDatabase, alphabet.size())));
        return String.format(Locale.ROOT, "%,d %s IDs of %d different characters%s need a length of at least %d, but the maximum is %d. %s"
                        + "Allow a longer ID, use more characters, lower expectedIds%s", expectedIds, strategy, alphabet.size(),
                prefix.isEmpty() ? "" : " with prefix '" + prefix + "'", needed, maxLength, safeFor,
                checkedByDatabase ? "." : ", or use checkedByDatabase with a unique constraint.");
    }
}
