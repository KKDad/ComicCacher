import { contentSecurityPolicy, newNonce } from './csp';

describe('contentSecurityPolicy', () => {
  it('runs only scripts with the nonce', () => {
    const policy = contentSecurityPolicy('abc', false);

    expect(policy).toContain("script-src 'self' 'nonce-abc' 'strict-dynamic';");
    expect(policy).not.toContain('unsafe-eval');
    expect(policy).not.toContain('upgrade-insecure-requests');
  });

  it('lets the development build use eval', () => {
    expect(contentSecurityPolicy('abc', true)).toContain("'strict-dynamic' 'unsafe-eval';");
  });

  it('makes a new nonce each time', () => {
    expect(newNonce()).not.toBe(newNonce());
  });
});
