import 'server-only';
import { getComic } from '@/lib/server-queries';

/**
 * The comic's name for the page title. Titles are best effort: if the lookup fails
 * (an expired token, a bad id) the page falls back to the site name.
 */
export async function comicTitle(id: string): Promise<string | undefined> {
  const comicId = Number.parseInt(id, 10);
  if (Number.isNaN(comicId)) return undefined;
  try {
    const data = await getComic(comicId);
    return data.comic?.name ?? undefined;
  } catch {
    return undefined;
  }
}
