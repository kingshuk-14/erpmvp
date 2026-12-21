import { describe, expect, it } from 'vitest';
import { canAct, reviewLabel, reviewTone } from '../invoiceReview.js';

const all = () => true;
const none = () => false;

describe('invoice review helpers', () => {
  it('labels and tones a row from its match', () => {
    expect(reviewLabel({ status: 'DRAFT', clean: true })).toBe('Draft, matches');
    expect(reviewLabel({ status: 'DRAFT', clean: false })).toBe('Draft, differences');
    expect(reviewLabel({ status: 'BLOCKED', clean: false })).toBe('Blocked');
    expect(reviewLabel({ status: 'DRAFT', error: 'x' })).toBe('Cannot be matched');
    expect(reviewTone({ status: 'DRAFT', error: 'x' })).toBe('error');
    expect(reviewTone({ status: 'DRAFT', clean: true })).toBe('success');
    expect(reviewTone({ status: 'BLOCKED' })).toBe('warning');
  });
  it('offers only the actions the status and permission allow', () => {
    const clean = { status: 'DRAFT', clean: true };
    const diff = { status: 'DRAFT', clean: false };
    const blocked = { status: 'BLOCKED', clean: false };
    expect(canAct(clean, 'post', all)).toBe(true);
    expect(canAct(clean, 'park', all)).toBe(false);
    expect(canAct(diff, 'park', all)).toBe(true);
    expect(canAct(diff, 'post', all)).toBe(false);
    expect(canAct(blocked, 'release', all)).toBe(true);
    expect(canAct(blocked, 'reject', all)).toBe(true);
    expect(canAct(blocked, 'release', none)).toBe(false);
    expect(canAct({ status: 'DRAFT', error: 'x' }, 'post', all)).toBe(false);
  });
});
