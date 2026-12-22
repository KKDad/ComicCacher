import { NextResponse } from 'next/server';
import { authRoute, errorResponse } from '@/lib/auth/auth-route';
import { forgotPasswordSchema, type ForgotPasswordFormData } from '@/lib/validations/auth';
import { ForgotPasswordDocument, type ForgotPasswordMutation, type ForgotPasswordMutationVariables } from '@/generated/graphql';

export const POST = authRoute<ForgotPasswordFormData, ForgotPasswordMutation, ForgotPasswordMutationVariables>({
  schema: forgotPasswordSchema,
  document: ForgotPasswordDocument,
  variables: ({ email }) => ({ email }),
  // The backend answers true whether or not the address has an account,
  // so the response says nothing about which emails are registered.
  respond: ({ errors }) =>
    errors
      ? errorResponse('Could not send reset email. Please try again later.', 502)
      : NextResponse.json({ ok: true }),
});
