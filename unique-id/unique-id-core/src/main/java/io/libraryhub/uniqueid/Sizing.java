package io.libraryhub.uniqueid;

/** Works out how many random characters are needed. */
final class Sizing {

    /** Accepted chance that even one repeat ever happens among all expected IDs. */
    static final double MAX_REPEAT_CHANCE = 1e-6;
    /** When the database catches repeats, they only need to be rare: about 1 in 100 when all IDs exist. */
    private static final double SPARE_FACTOR = 100;

    private Sizing() {
    }

    /**
     * Birthday bound: n IDs that can repeat each other make about n * n / 2 pairs.
     *
     * @param comparable how many IDs any one ID could be equal to: all of them, or only those of the same millisecond
     */
    static int randomCharacters(double expectedIds, double comparable, boolean checkedByDatabase, int alphabetSize) {
        double combinations = checkedByDatabase
                ? comparable * SPARE_FACTOR
                : expectedIds * comparable / 2 / MAX_REPEAT_CHANCE;
        return Math.max(1, (int) Math.ceil(Math.log(combinations) / Math.log(alphabetSize) - 1e-9));
    }

    /** The largest number of IDs that the given random part is safe for. */
    static double safeIds(int randomCharacters, double sameMillisecond, IdStrategy strategy, boolean checkedByDatabase, int alphabetSize) {
        double combinations = Math.pow(alphabetSize, randomCharacters);
        if (strategy == IdStrategy.TIME_ORDERED) {
            return checkedByDatabase ? Double.POSITIVE_INFINITY : combinations * 2 * MAX_REPEAT_CHANCE / sameMillisecond;
        }
        return checkedByDatabase ? combinations / SPARE_FACTOR : Math.sqrt(combinations * 2 * MAX_REPEAT_CHANCE);
    }

    /** Characters needed for any time in milliseconds up to the given one. */
    static int timeCharacters(long maxMillis, int alphabetSize) {
        int characters = 0;
        for (long rest = maxMillis; rest > 0; rest /= alphabetSize) {
            characters++;
        }
        return characters;
    }
}
