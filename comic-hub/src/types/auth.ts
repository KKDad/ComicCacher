import type { GetMeQuery } from '@/generated/graphql';

/** The signed-in user, as the session's `GetMe` query returns it: accounts can lack an email, display name or dates. */
export type User = NonNullable<GetMeQuery['me']>;
