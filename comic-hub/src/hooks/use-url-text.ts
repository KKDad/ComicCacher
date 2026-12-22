import { useCallback, useState } from 'react';

/**
 * The text of an input that is also copied to the page address. The address catches up a moment after each write, so the input keeps its
 * own text and takes the address's only when something else changed it, such as a link or Back.
 * Call `markWritten` with each value put into the address, so its arrival isn't taken for such a change.
 */
export function useUrlText(urlValue: string) {
  const [state, setState] = useState({ text: urlValue, url: urlValue, written: [] as string[] });
  if (urlValue !== state.url) {
    const echo = state.written.indexOf(urlValue);
    setState({
      url: urlValue,
      text: echo === -1 ? urlValue : state.text,
      written: echo === -1 ? [] : state.written.slice(echo + 1),
    });
  }

  const setText = useCallback((text: string) => setState((current) => ({ ...current, text })), []);
  const markWritten = useCallback(
    (value: string) =>
      setState((current) =>
        current.written.length === 0 && value === current.url ? current : { ...current, written: [...current.written, value] },
      ),
    [],
  );
  return { text: state.text, setText, markWritten };
}
