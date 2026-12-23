const FALLBACK_ASPECT = 3; // 3:1 width:height for images without dimensions

interface ImageSize {
  width: number | null;
  height: number | null;
}

/** How tall a strip is when its images, stacked, are each `contentWidth` wide. */
export function stackedHeight(strip: ImageSize & { extraImages: ImageSize[] }, contentWidth: number): number {
  return [strip, ...strip.extraImages].reduce(
    (total, { width, height }) => total + (width && height ? (contentWidth * height) / width : contentWidth / FALLBACK_ASPECT),
    0,
  );
}
