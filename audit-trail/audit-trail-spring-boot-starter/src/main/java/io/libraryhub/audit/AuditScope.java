package io.libraryhub.audit;

import java.util.function.Supplier;

/** Names the actor for code without a logged-in user: scheduled jobs, message consumers and webhooks. */
public final class AuditScope {

    private static final ThreadLocal<Actor> ACTOR = new ThreadLocal<>();

    private AuditScope() {
    }

    /** Applies to the current thread only, not to work handed to other threads. */
    public static <T> T runAs(Actor actor, Supplier<T> work) {
        Actor previous = ACTOR.get();
        ACTOR.set(actor);
        try {
            return work.get();
        } finally {
            if (previous == null) {
                ACTOR.remove();
            } else {
                ACTOR.set(previous);
            }
        }
    }

    public static void runAs(Actor actor, Runnable work) {
        runAs(actor, () -> {
            work.run();
            return null;
        });
    }

    static Actor current() {
        return ACTOR.get();
    }
}
