'use client';

import { preload } from 'react-dom';
import { getImageProps } from 'next/image';
import { OPENING_STRIP_SIZES } from './strip-sizes';

/**
 * Starts the opening strip's download before the JavaScript that renders it has run. A client component on
 * purpose: preload() in a server component reaches the HTML only as a hint that JavaScript applies, while
 * from the server render of this one it is a `<link>`.
 */
export function PreloadStrip({ src }: { src: string }) {
  const { props } = getImageProps({ src, alt: '', fill: true, sizes: OPENING_STRIP_SIZES });
  preload(props.src, { as: 'image', imageSrcSet: props.srcSet, imageSizes: props.sizes, fetchPriority: 'high' });
  return null;
}
