/** The server error's digest, for a user report to be matched to its line in the server log. */
export function ErrorReference({ digest }: { digest?: string }) {
  if (!digest) return null;
  return <p className="select-text text-xs text-ink-subtle">Error reference: {digest}</p>;
}
