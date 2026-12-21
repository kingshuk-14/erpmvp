import { http, send, qs } from '../api.js';

/** Gap wave 2 platform and HCM endpoints (documents, service accounts, emergency access, webhooks, inbound, legal hold, read log, HCM tools). */
const e = encodeURIComponent;
export const w2 = {
  // documents (PLATFORM-096)
  dmsStatus: () => http('GET', '/api/documents/dms/status'),
  folders: () => http('GET', '/api/documents/dms/folders'),
  createFolder: (b) => send('POST', '/api/documents/dms/folders', b),
  removeFolder: (path) => send('POST', `/api/documents/dms/folders/remove${qs({ path })}`, {}),
  documents: (folder, q) => http('GET', `/api/documents/dms/documents${qs({ folder, q })}`),
  upload: (b) => send('POST', '/api/documents/dms/documents', b),
  versions: (n) => http('GET', `/api/documents/dms/documents/${e(n)}/versions`),
  newVersion: (n, b) => send('POST', `/api/documents/dms/documents/${e(n)}/versions`, b),
  download: (n, version) => http('GET', `/api/documents/dms/documents/${e(n)}/download${qs({ version })}`),
  checkOut: (n) => send('POST', `/api/documents/dms/documents/${e(n)}/checkout`, {}),
  cancelCheckOut: (n) => send('POST', `/api/documents/dms/documents/${e(n)}/checkout/cancel`, {}),
  checkIn: (n, b) => send('POST', `/api/documents/dms/documents/${e(n)}/checkin`, b),
  removeDoc: (n) => send('DELETE', `/api/documents/dms/documents/${e(n)}`),
  attachments: (type, id) => http('GET', `/api/documents/attachments/${e(type)}/${e(id)}`),
  attach: (type, id, b) => send('POST', `/api/documents/attachments/${e(type)}/${e(id)}`, b),
  // service accounts and emergency access (iam)
  accounts: () => http('GET', '/api/iam/service-accounts'),
  createAccount: (b) => send('POST', '/api/iam/service-accounts', b),
  rotateAccount: (id) => send('POST', `/api/iam/service-accounts/${e(id)}/rotate`, {}),
  setAccountActive: (id, active) => send('POST', `/api/iam/service-accounts/${e(id)}/active`, { active }),
  grants: (status) => http('GET', `/api/iam/firefighter${qs({ status })}`),
  myGrants: () => http('GET', '/api/iam/firefighter/mine'),
  requestGrant: (b) => send('POST', '/api/iam/firefighter/request', b),
  grantAction: (id, action, body) => send('POST', `/api/iam/firefighter/${e(id)}/${action}`, body ?? {}),
  grantActivity: (id) => http('GET', `/api/iam/firefighter/${e(id)}/activity`),
  // events
  hooks: () => http('GET', '/api/events/webhooks'),
  createHook: (b) => send('POST', '/api/events/webhooks', b),
  setHookActive: (code, active) => send('POST', `/api/events/webhooks/${e(code)}/active`, { active }),
  testHook: (code) => send('POST', `/api/events/webhooks/${e(code)}/test`, {}),
  deliveries: (status, sub) => http('GET', `/api/events/webhooks/deliveries${qs({ status, sub })}`),
  requeue: (id) => send('POST', `/api/events/webhooks/deliveries/${e(id)}/requeue`, {}),
  inbound: (status, channel) => http('GET', `/api/events/inbound${qs({ status, channel })}`),
  reprocess: (id) => send('POST', `/api/events/inbound/messages/${e(id)}/reprocess`, {}),
  setAside: (id, note) => send('POST', `/api/events/inbound/messages/${e(id)}/set-aside`, { note }),
  // privacy
  holds: (status) => http('GET', `/api/privacy/holds${qs({ status })}`),
  placeHold: (b) => send('POST', '/api/privacy/holds', b),
  liftHold: (id) => send('POST', `/api/privacy/holds/${e(id)}/lift`, {}),
  readLog: (f) => http('GET', `/api/privacy/readlog${qs(f)}`),
  reviewRead: (id, ok, note) => send('POST', `/api/privacy/readlog/${e(id)}/review`, { ok, note }),
  approvalLink: (token) => http('GET', `/api/workflow/approval-links/${e(token)}`),
  makeApprovalLink: (request) => send('POST', '/api/workflow/approval-links', { request }),
  // hcm
  compa: (grade) => http('GET', `/api/hcm/w2/comparatio${qs({ grade })}`),
  perDiem: (f) => http('GET', `/api/hcm/w2/rates/perdiem${qs(f)}`),
  mileage: (f) => http('GET', `/api/hcm/w2/rates/mileage${qs(f)}`),
  duplicates: () => http('GET', '/api/hcm/w2/candidates/duplicates'),
  dsarExport: (employee) => http('GET', `/api/hcm/w2/dsar/${e(employee)}/export`),
  dsarErase: (employee, dsar) => send('POST', `/api/hcm/w2/dsar/${e(employee)}/erase`, { dsar }),
  hcmAccessLog: (actor) => http('GET', `/api/hcm/w2/accesslog${qs({ actor })}`),
  offerLink: (offer) => send('POST', `/api/hcm/w2/offers/${e(offer)}/link`, {}),
};
