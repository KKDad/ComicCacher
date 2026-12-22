'use client';

import { useEffect } from 'react';
import { isKeyHandledElsewhere } from '@/lib/reader-keys';

/** What each key does, by `KeyboardEvent.key`. Letters are lower case and work in either case. */
export type ReaderKeys = Record<string, () => void>;

/**
 * Runs a reader's keyboard shortcuts while `enabled`, leaving alone keys that belong to a field, menu or dialog. Memoize
 * `keys`: the listener is replaced whenever it changes.
 */
export function useReaderKeys(keys: ReaderKeys, enabled: boolean) {
  useEffect(() => {
    if (!enabled) return;

    const handleKeyDown = (e: KeyboardEvent) => {
      if (isKeyHandledElsewhere(e)) return;
      const action = keys[e.key.length === 1 ? e.key.toLowerCase() : e.key];
      if (!action) return;
      e.preventDefault();
      action();
    };

    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [keys, enabled]);
}
