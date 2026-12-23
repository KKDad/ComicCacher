import { render, screen, fireEvent } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { DailyStripCard } from './daily-strip-card';
import { useUser } from '@/contexts/user-context';
import type { DailyComic } from '@/hooks/use-daily-reader';
import { imageSrc } from '@/test/test-utils';

vi.mock('@/contexts/user-context', () => ({
  useUser: vi.fn(),
}));

const mockComic: DailyComic = {
  id: 1,
  name: 'Garfield',
  avatarUrl: '/avatar/1',
  oldest: '2020-01-01',
  newest: '2026-03-29',
  strip: {
    date: '2026-03-29',
    available: true,
    imageUrl: '/strip/1/2026-03-29',
    width: 900,
    height: 300,
    transcript: 'I hate Mondays',
    altText: null, extraImages: [],
  },
};

const unavailableComic: DailyComic = {
  ...mockComic,
  strip: {
    date: '2026-03-29',
    available: false,
    imageUrl: null,
    width: null,
    height: null,
    transcript: null,
    altText: null, extraImages: [],
  },
};

describe('DailyStripCard', () => {
  beforeEach(() => {
    vi.mocked(useUser).mockReturnValue(null);
  });

  it('renders comic name', () => {
    render(<DailyStripCard comic={mockComic} date="2026-03-29" onImageClick={vi.fn()} />);
    expect(screen.getByText('Garfield')).toBeInTheDocument();
  });

  it('renders avatar image', () => {
    const { container } = render(<DailyStripCard comic={mockComic} date="2026-03-29" onImageClick={vi.fn()} />);
    // Avatar img has alt="" (presentational), so use querySelector
    const avatarImg = [...container.querySelectorAll('img')].find((img) => imageSrc(img) === '/avatar/1');
    expect(avatarImg).toBeInTheDocument();
  });

  it('renders strip image when available', () => {
    render(<DailyStripCard comic={mockComic} date="2026-03-29" onImageClick={vi.fn()} />);
    const imgs = screen.getAllByRole('img');
    expect(imgs.some((img) => imageSrc(img) === '/strip/1/2026-03-29')).toBe(true);
  });

  it('stacks the images of a strip that has several', () => {
    const extraImages = [{ url: '/strip/1/2026-03-29/2', width: 900, height: 1200, altText: null }];
    render(<DailyStripCard comic={{ ...mockComic, strip: { ...mockComic.strip!, extraImages } }} date="2026-03-29" onImageClick={vi.fn()} />);
    const strip = screen.getByRole('button', { name: /view garfield fullscreen/i });
    expect([...strip.querySelectorAll('img')].map(imageSrc)).toEqual(['/strip/1/2026-03-29', '/strip/1/2026-03-29/2']);
  });

  it('shows unavailable message when strip not available', () => {
    render(<DailyStripCard comic={unavailableComic} date="2026-03-29" onImageClick={vi.fn()} />);
    expect(screen.getByText(/No strip available/)).toBeInTheDocument();
  });

  it('calls onImageClick when strip image is clicked', () => {
    const onClick = vi.fn();
    render(<DailyStripCard comic={mockComic} date="2026-03-29" onImageClick={onClick} />);
    const button = screen.getByRole('button', { name: /fullscreen/i });
    fireEvent.click(button);
    expect(onClick).toHaveBeenCalledOnce();
  });

  it('renders transcript toggle when transcript exists', () => {
    render(<DailyStripCard comic={mockComic} date="2026-03-29" onImageClick={vi.fn()} />);
    expect(screen.getByText('Show transcript')).toBeInTheDocument();
  });

  it('expands transcript on click', async () => {
    render(<DailyStripCard comic={mockComic} date="2026-03-29" onImageClick={vi.fn()} />);
    await userEvent.click(screen.getByText('Show transcript'));
    expect(screen.getByText('I hate Mondays')).toBeInTheDocument();
    expect(screen.getByText('Hide transcript')).toBeInTheDocument();
  });

  it('does not render transcript toggle when no transcript', () => {
    const noTranscript = { ...mockComic, strip: { ...mockComic.strip!, transcript: null } };
    render(<DailyStripCard comic={noTranscript} date="2026-03-29" onImageClick={vi.fn()} />);
    expect(screen.queryByText('Show transcript')).not.toBeInTheDocument();
  });

  it('offers the alt text and uses it as the image alt', () => {
    const withAlt = { ...mockComic, strip: { ...mockComic.strip!, altText: 'Lasagna, again' } };
    render(<DailyStripCard comic={withAlt} date="2026-03-29" onImageClick={vi.fn()} />);

    expect(screen.getByRole('button', { name: 'Show alt text' })).toBeInTheDocument();
    expect(screen.getByAltText(/Lasagna, again/)).toBeInTheDocument();
  });

  it('renders placeholder when no avatar', () => {
    const noAvatar = { ...mockComic, avatarUrl: null };
    const { container } = render(<DailyStripCard comic={noAvatar} date="2026-03-29" onImageClick={vi.fn()} />);
    // Should render a div placeholder instead of img
    expect(container.querySelector('.rounded-full.bg-muted')).toBeInTheDocument();
  });

  it('does not show admin items for non-admin user', async () => {
    vi.mocked(useUser).mockReturnValue({ username: 'user', email: 'u@test.com', displayName: 'User', roles: ['USER'], created: '2026-01-01', lastLogin: null });
    render(<DailyStripCard comic={mockComic} date="2026-03-29" onImageClick={vi.fn()} />);
    // Open hamburger menu
    await userEvent.click(screen.getByRole('button', { name: 'Garfield actions' }));
    expect(screen.queryByText('Statistics')).not.toBeInTheDocument();
    expect(screen.queryByText('Batch refresh')).not.toBeInTheDocument();
  });

  it('shows admin items for admin user', async () => {
    vi.mocked(useUser).mockReturnValue({ username: 'admin', email: 'a@test.com', displayName: 'Admin', roles: ['USER', 'ADMIN'], created: '2026-01-01', lastLogin: null });
    render(<DailyStripCard comic={mockComic} date="2026-03-29" onImageClick={vi.fn()} />);
    await userEvent.click(screen.getByRole('button', { name: 'Garfield actions' }));
    expect(screen.getByText('Statistics')).toBeInTheDocument();
    expect(screen.getByText('Batch refresh')).toBeInTheDocument();
  });

  it('forgets a failed image when the date changes', () => {
    const { rerender } = render(<DailyStripCard comic={mockComic} date="2026-03-29" onImageClick={vi.fn()} />);
    fireEvent.error(screen.getByAltText(/Garfield/));
    expect(screen.getByText(/didn’t load/)).toBeInTheDocument();

    const nextDay = { ...mockComic, strip: { ...mockComic.strip!, date: '2026-03-30', imageUrl: '/strip/1/2026-03-30' } };
    rerender(<DailyStripCard comic={nextDay} date="2026-03-30" onImageClick={vi.fn()} />);

    expect(screen.queryByText(/didn’t load/)).not.toBeInTheDocument();
    expect(imageSrc(screen.getByAltText(/Garfield/))).toBe('/strip/1/2026-03-30');
  });
});
