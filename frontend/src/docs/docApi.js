import { http, send, qs } from '../api.js';

export const records = {
  meta: (module) => http('GET', `/api/records/meta/${encodeURIComponent(module)}`),
  lookup: (module, kind) => http('GET', `/api/records/lookup/${encodeURIComponent(module)}/${encodeURIComponent(kind)}`),
};

/** Document API of one module: base is the module's generic document path, for example '/api/mm/docs'. */
export const docs = (base) => ({
  list: (kind, { company, status, q } = {}) => http('GET', `${base}/${kind}${qs({ company, status, q })}`),
  get: (kind, number) => http('GET', `${base}/${kind}/${encodeURIComponent(number)}`),
  create: (kind, body) => send('POST', `${base}/${kind}`, body),
  update: (kind, number, body) => send('PUT', `${base}/${kind}/${encodeURIComponent(number)}`, body),
  act: (kind, number, action, params) => send('POST', `${base}/${kind}/${encodeURIComponent(number)}/actions/${action}`, { params: params ?? {} }),
});

export const BASES = { fi: '/api/finance/docs', mm: '/api/mm/docs', wm: '/api/wm/docs', src: '/api/src/docs', sd: '/api/sd/docs', crm: '/api/crm/docs', plm: '/api/plm/docs', pp: '/api/pp/docs', qm: '/api/qm/docs', co: '/api/co/docs', pm: '/api/pm/docs', ps: '/api/ps/docs', hcm: '/api/hcm/docs', privacy: '/api/privacy/docs', ops: '/api/privacy/docs' };

export const mm = {
  poPdf: (po) => http('GET', `/api/mm/orders/${encodeURIComponent(po)}/po.pdf`),
  poStatus: (po) => http('GET', `/api/mm/orders/${encodeURIComponent(po)}/po-status`),
  poSend: (po) => send('POST', `/api/mm/orders/${encodeURIComponent(po)}/send`),
  grir: (f) => http('GET', `/api/mm/grir${qs(f)}`),
  stock: (material, plant) => http('GET', `/api/mm/stock${qs({ material, plant })}`),
  matdocs: (material, plant, limit) => http('GET', `/api/mm/matdocs${qs({ material, plant, limit })}`),
  match: (invoice) => http('GET', `/api/mm/invoices/${encodeURIComponent(invoice)}/match`),
  invoiceReview: (company) => http('GET', `/api/mm/invoice-review${qs({ company })}`),
  fromRequisition: (b) => send('POST', '/api/mm/orders/from-requisition', b),
  contractConsumption: (n) => http('GET', `/api/mm/contracts/${encodeURIComponent(n)}/consumption`),
  releaseSchedule: (n) => send('POST', `/api/mm/schedules/${encodeURIComponent(n)}/release`, {}),
  fromContract: (b) => send('POST', '/api/mm/orders/from-contract', b),
  fromAward: (b) => send('POST', '/api/mm/orders/from-award', b),
  receiptFromOrder: (b) => send('POST', '/api/mm/receipts/from-order', b),
  invoiceFromOrder: (b) => send('POST', '/api/mm/invoices/from-order', b),
  reorder: (plant) => http('GET', `/api/mm/reorder${qs({ plant })}`),
  reorderRequisitions: (b) => send('POST', '/api/mm/reorder/requisitions', b),
  ageing: (plant) => http('GET', `/api/mm/ageing${qs({ plant })}`),
  expiry: (plant, days) => http('GET', `/api/mm/expiry${qs({ plant, days })}`),
  batches: (material, plant) => http('GET', `/api/mm/batches${qs({ material, plant })}`),
  serials: (material, status) => http('GET', `/api/mm/serials${qs({ material, status })}`),
  trace: (material, batch, serial) => http('GET', `/api/mm/trace${qs({ material, batch, serial })}`),
  openReservations: (plant, material) => http('GET', `/api/mm/reservations/open${qs({ plant, material })}`),
};

export const wm = {
  kitStatus: (order) => http('GET', `/api/wm/kits/${encodeURIComponent(order)}`),
  kitWave: (order) => send('POST', `/api/wm/kits/${encodeURIComponent(order)}/wave`, {}),
  binStock: (plant, storageLocation, material) => http('GET', `/api/wm/bin-stock${qs({ plant, storageLocation, material })}`),
  putawayPlan: (plant, storageLocation, material, qty) => http('GET', `/api/wm/putaway-plan${qs({ plant, storageLocation, material, qty })}`),
  putaway: (plant, storageLocation, material, qty) => http('GET', `/api/wm/putaway-suggestion${qs({ plant, storageLocation, material, qty })}`),
  pickPlan: (b) => send('POST', '/api/wm/pick-plan', b),
  pick: (b) => send('POST', '/api/wm/pick', b),
  resolve: (code) => http('GET', `/api/wm/ops/resolve${qs({ code })}`),
  scans: (session, events) => send('POST', `/api/wm/ops/sessions/${encodeURIComponent(session)}/scans`, { events }),
  rfidRead: (b) => send('POST', '/api/wm/ops/rfid/read', b),
  countDue: (plant, storageLocation) => http('GET', `/api/wm/ops/count-due${qs({ plant, storageLocation })}`),
  slotting: (plant, storageLocation) => http('GET', `/api/wm/ops/slotting${qs({ plant, storageLocation })}`),
  visibility: (plant, storageLocation, material) => http('GET', `/api/wm/ops/visibility${qs({ plant, storageLocation, material })}`),
  replenishment: (plant, storageLocation) => http('GET', `/api/wm/ops/replenishment${qs({ plant, storageLocation })}`),
  refill: (b) => send('POST', '/api/wm/ops/replenishment/tasks', b),
  slottingExecute: (b) => send('POST', '/api/wm/ops/slotting/execute', b),
  crossDockCandidates: (plant, storageLocation) => http('GET', `/api/wm/ops/crossdock/candidates${qs({ plant, storageLocation })}`),
  crossDockDwell: (plant, storageLocation) => http('GET', `/api/wm/ops/crossdock/dwell${qs({ plant, storageLocation })}`),
  requisitionPreview: (plant, storageLocation) => http('GET', `/api/wm/ops/replenishment/requisition${qs({ plant, storageLocation })}`),
  requisition: (b) => send('POST', '/api/wm/ops/replenishment/requisition', b),
};

export const src = {
  comparison: (rfq) => http('GET', `/api/src/rfq/${encodeURIComponent(rfq)}/comparison`),
  comparisonExport: (rfq) => http('GET', `/api/src/rfq/${encodeURIComponent(rfq)}/comparison/export`),
  evaluation: (rfq) => http('GET', `/api/src/rfq/${encodeURIComponent(rfq)}/evaluation`),
  enterScores: (response, scores) => send('POST', `/api/src/responses/${encodeURIComponent(response)}/scores`, { scores }),
  followUp: (rfq, b) => send('POST', `/api/src/rfq/${encodeURIComponent(rfq)}/follow-up`, b),
  checklist: (registration) => http('GET', `/api/src/registrations/${encodeURIComponent(registration)}/checklist`),
  onboardingSweep: () => send('POST', '/api/src/onboarding/sweep', {}),
  auctionLive: (n) => http('GET', `/api/src/auctions/${encodeURIComponent(n)}/live`),
  expiring: (days) => http('GET', `/api/src/contracts/expiring${qs({ days })}`),
  contractSweep: () => send('POST', '/api/src/contracts/sweep', {}),
  runScorecards: (b) => send('POST', `/api/src/scorecards/run${qs(b)}`, {}),
  refreshRisk: () => send('POST', '/api/src/risk/refresh', {}),
  riskOverview: () => http('GET', '/api/src/risk/overview'),
  spend: (f) => http('GET', `/api/src/analytics/spend${qs(f)}`),
  compliance: (f) => http('GET', `/api/src/analytics/compliance${qs(f)}`),
  scan: (f) => send('POST', `/api/src/analytics/scan${qs(f)}`, {}),
  savings: () => http('GET', '/api/src/analytics/savings'),
  esg: (f) => http('GET', `/api/src/analytics/esg${qs(f)}`),
  supplier360: (vendor) => http('GET', `/api/src/suppliers/${encodeURIComponent(vendor)}/360`),
  shortlist: (f) => http('GET', `/api/src/shortlist${qs(f)}`),
  benchmark: (material, offered) => http('GET', `/api/src/benchmark${qs({ material, offered })}`),
  shouldCost: (f) => http('GET', `/api/src/should-cost${qs(f)}`),
};

/** Supplier portal: every call is scoped to the signed-in supplier's own vendor by the server. */
export const portal = {
  me: () => http('GET', '/api/src/portal/me'),
  events: () => http('GET', '/api/src/portal/events'),
  event: (n) => http('GET', `/api/src/portal/events/${encodeURIComponent(n)}`),
  bid: (n, b) => send('POST', `/api/src/portal/events/${encodeURIComponent(n)}/bid`, b),
  withdraw: (n) => send('POST', `/api/src/portal/events/${encodeURIComponent(n)}/bid/withdraw`, {}),
  answers: (n, b) => send('POST', `/api/src/portal/events/${encodeURIComponent(n)}/answers`, b),
  auctions: () => http('GET', '/api/src/portal/auctions'),
  auction: (n) => http('GET', `/api/src/portal/auctions/${encodeURIComponent(n)}`),
  auctionBid: (n, price) => send('POST', `/api/src/portal/auctions/${encodeURIComponent(n)}/bid`, { price }),
  orders: () => http('GET', '/api/src/portal/orders'),
  order: (po) => http('GET', `/api/src/portal/orders/${encodeURIComponent(po)}`),
  acknowledge: (po, b) => send('POST', `/api/src/portal/orders/${encodeURIComponent(po)}/acknowledge`, b),
  ship: (po, b) => send('POST', `/api/src/portal/orders/${encodeURIComponent(po)}/shipments`, b),
  invoice: (po, b) => send('POST', `/api/src/portal/orders/${encodeURIComponent(po)}/invoices`, b),
  scorecard: () => http('GET', '/api/src/portal/scorecard'),
  bidFiles: (n) => http('GET', `/api/src/w4/portal/events/${encodeURIComponent(n)}/bid/files`),
  uploadBidFile: (n, b) => send('POST', `/api/src/w4/portal/events/${encodeURIComponent(n)}/bid/files`, b),
  supplierChanges: () => http('GET', '/api/src/w4/portal/supplier-changes'),
  raiseSupplierChange: (b) => send('POST', '/api/src/w4/portal/supplier-changes', b),
  queries: () => http('GET', '/api/src/portal/queries'),
  raise: (b) => send('POST', '/api/src/portal/queries', b),
  reply: (n, text) => send('POST', `/api/src/portal/queries/${encodeURIComponent(n)}/reply`, { text }),
  registration: () => http('GET', '/api/src/portal/registration'),
  addDocument: (b) => send('POST', '/api/src/portal/registration/documents', b),
};

export const fiPacks = {
  list: (company) => http('GET', `/api/finance/packs${qs({ company })}`),
  run: (code, company, from, to) => http('GET', `/api/finance/packs/${encodeURIComponent(code)}/run${qs({ company, from, to })}`),
  exportCsv: (code, company, from, to) => http('GET', `/api/finance/packs/${encodeURIComponent(code)}/export${qs({ company, from, to })}`),
};

export const fiRecon = {
  run: (company, from, to) => http('GET', `/api/finance/statements/ledger-reconciliation${qs({ company, from, to })}`),
  exportCsv: (company, from, to) => http('GET', `/api/finance/statements/ledger-reconciliation/export${qs({ company, from, to })}`),
};

export const fiPay = {
  review: (number) => http('GET', `/api/finance/payment-runs/${encodeURIComponent(number)}/review`),
};

export const fiAssets = {
  register: (company, status) => http('GET', `/api/finance/assets/register${qs({ company, status })}`),
  preview: (company, period) => http('GET', `/api/finance/assets/depreciation-preview${qs({ company, period })}`),
};

export const workflow = {
  inbox: () => http('GET', '/api/workflow/inbox'),
  requests: (status) => http('GET', `/api/workflow/requests${qs({ status })}`),
  approve: (number, comment) => send('POST', `/api/workflow/requests/${encodeURIComponent(number)}/approve`, { comment }),
  reject: (number, comment) => send('POST', `/api/workflow/requests/${encodeURIComponent(number)}/reject`, { comment }),
  chains: () => http('GET', '/api/workflow/chains'),
  createChain: (c) => send('POST', '/api/workflow/chains', c),
  updateChain: (n, c) => send('PUT', `/api/workflow/chains/${encodeURIComponent(n)}`, c),
  delegations: () => http('GET', '/api/workflow/delegations'),
  createDelegation: (d) => send('POST', '/api/workflow/delegations', d),
  revokeDelegation: (n) => send('POST', `/api/workflow/delegations/${encodeURIComponent(n)}/revoke`, {}),
  runEscalation: () => send('POST', '/api/workflow/escalation/run', {}),
};

export const notify = {
  count: () => http('GET', '/api/notify/mine/count'),
  mine: (unread) => http('GET', `/api/notify/mine${qs({ unread })}`),
  read: (id) => send('POST', `/api/notify/mine/${encodeURIComponent(id)}/read`, {}),
  readAll: () => send('POST', '/api/notify/mine/read-all', {}),
};

export const sod = {
  rules: () => http('GET', '/api/iam/sod/rules'),
  create: (r) => send('POST', '/api/iam/sod/rules', r),
  setActive: (code, active) => send('PUT', `/api/iam/sod/rules/${encodeURIComponent(code)}`, { active }),
  violations: () => http('GET', '/api/iam/sod/violations'),
};

export const configItems = {
  keys: () => http('GET', '/api/config/keys'),
  history: (key, scope) => http('GET', `/api/config/history${qs({ key, scope })}`),
  draft: (b) => send('POST', '/api/config/drafts', b),
  discard: (b) => send('POST', '/api/config/drafts/discard', b),
  activate: (b) => send('POST', '/api/config/activate', b),
};

export const audit = {
  events: (f) => http('GET', `/api/audit/events${qs(f)}`),
};

export const importer = {
  run: (entity, csv, dryRun) => send('POST', '/api/masterdata/import', { entity, csv, dryRun }),
};

export const reference = {
  kinds: () => http('GET', '/api/config/reference/kinds'),
  list: (module, kind) => http('GET', `/api/config/reference/${module}/${kind}`),
  create: (module, kind, body) => send('POST', `/api/config/reference/${module}/${kind}`, body),
  update: (module, kind, code, body) => send('PUT', `/api/config/reference/${module}/${kind}/${encodeURIComponent(code)}`, body),
};

export const sd = {
  outputStatus: (kind, n) => http('GET', `/api/sd/output/${encodeURIComponent(kind)}/${encodeURIComponent(n)}`),
  outputPdf: (kind, n) => http('GET', `/api/sd/output/${encodeURIComponent(kind)}/${encodeURIComponent(n)}/pdf`),
  outputSend: (kind, n, to) => send('POST', `/api/sd/output/${encodeURIComponent(kind)}/${encodeURIComponent(n)}/send`, { to }),
  approvalCheck: (kind, n) => http('GET', `/api/sd/approval-check/${encodeURIComponent(kind)}/${encodeURIComponent(n)}`),
  atp: (material, plant, qty, requestedDate) => http('GET', `/api/sd/atp${qs({ material, plant, qty, requestedDate })}`),
  orderFromQuotation: (b) => send('POST', '/api/sd/orders/from-quotation', b),
  deliveryFromOrder: (b) => send('POST', '/api/sd/deliveries/from-order', b),
  billingFromDelivery: (b) => send('POST', '/api/sd/billings/from-delivery', b),
  creditMemoFromReturn: (b) => send('POST', '/api/sd/credit-memos/from-return', b),
  invoicePdf: (billing) => http('GET', `/api/sd/billings/${encodeURIComponent(billing)}/invoice.pdf`),
  invoiceStatus: (billing) => http('GET', `/api/sd/billings/${encodeURIComponent(billing)}/invoice-status`),
  paymentStatus: (billing) => http('GET', `/api/sd/billings/${encodeURIComponent(billing)}/payment-status`),
  simulate: (material, customer, qty, date) => http('GET', `/api/sd/pricing/simulate${qs({ material, customer, qty, date })}`),
  credit: (customer, company) => http('GET', `/api/sd/credit/${encodeURIComponent(customer)}${qs({ company })}`),
  openOrders: () => http('GET', '/api/sd/open-orders'),
};

export const fiAr = {
  suggestions: (company, customer, amount, reference) => http('GET', `/api/finance/ar/cash-suggestions${qs({ company, customer, amount, reference })}`),
  statement: (company, customer, from, to) => http('GET', `/api/finance/ar/statement${qs({ company, customer, from, to })}`),
};

export const fiAging = {
  report: (company, type, asOf, buckets) => http('GET', `/api/finance/aging${qs({ company, type, asOf, buckets })}`),
};

export const fiBank = {
  position: (company) => http('GET', `/api/finance/bank/position${qs({ company })}`),
};

export const fiClose = {
  analytics: (company) => http('GET', `/api/finance/close/analytics${qs({ company })}`),
};

export const crm = {
  workload: () => http('GET', '/api/crm/tickets/workload'),
  slaSweep: () => send('POST', '/api/crm/tickets/sla-sweep', {}),
  quotePdf: (n) => send('GET', `/api/crm/b1/quotes/${encodeURIComponent(n)}/quote.pdf`),
  quoteEmail: (n, to) => send('POST', `/api/crm/w1/quotes/${encodeURIComponent(n)}/email${to ? `?to=${encodeURIComponent(to)}` : ''}`),
  quoteHandoff: (n, body) => send('POST', `/api/crm/quotes/${encodeURIComponent(n)}/handoff`, body),
  renewals: () => http('GET', '/api/crm/renewals'),
  runRenewals: (stage) => send('POST', '/api/crm/renewals/run', { stage }),
  massUpdate: (body) => send('POST', '/api/crm/records/mass-update', body),
  convert: (b) => send('POST', '/api/crm/leads/convert', b),
  rescore: (lead) => send('POST', `/api/crm/leads/${encodeURIComponent(lead)}/rescore`, {}),
  handoff: (b) => send('POST', '/api/crm/opportunities/handoff', b),
  forecast: () => http('GET', '/api/crm/forecast'),
  attainment: (from, to) => http('GET', `/api/crm/forecast/attainment${qs({ from, to })}`),
  sla: () => http('GET', '/api/crm/tickets/sla'),
  accountGroup: (c, company) => http('GET', `/api/crm/customers/${encodeURIComponent(c)}/group${qs({ company })}`),
  churnRisk: (c, company) => http('GET', `/api/crm/customers/${encodeURIComponent(c)}/churn-risk${qs({ company })}`),
  attribution: (n, model) => http('GET', `/api/crm/campaigns/${encodeURIComponent(n)}/attribution${qs({ model })}`),
  channels: (model) => http('GET', `/api/crm/campaigns/channels${qs({ model })}`),
  campaignResponse: (n) => http('GET', `/api/crm/campaigns/${encodeURIComponent(n)}/response`),
  customer360: (customer, company) => http('GET', `/api/crm/customers/${encodeURIComponent(customer)}/360${qs({ company })}`),
};

export const plm = {
  implement: (change) => send('POST', `/api/plm/changes/${encodeURIComponent(change)}/implement`, {}),
  convertRequest: (n) => send('POST', `/api/plm/changereq/${encodeURIComponent(n)}/convert`, {}),
  effectivity: (f) => http('GET', `/api/plm/effectivity${qs(f)}`),
  compareBaseline: (n, against) => http('GET', `/api/plm/baselines/${encodeURIComponent(n)}/compare${qs({ against })}`),
  familyOptions: (n) => http('GET', `/api/plm/families/${encodeURIComponent(n)}/options`),
  resolveFamily: (n, b) => send('POST', `/api/plm/families/${encodeURIComponent(n)}/resolve`, b),
  variantBom: (n, b) => send('POST', `/api/plm/families/${encodeURIComponent(n)}/variant-bom`, b),
  variants: (n) => http('GET', `/api/plm/families/${encodeURIComponent(n)}/variants`),
  impact: (change) => http('GET', `/api/plm/changes/${encodeURIComponent(change)}/impact`),
  whereUsed: (component) => http('GET', `/api/plm/where-used${qs({ component })}`),
  docContent: (n, rev) => http('GET', `/api/plm/documents/${encodeURIComponent(n)}/revisions/${encodeURIComponent(rev)}/content`),
  docVerify: (n) => http('GET', `/api/plm/documents/${encodeURIComponent(n)}/verify`),
  docCompare: (n, from, to) => http('GET', `/api/plm/documents/${encodeURIComponent(n)}/compare${qs({ from, to })}`),
  formats: () => http('GET', '/api/plm/vault/formats'),
  docView: (n, rev) => http('GET', `/api/plm/documents/${encodeURIComponent(n)}/revisions/${encodeURIComponent(rev ?? 'latest')}/view`),
  bomExtract: (b) => send('POST', '/api/plm/bomxtract/extract', b),
  bomCreate: (n) => send('POST', `/api/plm/bomxtract/${encodeURIComponent(n)}/create-bom`, {}),
  publishMbom: (n) => send('POST', `/api/plm/mbom/${encodeURIComponent(n)}/publish`, {}),
  stdUsage: (n) => http('GET', `/api/plm/stdparts/${encodeURIComponent(n)}/usage`),
  traceability: (f) => http('GET', `/api/plm/traceability${qs(f)}`),
  asBuiltFromOrder: (b) => send('POST', '/api/plm/asbuilt/from-order', b),
  asBuiltVerify: (n) => http('GET', `/api/plm/asbuilt/${encodeURIComponent(n)}/verify`),
  productRecord: (f) => http('GET', `/api/plm/product-record${qs(f)}`),
};

export const pp = {
  yield: (order) => http('GET', `/api/pp/orders/${encodeURIComponent(order)}/yield`),
  runMrp: (b) => send('POST', '/api/pp/mrp/run', b),
  requisition: (run) => send('POST', `/api/pp/mrp/${encodeURIComponent(run)}/requisition`, {}),
  convert: (planned) => send('POST', `/api/pp/planorders/${encodeURIComponent(planned)}/convert`, {}),
  summary: () => http('GET', '/api/pp/summary'),
  schedule: (order, startDate) => send('POST', `/api/pp/orders/${encodeURIComponent(order)}/schedule`, { startDate }),
  capacity: (plant, from, days) => http('GET', `/api/pp/capacity${qs({ plant, from, days })}`),
  runPlants: (b) => send('POST', '/api/pp/mrp/run-plants', b),
  scheduleBackward: (order, finishBy) => send('POST', `/api/pp/orders/${encodeURIComponent(order)}/schedule-backward`, { finishBy }),
  resourceCapacity: (plant, from, days) => http('GET', `/api/pp/capacity/resources${qs({ plant, from, days })}`),
  sequence: (plant, rule, from) => http('GET', `/api/pp/sequence${qs({ plant, rule, from })}`),
  compareRules: (plant, from) => http('GET', `/api/pp/sequence/compare${qs({ plant, from })}`),
  applySequence: (b) => send('POST', '/api/pp/sequence/apply', b),
  defect: (order, b) => send('POST', `/api/pp/orders/${encodeURIComponent(order)}/defects`, b),
  openRework: () => http('GET', '/api/pp/rework/open'),
  scanAlerts: (plant) => send('POST', `/api/pp/alerts/scan${qs({ plant })}`, {}),
  oee: (plant, from, to) => http('GET', `/api/pp/oee${qs({ plant, from, to })}`),
  oeeTrend: (plant, from, to, bucketDays) => http('GET', `/api/pp/oee/trend${qs({ plant, from, to, bucketDays })}`),
  levelling: (plant, from, days) => http('GET', `/api/pp/capacity/levelling${qs({ plant, from, days })}`),
  orderCost: (order) => http('GET', `/api/pp/orders/${encodeURIComponent(order)}/cost`),
  convertAll: (plant, onlyFirmed) => send('POST', '/api/pp/planorders/convert-all', { plant, onlyFirmed }),
  terminalResolve: (code) => http('GET', `/api/pp/terminal/resolve${qs({ code })}`),
  terminalQueue: (plant, workCentre) => http('GET', `/api/pp/terminal/queue${qs({ plant, workCentre })}`),
};

export const qm = {
  capaDue: (asOf) => http('GET', `/api/qm/capa/due${qs({ asOf })}`),
  capaRemind: () => send('POST', '/api/qm/capa/remind', {}),
  notifySupplier: (ncr, message) => send('POST', `/api/qm/ncr/${encodeURIComponent(ncr)}/notify-supplier`, { message }),
  lotFromReceipt: (receipt) => send('POST', `/api/qm/flows/lot-from-receipt/${encodeURIComponent(receipt)}`, {}),
  ncrFromLot: (lot) => send('POST', `/api/qm/flows/ncr-from-lot/${encodeURIComponent(lot)}`, {}),
  summary: () => http('GET', '/api/qm/summary'),
  certVerify: (number, seal) => http('GET', `/api/qm/certificates/${encodeURIComponent(number)}/verify${qs({ seal })}`),
  certPrint: (number) => http('GET', `/api/qm/certificates/${encodeURIComponent(number)}/print`),
  spc: () => http('GET', '/api/qm/spc'),
  calibrationSchedule: () => http('GET', '/api/qm/calibration/schedule'),
  calibrationUsage: (equipment) => http('GET', `/api/qm/calibration/usage/${encodeURIComponent(equipment)}`),
  spcChart: (parameter) => http('GET', `/api/qm/spc/${encodeURIComponent(parameter)}/chart`),
  supplierQuality: (from, to) => http('GET', `/api/qm/supplier-quality${qs({ from, to })}`),
  rootCauseSuggestion: (claim) => http('GET', `/api/qm/warranty/${encodeURIComponent(claim)}/root-cause-suggestion`),
  warrantyClusters: (f) => http('GET', `/api/qm/warranty/clusters${qs(f)}`),
  visionSummary: (line) => http('GET', `/api/qm/vision/summary${qs({ line })}`),
  visionByOrder: (order) => http('GET', `/api/qm/vision/by-order/${encodeURIComponent(order)}`),
  auditExport: (profile, from, to) => http('GET', `/api/qm/audit-export/${encodeURIComponent(profile)}${qs({ from, to })}`),
  dashboard: (from, to) => http('GET', `/api/qm/dashboard${qs({ from, to })}`),
  worklist: () => http('GET', '/api/qm/worklist'),
  recordResults: (lot, results) => send('POST', `/api/qm/flows/lot/${encodeURIComponent(lot)}/results`, { results }),
  claimFromNcr: (ncr, body) => send('POST', `/api/qm/flows/claim-from-ncr/${encodeURIComponent(ncr)}`, body),
  certPdf: (number) => http('GET', `/api/qm/certificates/${encodeURIComponent(number)}/pdf`),
  warrantyAnalysis: (f) => http('GET', `/api/qm/warranty/analysis${qs(f)}`),
};

export const co = {
  actuals: (company, from, to, costCentre) => http('GET', `/api/co/actuals${qs({ company, from, to, costCentre })}`),
  variances: (company, from, to, material) => http('GET', `/api/co/variances${qs({ company, from, to, material })}`),
  profitability: (f) => http('GET', `/api/co/profitability${qs(f)}`),
  forecast: (f) => http('GET', `/api/co/forecast${qs(f)}`),
  varianceDashboard: (f) => http('GET', `/api/co/variance-dashboard${qs(f)}`),
  orderPosition: (n) => http('GET', `/api/co/orders/${encodeURIComponent(n)}/position`),
  hierarchyRollup: (n, company, from, to) => http('GET', `/api/co/hierarchy/${encodeURIComponent(n)}/rollup${qs({ company, from, to })}`),
  abcCostObjects: (company, from, to) => http('GET', `/api/co/abc/cost-objects${qs({ company, from, to })}`),
  saveForecast: (b) => send('POST', '/api/co/forecast/save', b),
  topDown: (b) => send('POST', '/api/co/plans/top-down', b),
  exportPlan: (n) => http('GET', `/api/co/plans/${encodeURIComponent(n)}/export`),
  importPlan: (b) => send('POST', '/api/co/plans/import', b),
  actualCosts: (company, from, to) => http('GET', `/api/co/actual-costs${qs({ company, from, to })}`),
};

export const pm = {
  sparesForecast: (plant, horizonDays) => http('GET', `/api/pm/spares/forecast${qs({ plant, horizonDays })}`),
  sparesRequisition: (body) => send('POST', '/api/pm/spares/requisition', body),
  twinScope: () => http('GET', '/api/pm/twin/scope'),
  twinState: (equipment) => http('GET', `/api/pm/twin/${encodeURIComponent(equipment)}`),
  generateDue: (asOf, horizonDays) => send('POST', '/api/pm/flows/generate-due', { asOf: asOf || null, horizonDays: horizonDays === '' || horizonDays == null ? null : Number(horizonDays) }),
  schedulePreview: (asOf, horizonDays) => http('GET', `/api/pm/schedule/preview${qs({ asOf, horizonDays })}`),
  locationTree: (plant) => http('GET', `/api/pm/locations/tree${qs({ plant })}`),
  fromTemplate: (template, header) => send('POST', `/api/pm/equipment/from-template/${encodeURIComponent(template)}`, { header }),
  sensorRollup: () => send('POST', '/api/pm/sensors/rollup', {}),
  sensorHistory: (equipment, measure, from, to) => http('GET', `/api/pm/sensors/history${qs({ equipment, measure, from, to })}`),
  autoRequisition: () => send('POST', '/api/pm/spares/auto-requisition', {}),
  orderFromNotification: (n, storageLocation) => send('POST', `/api/pm/flows/order-from-notification/${encodeURIComponent(n)}`, { storageLocation: storageLocation || null }),
  costs: (company) => http('GET', `/api/pm/costs${qs({ company })}`),
  calibrationSchedule: () => http('GET', '/api/pm/calibration/schedule'),
  generateCalibration: (asOf) => send('POST', '/api/pm/flows/generate-calibration', { asOf: asOf || null }),
  compliance: (f) => http('GET', `/api/pm/compliance${qs(f)}`),
  reliability: (f) => http('GET', `/api/pm/reliability${qs(f)}`),
  predictive: (equipment) => http('GET', `/api/pm/predictive${qs({ equipment })}`),
  ingestReadings: (readings) => send('POST', '/api/pm/sensors/readings', { readings }),
};

export const ps = {
  instantiateTemplate: (template, body) => send('POST', `/api/ps/templates/${encodeURIComponent(template)}/instantiate`, body),
  budget: (project) => http('GET', `/api/ps/projects/${encodeURIComponent(project)}/budget`),
  reconciliation: (project) => http('GET', `/api/ps/projects/${encodeURIComponent(project)}/reconciliation`),
  wip: (f) => http('GET', `/api/ps/wip${qs(f)}`),
  wipJournal: (f) => http('GET', `/api/ps/wip/journal${qs(f)}`),
  labourCost: (project, f) => http('GET', `/api/ps/projects/${encodeURIComponent(project)}/labour-cost${qs(f)}`),
  bookLabourCost: (project, body) => send('POST', `/api/ps/projects/${encodeURIComponent(project)}/labour-cost/book`, body),
  costCentres: (company) => http('GET', `/api/ps/cost-centres${qs({ company })}`),
  evm: (project, asOf) => http('GET', `/api/ps/projects/${encodeURIComponent(project)}/evm${qs({ asOf })}`),
  portfolio: (f) => http('GET', `/api/ps/portfolio${qs(f)}`),
  gates: (project) => http('GET', `/api/ps/projects/${encodeURIComponent(project)}/gates`),
  schedule: (network) => http('GET', `/api/ps/networks/${encodeURIComponent(network)}/schedule`),
  risk: (network, f) => http('GET', `/api/ps/networks/${encodeURIComponent(network)}/risk${qs(f)}`),
  exportNetwork: (network, format) => http('GET', `/api/ps/networks/${encodeURIComponent(network)}/export${qs({ format })}`),
  importNetwork: (project, body) => send('POST', `/api/ps/projects/${encodeURIComponent(project)}/network/import`, body),
  loading: (f) => http('GET', `/api/ps/resources/loading${qs(f)}`),
  level: (body) => send('POST', '/api/ps/resources/levelling', body),
  wbsStatus: (project) => http('GET', `/api/ps/projects/${encodeURIComponent(project)}/wbs-status`),
  setWbsStatus: (project, wbs, body) => send('POST', `/api/ps/projects/${encodeURIComponent(project)}/wbs/${encodeURIComponent(wbs)}/status`, body),
  closeChecks: (project) => http('GET', `/api/ps/projects/${encodeURIComponent(project)}/close-checks`),
  commitments: (project) => http('GET', `/api/ps/projects/${encodeURIComponent(project)}/commitments`),
  milestoneTrend: (project) => http('GET', `/api/ps/projects/${encodeURIComponent(project)}/milestone-trend`),
  hierarchy: (project) => http('GET', `/api/ps/projects/${encodeURIComponent(project)}/hierarchy`),
  lineItems: (f) => http('GET', `/api/ps/reports/line-items${qs(f)}`),
  margin: (f) => http('GET', `/api/ps/reports/margin${qs(f)}`),
};

export const hcm = {
  orgChart: (company) => http('GET', `/api/hcm/org-chart${qs({ company })}`),
  leaveBalance: (employee, year) => http('GET', `/api/hcm/leave-balance${qs({ employee, year })}`),
  profile: () => http('GET', '/api/hcm/self/profile'),
  team: () => http('GET', '/api/hcm/self/team'),
  inbox: () => http('GET', '/api/hcm/self/inbox'),
  respond: (survey, answers) => send('POST', `/api/hcm/surveys/${encodeURIComponent(survey)}/respond`, { answers }),
  surveyResults: (survey) => http('GET', `/api/hcm/surveys/${encodeURIComponent(survey)}/results`),
  applicationSummary: (n) => http('GET', `/api/hcm/applications/${encodeURIComponent(n)}/summary`),
  offerLetter: (n) => http('GET', `/api/hcm/offers/${encodeURIComponent(n)}/letter`),
  offerAcceptance: (n) => http('GET', `/api/hcm/offers/${encodeURIComponent(n)}/acceptance`),
  offerLetterPdf: (n) => http('GET', `/api/hcm/offers/${encodeURIComponent(n)}/letter.pdf`),
  punchesToTimesheet: (employee, weekStart) => send('POST', '/api/hcm/punches/to-timesheet', { employee, weekStart }),
  careerSiteFunnel: (n) => http('GET', `/api/hcm/careersites/${encodeURIComponent(n)}/funnel`),
  revokeExpiredAccess: () => send('POST', '/api/hcm/workforce/revoke-expired-access', {}),
  goalTree: (cycle) => http('GET', `/api/hcm/goals/tree${qs({ cycle })}`),
  nineBox: (cycle) => http('GET', `/api/hcm/reviews/ninebox${qs({ cycle })}`),
  gaps: (employee, position) => http('GET', `/api/hcm/competency/gaps${qs({ employee, position })}`),
  suggest: (employee, target) => http('GET', `/api/hcm/idp/suggest${qs({ employee, target })}`),
  succession: (company) => http('GET', `/api/hcm/succession/overview${qs({ company })}`),
  assignByRule: () => send('POST', '/api/hcm/learning/assign-by-rule', {}),
  compliance: (course) => http('GET', `/api/hcm/learning/compliance${qs({ course })}`),
  expiring: (days) => http('GET', `/api/hcm/learning/expiring${qs({ days })}`),
  budget: (cycle, manager) => http('GET', `/api/hcm/comp/budget${qs({ cycle, manager })}`),
  statement: (employee, cycle) => http('GET', `/api/hcm/comp/statement${qs({ employee, cycle })}`),
  vesting: (employee, asOf) => http('GET', `/api/hcm/equity/vesting${qs({ employee, asOf })}`),
  workforce: (company) => http('GET', `/api/hcm/analytics/workforce${qs({ company })}`),
  planning: (company) => http('GET', `/api/hcm/analytics/planning${qs({ company })}`),
  contracts: (days) => http('GET', `/api/hcm/workforce/contract-expiry${qs({ days })}`),
};

export const mmMaterials = {
  classSearch: (f) => http('GET', `/api/mm/classification/search${qs(f)}`),
  characteristics: (cls) => http('GET', `/api/mm/classification/classes/${encodeURIComponent(cls)}/characteristics`),
  importCatalogue: (b) => send('POST', '/api/mm/catalogue/import', b),
  catalogueSearch: (q, vendor) => http('GET', `/api/mm/catalogue/search${qs({ q, vendor })}`),
  cart: (b) => send('POST', '/api/mm/catalogue/cart/requisition', b),
  punchOutStart: (b) => send('POST', '/api/mm/punchout/start', b),
  punchOutReturn: (n, payload) => send('POST', `/api/mm/punchout/${encodeURIComponent(n)}/return`, { payload }),
};

export const mmSub = {
  release: (n) => send('POST', `/api/mm/subcontract/${encodeURIComponent(n)}/release`, {}),
  issue: (n, lines) => send('POST', `/api/mm/subcontract/${encodeURIComponent(n)}/issue`, { lines }),
  returnC: (n, b) => send('POST', `/api/mm/subcontract/${encodeURIComponent(n)}/return`, b),
  receive: (n, b) => send('POST', `/api/mm/subcontract/${encodeURIComponent(n)}/receive`, b),
  close: (n, writeOff) => send('POST', `/api/mm/subcontract/${encodeURIComponent(n)}/close`, { writeOff }),
  atVendor: (vendor) => http('GET', `/api/mm/subcontract/stock-at-vendor${qs({ vendor })}`),
  reconciliation: (n) => http('GET', `/api/mm/subcontract/${encodeURIComponent(n)}/reconciliation`),
  ranking: () => http('GET', '/api/mm/vendors/ranking'),
  sourceRequisition: (b) => send('POST', '/api/mm/requisitions/source', b),
  forecast: (p) => http('GET', `/api/mm/forecast${qs(p)}`),
  supplierRisk: () => http('GET', '/api/mm/supplier-risk'),
  checks: (n) => http('GET', `/api/mm/trade/shipments/${encodeURIComponent(n)}/checks`),
  landedCost: (n) => http('GET', `/api/mm/trade/shipments/${encodeURIComponent(n)}/landed-cost`),
};

/** Data migration (pilot cut-over): importers, staged batches, validation report, commit and rollback. CSV files come back as { filename, csv }. */
export const migration = {
  importers: () => http('GET', '/api/migration/importers'),
  template: (code, examples) => http('GET', `/api/migration/importers/${encodeURIComponent(code)}/template${qs({ examples: examples ? 'true' : undefined })}`),
  stage: (body) => send('POST', '/api/migration/batches', body),
  batches: ({ importer, status, limit } = {}) => http('GET', `/api/migration/batches${qs({ importer, status, limit })}`),
  batch: (id) => http('GET', `/api/migration/batches/${id}`),
  rows: (id, status, limit) => http('GET', `/api/migration/batches/${id}/rows${qs({ status, limit })}`),
  errors: (id) => http('GET', `/api/migration/batches/${id}/errors`),
  result: (id) => http('GET', `/api/migration/batches/${id}/result`),
  validate: (id) => send('POST', `/api/migration/batches/${id}/validate`, {}),
  commit: (id, mode, chunkSize) => send('POST', `/api/migration/batches/${id}/commit`, { mode, chunkSize }),
  rollback: (id) => send('POST', `/api/migration/batches/${id}/rollback`, {}),
  discard: (id) => send('POST', `/api/migration/batches/${id}/discard`, {}),
};

/** Transactional e-mail channel (WP-08): delivery log, retry, test message, channel status. Message text and attachments are never returned. */
export const mail = {
  status: () => http('GET', '/api/mail/status'),
  deliveries: ({ status, docType, limit } = {}) => http('GET', `/api/mail/deliveries${qs({ status, docType, limit })}`),
  retry: (id) => send('POST', `/api/mail/deliveries/${id}/retry`, {}),
  test: (docType, to) => send('POST', '/api/mail/test', { docType, to }),
};

/** Admin Console > System (PLATFORM-061/064/067/113): health indicators, scheduled jobs with last outcome and history, run now, and the event outbox. */
export const ops = {
  system: () => http('GET', '/api/ops/system'),
  jobs: () => http('GET', '/api/ops/jobs'),
  runs: (job) => http('GET', `/api/ops/jobs/runs${qs({ job })}`),
  runNow: (name) => send('POST', `/api/ops/jobs/${encodeURIComponent(name)}/run`, {}),
  outbox: (status) => http('GET', `/api/events/outbox${qs({ status })}`),
  dispatch: () => send('POST', '/api/events/dispatch', {}),
  retryDead: () => send('POST', '/api/events/retry-dead', {}),
};

/** Migration reconciliation (WP-15): legacy trial balance, AR/AP control totals and asset register against the ledger, and the controller's sign-off. CSV files come back as { filename, csv }. */
export const migrationRecon = {
  template: (kind, examples) => http('GET', `/api/fi/migration-recon/templates/${encodeURIComponent(kind)}${qs({ examples: examples ? 'true' : undefined })}`),
  run: (body) => send('POST', '/api/fi/migration-recon/runs', body),
  runs: ({ company, limit } = {}) => http('GET', `/api/fi/migration-recon/runs${qs({ company, limit })}`),
  get: (id) => http('GET', `/api/fi/migration-recon/runs/${id}`),
  download: (id, what) => http('GET', `/api/fi/migration-recon/runs/${id}/downloads/${encodeURIComponent(what)}`),
  signOff: (id, body) => send('POST', `/api/fi/migration-recon/runs/${id}/sign-off`, body),
  current: (company) => http('GET', `/api/fi/migration-recon/current${qs({ company })}`),
};

/** Wave 1 platform: application log, error groups, refusals (ops), data protection (privacy) and account tools (iam). */
export const w1 = {
  log: (level, text) => http('GET', `/api/ops/log${qs({ level, q: text })}`),
  errors: (open) => http('GET', `/api/ops/errors${qs({ open })}`),
  ackError: (id) => send('POST', `/api/ops/errors/${encodeURIComponent(id)}/ack`, {}),
  trace: (requestId) => http('GET', `/api/ops/trace/${encodeURIComponent(requestId)}`),
  denials: (user) => http('GET', `/api/ops/denials${qs({ user })}`),
  retention: () => http('GET', '/api/privacy/retention'),
  runRetention: () => send('POST', '/api/privacy/retention/run', {}),
  inventory: () => http('GET', '/api/privacy/inventory'),
  subject: (subject) => http('GET', `/api/privacy/subject${qs({ subject })}`),
  eraseSubject: (subject) => send('POST', '/api/privacy/subject/erase', { subject }),
  activity: () => http('GET', '/api/iam/activity'),
  explain: (user, permission) => http('GET', `/api/iam/explain${qs({ user, permission })}`),
  composites: () => http('GET', '/api/iam/composites'),
  setIncludes: (role, includes) => send('PUT', `/api/iam/roles/${encodeURIComponent(role)}/includes`, { includes }),
  groups: () => http('GET', '/api/iam/group-mapping'),
  setGroup: (group, roles) => send('PUT', `/api/iam/group-mapping${qs({ group })}`, { roles }),
  sessions: (open) => http('GET', `/api/iam/sessions${qs({ open })}`),
  revokeSessions: (b) => send('POST', '/api/iam/sessions/revoke', b),
  campaigns: () => http('GET', '/api/iam/recert'),
  startCampaign: (b) => send('POST', '/api/iam/recert', b),
  campaign: (id) => http('GET', `/api/iam/recert/${id}`),
  myReviews: () => http('GET', '/api/iam/recert/mine'),
  decide: (id, decision, comment) => send('POST', `/api/iam/recert/items/${id}/decide`, { decision, comment }),
  securityFeed: (after, limit) => http('GET', `/api/audit/feed${qs({ module: 'iam', after, limit })}`),
  closeCampaign: (id, apply) => send('POST', `/api/iam/recert/${id}/close`, { apply }),
};

/** Per-user settings: display preferences, saved list views and dashboard layouts (PLATFORM-083/085/086/100/103). */
export const settings = {
  preferences: () => http('GET', '/api/me/settings/preferences'),
  savePreferences: (data) => send('PUT', '/api/me/settings/PREFERENCES', { data }),
  list: (kind) => http('GET', `/api/me/settings/${kind}`),
  save: (kind, name, data, shared) => send('PUT', `/api/me/settings/${kind}`, { name, data, shared }),
  remove: (id) => send('DELETE', `/api/me/settings/item/${id}`),
};
