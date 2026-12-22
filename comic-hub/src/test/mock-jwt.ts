/** An unsigned JWT that expires `expiresIn` seconds from now (in the past when negative). */
export function mockJwt(expiresIn: number): string {
  return encodeJwt({ exp: Math.floor(Date.now() / 1000) + expiresIn });
}

/** An unsigned JWT holding `payload`. */
export function encodeJwt(payload: Record<string, unknown>): string {
  const encode = (value: unknown) => Buffer.from(JSON.stringify(value)).toString('base64url');
  return `${encode({ alg: 'HS256' })}.${encode(payload)}.signature`;
}
