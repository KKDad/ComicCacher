package org.stapledon.engine.source;

/**
 * How a comic's missing strips are fetched. A source gives its comics' usual mode; a comic whose full archive is wanted uses {@link #ARCHIVE}.
 */
public enum BackfillMode {

    /** Only the last few days, for a source that serves nothing older and tolerates few requests. */
    WINDOW,

    /** Recent days first, then older gaps a few at a time, learning how far back the source goes. */
    HISTORY,

    /** Every strip back to the comic's first, once, and then never again. */
    ARCHIVE
}
