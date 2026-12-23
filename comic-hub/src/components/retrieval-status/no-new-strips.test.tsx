import { render, screen } from '@testing-library/react';
import { comic } from '@/test/retrieval-health';
import { NoNewStrips } from './no-new-strips';

describe('NoNewStrips', () => {
  it('shows nothing while every comic is getting strips', () => {
    const { container } = render(<NoNewStrips comics={[comic(1, 'Garfield')]} />);

    expect(container).toBeEmptyDOMElement();
  });

  it('lists the comics without new strips, longest without first', () => {
    render(
      <NoNewStrips
        comics={[
          comic(1, 'Garfield'),
          comic(2, 'Zits', { noNewStrips: true, newest: '2026-09-30' }),
          comic(3, 'Peanuts', { noNewStrips: true, newest: null, source: null }),
        ]}
      />,
    );

    expect(screen.getByRole('region', { name: 'No new strips (2)' })).toBeInTheDocument();
    expect(screen.getAllByRole('listitem').map((li) => li.textContent)).toEqual([
      'PeanutsNo strip on disk',
      'ZitsNewest strip Sep 30, 2026 · gocomics',
    ]);
    expect(screen.getByRole('link', { name: 'Zits' })).toHaveAttribute('href', '/comics/2');
  });
});
