package org.stapledon.common.model;

/**
 * Thrown when a comic can't be created or updated.
 */
public final class ComicOperationException extends RuntimeException {

    private ComicOperationException(String message) {
        super(message);
    }

    /**
     * The new comic wasn't stored.
     */
    public static ComicOperationException createFailed() {
        return new ComicOperationException("Failed to create comic");
    }

    /**
     * The change to this comic wasn't stored.
     */
    public static ComicOperationException updateFailed(int comicId) {
        return new ComicOperationException("Failed to update comic with id " + comicId);
    }
}
