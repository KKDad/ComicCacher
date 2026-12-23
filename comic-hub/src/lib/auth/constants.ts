export const JWT_COOKIE = 'comic-hub-jwt';
export const REFRESH_COOKIE = 'comic-hub-refresh';
export const REMEMBER_COOKIE = 'comic-hub-remember';
// How long "Keep me signed in" lasts without a visit. Keep it the same as the API's jwt.refresh-expiration
export const COOKIE_MAX_AGE = 60 * 60 * 24 * 7; // 7 days
export const GRAPHQL_ENDPOINT = process.env.NEXT_PUBLIC_GRAPHQL_ENDPOINT!;
// Set by proxy.ts so server layouts know the requested path (they get no pathname prop)
export const PATHNAME_HEADER = 'x-pathname';
