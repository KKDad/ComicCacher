import { PreloadStrip } from './preload-strip';
import type { GetStripWindowQuery } from '@/generated/graphql';

export type OpeningStrip = NonNullable<GetStripWindowQuery['comic']>['stripWindow'][number];

/** A server component: preloads the reader's opening strip once the server knows it. */
export async function OpeningStripPreload({ strip }: { strip: Promise<OpeningStrip | undefined> }) {
  const opening = await strip;
  return opening?.available && opening.imageUrl ? <PreloadStrip src={opening.imageUrl} /> : null;
}
