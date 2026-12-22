import { render, screen } from '@testing-library/react';

import { ErrorReference } from './error-reference';

describe('ErrorReference', () => {
  it('shows the digest', () => {
    render(<ErrorReference digest="1234567" />);
    expect(screen.getByText('Error reference: 1234567')).toBeInTheDocument();
  });

  it('renders nothing without a digest', () => {
    const { container } = render(<ErrorReference />);
    expect(container).toBeEmptyDOMElement();
  });
});
