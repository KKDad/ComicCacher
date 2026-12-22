package org.stapledon.common.service;

/**
 * Interface for calculating image hashes for duplicate detection.
 * Implementations provide different hashing algorithms (MD5, SHA-256, perceptual hashes, etc.).
 */
public interface ImageHasher {
    /**
     * Calculates a hash for the given image data.
     * The hash is a hexadecimal string, or null when hashing fails.
     */
    String calculateHash(byte[] imageData);
}
