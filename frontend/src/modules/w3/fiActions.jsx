import { W2Action } from '../w2/actions.jsx';

// Gap wave 3 Finance action pages: a form, one POST, the answer shown like a report (same page as the wave 2 actions).
export const W3_FI_ACTIONS = {
  'fi3-statutory-compute': { title: 'Compute a statutory working', subtitle: 'Works one amount through a configured rule. Engines: TCS, GST_ADVANCE, LATE_INTEREST, REMITTANCE, ADVANCE_TAX. Nothing is saved. Fill only the fields the engine uses. Needs fi.statutory.enabled and a signed-off rule.',
    path: '/api/finance/w3/statutory/compute', fields: [['company', 'Company code', '1000'], ['engine', 'Engine', ''], ['rule', 'Rule code', ''], ['date', 'Date (YYYY-MM-DD)', ''], ['amount', 'Amount (minor units)', ''], ['party', 'Party (TCS)', ''], ['dueDate', 'Due date (interest)', ''], ['paidDate', 'Paid date (interest)', ''], ['principal', 'Principal (interest, minor units)', ''], ['fiscalYear', 'Fiscal year (advance tax)', ''], ['estimatedTax', 'Estimated tax (minor units)', ''], ['paid', 'Paid so far (minor units)', ''], ['asOf', 'As at (YYYY-MM-DD)', ''], ['beneficiary', 'Beneficiary (remittance)', ''], ['country', 'Country (remittance)', ''], ['purposeCode', 'Purpose code (remittance)', '']] },
  'fi3-payfile-generate': { title: 'Generate a payment file', subtitle: 'Creates the bank payment file of an approved pay run in a configured format.',
    path: '/api/finance/w3/bank/payfiles/generate', fields: [['payrun', 'Pay run number', ''], ['format', 'File format code', '']] },
  'fi3-payfile-status': { title: 'Import bank status of a payment file', subtitle: 'Paste the bank\'s status file (CSV) to mark the payments accepted or rejected.',
    path: '/api/finance/w3/bank/payfiles/status', fields: [['file', 'Payment file number', ''], ['csv', 'Status file (CSV text)', '']] },
  'fi3-virtual-receipts': { title: 'Create receipts from virtual accounts', subtitle: 'Creates draft customer receipts for the statement lines that match a virtual account. Needs fi.bank.virtual_accounts.enabled.',
    path: '/api/finance/w3/bank/virtual/receipts', fields: [['statement', 'Bank statement number', '']] },
  'fi3-archive-manifest': { title: 'Create an archive manifest', subtitle: 'Lists the records of a closed fiscal year with their checksums and the retention end date. Needs fi.archive.enabled.',
    path: '/api/finance/w3/disclosure/archive/manifest', fields: [['company', 'Company code', '1000'], ['fiscalYear', 'Fiscal year', '']] },
  'fi3-mail': { title: 'Send a document by e-mail', subtitle: 'Fills a mail template from a document and sends it. Needs fi.mail.enabled.',
    path: '/api/finance/w3/disclosure/mail', fields: [['kind', 'Document kind', ''], ['number', 'Document number', ''], ['template', 'Mail template code', ''], ['to', 'To (e-mail address)', '']] },
  'fi3-life': { title: 'Change the useful life of an asset area', subtitle: 'Prospective catch-up: the remaining depreciation is spread over the new life; no history is rewritten.',
    path: '/api/finance/w3/asset-areas/life', fields: [['company', 'Company code', '1000'], ['asset', 'Asset number', ''], ['area', 'Area', ''], ['lifeMonths', 'New useful life (months)', ''], ['reason', 'Reason', '']] },
  'fi3-taxblock-commit': { title: 'Save the closing value of a tax block', subtitle: 'Stores the computed closing written-down value of the block for the year so it becomes the next year\'s opening value.',
    path: '/api/finance/w3/tax-blocks/commit', fields: [['company', 'Company code', '1000'], ['block', 'Block', ''], ['year', 'Year', '']] },
  'fi3-ledger-mirror': { title: 'Mirror postings into a ledger', subtitle: 'Copies the postings of the leading ledger into a non-leading ledger by its mirror rule.',
    path: '/api/finance/w3/ledgers/mirror', fields: [['company', 'Company code', '1000'], ['ledger', 'Ledger', ''], ['from', 'From (optional)', ''], ['to', 'To (optional)', '']] },
};

export const W3_FI_ACTION_NAV = [
  ['/finance/w3/statutory-compute', 'fi3-statutory-compute', 'Compute a statutory working', 'fi.statutory.compute', 'Reports'],
  ['/finance/w3/payfile-generate', 'fi3-payfile-generate', 'Generate payment file', 'fi.payfile.generate', 'Bank'],
  ['/finance/w3/payfile-status', 'fi3-payfile-status', 'Import payment file status', 'fi.payfile.status', 'Bank'],
  ['/finance/w3/virtual-receipts', 'fi3-virtual-receipts', 'Receipts from virtual accounts', 'fi.virtualaccount.run', 'Bank'],
  ['/finance/w3/archive-manifest', 'fi3-archive-manifest', 'Create archive manifest', 'fi.archive.create', 'Reports'],
  ['/finance/w3/mail', 'fi3-mail', 'Send a document by e-mail', 'fi.mail.send', 'Reports'],
  ['/finance/w3/asset-life', 'fi3-life', 'Change asset area life', 'fi.assetareas.life', 'Assets'],
  ['/finance/w3/taxblock-commit', 'fi3-taxblock-commit', 'Save tax block closing value', 'fi.taxblock.commit', 'Assets'],
  ['/finance/w3/ledger-mirror', 'fi3-ledger-mirror', 'Mirror into a ledger', 'fi.ledgers.mirror', 'Reports'],
];

export const w3ActionPage = (key) => () => <W2Action key={key} spec={W3_FI_ACTIONS[key]} />;
