package io.libraryhub.uniqueid.spring;

import io.libraryhub.uniqueid.IdGenerator;

import java.util.Map;
import java.util.TreeSet;

/** The generators configured under {@code unique-id.generators}, by name. */
public class UniqueIds {

    static final String DEFAULT = "default";

    private final Map<String, IdGenerator> generators;

    UniqueIds(Map<String, IdGenerator> generators) {
        this.generators = Map.copyOf(generators);
    }

    /** An ID from the "default" generator. */
    public String next() {
        return next(DEFAULT);
    }

    public String next(String name) {
        return generator(name).nextId();
    }

    /** Look it up once, in your constructor, so that a wrong name stops startup. */
    public IdGenerator generator(String name) {
        IdGenerator generator = generators.get(name);
        if (generator == null) {
            throw new IllegalArgumentException("No ID generator named '" + name + "' under unique-id.generators; there are " + new TreeSet<>(generators.keySet()));
        }
        return generator;
    }
}
