import { render } from '@testing-library/react';
import ComicDetailLoading from './loading';

describe('ComicDetailLoading', () => {
  it('renders skeleton placeholders for the title and both columns', () => {
    const { container } = render(<ComicDetailLoading />);

    expect(container.querySelectorAll('[data-slot="skeleton"]')).toHaveLength(7);
    expect(container.querySelectorAll('[data-slot="card"]')).toHaveLength(2);
  });
});
