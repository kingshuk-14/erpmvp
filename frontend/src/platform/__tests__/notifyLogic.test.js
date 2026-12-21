import { describe, expect, it } from 'vitest';
import { relatedLink, unreadBadge } from '../notifyLogic.js';

describe('notify logic', () => {
  it('links HCM documents only', () => {
    expect(relatedLink({ relatedKind: 'LEAVE', relatedNumber: 'LR-1' })).toBe('/hcm/leave/LR-1');
    expect(relatedLink({ relatedKind: 'PO', relatedNumber: 'PO-1' })).toBeNull();
    expect(relatedLink({})).toBeNull();
  });
  it('caps the unread badge', () => {
    expect(unreadBadge(0)).toBe('');
    expect(unreadBadge(7)).toBe('7');
    expect(unreadBadge(250)).toBe('99+');
  });
});

import { POLL_MS as POLL, arrivalMessage as msg, arrivals as arr } from '../notifyLogic.js';
describe('bell polling (PLATFORM-117)', () => {
  it('counts arrivals only when the unread count grows', () => {
    expect(arr(null, 3)).toBe(0);
    expect(arr(2, 5)).toBe(3);
    expect(arr(5, 2)).toBe(0);
    expect(arr(2, 2)).toBe(0);
  });
  it('words the toast and polls once a minute', () => {
    expect(msg(1)).toBe('You have 1 new notification.');
    expect(msg(3)).toBe('You have 3 new notifications.');
    expect(POLL).toBe(60000);
  });
});
