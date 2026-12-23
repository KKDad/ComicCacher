import { render, screen, fireEvent } from '@testing-library/react';
import { Lightbox } from './lightbox';
import type { DailyComic } from '@/hooks/use-daily-reader';
import { usePinchZoom } from '@/hooks/use-pinch-zoom';
import { imageSrc } from '@/test/test-utils';

vi.mock('@/hooks/use-pinch-zoom', () => ({
  usePinchZoom: vi.fn(),
}));

const mockResetZoom = vi.fn();
const defaultZoomState: ReturnType<typeof usePinchZoom> = {
  state: { scale: 1, translateX: 0, translateY: 0, originX: 50, originY: 50 },
  handlers: { onTouchStart: vi.fn(), onTouchMove: vi.fn(), onTouchEnd: vi.fn() },
  isZoomed: false,
  resetZoom: mockResetZoom,
};

const mockComics: DailyComic[] = [
  {
    id: 1, name: 'Garfield', avatarUrl: null, oldest: null, newest: null,
    strip: { date: '2026-03-29', available: true, imageUrl: '/strip/1.png', width: 900, height: 300, transcript: null, altText: null, extraImages: [] },
  },
  {
    id: 2, name: 'Dilbert', avatarUrl: null, oldest: null, newest: null,
    strip: { date: '2026-03-29', available: true, imageUrl: '/strip/2.png', width: 800, height: 400, transcript: null, altText: null, extraImages: [] },
  },
  {
    id: 3, name: 'Peanuts', avatarUrl: null, oldest: null, newest: null,
    strip: { date: '2026-03-29', available: true, imageUrl: '/strip/3.png', width: 700, height: 350, transcript: null, altText: null, extraImages: [] },
  },
];

const mockItems = mockComics.map((c) => ({
  title: c.name,
  date: c.strip!.date,
  imageUrl: c.strip!.imageUrl,
  width: c.strip!.width,
  height: c.strip!.height,
  extraImages: c.strip!.extraImages,
}));

describe('Lightbox', () => {
  const defaultProps = {
    items: mockItems,
    currentIndex: 1,
    onClose: vi.fn(),
    onNext: vi.fn(),
    onPrevious: vi.fn(),
  };

  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(usePinchZoom).mockReturnValue(defaultZoomState);
  });

  it('renders the current comic strip image', () => {
    render(<Lightbox {...defaultProps} />);
    const img = screen.getByRole('img');
    expect(imageSrc(img)).toBe('/strip/2.png');
  });

  it('displays comic name', () => {
    render(<Lightbox {...defaultProps} />);
    expect(screen.getByText('Dilbert')).toBeInTheDocument();
  });

  it('hides the page behind it, whose header would show through the title', () => {
    render(<Lightbox {...defaultProps} />);
    expect(document.querySelector('.z-modal-backdrop')).toHaveClass('bg-black');
  });

  it('renders close button', () => {
    render(<Lightbox {...defaultProps} />);
    const closeBtn = screen.getByRole('button', { name: /close/i });
    fireEvent.click(closeBtn);
    expect(defaultProps.onClose).toHaveBeenCalledOnce();
  });

  it('renders previous button when not at first item', () => {
    render(<Lightbox {...defaultProps} />);
    const prevBtn = screen.getByRole('button', { name: /previous/i });
    fireEvent.click(prevBtn);
    expect(defaultProps.onPrevious).toHaveBeenCalledOnce();
  });

  it('renders next button when not at last item', () => {
    render(<Lightbox {...defaultProps} />);
    const nextBtn = screen.getByRole('button', { name: /next/i });
    fireEvent.click(nextBtn);
    expect(defaultProps.onNext).toHaveBeenCalledOnce();
  });

  it('does not render previous button at first item', () => {
    render(<Lightbox {...defaultProps} currentIndex={0} />);
    expect(screen.queryByRole('button', { name: /previous/i })).not.toBeInTheDocument();
  });

  it('does not render next button at last item', () => {
    render(<Lightbox {...defaultProps} currentIndex={2} />);
    expect(screen.queryByRole('button', { name: /next/i })).not.toBeInTheDocument();
  });

  it('returns null when the item has no image', () => {
    const noImage = [{ title: 'Empty', date: '2026-03-29', imageUrl: null, width: null, height: null, extraImages: [] }];
    const { container } = render(<Lightbox {...defaultProps} items={noImage} currentIndex={0} />);
    expect(container.innerHTML).toBe('');
  });

  it('stacks and scrolls a strip of several images, and closes on a click beside them', () => {
    const stack = [{
      ...mockItems[0],
      extraImages: [
        { url: '/strip/1.png/2', width: 900, height: 1200, altText: 'The end' },
        { url: '/strip/1.png/3', width: null, height: null, altText: null },
      ],
    }];
    render(<Lightbox {...defaultProps} items={stack} currentIndex={0} />);

    const images = screen.getAllByRole('img');
    expect(images.map(imageSrc)).toEqual(['/strip/1.png', '/strip/1.png/2', '/strip/1.png/3']);
    expect(images[1]).toHaveAttribute('alt', expect.stringMatching(/^Garfield, .*, image 2 of 3: The end$/));
    expect(images[2]).toHaveAttribute('alt', expect.stringMatching(/image 3 of 3$/));

    const scroller = images[0].parentElement!.parentElement!;
    expect(scroller).toHaveAttribute('tabindex', '0');
    fireEvent.click(scroller);
    expect(defaultProps.onClose).toHaveBeenCalledOnce();
  });

  it('has modal dialog role', () => {
    render(<Lightbox {...defaultProps} />);
    expect(screen.getByRole('dialog')).toBeInTheDocument();
  });

  it('calls onClose when backdrop is clicked', () => {
    render(<Lightbox {...defaultProps} />);
    const backdrop = screen.getByRole('dialog');
    fireEvent.click(backdrop);
    expect(defaultProps.onClose).toHaveBeenCalledOnce();
  });

  it('does not call onClose when child element is clicked', () => {
    render(<Lightbox {...defaultProps} />);
    fireEvent.click(screen.getByRole('img'));
    expect(defaultProps.onClose).not.toHaveBeenCalled();
  });

  it('returns null when comic at currentIndex is undefined', () => {
    const { container } = render(
      <Lightbox {...defaultProps} currentIndex={99} />,
    );
    expect(container.innerHTML).toBe('');
  });

  it('resets zoom instead of closing when backdrop is clicked while zoomed', () => {
    vi.mocked(usePinchZoom).mockReturnValue({
      ...defaultZoomState,
      isZoomed: true,
    });
    render(<Lightbox {...defaultProps} />);
    fireEvent.click(screen.getByRole('dialog'));
    expect(mockResetZoom).toHaveBeenCalledOnce();
    expect(defaultProps.onClose).not.toHaveBeenCalled();
  });
});
