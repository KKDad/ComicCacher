'use client';

import { useEffect, useRef } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { useGetUserPreferencesQuery, useUpdateLastReadMutation } from '@/generated/graphql';
import type { Strip } from './use-reader';

/**
 * Saves the strip being read as the comic's last read, once per strip. A strip without an image isn't saved. With a
 * `delayMs`, a strip must stay current that long first, so scrolling past strips doesn't save each one.
 */
export function useSaveLastRead(comicId: number, strip: Strip | undefined, delayMs: number) {
  const queryClient = useQueryClient();
  const updateLastRead = useUpdateLastReadMutation({
    onSuccess: (data) => {
      if (data.updateLastRead.errors.length === 0) {
        queryClient.invalidateQueries({ queryKey: useGetUserPreferencesQuery.getKey() });
      }
    },
  });

  const savedRef = useRef<string | null>(null);

  useEffect(() => {
    if (!strip?.available || !strip.imageUrl) return;

    const key = `${comicId}:${strip.date}`;
    if (savedRef.current === key) return;

    const save = () => {
      savedRef.current = key;
      updateLastRead.mutate({ comicId, date: strip.date });
    };

    if (delayMs === 0) {
      save();
      return;
    }
    const timer = setTimeout(save, delayMs);
    return () => clearTimeout(timer);
  }, [strip, comicId, delayMs, updateLastRead]);
}
