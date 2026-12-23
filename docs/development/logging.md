# Logging

Log levels, context, request timing and what must never be logged. The short version is in [CLAUDE.md](../../CLAUDE.md#logging).

| Rule | Detail |
|------|--------|
| **Levels** | ERROR = unexpected failure someone should look at. WARN = expected failure or degraded result (404, 429, bad input, rejected token). INFO = state changes and one summary line per request, job or download run. DEBUG = per-item detail and read paths |
| **Exceptions** | Unexpected failures pass the exception as the last argument (`log.error("... {}", id, e)`) for a compact stack trace. Expected ones log one line: `e.toString()` or status + message, no trace |
| **Stack traces** | Compact by design: `logging.exception-conversion-word` in `application.properties` (12 frames per cause, framework frames folded) applies to the console and the per-execution batch logs |
| **Context** | MDC keys in `LogContext` (`requestId`, `user`, `gqlOp`, `comic`, `date`, `strip`) plus `batchJobExecutionId` print as `[req=… user=… comic=…]` via `%ctx`. Set them with `MDC.putCloseable` in try-with-resources; pools use `MdcTaskDecorator` |
| **Requests** | `RequestLoggingFilter` logs one line per `/graphql` and `/api/**` request and returns `X-Request-Id`, so a user report can be matched to its log lines |
| **Timing** | The request line ends with where the time went: `(gql=790ms slowest=Comic.strip:640ms storage=3/610ms)`. `Slow request:` / `Slow storage read` WARN lines fire at `comics.timing.slow-*-ms`, and one `Slow GraphQL fields (<op>): <n> over <ms>ms, slowest …` WARN per request counts the fields over `slow-fetcher-ms` (per-field times are at DEBUG). comic-hub logs `graphql <op> -> <status> in <n>ms req=<id>` for every server-side API call (WARN from `SLOW_FETCH_MS`), sending the same `X-Request-Id` so both logs match |
| **Audit** | Admin changes log `AUDIT …` at INFO; the acting user comes from the log context |
| **Never log** | Passwords, tokens, Authorization headers, or full email addresses (use `LogContext.maskEmail`, or `maskSignInName` for what someone typed to sign in). A token parser's message can quote the token, so log only its type |
| **One ERROR per failure** | Log the cause where it happens; callers that only pass the result on log at DEBUG. A filter that rejects and logs a token marks the request with `RejectedCredentials`, so refusing it later isn't logged again |
