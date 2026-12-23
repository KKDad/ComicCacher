package org.stapledon.common.dto;

import java.util.List;

import lombok.Builder;

/**
 * Data transfer object for comic strip save operations.
 * Bundles image data with optional metadata so the save interface
 * remains stable as new metadata fields are added.
 */
@Builder
public record ComicSaveData(
        byte[] imageData,
        StripText text,
        Integer stripNumber,
        List<StripImageData> extraImages
) {

    /**
     * A null {@code text} becomes {@link StripText#NONE}, and null {@code extraImages}, the images after the first, an empty list.
     */
    public ComicSaveData {
        text = StripText.orNone(text);
        extraImages = extraImages == null ? List.of() : List.copyOf(extraImages);
    }
}
