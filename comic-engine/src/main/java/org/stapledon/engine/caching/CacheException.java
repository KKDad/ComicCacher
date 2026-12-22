package org.stapledon.engine.caching;

/**
 * Exception thrown when there is an issue with the comic cache.
 */
public class CacheException extends RuntimeException {

    /**
     * Creates a new CacheException with the specified message.
     */
    public CacheException(String message) {
        super(message);
    }

    /**
     * Creates a new CacheException with the specified message and cause.
     */
    public CacheException(String message, Throwable cause) {
        super(message, cause);
    }
}
