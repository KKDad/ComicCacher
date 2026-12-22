import { PHONE_LANDSCAPE_QUERY } from '@/lib/media-queries';

// Readers cap strips at the 768px content column (max-w-3xl) and go full width below it
export const STRIP_SIZES = '(max-width: 800px) 100vw, 768px';

// For preloading the opening strip before the viewport is known: a sideways phone gets the mobile reader,
// whose strip is full width however wide the phone is
export const OPENING_STRIP_SIZES = `${PHONE_LANDSCAPE_QUERY} 100vw, ${STRIP_SIZES}`;
