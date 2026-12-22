/** A status badge's colours, by how the status reads. Each page maps its own statuses to these. */
export const STATUS_TONES = {
  success: 'bg-success-subtle text-success',
  warning: 'bg-warning-subtle text-warning',
  error: 'bg-error-subtle text-error',
  info: 'bg-info-subtle text-info',
  neutral: 'bg-muted text-muted-foreground',
} as const;
