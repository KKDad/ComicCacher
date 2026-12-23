import { render, screen } from '@testing-library/react';
import { DailyReader } from './daily-reader';
import { useResponsiveNav } from '@/hooks/use-responsive-nav';
import { useDailyReader } from '@/hooks/use-daily-reader';

vi.mock('@/hooks/use-responsive-nav');
vi.mock('@/hooks/use-daily-reader');
vi.mock('./desktop-daily-reader', () => ({
  DesktopDailyReader: () => <div data-testid="desktop-daily-reader">Desktop</div>,
}));
vi.mock('./mobile-daily-reader', () => ({
  MobileDailyReader: () => <div data-testid="mobile-daily-reader">Mobile</div>,
}));

const mockReader = {
  date: '2026-03-29',
  comics: [],
  isLoading: false,
  goToDate: vi.fn(),
  goToNextDate: vi.fn(),
  goToPreviousDate: vi.fn(),
  goToToday: vi.fn(),
  goToOldest: vi.fn(),
  oldest: null,
  today: '2026-03-29',
  canGoPrevious: true,
  canGoNext: false,
  goToRandomOfComic: vi.fn(),
  goToRandom: vi.fn(),
  isLoadingRandom: false,
};

describe('DailyReader', () => {
  beforeEach(() => {
    vi.mocked(useDailyReader).mockReturnValue(mockReader);
  });

  it('shows a skeleton until the viewport is measured', () => {
    vi.mocked(useResponsiveNav).mockReturnValue({ layout: null });
    const { container } = render(<DailyReader />);
    expect(screen.queryByTestId('desktop-daily-reader')).not.toBeInTheDocument();
    expect(screen.queryByTestId('mobile-daily-reader')).not.toBeInTheDocument();
    expect(container.querySelector('[aria-busy="true"]')).toBeInTheDocument();
  });

  it('renders desktop daily reader on desktop', () => {
    vi.mocked(useResponsiveNav).mockReturnValue({ layout: 'desktop' });
    render(<DailyReader />);
    expect(screen.getByTestId('desktop-daily-reader')).toBeInTheDocument();
  });

  it('renders desktop daily reader on tablet', () => {
    vi.mocked(useResponsiveNav).mockReturnValue({ layout: 'tablet' });
    render(<DailyReader />);
    expect(screen.getByTestId('desktop-daily-reader')).toBeInTheDocument();
  });

  it('renders mobile daily reader on mobile', () => {
    vi.mocked(useResponsiveNav).mockReturnValue({ layout: 'mobile' });
    render(<DailyReader />);
    expect(screen.getByTestId('mobile-daily-reader')).toBeInTheDocument();
  });

  it('passes initialDate to useDailyReader', () => {
    vi.mocked(useResponsiveNav).mockReturnValue({ layout: 'desktop' });
    render(<DailyReader initialDate="2026-01-15" />);
    expect(useDailyReader).toHaveBeenCalledWith({ initialDate: '2026-01-15' });
  });
});
