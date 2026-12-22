import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { DatePickerPopover } from './date-picker-popover';

import { useGetStripAvailabilityQuery } from '@/generated/graphql';

vi.mock('@/generated/graphql', () => ({
  useGetStripAvailabilityQuery: vi.fn(),
}));

type Availability = ReturnType<typeof useGetStripAvailabilityQuery>;

const day = (name: number) => screen.getByRole('gridcell', { name: String(name) }).querySelector('button')!;
const openCalendar = () => userEvent.click(screen.getByRole('button', { name: /pick a date/i }));

describe('DatePickerPopover', () => {
  const defaultProps = {
    oldest: '2020-01-01',
    newest: '2026-03-20',
    currentDate: '2026-03-15',
    onSelectDate: vi.fn(),
  };

  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(useGetStripAvailabilityQuery).mockReturnValue({ data: undefined } as Availability);
  });

  it('renders trigger button', () => {
    render(<DatePickerPopover {...defaultProps} />);

    expect(screen.getByRole('button', { name: /pick a date/i })).toBeInTheDocument();
  });

  it('opens calendar on click', async () => {
    render(<DatePickerPopover {...defaultProps} />);

    await userEvent.click(screen.getByRole('button', { name: /pick a date/i }));

    // Calendar should be visible (grid role is used by the calendar)
    expect(screen.getByRole('grid')).toBeInTheDocument();
  });

  it('calls onSelectDate when a day is clicked', async () => {
    const onSelectDate = vi.fn();
    render(
      <DatePickerPopover
        oldest="2026-03-01"
        newest="2026-03-31"
        currentDate="2026-03-15"
        onSelectDate={onSelectDate}
      />,
    );

    await userEvent.click(screen.getByRole('button', { name: /pick a date/i }));

    // Click a specific day in the calendar — find day 10
    const day10 = screen.getByRole('gridcell', { name: '10' });
    await userEvent.click(day10.querySelector('button') ?? day10);

    expect(onSelectDate).toHaveBeenCalledWith('2026-03-10');
  });

  it('handles null dates gracefully', () => {
    render(
      <DatePickerPopover
        oldest={null}
        newest={null}
        currentDate={null}
        onSelectDate={vi.fn()}
      />,
    );

    expect(screen.getByRole('button', { name: /pick a date/i })).toBeInTheDocument();
  });

  it('shows the date on the button, with the year only when it is not this one', () => {
    const year = new Date().getFullYear();
    const { rerender } = render(<DatePickerPopover {...defaultProps} currentDate={`${year}-01-01`} />);
    expect(screen.getByRole('button', { name: /pick a date/i })).not.toHaveTextContent(String(year));

    rerender(<DatePickerPopover {...defaultProps} currentDate="2020-03-15" />);
    expect(screen.getByRole('button', { name: /pick a date/i })).toHaveTextContent('Sun, Mar 15, 2020');
  });

  it('offers month and year menus', async () => {
    render(<DatePickerPopover {...defaultProps} />);
    await openCalendar();

    expect(screen.getByRole('combobox', { name: /month/i })).toBeInTheDocument();
    expect(screen.getByRole('combobox', { name: /year/i })).toBeInTheDocument();
  });

  it('greys out days after today, even when the newest date is later', async () => {
    vi.useFakeTimers({ toFake: ['Date'], now: new Date(2026, 2, 18) });
    try {
      render(<DatePickerPopover {...defaultProps} newest="9999-12-31" />);
      await openCalendar();

      expect(day(18)).toBeEnabled();
      expect(day(19)).toBeDisabled();
    } finally {
      vi.useRealTimers();
    }
  });

  it('greys out the days a comic has no strip, asking only while the calendar is open', async () => {
    vi.mocked(useGetStripAvailabilityQuery).mockReturnValue({
      data: {
        comic: {
          id: 1,
          early: [{ date: '2026-03-10', available: false }, { date: '2026-03-11', available: true }],
          late: [],
        },
      },
    } as unknown as Availability);
    render(<DatePickerPopover {...defaultProps} comicId={1} />);
    expect(vi.mocked(useGetStripAvailabilityQuery).mock.calls.at(-1)![1]).toMatchObject({ enabled: false });

    await openCalendar();

    expect(day(10)).toBeDisabled();
    expect(day(11)).toBeEnabled();
    expect(vi.mocked(useGetStripAvailabilityQuery).mock.calls.at(-1)![1]).toMatchObject({ enabled: true });
  });

  it('asks for a 31-day month in two parts', async () => {
    render(<DatePickerPopover {...defaultProps} comicId={1} newest="2026-03-31" />);
    await openCalendar();

    const [variables] = vi.mocked(useGetStripAvailabilityQuery).mock.calls.at(-1)!;
    expect(variables.early).toHaveLength(30);
    expect(variables.late).toEqual(['2026-03-31']);
  });
});
