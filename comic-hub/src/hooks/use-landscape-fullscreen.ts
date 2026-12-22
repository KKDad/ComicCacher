'use client';

import { useCallback, useEffect, useRef } from 'react';
import { useFullscreen } from './use-fullscreen';
import { usePhoneLandscape } from './use-phone-landscape';

/**
 * Full screen for the mobile reader. Turning the phone sideways goes full screen and turning it back leaves. Browsers usually
 * refuse full screen without a user gesture, so a refused request stays pending and the next tap on the strip makes it
 * (`retryPending`).
 */
export function useLandscapeFullscreen() {
  const { supported, isFullscreen, toggle: toggleFullscreen, enter, exit } = useFullscreen();
  const landscape = usePhoneLandscape();
  const autoRef = useRef<'pending' | 'entered' | null>(null);

  const enterAuto = useCallback(() => {
    autoRef.current = 'pending';
    void enter().then((entered) => {
      if (entered && autoRef.current === 'pending') autoRef.current = 'entered';
    });
  }, [enter]);

  useEffect(() => {
    if (!supported) return;
    if (landscape) {
      // Full screen already (the reader's own button): leave it to the reader
      if (!document.fullscreenElement) enterAuto();
    } else if (autoRef.current) {
      if (autoRef.current === 'entered') exit();
      autoRef.current = null;
    }
  }, [landscape, supported, enterAuto, exit]);

  /** The full-screen button. From then on, turning the phone back doesn't leave full screen. */
  const toggle = useCallback(() => {
    autoRef.current = null;
    toggleFullscreen();
  }, [toggleFullscreen]);

  /** Asks again if turning the phone sideways was refused full screen; false when there's nothing to retry. */
  const retryPending = useCallback(() => {
    if (autoRef.current !== 'pending' || document.fullscreenElement) return false;
    enterAuto();
    return true;
  }, [enterAuto]);

  return { supported, isFullscreen, landscape, toggle, retryPending };
}
