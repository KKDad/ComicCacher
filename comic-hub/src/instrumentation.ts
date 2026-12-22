import type { Instrumentation } from 'next';

import { REQUEST_ID_HEADER } from '@/lib/server-log';

/**
 * One line per server render or route handler error, so it can be matched to the error page (digest) and the API log
 * (request id): `Server error: GET /comics/42/read (render /(reader)/comics/[id]/read) digest=123 req=ab12cd34: boom`.
 * No stack: Next prints its own. Only the pathname is logged, because a query string can carry a live reset token.
 */
export const onRequestError: Instrumentation.onRequestError = (error, request, context) => {
  const [pathname] = request.path.split('?', 1);
  const digest = typeof error === 'object' && error !== null && 'digest' in error ? ` digest=${String(error.digest)}` : '';
  // src/proxy.ts sets the header on page requests; it skips /api/*, so those may have none
  const header = request.headers[REQUEST_ID_HEADER];
  const requestId = header ? ` req=${String(header)}` : '';
  const message = (error instanceof Error ? error.message : String(error)).replace(/[\r\n]+/g, ' ');
  console.error(`Server error: ${request.method} ${pathname} (${context.routeType} ${context.routePath})${digest}${requestId}: ${message}`);
};
