import { render, screen } from '@testing-library/react';
import DailyReaderPage from './page';

const searchParamsRef = { current: new URLSearchParams('date=2026-03-15') };
vi.mock('next/navigation', () => ({
  useSearchParams: () => searchParamsRef.current,
}));

vi.mock('@/components/daily-reader/daily-reader', () => ({
  DailyReader: ({ initialDate }: { initialDate?: string }) => (
    <div data-testid="daily-reader" data-date={initialDate ?? 'undefined'}>Daily Reader</div>
  ),
}));

describe('DailyReaderPage', () => {
  it('renders DailyReader with date from search params', () => {
    searchParamsRef.current = new URLSearchParams('date=2026-03-15');
    render(<DailyReaderPage />);
    const reader = screen.getByTestId('daily-reader');
    expect(reader).toBeInTheDocument();
    expect(reader).toHaveAttribute('data-date', '2026-03-15');
  });

  it('renders DailyReader with undefined initialDate when no date param', () => {
    searchParamsRef.current = new URLSearchParams();
    render(<DailyReaderPage />);
    expect(screen.getByTestId('daily-reader')).toHaveAttribute('data-date', 'undefined');
  });
});
