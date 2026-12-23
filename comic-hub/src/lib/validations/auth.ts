import { z } from 'zod';

// Zod otherwise probes for eval, which the page's Content-Security-Policy refuses and the browser reports
z.config({ jitless: true });

// BCrypt ignores the rest. Bytes, not characters: é takes two and an emoji four
const MAX_PASSWORD_BYTES = 72;

const newPasswordSchema = z
  .string()
  .min(8, 'Password must be at least 8 characters')
  .refine(
    (password) => new TextEncoder().encode(password).length <= MAX_PASSWORD_BYTES,
    'Password must be at most 72 characters, fewer with accents or emoji',
  )
  .regex(/[a-z]/, 'Password must contain at least one lowercase letter')
  .regex(/[A-Z]/, 'Password must contain at least one uppercase letter')
  .regex(/[0-9]/, 'Password must contain at least one number');

export const loginSchema = z.object({
  username: z
    .string()
    .min(1, 'Username or email is required')
    .max(100, 'Username or email is too long'),
  // The rules for new passwords don't apply: an existing one may predate them
  password: z.string().min(1, 'Password is required'),
  rememberMe: z.boolean().optional(),
});

export const registerSchema = z.object({
  username: z
    .string()
    .min(3, 'Username must be at least 3 characters')
    .max(30, 'Username must be less than 30 characters')
    .regex(/^[a-zA-Z0-9_-]+$/, 'Username can only contain letters, numbers, underscores, and hyphens'),
  email: z
    .string()
    .min(1, 'Email is required')
    .email('Invalid email address')
    .max(100, 'Email is too long'),
  displayName: z
    .string()
    .refine((name) => name.trim() !== '', 'Display name is required')
    .max(50, 'Display name is too long'),
  password: newPasswordSchema,
  confirmPassword: z.string().min(1, 'Please confirm your password'),
}).refine((data) => data.password === data.confirmPassword, {
  message: "Passwords don't match",
  path: ['confirmPassword'],
});

export const forgotPasswordSchema = z.object({
  email: z
    .string()
    .min(1, 'Email is required')
    .email('Invalid email address'),
});

export const resetPasswordSchema = z.object({
  token: z.string().min(1, 'Reset link is invalid'),
  password: newPasswordSchema,
  confirmPassword: z.string().min(1, 'Please confirm your password'),
}).refine((data) => data.password === data.confirmPassword, {
  message: "Passwords don't match",
  path: ['confirmPassword'],
});

export type LoginFormData = z.infer<typeof loginSchema>;
export type RegisterFormData = z.infer<typeof registerSchema>;
export type ForgotPasswordFormData = z.infer<typeof forgotPasswordSchema>;
export type ResetPasswordFormData = z.infer<typeof resetPasswordSchema>;
