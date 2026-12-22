/** An hour field: `*`, `6`, `7-19`, with an optional step such as `7-19/2`. */
const HOURS = /^(?:\*|(\d{1,2})(?:-(\d{1,2}))?)(?:\/([1-9]\d*))?$/;

function formatTime(hour: number, minute: string): string {
  return `${hour % 12 || 12}:${minute.padStart(2, '0')} ${hour >= 12 ? 'PM' : 'AM'}`;
}

/**
 * "Daily at 6:00 AM ET" or "Every 2 hours, 7:30 AM to 7:30 PM ET" for a Spring cron expression (`second minute hour day month weekday`)
 * that runs every day at a fixed minute. Any other expression is returned as it is.
 */
export function describeCron(cron: string, timezone: string): string {
  const [second, minute, hour, ...dayFields] = cron.trim().split(/\s+/);
  const hours = HOURS.exec(hour);
  const everyDay = dayFields.length === 3 && dayFields.every((field) => field === '*' || field === '?');
  if (second !== '0' || !/^\d{1,2}$/.test(minute) || !hours || !everyDay) return cron;

  const [, from, to, step] = hours;
  const interval = Number(step ?? 1);
  const first = Number(from ?? 0);
  // A single hour ends where it starts, but `6/4` runs on until midnight
  const end = Number(to ?? (from && !step ? from : 23));
  const last = first + Math.floor((end - first) / interval) * interval;
  const tz = timezone === 'America/Toronto' ? 'ET' : timezone;

  if (first === last) return `Daily at ${formatTime(first, minute)} ${tz}`;
  const every = interval === 1 ? 'Every hour' : `Every ${interval} hours`;
  return `${every}, ${formatTime(first, minute)} to ${formatTime(last, minute)} ${tz}`;
}
