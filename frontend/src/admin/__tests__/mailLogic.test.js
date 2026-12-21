import { describe, expect, it } from 'vitest';
import { STATUS_TONE, canRetry, explain, isEmail, statusLine } from '../mailLogic.js';

const row = (o) => ({ id: 1, status: 'FAILED', reason: 'The mail server answered 451 at message: try again later', retryable: true, bodyRetained: true, providerMessageId: '', ...o });

describe('mail delivery log logic', () => {
  it('only a failed or suppressed message whose text is kept and that policy did not refuse can be retried', () => {
    expect(canRetry(row())).toBe(true);
    expect(canRetry(row({ status: 'SUPPRESSED' }))).toBe(true);
    expect(canRetry(row({ status: 'SENT' }))).toBe(false);
    expect(canRetry(row({ retryable: false }))).toBe(false);
    expect(canRetry(row({ bodyRetained: false }))).toBe(false);
  });
  it('says in words that a failure does not mark the document as sent', () => {
    expect(explain(row())).toMatch(/NOT marked as sent/);
    expect(explain(row())).toMatch(/451/);
    expect(explain(row())).toMatch(/retry/i);
    expect(explain(row({ status: 'SENT', providerMessageId: 'QID1' }))).toMatch(/QID1/);
    expect(explain(row({ status: 'SUPPRESSED', retryable: false, reason: 'Unattended mail may only go to addresses in mail.internal_domains' }))).toMatch(/again from the document/);
    expect(explain(row({ status: 'SUPPRESSED', bodyRetained: false }))).toMatch(/no longer kept/);
  });
  it('maps every outcome to a tone and describes the channel', () => {
    expect(STATUS_TONE).toEqual({ SENT: 'success', FAILED: 'error', SUPPRESSED: 'warning' });
    expect(statusLine({ enabled: false })).toMatch(/switched off/);
    expect(statusLine({ enabled: true, transport: 'SMTP', sentToday: 3, dailyCap: 500, retentionDays: 30 })).toBe('On, transport SMTP. 3 of 500 messages sent today. Message text is kept 30 days.');
    expect(statusLine(null)).toBe('');
  });
  it('validates a test recipient', () => {
    expect(isEmail('a@b.co')).toBe(true);
    expect(isEmail('a b@c.com')).toBe(false);
    expect(isEmail('a@b.com, c@d.com')).toBe(false);
    expect(isEmail('')).toBe(false);
  });
});
