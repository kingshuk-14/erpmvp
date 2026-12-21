import { http, send, qs } from '../api.js';

export const auth = {
  mode: () => http('GET', '/api/auth/mode'),
  login: (username, password) => http('POST', '/api/auth/login', { username, password }),
  me: () => http('GET', '/api/auth/me'),
  logout: () => http('POST', '/api/auth/logout', {}),
  mfaEnrol: (mfaToken) => http('POST', '/api/auth/mfa/enrol', { mfaToken }),
  mfaConfirm: (mfaToken, code) => http('POST', '/api/auth/mfa/enrol/confirm', { mfaToken, code }),
  mfaVerify: (mfaToken, code, recoveryCode) => http('POST', '/api/auth/mfa/verify', { mfaToken, code, recoveryCode }),
  mfaStatus: () => http('GET', '/api/auth/mfa/status'),
  newRecoveryCodes: (code) => http('POST', '/api/auth/mfa/recovery-codes', { code }),
  changePassword: (currentPassword, newPassword) => send('POST', '/api/auth/password', { currentPassword, newPassword }),
};

export const platform = {
  modules: () => http('GET', '/api/platform/modules'),
  parkedModules: () => http('GET', '/api/platform/parked-modules'),
};

export const iam = {
  users: () => http('GET', '/api/iam/users'),
  createUser: (u) => send('POST', '/api/iam/users', u),
  updateUser: (id, u) => send('PUT', `/api/iam/users/${encodeURIComponent(id)}`, u),
  resetPassword: (id, password) => send('POST', `/api/iam/users/${encodeURIComponent(id)}/password`, { password }),
  roles: () => http('GET', '/api/iam/roles'),
  createRole: (r) => send('POST', '/api/iam/roles', r),
  setRolePermissions: (code, permissions) => send('PUT', `/api/iam/roles/${encodeURIComponent(code)}/permissions`, { permissions }),
  permissions: () => http('GET', '/api/iam/permissions'),
  resetMfa: (id) => send('POST', `/api/iam/users/${encodeURIComponent(id)}/mfa/reset`, {}),
  securityPolicy: () => http('GET', '/api/iam/security-policy'),
  saveSecurityPolicy: (values) => send('PUT', '/api/iam/security-policy', { values }),
};

export const org = {
  units: (type) => http('GET', `/api/org/units${qs({ type })}`),
  create: (u) => send('POST', '/api/org/units', u),
  update: (type, key, u) => send('PUT', `/api/org/units/${encodeURIComponent(type)}/${encodeURIComponent(key)}`, u),
};

export const numbering = {
  ranges: () => http('GET', '/api/numbering/ranges'),
  create: (r) => send('POST', '/api/numbering/ranges', r),
  update: (id, r) => send('PUT', `/api/numbering/ranges/${id}`, r),
};

export const masterdata = {
  currencies: () => http('GET', '/api/masterdata/currencies'),
  uoms: () => http('GET', '/api/masterdata/uoms'),
  rates: (from, to) => http('GET', `/api/masterdata/exchange-rates${qs({ from, to, limit: 200 })}`),
  createRate: (r) => send('POST', '/api/masterdata/exchange-rates', r),
  partners: (q, role) => http('GET', `/api/masterdata/business-partners${qs({ q, role, limit: 200 })}`),
  taxIdCheck: (value, country) => http('GET', `/api/masterdata/tax-id-check?value=${encodeURIComponent(value)}${country ? `&country=${encodeURIComponent(country)}` : ''}`),
  createPartner: (p) => send('POST', '/api/masterdata/business-partners', p),
  updatePartner: (n, p) => send('PUT', `/api/masterdata/business-partners/${encodeURIComponent(n)}`, p),
  materials: (q) => http('GET', `/api/masterdata/materials${qs({ q, limit: 200 })}`),
  createMaterial: (m) => send('POST', '/api/masterdata/materials', m),
};

export const ai = {
  tools: () => http('GET', '/api/ai/tools'),
  chat: (message) => http('POST', '/api/ai/chat', { message }),
};

export const aiAdmin = {
  settings: () => http('GET', '/api/ai/settings'),
  saveProvider: (id, p) => send('PUT', `/api/ai/settings/providers/${encodeURIComponent(id)}`, p),
  setEnabled: (id, enabled) => send('POST', `/api/ai/settings/providers/${encodeURIComponent(id)}/enabled`, { enabled }),
  setRoute: (useCase, providerId) => send('PUT', `/api/ai/settings/routes/${encodeURIComponent(useCase)}`, { providerId }),
  saveRules: (rules) => send('PUT', '/api/ai/settings/redaction', { rules }),
  usage: (limit = 100) => http('GET', `/api/ai/settings/usage${qs({ limit })}`),
};
