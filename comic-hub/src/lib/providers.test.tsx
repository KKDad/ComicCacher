import { render, screen } from '@testing-library/react';
import { useQueryClient } from '@tanstack/react-query';
import { Providers } from './providers';
import { stripWindowVariables } from './reader-window';
import { useInfiniteGetStripWindowQuery } from '@/generated/graphql';

vi.mock('@/components/ui/sonner', () => ({
  Toaster: () => <div data-testid="toaster" />,
}));

function TestChild() {
  const queryClient = useQueryClient();
  return <div data-testid="child">{queryClient ? 'has-client' : 'no-client'}</div>;
}

describe('Providers', () => {
  it('renders children', () => {
    render(
      <Providers>
        <div>Hello</div>
      </Providers>,
    );
    expect(screen.getByText('Hello')).toBeInTheDocument();
  });

  it('provides QueryClient to children', () => {
    render(
      <Providers>
        <TestChild />
      </Providers>,
    );
    expect(screen.getByTestId('child')).toHaveTextContent('has-client');
  });

  it('lets the client fetch a strip window it was only given by the server', () => {
    const key = useInfiniteGetStripWindowQuery.getKey(stripWindowVariables(1, '2026-03-05'));
    function ReadDefaults() {
      return <p>{typeof useQueryClient().getQueryDefaults(key).queryFn}</p>;
    }

    render(
      <Providers>
        <ReadDefaults />
      </Providers>,
    );

    expect(screen.getByText('function')).toBeInTheDocument();
  });

  it('renders Toaster component', () => {
    render(
      <Providers>
        <div>Hello</div>
      </Providers>,
    );
    expect(screen.getByTestId('toaster')).toBeInTheDocument();
  });
});
