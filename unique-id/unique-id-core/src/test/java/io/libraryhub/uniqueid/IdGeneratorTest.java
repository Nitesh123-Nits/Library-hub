package io.libraryhub.uniqueid;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdGeneratorTest {

    /** The table in the README. */
    @ParameterizedTest
    @CsvSource({
            "DIGITS, 18, 24, 30, 11", "HEX, 15, 20, 25, 10", "BASE32, 12, 16, 20, 8", "BASE36, 12, 16, 20, 8", "BASE62, 10, 14, 17, 7"})
    void shortestSafeLengths(String name, int million, int billion, int trillion, int billionChecked) {
        Alphabet alphabet = alphabet(name);
        assertThat(IdGenerator.builder().alphabet(alphabet).expectedIds(1_000_000L).build().length()).isEqualTo(million);
        assertThat(IdGenerator.builder().alphabet(alphabet).expectedIds(1_000_000_000L).build().length()).isEqualTo(billion);
        assertThat(IdGenerator.builder().alphabet(alphabet).expectedIds(1_000_000_000_000L).build().length()).isEqualTo(trillion);
        assertThat(IdGenerator.builder().alphabet(alphabet).checkedByDatabase(true).build().length()).isEqualTo(billionChecked);
    }

    @ParameterizedTest
    @CsvSource({"DIGITS, 29", "HEX, 25", "BASE32, 20", "BASE36, 20", "BASE62, 17"})
    void shortestSafeTimeOrderedLengths(String name, int length) {
        assertThat(IdGenerator.builder().strategy(IdStrategy.TIME_ORDERED).alphabet(alphabet(name)).build().length()).isEqualTo(length);
    }

    @ParameterizedTest
    @EnumSource(IdStrategy.class)
    void everyIdHasThePromisedShape(IdStrategy strategy) {
        IdGenerator ids = IdGenerator.builder().strategy(strategy).prefix("LN-").nodeId(1).build();
        for (int i = 0; i < 1000; i++) {
            assertThat(ids.nextId()).hasSize(ids.length()).matches("LN-[0-9A-HJKMNP-TV-Z]+");
        }
    }

    @Test
    void aRangeGivesTheShortestSafeLengthAndAnExactLengthIsUsedInFull() {
        assertThat(IdGenerator.builder().length(10, 30).build().length()).isEqualTo(16);
        assertThat(IdGenerator.builder().length(20, 30).build().length()).isEqualTo(20);
        assertThat(IdGenerator.builder().length(32).build().nextId()).hasSize(32);
        assertThat(IdGenerator.builder().prefix("LOAN").length(10, 30).build().length()).isEqualTo(20);
    }

    @Test
    void refusesUnsafeLengthsAndExplains() {
        assertThatThrownBy(() -> IdGenerator.builder().alphabet(Alphabet.DIGITS).length(8, 12).build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least 24").hasMessageContaining("maximum is 12").hasMessageContaining("safe for about 1,414 IDs");
        assertThat(IdGenerator.builder().alphabet(Alphabet.DIGITS).length(8, 12).expectedIds(1_414).build().length()).isEqualTo(12);
        assertThat(IdGenerator.builder().alphabet(Alphabet.DIGITS).length(8, 12).checkedByDatabase(true).build().length()).isEqualTo(11);
        assertThatThrownBy(() -> IdGenerator.builder().strategy(IdStrategy.TIME_ORDERED).length(6).build()).hasMessageContaining("at least 20");
        assertThatThrownBy(() -> IdGenerator.builder().strategy(IdStrategy.SNOWFLAKE).nodeId(1).length(8, 18).build()).hasMessageContaining("19");
    }

    @Test
    void refusesInvalidSettings() {
        assertThatThrownBy(() -> IdGenerator.builder().length(3)).hasMessageContaining("from 4 to 128");
        assertThatThrownBy(() -> IdGenerator.builder().length(20, 129)).hasMessageContaining("from 4 to 128");
        assertThatThrownBy(() -> IdGenerator.builder().length(20, 10)).hasMessageContaining("smallest first");
        assertThatThrownBy(() -> IdGenerator.builder().prefix("a b")).hasMessageContaining("prefix");
        assertThatThrownBy(() -> IdGenerator.builder().strategy(IdStrategy.SNOWFLAKE).build()).hasMessageContaining("nodeId");
        assertThatThrownBy(() -> IdGenerator.builder().strategy(IdStrategy.SNOWFLAKE).nodeId(1024).build()).hasMessageContaining("0 to 1023");
        assertThatThrownBy(() -> Alphabet.of("AAB")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Alphabet.of("A")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Alphabet.of("A é")).isInstanceOf(IllegalArgumentException.class);
        assertThat(Alphabet.of("CAB").characters()).isEqualTo("ABC");
    }

    @ParameterizedTest
    @EnumSource(IdStrategy.class)
    void manyThreadsNeverGetTheSameId(IdStrategy strategy) throws Exception {
        IdGenerator ids = IdGenerator.builder().strategy(strategy).nodeId(7).build();
        Set<String> seen = ConcurrentHashMap.newKeySet();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int thread = 0; thread < 8; thread++) {
                futures.add(pool.submit(() -> {
                    for (int i = 0; i < 50_000; i++) {
                        seen.add(ids.nextId());
                    }
                }));
            }
            for (Future<?> future : futures) {
                future.get();
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(seen.size()).isEqualTo(400_000);
    }

    @Test
    void usesEveryCharacterEquallyOften() {
        IdGenerator ids = IdGenerator.builder().alphabet(Alphabet.DIGITS).length(100).build();
        int[] counts = new int[10];
        for (int i = 0; i < 2_000; i++) {
            ids.nextId().chars().forEach(c -> counts[c - '0']++);
        }
        for (int count : counts) { // 20,000 each is expected; 1,000 off is more than 7 standard deviations
            assertThat(count).isBetween(19_000, 21_000);
        }
    }

    @ParameterizedTest
    @CsvSource({"TIME_ORDERED", "SNOWFLAKE"})
    void laterIdsSortLater(IdStrategy strategy) {
        for (Alphabet alphabet : List.of(Alphabet.DIGITS, Alphabet.HEX, Alphabet.BASE32, Alphabet.BASE62)) {
            String previous = "";
            for (String time : List.of("2024-01-01T00:00:00Z", "2026-12-27T10:00:00Z", "2026-12-27T10:00:00.001Z", "2030-01-01T00:00:00Z", "2092-12-31T00:00:00Z")) {
                String id = IdGenerator.builder().strategy(strategy).alphabet(alphabet).nodeId(1)
                        .clock(Clock.fixed(Instant.parse(time), ZoneOffset.UTC)).build().nextId();
                assertThat(id.compareTo(previous)).isPositive();
                previous = id;
            }
        }
    }

    @Test
    void snowflakeNodesNeverMeetAndNumbersArePositive() {
        Clock sameMoment = Clock.fixed(Instant.parse("2026-12-27T10:00:00Z"), ZoneOffset.UTC);
        long a = ((SnowflakeIdGenerator) IdGenerator.builder().strategy(IdStrategy.SNOWFLAKE).nodeId(0).clock(sameMoment).build()).nextLong();
        long b = ((SnowflakeIdGenerator) IdGenerator.builder().strategy(IdStrategy.SNOWFLAKE).nodeId(1023).clock(sameMoment).build()).nextLong();
        assertThat(a).isPositive().isNotEqualTo(b);
    }

    @Test
    void snowflakeSurvivesASmallClockStepBackAndRefusesALargeOne() {
        MovableClock clock = new MovableClock(Instant.parse("2026-12-27T10:00:00Z"));
        SnowflakeIdGenerator ids = (SnowflakeIdGenerator) IdGenerator.builder().strategy(IdStrategy.SNOWFLAKE).nodeId(1).clock(clock).build();
        long first = ids.nextLong();
        clock.now = clock.now.minusMillis(1_500);
        assertThat(ids.nextLong()).isGreaterThan(first);
        clock.now = clock.now.minusSeconds(60);
        assertThatThrownBy(ids::nextLong).hasMessageContaining("clock went back");
    }

    @Test
    void shortIdsAreRetriedUntilTheDatabaseAcceptsOne() {
        IdGenerator ids = IdGenerator.builder().expectedIds(100).build();
        List<String> tried = new ArrayList<>();
        String accepted = ids.nextId(id -> {
            tried.add(id);
            return tried.size() == 3;
        });
        assertThat(accepted).isEqualTo(tried.get(2));
        assertThatThrownBy(() -> ids.nextId(id -> false)).hasMessageContaining("already taken");
    }

    private static Alphabet alphabet(String name) {
        return switch (name) {
            case "DIGITS" -> Alphabet.DIGITS;
            case "HEX" -> Alphabet.HEX;
            case "BASE32" -> Alphabet.BASE32;
            case "BASE36" -> Alphabet.BASE36;
            default -> Alphabet.BASE62;
        };
    }

    private static final class MovableClock extends Clock {
        private Instant now;

        MovableClock(Instant now) {
            this.now = now;
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
