package org.stapledon.common.model;

/**
 * Exception thrown when a requested comic cannot be found.
 */
public class ComicNotFoundException extends RuntimeException {

    /**
     * Creates a new ComicNotFoundException with the specified comic ID.
     */
    public ComicNotFoundException(int comicId) {
        super("Comic with ID " + comicId + " could not be found");
    }

    /**
     * Creates a new ComicNotFoundException with the specified comic name.
     */
    public ComicNotFoundException(String comicName) {
        super("Comic with name '" + comicName + "' could not be found");
    }
}