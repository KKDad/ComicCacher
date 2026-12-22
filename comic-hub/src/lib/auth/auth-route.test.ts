import { NextRequest } from 'next/server';
import { POST as forgotPassword } from '@/app/api/forgot-password/route';
import { POST as login } from '@/app/api/login/route';
import { POST as register } from '@/app/api/register/route';
import { POST as resetPassword } from '@/app/api/reset-password/route';

const EMAIL = 'reader@example.com';
const PASSWORD = 'SecretPass1';
const RESET_TOKEN = 'reset-secret';

const signedIn = { token: 'jwt-secret', refreshToken: 'refresh-secret', username: 'reader', displayName: null };

// What every handler built with authRoute() does, whichever form it serves
describe.each([
  { name: 'Login', post: login, input: { username: EMAIL, password: PASSWORD }, data: { login: signedIn } },
  {
    name: 'Register',
    post: register,
    input: { username: 'reader', email: EMAIL, displayName: 'Reader', password: PASSWORD, confirmPassword: PASSWORD },
    data: { register: signedIn },
  },
  { name: 'ForgotPassword', post: forgotPassword, input: { email: EMAIL }, data: { forgotPassword: true } },
  {
    name: 'ResetPassword',
    post: resetPassword,
    input: { token: RESET_TOKEN, password: PASSWORD, confirmPassword: PASSWORD },
    data: { resetPassword: signedIn },
  },
])('$name route', ({ name, post, input, data }) => {
  let lines: string[];

  beforeEach(() => {
    lines = [];
    vi.spyOn(console, 'log').mockImplementation((line) => void lines.push(line));
    vi.spyOn(console, 'warn').mockImplementation((line) => void lines.push(line));
    vi.spyOn(global, 'fetch').mockResolvedValue(new Response(JSON.stringify({ data })));
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  function send(body: string) {
    return post(new NextRequest('http://localhost/api/auth-form', { method: 'POST', body, headers: { 'x-request-id': 'req-1' } }));
  }

  it('logs one timing line, passes the request id on and echoes it', async () => {
    const response = await send(JSON.stringify(input));

    expect(response.status).toBe(200);
    expect(response.headers.get('x-request-id')).toBe('req-1');
    const [, init] = vi.mocked(global.fetch).mock.calls[0];
    expect((init!.headers as Record<string, string>)['x-request-id']).toBe('req-1');
    expect(lines).toEqual([expect.stringMatching(new RegExp(`^graphql ${name} -> 200 in \\d+ms req=req-1$`))]);
  });

  it.each([
    ['is unreachable', () => Promise.reject(new TypeError('fetch failed'))],
    ['answers with an HTML error page', async () => new Response('<html>Bad Gateway</html>', { status: 502 })],
    ['answers 200 without JSON', async () => new Response(`{"token":"jwt-secret","email":"${EMAIL}`)],
    ['answers with a JSON 500', async () => new Response('{"error":"Internal Server Error"}', { status: 500 })],
    ['reports an internal error', async () =>
      new Response('{"errors":[{"message":"An unexpected error occurred.","extensions":{"errorCode":"INTERNAL_ERROR"}}]}')],
  ])('returns a 502 the form can show, and no cookies, when the API %s', async (_, answer) => {
    vi.mocked(global.fetch).mockImplementation(answer);

    const response = await send(JSON.stringify(input));

    expect(response.status).toBe(502);
    expect((await response.json()).error).toMatch(/Please try again/);
    expect(response.cookies.getAll()).toEqual([]);
    for (const secret of [EMAIL, PASSWORD, RESET_TOKEN, 'jwt-secret']) {
      expect(lines.join('\n')).not.toContain(secret);
    }
  });

  it.each(['', '{"username":', '<html>'])('returns 400 for the malformed body "%s"', async (body) => {
    const response = await send(body);

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: 'Invalid request' });
    expect(global.fetch).not.toHaveBeenCalled();
  });
});
