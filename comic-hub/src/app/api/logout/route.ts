import { NextResponse } from 'next/server';

import { serverGraphql } from '@/lib/auth/graphql-server';
import { clearAuthCookies } from '@/lib/auth/tokens';
import { LogoutDocument } from '@/generated/graphql';

export async function POST() {
  // Best-effort backend revocation. If this fails (network, expired token,
  // backend unreachable) we still clear client cookies — the alternative is
  // leaving the client logged in, which is worse.
  try {
    await serverGraphql(LogoutDocument.toString());
  } catch (error) {
    console.warn('Logout mutation failed; clearing client cookies anyway:', error);
  }

  const response = NextResponse.json({ success: true });
  clearAuthCookies(response.cookies);
  return response;
}
