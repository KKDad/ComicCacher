import 'server-only';
import { cache } from 'react';
import { cookies } from 'next/headers';
import type { User } from '@/types/auth';
import { GetCurrentUserDocument } from '@/generated/graphql';
import { callApi } from './api-call';
import { JWT_COOKIE } from './constants';
import { getRequestId } from '@/lib/request-id';

export const getCurrentUser = cache(async (): Promise<User | null> => {
  const cookieStore = await cookies();
  const jwt = cookieStore.get(JWT_COOKIE)?.value;

  if (!jwt) return null;

  const { json } = await callApi<{ me: User | null }>(JSON.stringify({ query: GetCurrentUserDocument.toString() }), await getRequestId(), jwt);
  return json?.data?.me ?? null;
});
