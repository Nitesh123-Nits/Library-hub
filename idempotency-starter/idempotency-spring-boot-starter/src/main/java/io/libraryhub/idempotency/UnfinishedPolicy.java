package io.libraryhub.idempotency;

/** An attempt is unfinished when it ended in a 5xx, or its process died. The work may or may not have happened. */
public enum UnfinishedPolicy {

    /** Never run again; answer 409 so that the client checks the status. The right choice for moving money. */
    REJECT,

    /** Run again. Only for handlers whose every step is safe to repeat. */
    RERUN
}
