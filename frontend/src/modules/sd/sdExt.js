import { http, qs, send } from '../../api.js';

/** Api calls of the later sales functions (contracts, customer portal, quote costing, export compliance). */
export const sdExt = {
  costing: (material, customer, qty, grade, company) => http('GET', `/api/sd/quote-costing${qs({ material, customer, qty, grade, company })}`),
  runRecurring: (asOf) => send('POST', '/api/sd/contracts/recurring/run', { asOf }),
  contractStatus: (number) => http('GET', `/api/sd/contracts/${encodeURIComponent(number)}/status`),
};

const P = '/api/sd/portal';
/** The customer portal api (SD-009, CRM-007). */
export const custPortal = {
  me: () => http('GET', `${P}/me`),
  orders: () => http('GET', `${P}/orders`),
  order: (n) => http('GET', `${P}/orders/${encodeURIComponent(n)}`),
  account: () => http('GET', `${P}/account`),
  tickets: () => http('GET', `${P}/tickets`),
  ticket: (n) => http('GET', `${P}/tickets/${encodeURIComponent(n)}`),
  raise: (b) => send('POST', `${P}/tickets`, b),
  reply: (n, text) => send('POST', `${P}/tickets/${encodeURIComponent(n)}/reply`, { text }),
};
