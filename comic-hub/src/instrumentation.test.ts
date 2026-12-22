import { onRequestError } from './instrumentation';

type Args = Parameters<typeof onRequestError>;

const context: Args[2] = {
  routerKind: 'App Router',
  routePath: '/(reader)/comics/[id]/read',
  routeType: 'render',
  renderSource: 'react-server-components',
  revalidateReason: undefined,
};

const request = (path: string, headers: Args[1]['headers'] = {}): Args[1] => ({ path, method: 'GET', headers });

describe('onRequestError', () => {
  let spy: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    spy = vi.spyOn(console, 'error').mockImplementation(() => {});
  });

  afterEach(() => {
    spy.mockRestore();
  });

  it('logs the method, path, route, digest, request id and message on one line', async () => {
    const error = Object.assign(new Error('boom'), { digest: '1234567' });
    await onRequestError(error, request('/comics/42/read', { 'x-request-id': 'ab12cd34' }), context);
    expect(spy).toHaveBeenCalledExactlyOnceWith(
      'Server error: GET /comics/42/read (render /(reader)/comics/[id]/read) digest=1234567 req=ab12cd34: boom',
    );
  });

  it.each(['/reset-password?token=secret', '/reset-password?token=secret?again=secret', '/reset-password?_rsc=1&token=secret'])(
    'never logs the query string of %s or any other header',
    async (path) => {
      await onRequestError(new Error('boom'), request(path, { cookie: 'jwt=secret', authorization: 'Bearer secret' }), context);
      expect(spy).toHaveBeenCalledExactlyOnceWith(
        'Server error: GET /reset-password (render /(reader)/comics/[id]/read): boom',
      );
    },
  );

  it.each([
    ['a multi-line message', new Error('first\nsecond\r\nthird'), 'first second third'],
    ['a string', 'plain failure', 'plain failure'],
    ['null', null, 'null'],
    ['undefined', undefined, 'undefined'],
  ])('writes %s as one line without digest or request id', async (_, error, message) => {
    await onRequestError(error, request('/boom'), context);
    expect(spy).toHaveBeenCalledExactlyOnceWith(`Server error: GET /boom (render /(reader)/comics/[id]/read): ${message}`);
  });
});
