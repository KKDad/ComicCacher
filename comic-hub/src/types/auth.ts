import type { GetCurrentUserQuery } from '@/generated/graphql';

/** The signed-in user, as the `GetCurrentUser` query returns it: accounts can lack an email, display name or dates. */
export type User = NonNullable<GetCurrentUserQuery['me']>;
