package org.stapledon.engine.batch;

/**
 * One search for missing strips: whether it may ask a source anything, and counts for its summary log. Used by one thread.
 */
public final class BackfillScan {

    private final boolean networkAllowed;
    private int diskChecks;
    private int rememberedHits;
    private int mismatches;

    private BackfillScan(boolean networkAllowed) {
        this.networkAllowed = networkAllowed;
    }

    /**
     * A search at the start of a run, which may ask a source for a comic's latest strip number.
     */
    static BackfillScan forRun() {
        return new BackfillScan(true);
    }

    /**
     * A search that only looks at local storage, to decide whether a run is needed.
     */
    static BackfillScan localOnly() {
        return new BackfillScan(false);
    }

    boolean isNetworkAllowed() {
        return networkAllowed;
    }

    void countDiskCheck() {
        diskChecks++;
    }

    void countRememberedHit() {
        rememberedHits++;
    }

    void countMismatch() {
        mismatches++;
    }

    int diskChecks() {
        return diskChecks;
    }

    int rememberedHits() {
        return rememberedHits;
    }

    int mismatches() {
        return mismatches;
    }
}
