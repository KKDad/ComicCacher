import { authRoute, errorResponse, signedInResponse } from '@/lib/auth/auth-route';
import { loginSchema, type LoginFormData } from '@/lib/validations/auth';
import { LoginDocument, type LoginMutation, type LoginMutationVariables } from '@/generated/graphql';

export const POST = authRoute<LoginFormData, LoginMutation, LoginMutationVariables>({
  schema: loginSchema,
  document: LoginDocument,
  variables: ({ username, password }) => ({ input: { username, password } }),
  respond: ({ data, errors }, { rememberMe }) =>
    data?.login
      ? signedInResponse(data.login, rememberMe ?? false)
      : errorResponse(errors?.[0].message ?? 'Login failed', 401),
});
