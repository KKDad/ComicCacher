'use client';

import { useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { useRetryComicRetrievalMutation } from '@/generated/graphql';

/**
 * Queues another download of one missing strip, with its toast and a refresh of the retrieval status. The refresh is
 * returned so the mutation stays pending until the row can show the queued retry.
 */
export function useRetryStrip() {
  const queryClient = useQueryClient();
  const refresh = () =>
    queryClient.invalidateQueries({ predicate: (query) => String(query.queryKey[0]).startsWith('GetRetrievalHealth') });

  const retry = useRetryComicRetrievalMutation({
    onSuccess: (data) => {
      const { queued, errors } = data.retryComicRetrieval;
      if (queued) {
        toast.success('Retry queued');
      } else {
        toast.error(errors[0]?.message ?? 'The retry could not be queued');
      }
      return refresh();
    },
    onError: (error: Error) => {
      toast.error(`Could not retry the strip: ${error.message}`);
      return refresh();
    },
  });

  return {
    retry: (comicId: number, date: string) => retry.mutate({ comicId, date }),
    isRetrying: retry.isPending,
  };
}
