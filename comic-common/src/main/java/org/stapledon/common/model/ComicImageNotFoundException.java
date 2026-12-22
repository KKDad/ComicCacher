package org.stapledon.common.model;

import java.time.LocalDate;

/**
 * Exception thrown when a comic image cannot be found.
 */
public class ComicImageNotFoundException extends RuntimeException {

    /**
     * Creates a new ComicImageNotFoundException with the specified comic ID and date.
     */
    public ComicImageNotFoundException(int comicId, LocalDate date) {
        super("Comic image for comic ID " + comicId + " on date " + date + " could not be found");
    }

    /**
     * Creates a new ComicImageNotFoundException with the specified comic name and date.
     */
    public ComicImageNotFoundException(String comicName, LocalDate date) {
        super("Comic image for '" + comicName + "' on date " + date + " could not be found");
    }

    /**
     * Creates a new ComicImageNotFoundException for a comic avatar.
     */
    public static ComicImageNotFoundException forAvatar(int comicId) {
        return new ComicImageNotFoundException("Avatar for comic ID " + comicId + " could not be found");
    }

    /**
     * Creates a new ComicImageNotFoundException with a custom message.
     */
    public ComicImageNotFoundException(String message) {
        super(message);
    }
}