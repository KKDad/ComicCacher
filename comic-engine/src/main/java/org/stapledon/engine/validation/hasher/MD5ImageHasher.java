package org.stapledon.engine.validation.hasher;

import org.springframework.stereotype.Component;

/**
 * MD5 hash implementation for duplicate image detection.
 * Fast, byte-exact matching only. Good for detecting exact duplicates
 * but won't catch re-encoded images with different byte representations.
 */
@Component("md5ImageHasher")
public class MD5ImageHasher extends DigestImageHasher {

    public MD5ImageHasher() {
        super("MD5");
    }
}
