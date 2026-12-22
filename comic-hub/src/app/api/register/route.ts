import { authRoute, errorResponse, signedInResponse } from '@/lib/auth/auth-route';
import { registerSchema, type RegisterFormData } from '@/lib/validations/auth';
import { RegisterDocument, type RegisterMutation, type RegisterMutationVariables } from '@/generated/graphql';

export const POST = authRoute<RegisterFormData, RegisterMutation, RegisterMutationVariables>({
  schema: registerSchema,
  document: RegisterDocument,
  variables: ({ username, email, displayName, password }) => ({ input: { username, email, displayName, password } }),
  // The form has no "Keep me signed in" box, so it keeps the login form's default, on
  respond: ({ data, errors }) =>
    data?.register
      ? signedInResponse(data.register, true)
      : errorResponse(errors?.[0].message ?? 'Registration failed', 400),
});
