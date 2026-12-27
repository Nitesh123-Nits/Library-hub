package io.libraryhub.uniqueid;

/** The characters an ID may contain. Kept in ASCII order, so that time-ordered IDs also sort as text. */
public final class Alphabet {

    public static final Alphabet DIGITS = new Alphabet("0123456789");
    public static final Alphabet HEX = new Alphabet("0123456789abcdef");
    /** Without I, L, O and U, which people misread. The default. */
    public static final Alphabet BASE32 = new Alphabet("0123456789ABCDEFGHJKMNPQRSTVWXYZ");
    public static final Alphabet BASE36 = new Alphabet("0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ");
    /** Shortest, but needs a case-sensitive column: MySQL's default collation treats "aB" and "Ab" as equal. */
    public static final Alphabet BASE62 = new Alphabet("0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz");

    private final String characters;

    private Alphabet(String characters) {
        this.characters = characters;
    }

    /** @param characters 2 to 94 different visible ASCII characters, in any order */
    public static Alphabet of(String characters) {
        int[] sorted = characters.chars().sorted().distinct().toArray();
        if (sorted.length != characters.length() || sorted.length < 2 || sorted[0] <= ' ' || sorted[sorted.length - 1] > '~') {
            throw new IllegalArgumentException("An alphabet needs at least 2 different visible ASCII characters without repeats: '" + characters + "'");
        }
        return new Alphabet(new String(sorted, 0, sorted.length));
    }

    public int size() {
        return characters.length();
    }

    char at(int index) {
        return characters.charAt(index);
    }

    public String characters() {
        return characters;
    }

    @Override
    public String toString() {
        return characters;
    }
}
