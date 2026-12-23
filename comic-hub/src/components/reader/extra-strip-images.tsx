import { StripImage } from './strip-image';
import { extraStripAlt } from './strip-text';

/** One image of a strip after its first. */
export interface ExtraImage {
  url: string;
  width: number | null;
  height: number | null;
  altText: string | null;
}

/** A strip's images after its first, from the `images` field, which has them all. */
export function toExtraImages(
  images: { url: string; width?: number | null; height?: number | null; altText?: string | null }[],
): ExtraImage[] {
  return images.slice(1).map((image) => ({
    url: image.url,
    width: image.width ?? null,
    height: image.height ?? null,
    altText: image.altText ?? null,
  }));
}

interface ExtraStripImagesProps {
  images: ExtraImage[];
  comicName: string;
  formattedDate: string;
}

/** The images of a strip after its first, one under the other, each loaded as it nears the screen. */
export function ExtraStripImages({ images, comicName, formattedDate }: ExtraStripImagesProps) {
  return images.map((image, i) => (
    <StripImage
      key={image.url}
      src={image.url}
      alt={extraStripAlt(comicName, formattedDate, i, images.length, image.altText)}
      width={image.width}
      height={image.height}
    />
  ));
}
