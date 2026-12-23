# Authentication API

## Queries

### validateToken

Validate the current JWT token from the Authorization header.

```graphql
query {
  validateToken: Boolean!
}
```

**Auth:** `@public`

**Returns:** `Boolean!` -- `true` if the token is valid, `false` otherwise.

```graphql
query {
  validateToken
}
```

---

## Mutations

### Account Rules

The API checks a new account's details; Comics Hub's forms have the same rules. Signing in doesn't apply them.

| Field | Rule | Checked by |
|-------|------|------------|
| `username` | 3 to 30 letters, numbers, underscores or hyphens | `register` |
| `password` | 8 characters to 72 bytes (an accented letter takes two bytes, an emoji four; BCrypt ignores the rest) with a lowercase letter, an uppercase letter and a number | `register`, `resetPassword`, `updatePassword` |
| `email` | A valid address of at most 100 characters | `register`, `updateProfile` |
| `displayName` | 1 to 50 characters and not only spaces, when given | `register`, `updateProfile` |

`register` and `resetPassword` answer a broken rule, or `register` a username or email address that is taken (whatever its capitals), with a `VALIDATION_ERROR` whose message says what is wrong. `updateProfile` and `updatePassword` report it in their payload's `errors`. A rejected `resetPassword` leaves the emailed token usable.

### register

Register a new user account. Returns an authentication payload with JWT tokens on success.

```graphql
mutation {
  register(input: RegisterInput!): AuthPayload!
}
```

**Auth:** `@public`

**RegisterInput fields:**

| Field | Type | Description |
|---|---|---|
| `username` | `String!` | Desired username (must be unique) |
| `password` | `String!` | Password |
| `email` | `String!` | Email address |
| `displayName` | `String` | Display name |

**Returns:** `AuthPayload!`

```graphql
mutation {
  register(input: {
    username: "reader1"
    password: "s3cureP@ss"
    email: "reader1@example.com"
    displayName: "Comic Reader"
  }) {
    token
    refreshToken
    username
    displayName
  }
}
```

---

### login

Authenticate with a username or email address, and a password. An exact username is looked for first, then an email address, whatever its capitals. Older accounts can share an email address; it signs in to none of them, so they use their usernames. Every refusal is the same `UNAUTHENTICATED` error, so it doesn't tell whether there is an account.

```graphql
mutation {
  login(input: LoginInput!): AuthPayload!
}
```

**Auth:** `@public`

**LoginInput fields:**

| Field | Type | Description |
|---|---|---|
| `username` | `String!` | Username or email address |
| `password` | `String!` | Password |

**Returns:** `AuthPayload!`

```graphql
mutation {
  login(input: {
    username: "reader1"
    password: "s3cureP@ss"
  }) {
    token
    refreshToken
    username
    displayName
  }
}
```

---

### refreshToken

Refresh an expired JWT access token using a refresh token. Any other kind of token is rejected. A refresh token isn't used up: parallel requests can each refresh with the same one until it expires or is revoked.

```graphql
mutation {
  refreshToken(refreshToken: String!): AuthPayload!
}
```

**Auth:** `@public`

| Parameter | Type | Description |
|---|---|---|
| `refreshToken` | `String!` | Refresh token from a previous login/register response |

**Returns:** `AuthPayload!`

```graphql
mutation {
  refreshToken(refreshToken: "eyJhbGciOi...") {
    token
    refreshToken
    username
  }
}
```

---

### logout

Revoke every token issued to the authenticated user so far. The backend stores a `tokensInvalidatedBefore` cutoff, and tokens issued before it are rejected everywhere: access, refresh and password reset tokens alike. comic-hub's `/api/logout` calls this before clearing its cookies.

```graphql
mutation {
  logout: Boolean!
}
```

**Auth:** `@authenticated`

**Returns:** `Boolean!` -- `true` on success, `false` without a valid access token or when the change couldn't be saved.

Logging out ends the user's sessions on every device, not just the current one.

---

### devToken (dev instance only)

Issue tokens for an existing user without their password. It only exists when `comics.dev-token.enabled=true`; otherwise it isn't in the schema. `utils/deploy.sh dev` turns it on for the dev instance. See "Dev Tokens" in [overview.md](overview.md).

```graphql
mutation {
  devToken(secret: String!, username: String): AuthPayload!
}
```

**Auth:** `@public` (the `secret` is the check)

| Parameter | Type | Description |
|---|---|---|
| `secret` | `String!` | Must match `comics.dev-token.secret` (at least 32 characters) |
| `username` | `String` | User to issue tokens for. Defaults to `comics.dev-token.default-username` |

**Returns:** `AuthPayload!`. Each token issued logs an `AUDIT` line.

---

### forgotPassword

Request a password reset email. Always returns `true` to prevent email enumeration.

```graphql
mutation {
  forgotPassword(email: String!): Boolean!
}
```

**Auth:** `@public`

| Parameter | Type | Description |
|---|---|---|
| `email` | `String!` | Email address associated with the account |

**Returns:** `Boolean!` -- Always `true`.

```graphql
mutation {
  forgotPassword(email: "reader1@example.com")
}
```

---

### resetPassword

Reset password using a token from the password reset email. This revokes every token issued to the user before, on every device. That includes the emailed token, so it works once. The returned tokens are new and work right away.

```graphql
mutation {
  resetPassword(token: String!, newPassword: String!): AuthPayload!
}
```

**Auth:** `@public`

| Parameter | Type | Description |
|---|---|---|
| `token` | `String!` | Token from the password reset email |
| `newPassword` | `String!` | New password |

**Returns:** `AuthPayload!`

```graphql
mutation {
  resetPassword(token: "reset-token-abc", newPassword: "n3wP@ssword") {
    token
    refreshToken
    username
  }
}
```

---

## JWT Lifecycle

1. **Obtain tokens** via `login` or `register`. Both return an `AuthPayload` containing `token` (access) and `refreshToken`.
2. **Use the access token** in the `Authorization` header for authenticated requests: `Bearer <token>`.
3. **When the access token expires**, the request is treated as anonymous: public fields still work, and a field that needs a login returns an error with code `UNAUTHENTICATED` (classification `UNAUTHORIZED`). comic-hub refreshes the token on that error and retries. `FORBIDDEN` means the token is fine but the user lacks the role.
4. **Refresh the token** by calling `refreshToken` with the refresh token. A new `AuthPayload` with fresh tokens is returned.
5. **Reset a forgotten password** by calling `forgotPassword` with the user's email, then `resetPassword` with the emailed token and the new password. A new `AuthPayload` is returned on success.

### Token Checks

Each token carries its type (`ACCESS`, `REFRESH` or `PASSWORD_RESET`) and is only accepted for that use. `TokenVerifier` makes every check in one place. It accepts a token only when:

- its signature, expiry and type are right,
- the user it was issued to still exists, and
- it was issued at or after the user's `tokensInvalidatedBefore`, compared to the millisecond.

`logout`, `updatePassword` and `resetPassword` move that cutoff to now, so tokens issued before stop working and a login straight after works. Tokens hold no roles: the API reads the roles from the stored user on each request.

Access tokens last 15 minutes (`jwt.expiration`) and refresh tokens 7 days (`jwt.refresh-expiration`, the same as Comics Hub's "Keep me signed in" cookies), password reset tokens 15 minutes.

## Password Reset Email

Mail is off by default (`spring.mail.host` is empty), so `forgotPassword` returns `true` but no email is sent and the API logs a WARN. To turn it on, set these environment variables on the API:

| Variable | Default | Description |
|---|---|---|
| `MAIL_HOST` | -- | SMTP server hostname, e.g. `smtp.gmail.com` |
| `MAIL_PORT` | `587` | SMTP port |
| `MAIL_USERNAME` | -- | SMTP username |
| `MAIL_PASSWORD` | -- | SMTP password |
| `MAIL_FROM` | `noreply@comiccacher.local` | Sender address |
| `MAIL_RESET_URL_BASE` | `http://localhost:3000/reset-password` | The password reset page the email links to |

Then set `management.health.mail.enabled=true` in `application.properties`, so the health check covers the mail server.

## Signing Secret

Tokens are signed with `jwt.secret`, read from the `JWT_SECRET` environment variable. It has no default, and the API doesn't start without one of at least 32 characters.

`utils/remote/run.sh` generates it on an environment's first deploy and keeps it in `jwt.env`, in that environment's deploy directory on the Docker host. Dev and prod each have their own. To replace it, delete the file and deploy the API again; everyone is signed out. `./gradlew :comic-api:bootRun` makes up a new one for each run unless `JWT_SECRET` is set.

## Types

### AuthPayload

| Field | Type | Description |
|---|---|---|
| `token` | `String!` | JWT access token for API requests |
| `refreshToken` | `String!` | Refresh token for obtaining new access tokens |
| `username` | `String!` | Username of the authenticated user |
| `displayName` | `String` | Display name of the authenticated user |
