import { useSyncExternalStore } from 'react';
import { PHONE_LANDSCAPE_QUERY } from '@/lib/media-queries';

function subscribe(onChange: () => void) {
  const query = window.matchMedia(PHONE_LANDSCAPE_QUERY);
  query.addEventListener('change', onChange);
  return () => query.removeEventListener('change', onChange);
}

const getSnapshot = () => window.matchMedia(PHONE_LANDSCAPE_QUERY).matches;

/** True while a phone is held sideways. False on the server and during hydration. */
export function usePhoneLandscape(): boolean {
  return useSyncExternalStore(subscribe, getSnapshot, () => false);
}
