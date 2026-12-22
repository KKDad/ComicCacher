import { callApi, isApiFailure } from './api-call';

const BODY = JSON.stringify({ query: 'mutation Login { login }', variables: { password: 'hunter2-secret' } });

describe('callApi', () => {
  let warn: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    vi.spyOn(console, 'log').mockImplementation(() => {});
    warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it.each([
    ['jwt', 'Bearer jwt'],
    [undefined, undefined],
  ])('sends the request id and, with token %s, the Authorization header %s', async (jwt, authorization) => {
    vi.spyOn(global, 'fetch').mockResolvedValue(new Response('{"data":{"login":null}}'));

    await expect(callApi(BODY, 'req-1', jwt)).resolves.toEqual({ status: 200, json: { data: { login: null } } });

    const [, init] = vi.mocked(global.fetch).mock.calls[0];
    const headers = init!.headers as Record<string, string>;
    expect(headers['x-request-id']).toBe('req-1');
    expect(headers.Authorization).toBe(authorization);
    expect(warn).not.toHaveBeenCalled();
  });

  it.each([
    [new TypeError('fetch failed', { cause: new Error('connect ECONNREFUSED') }), 'Error: connect ECONNREFUSED'],
    [new TypeError('fetch failed'), 'TypeError: fetch failed'],
  ])('answers 502 and logs the cause when the API is unreachable (%s)', async (error, logged) => {
    vi.spyOn(global, 'fetch').mockRejectedValue(error);

    await expect(callApi(BODY, 'req-1')).resolves.toEqual({ status: 502 });

    expect(warn).toHaveBeenCalledExactlyOnceWith(`graphql Login got no answer: ${logged} req=req-1`);
  });

  it('keeps the status of an answer that is not JSON, and logs neither side of the call', async () => {
    vi.spyOn(global, 'fetch').mockResolvedValue(new Response('{"token":"jwt-secret', { status: 401 }));

    await expect(callApi(BODY, 'req-1')).resolves.toEqual({ status: 401 });

    expect(warn).toHaveBeenCalledExactlyOnceWith("graphql Login got a 401 answer that isn't JSON req=req-1");
  });
});

describe('isApiFailure', () => {
  const withCode = (errorCode: string) => ({ errors: [{ message: 'm', extensions: { errorCode } }] });

  it.each([
    ['data', { status: 200, json: { data: {} } }, false],
    ['a rejected token', { status: 200, json: withCode('UNAUTHENTICATED') }, false],
    ['an error without a code', { status: 200, json: { errors: [{ message: 'm' }] } }, false],
    ['no JSON', { status: 200 }, true],
    ['a 5xx status', { status: 503, json: {} }, true],
    ['an internal error', { status: 200, json: withCode('INTERNAL_ERROR') }, true],
  ])('for %s', (_, answer, expected) => {
    expect(isApiFailure(answer)).toBe(expected);
  });
});
