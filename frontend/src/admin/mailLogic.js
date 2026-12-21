// Pure helpers of the mail delivery log page (unit-tested without a browser).

export const STATUS_TONE = { SENT: 'success', FAILED: 'error', SUPPRESSED: 'warning' };

export const DOC_TYPE_LABEL = { PURCHASE_ORDER: 'Purchase order', OFFER: 'Offer letter', HR_NOTICE: 'HR notice', ALERT: 'Alert' };

/** What a person can do with a delivery row: only a failed or suppressed message whose text is still kept and that policy did not refuse can be retried. */
export function canRetry(row) { return row.status !== 'SENT' && row.retryable === true && row.bodyRetained === true; }

/** One sentence that says what the row means, so a failure is never just a red chip. */
export function explain(row) {
  if (row.status === 'SENT') return `Handed to the mail provider${row.providerMessageId ? ` (id ${row.providerMessageId})` : ''}. The document may be shown as sent.`;
  if (row.status === 'FAILED') return `Not sent: ${row.reason || 'the provider did not accept the message'}. The document is NOT marked as sent.${canRetry(row) ? ' You can retry it.' : ''}`;
  return `Not sent (suppressed): ${row.reason || 'refused by policy'}. The document is NOT marked as sent.${canRetry(row) ? ' Fix the cause and retry.' : row.retryable && !row.bodyRetained ? ' The message text is no longer kept; send it again from the document.' : ' Send it again from the document after correcting the cause.'}`;
}

/** Summary line of the channel state. */
export function statusLine(s) {
  if (!s) return '';
  if (!s.enabled) return 'The e-mail channel is switched off (mail.enabled). Nothing is sent; documents that need e-mail show "not transmitted".';
  return `On, transport ${s.transport}. ${s.sentToday} of ${s.dailyCap} messages sent today. Message text is kept ${s.retentionDays} days.`;
}

export const isEmail = (s) => /^[^\s@<>,;"]+@[^\s@<>,;"]+\.[A-Za-z]{2,}$/.test((s ?? '').trim());
