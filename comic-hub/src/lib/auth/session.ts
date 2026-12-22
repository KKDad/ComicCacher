import 'server-only';
import { cache } from 'react';
import { cookies } from 'next/headers';
import type { User } from '@/types/auth';
import { GetMeDocument } from '@/generated/graphql';
import { callApi } from './api-call';
import { JWT_COOKIE } from './constants';
import { getRequestId } from '@/lib/request-id';

export const getSession = cache(async (): Promise<User | null> => {
  const cookieStore = await cookies();
  const jwt = cookieStore.get(JWT_COOKIE)?.value;

  if (!jwt) return null;

  const { json } = await callApi<{ me: User | null }>(JSON.stringify({ query: GetMeDocument.toString() }), await getRequestId(), jwt);
  return json?.data?.me ?? null;
});
