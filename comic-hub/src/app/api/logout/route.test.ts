import { POST } from './route';
import { mockCookieStore } from '@/test/mock-cookies';
import { mockJwt } from '@/test/mock-jwt';

vi.mock('next/headers', () => ({
  cookies: vi.fn(),
  headers: vi.fn(async () => new Headers()),
}));

const validJwt = mockJwt(600);
const expiredJwt = mockJwt(-60);

const json = (body: unknown, status = 200) => () => Promise.resolve(new Response(JSON.stringify(body), { status }));
const unreachable = () => Promise.reject(new TypeError('fetch failed'));
const refreshed = json({ data: { refreshToken: { token: 'new-jwt', refreshToken: 'new-refresh' } } });
const loggedOut = json({ data: { logout: true } });

const refreshCall = ['RefreshToken', undefined];
const logoutCall = (jwt: string) => ['Logout', `Bearer ${jwt}`];

describe('POST /api/logout', () => {
  beforeEach(() => {
    vi.spyOn(console, 'log').mockImplementation(() => {});
    vi.spyOn(console, 'warn').mockImplementation(() => {});
    vi.spyOn(global, 'fetch');
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it.each([
    { name: 'a valid access token', cookies: { jwt: validJwt, refresh: 'r' }, answers: [loggedOut], calls: [logoutCall(validJwt)] },
    { name: 'an expired access token', cookies: { jwt: expiredJwt, refresh: 'r' }, answers: [refreshed, loggedOut], calls: [refreshCall, logoutCall('new-jwt')] },
    { name: 'no access token', cookies: { refresh: 'r' }, answers: [refreshed, loggedOut], calls: [refreshCall, logoutCall('new-jwt')] },
    { name: 'a rejected refresh token', cookies: { refresh: 'r' }, answers: [json({ data: null, errors: [{ message: 'no' }] })], calls: [refreshCall] },
    { name: 'an unreachable API', cookies: { jwt: validJwt }, answers: [unreachable], calls: [logoutCall(validJwt)] },
    { name: 'an expired access token and nothing to refresh it', cookies: { jwt: expiredJwt }, answers: [], calls: [] },
  ])('revokes what it can and clears the cookies with $name', async ({ cookies, answers, calls }) => {
    mockCookieStore(Object.fromEntries(Object.entries(cookies).map(([key, value]) => [`comic-hub-${key}`, value])));
    for (const answer of answers) vi.mocked(global.fetch).mockImplementationOnce(answer);

    const response = await POST();

    expect(await response.json()).toEqual({ success: true });
    expect(vi.mocked(global.fetch).mock.calls.map(([, init]) => [
      /(?:query|mutation) (\w+)/.exec(init!.body as string)![1],
      (init!.headers as Record<string, string>).Authorization,
    ])).toEqual(calls);
    for (const cookie of ['comic-hub-jwt', 'comic-hub-refresh', 'comic-hub-remember']) {
      expect(response.cookies.get(cookie)?.value).toBe('');
    }
  });

  it('logs when the API did not revoke the tokens', async () => {
    mockCookieStore({ 'comic-hub-jwt': validJwt });
    vi.mocked(global.fetch).mockImplementationOnce(json({ data: { logout: false } }));

    await POST();

    expect(console.warn).toHaveBeenCalledWith(expect.stringContaining('Logout did not revoke'));
  });
});
