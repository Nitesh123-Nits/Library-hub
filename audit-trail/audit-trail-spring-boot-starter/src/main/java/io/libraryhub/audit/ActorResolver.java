package io.libraryhub.audit;

/** Tells who is acting right now, usually from the security context. Not asked inside {@link AuditScope#runAs}. */
@FunctionalInterface
public interface ActorResolver {

    /** @return null if unknown; the audited change is then refused */
    Actor currentActor();
}
