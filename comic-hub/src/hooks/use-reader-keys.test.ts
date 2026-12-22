import { fireEvent, renderHook } from '@testing-library/react';
import { useReaderKeys } from './use-reader-keys';

function setup(enabled = true) {
  const keys = { r: vi.fn(), Home: vi.fn() };
  const { unmount } = renderHook(() => useReaderKeys(keys, enabled));
  return { keys, unmount };
}

describe('useReaderKeys', () => {
  it.each([
    ['r', 'r'],
    ['R', 'r'],
    ['Home', 'Home'],
  ] as const)('runs the action for %s and keeps the browser from acting on it', (key, name) => {
    const { keys } = setup();

    expect(fireEvent.keyDown(document.body, { key })).toBe(false);
    expect(keys[name]).toHaveBeenCalledTimes(1);
  });

  it('leaves other keys to the browser', () => {
    setup();
    expect(fireEvent.keyDown(document.body, { key: 'PageDown' })).toBe(true);
  });

  it('leaves browser shortcuts alone', () => {
    const { keys } = setup();
    expect(fireEvent.keyDown(document.body, { key: 'r', metaKey: true })).toBe(true);
    expect(keys.r).not.toHaveBeenCalled();
  });

  it('does nothing while disabled or after unmounting', () => {
    const disabled = setup(false);
    const unmounted = setup();
    unmounted.unmount();
    fireEvent.keyDown(document.body, { key: 'r' });
    expect(disabled.keys.r).not.toHaveBeenCalled();
    expect(unmounted.keys.r).not.toHaveBeenCalled();
  });
});
