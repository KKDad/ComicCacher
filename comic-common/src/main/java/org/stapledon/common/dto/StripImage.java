package org.stapledon.common.dto;

/**
 * One image of a strip after its first: its size and the alt text its source gave with it, or null.
 */
public record StripImage(int width, int height, String altText) {
}
