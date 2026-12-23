/** The request header that carries the page's script nonce to the render. */
export const NONCE_HEADER = 'x-nonce';

export const CSP_HEADER = 'Content-Security-Policy';

export function newNonce(): string {
  return btoa(crypto.randomUUID());
}

/**
 * The policy for a page. Only scripts carrying the page's nonce run, and what they load ('strict-dynamic'). Styles may be inline: React
 * style props, next/image, Radix and sonner all set them, and a nonce can't cover a style attribute. There is no
 * `upgrade-insecure-requests`, as the UI is also reached over plain http on the home network.
 */
export function contentSecurityPolicy(nonce: string, development: boolean): string {
  return [
    "default-src 'self'",
    // React's development build uses eval for its error messages
    `script-src 'self' 'nonce-${nonce}' 'strict-dynamic'${development ? " 'unsafe-eval'" : ''}`,
    "style-src 'self' 'unsafe-inline'",
    // Gravatar is the header's account picture
    "img-src 'self' blob: data: https://www.gravatar.com",
    "object-src 'none'",
    "base-uri 'self'",
    "form-action 'self'",
    "frame-ancestors 'none'",
  ].join('; ');
}
