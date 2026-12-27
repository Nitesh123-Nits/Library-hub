package io.libraryhub.uniqueid;

import java.security.SecureRandom;
import java.time.Clock;

/** RANDOM and TIME_ORDERED. */
final class RandomIdGenerator implements IdGenerator {

    /** 1 January 2200: the time part has room until then. */
    static final long LAST_MILLIS = 7_258_118_400_000L;

    private final String prefix;
    private final Alphabet alphabet;
    private final int length;
    private final int timeEnd;
    private final SecureRandom random;
    private final Clock clock;

    RandomIdGenerator(String prefix, boolean timed, Alphabet alphabet, int length, SecureRandom random, Clock clock) {
        this.prefix = prefix;
        this.alphabet = alphabet;
        this.length = length;
        this.timeEnd = prefix.length() + (timed ? Sizing.timeCharacters(LAST_MILLIS, alphabet.size()) : 0);
        this.random = random;
        this.clock = clock;
    }

    @Override
    public String nextId() {
        char[] id = new char[length];
        prefix.getChars(0, prefix.length(), id, 0);
        if (timeEnd > prefix.length()) {
            long time = clock.millis();
            for (int i = timeEnd - 1; i >= prefix.length(); i--) {
                id[i] = alphabet.at((int) (time % alphabet.size()));
                time /= alphabet.size();
            }
        }
        for (int i = timeEnd; i < length; i++) {
            id[i] = alphabet.at(random.nextInt(alphabet.size())); // nextInt(bound) favours no character
        }
        return new String(id);
    }

    @Override
    public int length() {
        return length;
    }
}
