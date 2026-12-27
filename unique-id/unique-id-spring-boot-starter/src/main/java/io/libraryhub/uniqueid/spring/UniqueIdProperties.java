package io.libraryhub.uniqueid.spring;

import io.libraryhub.uniqueid.Alphabet;
import io.libraryhub.uniqueid.IdGenerator;
import io.libraryhub.uniqueid.IdGeneratorBuilder;
import io.libraryhub.uniqueid.IdStrategy;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.Map;

/**
 * Settings under {@code unique-id}.
 *
 * @param nodeId     0 to 1023, different on every running instance. Needed by SNOWFLAKE only
 * @param generators one entry for each kind of ID; one named "default" replaces the built-in default
 */
@ConfigurationProperties("unique-id")
public record UniqueIdProperties(Integer nodeId, @DefaultValue Map<String, Generator> generators) {

    public enum AlphabetName {
        DIGITS(Alphabet.DIGITS), HEX(Alphabet.HEX), BASE32(Alphabet.BASE32), BASE36(Alphabet.BASE36), BASE62(Alphabet.BASE62);

        private final Alphabet alphabet;

        AlphabetName(Alphabet alphabet) {
            this.alphabet = alphabet;
        }
    }

    /**
     * @param strategy          how IDs are made
     * @param prefix            start of every ID; counts towards the length
     * @param length            exact length. Use this, or min-length and max-length
     * @param minLength         shortest length allowed, 4 or more
     * @param maxLength         longest length allowed, 128 or less
     * @param alphabet          which characters are used
     * @param customCharacters  your own characters, instead of an alphabet
     * @param expectedIds       how many IDs will ever be made
     * @param peakPerSecond     busiest second; TIME_ORDERED only
     * @param checkedByDatabase allows shorter IDs; needs a unique constraint and a retry
     */
    public record Generator(
            @DefaultValue("RANDOM") IdStrategy strategy,
            @DefaultValue("") String prefix,
            Integer length,
            Integer minLength,
            Integer maxLength,
            @DefaultValue("BASE32") AlphabetName alphabet,
            String customCharacters,
            @DefaultValue("1000000000") long expectedIds,
            @DefaultValue("10000") int peakPerSecond,
            @DefaultValue("false") boolean checkedByDatabase) {

        IdGenerator create(Integer nodeId) {
            IdGeneratorBuilder builder = IdGenerator.builder().strategy(strategy).prefix(prefix)
                    .alphabet(customCharacters == null ? alphabet.alphabet : Alphabet.of(customCharacters))
                    .expectedIds(expectedIds).peakPerSecond(peakPerSecond).checkedByDatabase(checkedByDatabase);
            if (length != null) {
                if (minLength != null || maxLength != null) {
                    throw new IllegalArgumentException("Use either length, or min-length and max-length");
                }
                builder.length(length);
            } else {
                builder.length(minLength == null ? IdGeneratorBuilder.MIN_LENGTH : minLength,
                        maxLength == null ? IdGeneratorBuilder.MAX_LENGTH : maxLength);
            }
            if (nodeId != null) {
                builder.nodeId(nodeId);
            }
            return builder.build();
        }
    }
}
