package io.libraryhub.uniqueid;

import java.util.function.Predicate;

/** Makes unique IDs. Thread-safe: create one per kind of ID and share it. */
public interface IdGenerator {

    String nextId();

    /** Length of every ID from this generator, prefix included. */
    int length();

    /**
     * For short IDs, where a repeat is possible: tries new IDs until one is accepted.
     *
     * @param claim saves the ID and returns true, or returns false if it is already taken. It must be atomic, such as an
     *              insert into a column with a unique constraint; looking first and saving later is not enough
     */
    default String nextId(Predicate<String> claim) {
        for (int attempt = 0; attempt < 10; attempt++) {
            String id = nextId();
            if (claim.test(id)) {
                return id;
            }
        }
        throw new IllegalStateException("10 IDs in a row were already taken: the length is too short for the number of IDs in use");
    }

    static IdGeneratorBuilder builder() {
        return new IdGeneratorBuilder();
    }
}
