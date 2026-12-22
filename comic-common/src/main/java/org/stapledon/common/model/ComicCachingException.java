package org.stapledon.common.model;

/**
 * Exception thrown when there is an error caching a comic.
 */
public class ComicCachingException extends RuntimeException {

    /**
     * Creates a new ComicCachingException with the specified message.
     */
    public ComicCachingException(String message) {
        super(message);
    }

    /**
     * Creates a new ComicCachingException with the specified message and cause.
     */
    public ComicCachingException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * Creates a new ComicCachingException for a specific comic.
     */
    public static ComicCachingException forComic(String comicName, Throwable cause) {
        return new ComicCachingException("Failed to cache comic: " + comicName, cause);
    }
}