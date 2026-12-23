package org.stapledon.common.dto;

/**
 * One downloaded image of a strip after its first, and the alt text its source gave with it. A blank text becomes null.
 */
public record StripImageData(byte[] imageData, String altText) {

    /**
     * Trims the alt text.
     */
    public StripImageData {
        altText = new StripText(null, altText).altText();
    }
}
