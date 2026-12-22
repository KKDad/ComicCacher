package org.stapledon.engine.validation.hasher;

import lombok.RequiredArgsConstructor;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import org.stapledon.common.service.ImageHasher;

/**
 * Base for cryptographic hashes of the image's bytes, returned as lowercase hex. They match exact copies only, never re-encoded images.
 */
@Slf4j
@ToString
@RequiredArgsConstructor
abstract class DigestImageHasher implements ImageHasher {

    /** The {@link MessageDigest} algorithm. */
    private final String algorithm;

    @Override
    public String calculateHash(byte[] imageData) {
        if (imageData == null || imageData.length == 0) {
            log.warn("Cannot calculate {} hash for null or empty image data", algorithm);
            return null;
        }

        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(imageData));
        } catch (NoSuchAlgorithmException e) {
            log.error("{} algorithm not available: {}", algorithm, e.getMessage(), e);
            return null;
        }
    }
}
