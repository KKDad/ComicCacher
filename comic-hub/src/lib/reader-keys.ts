/**
 * Whether a key press belongs to something other than the reader's shortcuts: a field,
 * an open menu or dialog (calendar, full-screen view), a handler that already took it,
 * or a browser shortcut.
 */
export function isKeyHandledElsewhere(e: KeyboardEvent): boolean {
  if (e.defaultPrevented || e.altKey || e.ctrlKey || e.metaKey) return true;
  return (
    e.target instanceof Element &&
    e.target.closest('input, textarea, select, [role="menu"], [role="dialog"]') !== null
  );
}
