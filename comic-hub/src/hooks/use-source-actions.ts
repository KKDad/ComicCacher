'use client';

import { useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import {
  useAddComicFromCatalogMutation,
  useDetectComicStartMutation,
  useFetchComicAvatarMutation,
  useGetComicQuery,
  useGetComicsQuery,
  useGetSourceCatalogQuery,
  useGetSourcesQuery,
  useRefreshSourceCatalogMutation,
  useRetryGivenUpStripsMutation,
  useSearchComicsQuery,
  useSetComicFullArchiveMutation,
  useTriggerJobMutation,
  useUpdateSourceComicMutation,
  type UpdateComicInput,
} from '@/generated/graphql';

/** Operations whose data a change to a source or comic makes stale: the first part of their keys, whatever the variables. */
const STALE_PREFIXES = [
  useGetSourcesQuery.getKey(),
  useGetSourceCatalogQuery.getKey({ id: '' }),
  useGetComicsQuery.getKey(),
  useGetComicQuery.getKey({ id: 0 }),
  useSearchComicsQuery.getKey({ query: '' }),
].map(([operation]) => String(operation));

/**
 * The Sources page's changes, each with its toast and a refresh of the source,
 * catalog and library queries it affects.
 */
export function useSourceActions() {
  const queryClient = useQueryClient();
  const refresh = () =>
    queryClient.invalidateQueries({
      predicate: (query) => STALE_PREFIXES.some((prefix) => String(query.queryKey[0]).startsWith(prefix)),
    });
  const fail = (what: string) => (error: Error) => toast.error(`${what}: ${error.message}`);

  const addComic = useAddComicFromCatalogMutation({
    onSuccess: (data) => {
      const { comic, errors } = data.addComicFromCatalog;
      if (errors.length > 0 || !comic) {
        toast.error(errors[0]?.message ?? 'The comic could not be added');
        return;
      }
      toast.success(`${comic.name} added`);
      refresh();
    },
    onError: fail('Could not add the comic'),
  });

  const updateComic = useUpdateSourceComicMutation({
    onSuccess: (data) => {
      const { comic, errors } = data.updateComic;
      if (errors.length > 0 || !comic) {
        toast.error(errors[0]?.message ?? 'The comic could not be saved');
        return;
      }
      refresh();
    },
    onError: fail('Could not save the comic'),
  });

  const refreshCatalog = useRefreshSourceCatalogMutation({
    onSuccess: (data) => {
      const { errors } = data.refreshSourceCatalog;
      if (errors.length > 0) {
        toast.error(errors[0].message);
        return;
      }
      toast.success('Catalog refresh started');
      refresh();
    },
    onError: fail('Could not refresh the catalog'),
  });

  const backfill = useTriggerJobMutation({
    onSuccess: (data) => {
      const { errors } = data.triggerJob;
      if (errors.length > 0) {
        toast.error(errors[0].message);
        return;
      }
      toast.success('Backfill started; follow it on the Batch Jobs page');
    },
    onError: fail('Could not start the backfill'),
  });

  const fetchAvatar = useFetchComicAvatarMutation({
    onSuccess: (data) => {
      const { queued, errors } = data.fetchComicAvatar;
      if (!queued) {
        toast.error(errors[0]?.message ?? 'The avatar could not be queued');
        return;
      }
      toast.success('Avatar download queued');
      refresh();
    },
    onError: fail('Could not fetch the avatar'),
  });

  const detectStart = useDetectComicStartMutation({
    onSuccess: (data) => {
      const { queued, errors } = data.detectComicStart;
      if (!queued) {
        toast.error(errors[0]?.message ?? 'Start detection could not be queued');
        return;
      }
      toast.success('Checking the source for the first strip');
      refresh();
    },
    onError: fail('Could not detect the start'),
  });

  const fullArchive = useSetComicFullArchiveMutation({
    onSuccess: (data, { enabled }) => {
      const { errors } = data.setComicFullArchive;
      if (errors.length > 0) {
        toast.error(errors[0].message);
        return;
      }
      toast.success(enabled ? 'The full archive starts downloading within the hour' : 'The full archive is off; downloaded strips are kept');
      refresh();
    },
    onError: fail('Could not switch the full archive'),
  });

  const retryGivenUp = useRetryGivenUpStripsMutation({
    onSuccess: (data) => {
      const { strips, errors } = data.retryGivenUpStrips;
      if (errors.length > 0) {
        toast.error(errors[0].message);
        return;
      }
      toast.success(`${strips.toLocaleString('en')} skipped ${strips === 1 ? 'strip is' : 'strips are'} tried again within the hour`);
      refresh();
    },
    onError: fail('Could not retry the skipped strips'),
  });

  return {
    addComic: (source: string, identifier: string, active: boolean, enabled: boolean) =>
      addComic.mutate({ input: { source, identifier, active, enabled } }),
    updateComic: (id: number, input: UpdateComicInput) => updateComic.mutate({ id, input }),
    refreshCatalog: (source: string) => refreshCatalog.mutate({ source }),
    /** A full archive that isn't complete has a job of its own. */
    backfillSource: (source: string, archive: boolean) =>
      backfill.mutate({ jobName: archive ? 'ArchiveBackfillJob' : 'ComicBackfillJob', parameters: { source } }),
    backfillComic: (comicId: number, archive: boolean) =>
      backfill.mutate({ jobName: archive ? 'ArchiveBackfillJob' : 'ComicBackfillJob', parameters: { comic: String(comicId) } }),
    setFullArchive: (comicId: number, enabled: boolean) => fullArchive.mutate({ comicId, enabled }),
    retryGivenUp: (comicId: number) => retryGivenUp.mutate({ comicId }),
    fetchAvatar: (id: number) => fetchAvatar.mutate({ id }),
    detectStart: (id: number) => detectStart.mutate({ id }),
    isSaving: addComic.isPending || updateComic.isPending || fullArchive.isPending,
    isRefreshing: refreshCatalog.isPending,
  };
}
