import { renderHook } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { toast } from 'sonner';
import { useRetryStrip } from './use-retry-strip';
import { captureMutation } from '@/test/mock-query';
import { useRetryComicRetrievalMutation } from '@/generated/graphql';

vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn() } }));

vi.mock('@/generated/graphql', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/generated/graphql')>()),
  useRetryComicRetrievalMutation: vi.fn(),
}));

const variables = { comicId: 2, date: '2026-10-08' };

function setup() {
  const mutate = vi.fn();
  const mutation = captureMutation(useRetryComicRetrievalMutation, { mutate, isPending: false });
  const queryClient = new QueryClient();
  queryClient.setQueryData(['GetRetrievalHealth', { days: 30 }], {});
  queryClient.setQueryData(['GetComics'], {});
  const { result: hook } = renderHook(() => useRetryStrip(), {
    wrapper: ({ children }) => <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>,
  });
  const invalidated = () =>
    queryClient
      .getQueryCache()
      .getAll()
      .filter((q) => q.state.isInvalidated)
      .map((q) => q.queryKey[0]);
  return { hook, mutate, mutation, invalidated };
}

describe('useRetryStrip', () => {
  beforeEach(() => vi.clearAllMocks());

  it('asks for the comic and date', () => {
    const { hook, mutate } = setup();

    hook.current.retry(2, '2026-10-08');

    expect(mutate).toHaveBeenCalledWith(variables);
  });

  it('says the retry is queued and refreshes the retrieval status', () => {
    const { mutation, invalidated } = setup();

    mutation.succeed({ retryComicRetrieval: { queued: true, errors: [] } }, variables);

    expect(toast.success).toHaveBeenCalledWith('Retry queued');
    expect(invalidated()).toEqual(['GetRetrievalHealth']);
  });

  it.each([
    [[{ message: 'That strip is already on disk' }], 'That strip is already on disk'],
    [[], 'The retry could not be queued'],
  ])('shows why a retry was refused', (errors, message) => {
    const { mutation, invalidated } = setup();

    mutation.succeed({ retryComicRetrieval: { queued: false, errors } }, variables);

    expect(toast.error).toHaveBeenCalledWith(message);
    expect(invalidated()).toEqual(['GetRetrievalHealth']);
  });

  it('shows a failed request', () => {
    const { mutation, invalidated } = setup();

    mutation.fail(new Error('offline'), variables);

    expect(toast.error).toHaveBeenCalledWith('Could not retry the strip: offline');
    expect(invalidated()).toEqual(['GetRetrievalHealth']);
  });
});
