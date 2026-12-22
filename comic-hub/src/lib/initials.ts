/** Up to two initials, from the first letter of each word: "Calvin and Hobbes" → "CA", "Garfield" → "G". */
export function initials(name: string): string {
  return name
    .split(' ')
    .map((word) => word[0])
    .join('')
    .toUpperCase()
    .slice(0, 2);
}

/** Like `initials`, for the small square thumbnails: skips punctuation, takes two letters from a single word, and "?" from none. */
export function thumbnailInitials(name: string): string {
  const words = name.replace(/[^\p{L}\p{N}\s]/gu, ' ').split(/\s+/).filter(Boolean);
  if (words.length === 0) return '?';
  if (words.length === 1) return words[0].slice(0, 2).toUpperCase();
  return initials(words.join(' '));
}
