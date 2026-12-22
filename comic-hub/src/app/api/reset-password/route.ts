import { authRoute, errorResponse, signedInResponse } from '@/lib/auth/auth-route';
import { resetPasswordSchema, type ResetPasswordFormData } from '@/lib/validations/auth';
import { ResetPasswordDocument, type ResetPasswordMutation, type ResetPasswordMutationVariables } from '@/generated/graphql';

const INVALID_LINK = 'This reset link is invalid or has expired. Request a new one.';

export const POST = authRoute<ResetPasswordFormData, ResetPasswordMutation, ResetPasswordMutationVariables>({
  schema: resetPasswordSchema,
  document: ResetPasswordDocument,
  variables: ({ token, password }) => ({ token, newPassword: password }),
  // The backend rejects a wrong, used or expired token with one generic error, so its message isn't shown.
  // Like register, the form has no "Keep me signed in" box, so it keeps the login form's default, on.
  respond: ({ data }) => (data?.resetPassword ? signedInResponse(data.resetPassword, true) : errorResponse(INVALID_LINK, 400)),
});
