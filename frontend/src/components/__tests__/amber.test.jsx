import { describe, expect, it } from 'vitest';
import { renderToStaticMarkup } from 'react-dom/server';
import { AmberState, ParkedBanner, amberOf, approvalIds, reasonOf } from '../amber.jsx';

describe('amber states (WP-16)', () => {
  it('recognises only the three states, at the start of the value', () => {
    expect(amberOf('NOT_CONFIGURED')).toBe('NOT_CONFIGURED');
    expect(amberOf('NOT_TRANSMITTED (JOB_BOARD recorded as outbound requests; A-22)')).toBe('NOT_TRANSMITTED');
    expect(amberOf('NO_ADAPTER: no adapter is installed')).toBe('NO_ADAPTER');
    expect(amberOf('SENT')).toBeNull();
    expect(amberOf('The request is NOT_CONFIGURED')).toBeNull();
    expect(amberOf(42)).toBeNull();
    expect(amberOf(undefined)).toBeNull();
  });

  it('takes approval ids from the text, once each', () => {
    expect(approvalIds('missing approval A-17 (also A-03, A-700). A-17 again')).toEqual(['A-17', 'A-03', 'A-700']);
    expect(approvalIds('no id here')).toEqual([]);
    expect(approvalIds(null)).toEqual([]);
  });

  it('strips the state name and wrapping brackets from the reason', () => {
    expect(reasonOf('NOT_TRANSMITTED (nothing is sent; A-22)')).toBe('nothing is sent; A-22');
    expect(reasonOf('NOT_CONFIGURED: no service; missing approval A-17')).toBe('no service; missing approval A-17');
  });

  it('snapshot: e-invoice NOT_CONFIGURED with the A-17 reference', () => {
    expect(renderToStaticMarkup(<AmberState state="NOT_CONFIGURED" reason="no external service is connected for EINVOICE; missing approval A-17 (also A-03, A-700). Recorded only, no reference number exists." />)).toMatchInlineSnapshot(
      `"<span class="amber-state" role="status" data-state="NOT_CONFIGURED"><span class="badge orange" title="NOT_CONFIGURED">Not configured</span><span class="amber-reason">no external service is connected for EINVOICE; missing approval A-17 (also A-03, A-700). Recorded only, no reference number exists.</span><span class="amber-approval">Missing approval: A-17, A-03, A-700</span></span>"`);
  });

  it('snapshot: NO_ADAPTER and NOT_TRANSMITTED say why, never an empty cell', () => {
    expect(renderToStaticMarkup(<AmberState state="NO_ADAPTER" reason="no alert channel adapter (A-504)" />)).toMatchInlineSnapshot(
      `"<span class="amber-state" role="status" data-state="NO_ADAPTER"><span class="badge orange" title="NO_ADAPTER">No adapter installed</span><span class="amber-reason">no alert channel adapter (A-504)</span><span class="amber-approval">Missing approval: A-504</span></span>"`);
    expect(renderToStaticMarkup(<AmberState state="NOT_TRANSMITTED" reason="" />)).toMatchInlineSnapshot(
      `"<span class="amber-state" role="status" data-state="NOT_TRANSMITTED"><span class="badge orange" title="NOT_TRANSMITTED">Not transmitted</span><span class="amber-reason">No reason was recorded.</span><span class="amber-approval">Missing approval: none recorded</span></span>"`);
  });

  it('snapshot: parked-module banner', () => {
    expect(renderToStaticMarkup(<ParkedBanner message="Not part of your pilot — schema retained, no support" />)).toMatchInlineSnapshot(
      `"<div class="alert amber" role="note" data-testid="parked-banner"><strong>Not part of your pilot — schema retained, no support</strong></div>"`);
  });
});
