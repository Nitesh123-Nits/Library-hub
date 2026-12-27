package io.libraryhub.audit;

/** Who did it. */
public record Actor(Type type, String id) {

    public enum Type {CUSTOMER, OPERATIONS_USER, SYSTEM_JOB, WEBHOOK}

    public Actor {
        if (type == null) {
            throw new IllegalArgumentException("actor type is required");
        }
        Checks.text("actor id", id, 128);
    }

    public static Actor customer(String id) {
        return new Actor(Type.CUSTOMER, id);
    }

    public static Actor operationsUser(String id) {
        return new Actor(Type.OPERATIONS_USER, id);
    }

    public static Actor systemJob(String name) {
        return new Actor(Type.SYSTEM_JOB, name);
    }

    public static Actor webhook(String provider) {
        return new Actor(Type.WEBHOOK, provider);
    }
}
