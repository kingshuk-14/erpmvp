import { send, http, qs } from '../../api.js';

/** Award hand-off to purchasing, price conditions and scheduling-agreement release (SRC-009, SRC-013). */
export const handoff = {
  award: (event) => send('POST', `/api/mm/awards/${encodeURIComponent(event)}/handoff`, {}),
  price: (f) => http('GET', `/api/mm/price-conditions/price${qs(f)}`),
  release: (contract, body) => send('POST', `/api/mm/agreements/${encodeURIComponent(contract)}/release`, body),
};
