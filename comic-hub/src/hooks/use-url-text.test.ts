import { act, renderHook } from '@testing-library/react';
import { useUrlText } from './use-url-text';

function renderText(initial: string) {
  return renderHook(({ url }) => useUrlText(url), { initialProps: { url: initial } });
}

describe('useUrlText', () => {
  it('keeps newer text while the address catches up', () => {
    const { result, rerender } = renderText('');

    for (const text of ['z', 'zi', 'zit']) {
      act(() => {
        result.current.setText(text);
        result.current.markWritten(text);
      });
    }
    rerender({ url: 'z' });
    expect(result.current.text).toBe('zit');
    rerender({ url: 'zit' });
    expect(result.current.text).toBe('zit');
  });

  it.each([['peanuts'], ['']])('takes a change it did not write: %j', (url) => {
    const { result, rerender } = renderText('zits');

    act(() => result.current.setText('zitsx'));
    rerender({ url });

    expect(result.current.text).toBe(url);
  });

  it('takes an earlier value again once its own write of it has arrived', () => {
    const { result, rerender } = renderText('');

    act(() => {
      result.current.setText('a');
      result.current.markWritten('a');
    });
    rerender({ url: 'a' });
    rerender({ url: '' });

    expect(result.current.text).toBe('');
  });

  it('ignores a write of the value the address already has', () => {
    const { result, rerender } = renderText('a');

    act(() => result.current.markWritten('a'));
    rerender({ url: 'b' });
    act(() => result.current.setText('typed'));
    rerender({ url: 'a' });

    expect(result.current.text).toBe('a');
  });
});
