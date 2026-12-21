import { describe, expect, it } from 'vitest';
import { delegationState, validateDelegation } from '../delegationLogic.js';

describe('delegation logic', () => {
  it('asks for the substitute and ordered dates', () => {
    expect(validateDelegation({ delegate: '', fromDate: '2026-12-10', toDate: '2026-12-12' })).toEqual(['Name the substitute.']);
    expect(validateDelegation({ delegate: 'ben', fromDate: '2026-12-12', toDate: '2026-12-10' })).toEqual(['The last day must not be before the first day.']);
    expect(validateDelegation({ delegate: 'ben', fromDate: '2026-12-10', toDate: '2026-12-12', docType: 'leave' })).toHaveLength(1);
    expect(validateDelegation({ delegate: 'ben', fromDate: '2026-12-10', toDate: '2026-12-12', docType: 'hcm.LEAVEREQUEST' })).toEqual([]);
  });
  it('words the state of a delegation', () => {
    const d = (status, fromDate, toDate) => ({ status, data: { fromDate, toDate } });
    expect(delegationState(d('INACTIVE', '2026-12-01', '2026-12-31'), '2026-12-09')).toBe('Revoked');
    expect(delegationState(d('ACTIVE', '2026-12-01', '2026-12-05'), '2026-12-09')).toBe('Expired');
    expect(delegationState(d('ACTIVE', '2026-12-10', '2026-12-12'), '2026-12-09')).toBe('Planned');
    expect(delegationState(d('ACTIVE', '2026-12-01', '2026-12-31'), '2026-12-09')).toBe('Active');
  });
});
