package io.libraryhub.uniqueid;

/** How an ID is made. */
public enum IdStrategy {

    /** All random. Cannot be guessed, and does not show when it was made. */
    RANDOM,

    /** Starts with the time in milliseconds, then random. Newer IDs sort later, which is kind to database indexes. */
    TIME_ORDERED,

    /** A 63-bit number made of time, node ID and a counter. Needs a different node ID on every running instance. */
    SNOWFLAKE
}
