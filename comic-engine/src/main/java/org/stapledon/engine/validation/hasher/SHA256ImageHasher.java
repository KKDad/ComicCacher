package org.stapledon.engine.validation.hasher;

import org.springframework.stereotype.Component;

/**
 * SHA-256 hash implementation for duplicate image detection.
 * More secure than MD5, byte-exact matching only. Slower but more collision-resistant.
 * Won't catch re-encoded images with different byte representations.
 */
@Component("sha256ImageHasher")
public class SHA256ImageHasher extends DigestImageHasher {

    public SHA256ImageHasher() {
        super("SHA-256");
    }
}
