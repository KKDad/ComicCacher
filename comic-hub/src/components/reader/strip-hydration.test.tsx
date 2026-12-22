import { dehydrate, noop, QueryClient } from '@tanstack/react-query';
import { StripHydration } from './strip-hydration';
import { act, renderWithProviders, screen, waitFor } from '@/test/test-utils';

const KEY = ['GetStripWindow.infinite', { center: '2026-03-05' }];

function client(pages: string[], updatedAt: number) {
  const queryClient = new QueryClient();
  if (pages.length > 0) {
    queryClient.setQueryData(KEY, { pages, pageParams: pages.map(() => ({})) }, { updatedAt });
  }
  return queryClient;
}

describe('StripHydration', () => {
  it.each([
    ['nothing', [], 'server'],
    ['one page', ['cached'], 'server'],
    ['several pages', ['older', 'cached'], 'older cached'],
  ])('with %s cached, holds "%s" after newer server data arrives', async (_name, cached, expected) => {
    const state = dehydrate(client(['server'], 2000));
    const queryClient = client(cached, 1000);
    const pages = () => queryClient.getQueryData<{ pages: string[] }>(KEY)?.pages.join(' ');

    renderWithProviders(
      <StripHydration state={state}>
        <p>reader</p>
      </StripHydration>,
      { queryClient },
    );

    expect(screen.getByText('reader')).toBeInTheDocument();
    await waitFor(() => expect(pages()).toBe(expected));
  });

  it.each([
    ['nothing', [], 'server'],
    ['one page', ['cached'], 'server'],
    ['several pages', ['older', 'cached'], 'older cached'],
  ])('with %s cached, holds "%s" once a streamed window arrives', async (_name, cached, expected) => {
    let arrive!: (page: string) => void;
    const server = new QueryClient();
    server.infiniteQuery({ queryKey: KEY, queryFn: () => new Promise<string>((resolve) => { arrive = resolve; }), initialPageParam: {}, getNextPageParam: () => undefined })
      .catch(noop);
    const state = dehydrate(server, { shouldDehydrateQuery: () => true });
    const queryClient = client(cached, 1000);
    const pages = () => queryClient.getQueryData<{ pages: string[] }>(KEY)?.pages.join(' ');

    renderWithProviders(
      <StripHydration state={state}>
        <p>reader</p>
      </StripHydration>,
      { queryClient },
    );
    await act(async () => arrive('server'));

    await waitFor(() => expect(pages()).toBe(expected));
  });

  it('renders its children when nothing was streamed', () => {
    renderWithProviders(
      <StripHydration>
        <p>reader</p>
      </StripHydration>,
    );

    expect(screen.getByText('reader')).toBeInTheDocument();
  });
});
