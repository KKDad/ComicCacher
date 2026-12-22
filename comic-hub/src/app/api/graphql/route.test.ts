import { NextRequest } from 'next/server';
import { POST } from './route';
import { mockCookieStore } from '@/test/mock-cookies';
import { mockJwt } from '@/test/mock-jwt';

vi.mock('next/headers', () => ({
  cookies: vi.fn(),
}));

const validJwt = mockJwt(600);
const expiredJwt = mockJwt(-60);

const refreshed = { data: { refreshToken: { token: 'new-jwt', refreshToken: 'new-refresh' } } };
const comics = { data: { comics: [{ id: 1 }] } };
const unauthenticated = { errors: [{ message: 'Authentication required. Please sign in.', extensions: { errorCode: 'UNAUTHENTICATED' } }] };

function createRequest(headers: Record<string, string> = {}) {
  return new NextRequest('http://localhost/api/graphql', {
    method: 'POST',
    body: JSON.stringify({ query: 'query GetComics { comics { id } }' }),
    headers: { 'Content-Type': 'application/json', ...headers },
  });
}

const json = (body: unknown, status = 200) => () => Promise.resolve(new Response(JSON.stringify(body), { status }));
const text = (body: string, status: number) => () => Promise.resolve(new Response(body, { status }));
const unreachable = () => Promise.reject(new TypeError('fetch failed'));

// The API's answers, in order
function apiAnswers(...answers: (() => Promise<Response>)[]) {
  for (const answer of answers) vi.mocked(global.fetch).mockImplementationOnce(answer);
}

// Each call to the API as [operation, Authorization header]
function apiCalls() {
  return vi.mocked(global.fetch).mock.calls.map(([, init]) => [
    /(?:query|mutation) (\w+)/.exec(init!.body as string)![1],
    (init!.headers as Record<string, string>).Authorization,
  ]);
}

describe('POST /api/graphql', () => {
  beforeEach(() => {
    vi.spyOn(console, 'log').mockImplementation(() => {});
    vi.spyOn(console, 'warn').mockImplementation(() => {});
    vi.spyOn(global, 'fetch');
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('forwards the request with the Bearer token and returns the answer', async () => {
    mockCookieStore({ 'comic-hub-jwt': validJwt, 'comic-hub-refresh': 'refresh' });
    apiAnswers(json(comics));

    const response = await POST(createRequest());

    expect(await response.json()).toEqual(comics);
    expect(apiCalls()).toEqual([['GetComics', `Bearer ${validJwt}`]]);
    expect(response.cookies.getAll()).toEqual([]);
  });

  it('forwards a well-formed request id and echoes it', async () => {
    mockCookieStore({ 'comic-hub-jwt': validJwt });
    apiAnswers(json(comics));
    const response = await POST(createRequest({ 'x-request-id': 'frontend-1' }));
    const [, init] = vi.mocked(global.fetch).mock.calls[0];
    expect((init!.headers as Record<string, string>)['x-request-id']).toBe('frontend-1');
    expect(response.headers.get('x-request-id')).toBe('frontend-1');
  });

  it('generates a request id when none is sent, even for a 401', async () => {
    mockCookieStore({});
    const response = await POST(createRequest());
    expect(response.headers.get('x-request-id')).toMatch(/^[0-9a-f]{8}$/);
  });

  it.each([
    ['missing', undefined],
    ['expired', expiredJwt],
  ])('refreshes before the call when the access token is %s', async (_, jwt) => {
    mockCookieStore({ ...(jwt && { 'comic-hub-jwt': jwt }), 'comic-hub-refresh': 'valid-refresh' });
    apiAnswers(json(refreshed), json(comics));

    const response = await POST(createRequest());

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual(comics);
    expect(apiCalls()).toEqual([['RefreshToken', undefined], ['GetComics', 'Bearer new-jwt']]);
    expect(response.cookies.get('comic-hub-jwt')?.value).toBe('new-jwt');
    expect(response.cookies.get('comic-hub-refresh')?.value).toBe('new-refresh');
  });

  it.each([
    ['a 401', text('Unauthorized', 401)],
    ['the error code UNAUTHENTICATED', json(unauthenticated)],
    ['the classification UNAUTHORIZED', json({ errors: [{ message: 'm', extensions: { classification: 'UNAUTHORIZED' } }], data: { comics: null } })],
  ])('refreshes and retries when the API rejects the access token with %s', async (_, rejection) => {
    mockCookieStore({ 'comic-hub-jwt': validJwt, 'comic-hub-refresh': 'valid-refresh' });
    apiAnswers(rejection, json(refreshed), json(comics));

    const response = await POST(createRequest());

    expect(await response.json()).toEqual(comics);
    expect(apiCalls().at(-1)).toEqual(['GetComics', 'Bearer new-jwt']);
    expect(response.cookies.get('comic-hub-jwt')?.value).toBe('new-jwt');
  });

  it.each([
    ['persistent', '1', 604800],
    ['session', '', undefined],
  ])('keeps %s cookies on refresh', async (_, remember, maxAge) => {
    mockCookieStore({ 'comic-hub-jwt': expiredJwt, 'comic-hub-refresh': 'valid-refresh', 'comic-hub-remember': remember });
    apiAnswers(json(refreshed), json(comics));

    const response = await POST(createRequest());

    expect(response.cookies.get('comic-hub-jwt')?.maxAge).toBe(maxAge);
    expect(response.cookies.get('comic-hub-refresh')?.maxAge).toBe(maxAge);
    expect(response.cookies.get('comic-hub-remember')?.value).toBe(remember);
  });

  it.each([
    ['there are no cookies', {}, []],
    ['the access token expired and there is no refresh token', { 'comic-hub-jwt': expiredJwt }, []],
    ['the API rejects the access token and there is no refresh token', { 'comic-hub-jwt': validJwt }, [json(unauthenticated)]],
    ['the API rejects the refresh token', { 'comic-hub-jwt': expiredJwt, 'comic-hub-refresh': 'revoked' }, [json(unauthenticated)]],
    ['the refresh returns no token', { 'comic-hub-refresh': 'revoked' }, [json({ data: { refreshToken: null } })]],
  ])('returns 401 and clears the cookies when %s', async (_, cookies, answers) => {
    mockCookieStore(cookies);
    apiAnswers(...answers);

    const response = await POST(createRequest());

    expect(response.status).toBe(401);
    expect(await response.json()).toEqual({ error: 'Unauthorized' });
    expect(response.cookies.getAll().map(({ value }) => value)).toEqual(['', '', '']);
    expect(global.fetch).toHaveBeenCalledTimes(answers.length);
  });

  it.each([
    ['is unreachable', unreachable],
    ['answers with an HTML error page', text('<html>Bad Gateway</html>', 502)],
    ['answers 200 without JSON', text('<html></html>', 200)],
  ])('returns 502 and keeps the cookies when the API %s', async (_, answer) => {
    mockCookieStore({ 'comic-hub-jwt': validJwt, 'comic-hub-refresh': 'refresh' });
    apiAnswers(answer);

    const response = await POST(createRequest());

    expect(response.status).toBe(502);
    expect(response.cookies.getAll()).toEqual([]);
  });

  it('keeps the user signed in when one of several refreshes of the same token hits a network error', async () => {
    mockCookieStore({ 'comic-hub-jwt': expiredJwt, 'comic-hub-refresh': 'valid-refresh' });
    let refreshes = 0;
    vi.mocked(global.fetch).mockImplementation((_url, init) => {
      const { Authorization: token } = init!.headers as Record<string, string>;
      if (token) return json(token === 'Bearer new-jwt' ? comics : unauthenticated)();
      refreshes += 1;
      return refreshes === 2 ? unreachable() : json(refreshed)();
    });

    const responses = await Promise.all([1, 2, 3].map(() => POST(createRequest())));

    expect(responses.map(({ status }) => status).sort()).toEqual([200, 200, 502]);
    // Whichever response the browser reads last, none of them removes the tokens
    for (const response of responses) {
      expect(['new-jwt', undefined]).toContain(response.cookies.get('comic-hub-jwt')?.value);
    }
  });

  it('keeps the new tokens when the call after the refresh fails', async () => {
    mockCookieStore({ 'comic-hub-refresh': 'valid-refresh' });
    apiAnswers(json(refreshed), unreachable);

    const response = await POST(createRequest());

    expect(response.status).toBe(502);
    expect(response.cookies.get('comic-hub-jwt')?.value).toBe('new-jwt');
  });
});
