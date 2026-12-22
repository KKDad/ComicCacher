import { describeCron } from './cron-description';

describe('describeCron', () => {
  it.each([
    ['0 0 6 * * ?', 'Daily at 6:00 AM ET'],
    ['0 30 12 * * ?', 'Daily at 12:30 PM ET'],
    ['0 5 0 * * *', 'Daily at 12:05 AM ET'],
    ['0 45 23 ? * *', 'Daily at 11:45 PM ET'],
    ['0 30 7-19/2 * * ?', 'Every 2 hours, 7:30 AM to 7:30 PM ET'],
    ['0 0 9-21/2 * * ?', 'Every 2 hours, 9:00 AM to 9:00 PM ET'],
    ['0 0 7-20/4 * * ?', 'Every 4 hours, 7:00 AM to 7:00 PM ET'],
    ['0 15 8-17 * * ?', 'Every hour, 8:15 AM to 5:15 PM ET'],
    ['0 0 * * * *', 'Every hour, 12:00 AM to 11:00 PM ET'],
    ['0 0 */6 * * ?', 'Every 6 hours, 12:00 AM to 6:00 PM ET'],
    ['0 0 6/4 * * ?', 'Every 4 hours, 6:00 AM to 10:00 PM ET'],
    ['0 0 7-8/2 * * ?', 'Daily at 7:00 AM ET'],
  ])('describes %s as %s', (cron, expected) => {
    expect(describeCron(cron, 'America/Toronto')).toBe(expected);
  });

  it.each([
    ['0 0 6,18 * * ?'],
    ['0 */15 * * * ?'],
    ['30 0 6 * * ?'],
    ['0 0 6 * * MON-FRI'],
    ['0 0 6 1 * ?'],
    ['0 0 6 * 1 ?'],
    ['0 6 * * *'],
    ['@daily'],
    ['-'],
  ])('returns %s, which it cannot describe, as it is', (cron) => {
    expect(describeCron(cron, 'America/Toronto')).toBe(cron);
  });

  it('names a timezone other than Toronto', () => {
    expect(describeCron('0 0 6 * * ?', 'UTC')).toBe('Daily at 6:00 AM UTC');
  });
});
