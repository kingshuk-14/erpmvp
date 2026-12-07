// Reporting framework definitions. The SAME postings feed two parallel ledgers:
//   IND_AS   – leading ledger, presented per Schedule III (Division II), Companies Act 2013
//   US_GAAP  – parallel ledger, classified balance sheet / functional income statement
// Each account maps to one line key per framework (see coa.js).

export const FRAMEWORKS = {
  IND_AS: {
    id: 'IND_AS',
    name: 'Ind AS',
    long: 'Indian Accounting Standards — Schedule III (Division II), Companies Act, 2013',
    ledger: 'IND_AS',
    retainedKey: 'OTHER_EQUITY',
    retainedLabel: 'Other equity',
    bs: {
      assets: [
        {
          title: 'Non-current assets',
          lines: [
            ['PPE', 'Property, plant and equipment'],
            ['INTANG', 'Other intangible assets'],
            ['INTANG_UD', 'Intangible assets under development'],
            ['NC_INV', 'Non-current investments'],
          ],
        },
        {
          title: 'Current assets',
          lines: [
            ['INVENTORIES', 'Inventories'],
            ['TRADE_REC', 'Trade receivables'],
            ['CASH', 'Cash and cash equivalents'],
            ['OTHER_BANK', 'Bank balances other than cash and cash equivalents'],
            ['OTHER_CA', 'Other current assets'],
          ],
        },
      ],
      equityLiab: [
        {
          title: 'Equity',
          lines: [
            ['EQ_SHARE_CAP', 'Equity share capital'],
            ['OTHER_EQUITY', 'Other equity'],
          ],
        },
        { title: 'Non-current liabilities', lines: [['LT_BORR', 'Borrowings']] },
        {
          title: 'Current liabilities',
          lines: [
            ['ST_BORR', 'Borrowings'],
            ['TRADE_PAY', 'Trade payables'],
            ['OTHER_CL', 'Other current liabilities'],
            ['PROV_CL', 'Provisions'],
            ['CUR_TAX_LIAB', 'Current tax liabilities (net)'],
          ],
        },
      ],
    },
    // t: h = header, l = line from ledger, c = calculation, terms = [[id, sign], ...]
    is: [
      { t: 'h', label: 'Income' },
      { t: 'l', key: 'REV_OPS', label: 'Revenue from operations' },
      { t: 'l', key: 'OTHER_INCOME', label: 'Other income' },
      { t: 'c', id: 'TOTAL_INCOME', label: 'Total income', terms: [['REV_OPS', 1], ['OTHER_INCOME', 1]] },
      { t: 'h', label: 'Expenses' },
      { t: 'l', key: 'COGM', label: 'Cost of materials consumed / purchases' },
      { t: 'l', key: 'CHG_INV', label: 'Changes in inventories' },
      { t: 'l', key: 'EMP_BEN', label: 'Employee benefits expense' },
      { t: 'l', key: 'FIN_COST', label: 'Finance costs' },
      { t: 'l', key: 'DEP_AMORT', label: 'Depreciation and amortisation expense' },
      { t: 'l', key: 'OTHER_EXP', label: 'Other expenses' },
      {
        t: 'c', id: 'TOTAL_EXP', label: 'Total expenses',
        terms: [['COGM', 1], ['CHG_INV', 1], ['EMP_BEN', 1], ['FIN_COST', 1], ['DEP_AMORT', 1], ['OTHER_EXP', 1]],
      },
      { t: 'c', id: 'PBT', label: 'Profit before tax', terms: [['TOTAL_INCOME', 1], ['TOTAL_EXP', -1]], total: true },
      { t: 'h', label: 'Tax expense' },
      { t: 'l', key: 'CUR_TAX', label: 'Current tax' },
      { t: 'l', key: 'DEF_TAX', label: 'Deferred tax' },
      { t: 'c', id: 'TOTAL_TAX', label: 'Total tax expense', terms: [['CUR_TAX', 1], ['DEF_TAX', 1]] },
      { t: 'c', id: 'PROFIT', label: 'Profit for the year', terms: [['PBT', 1], ['TOTAL_TAX', -1]], total: true },
    ],
    profitId: 'PROFIT',
    revenueId: 'REV_OPS',
    expenseId: 'TOTAL_EXP',
    cashKey: 'CASH',
    receivablesKey: 'TRADE_REC',
    payablesKey: 'TRADE_PAY',
    notes: [
      'Indicative Schedule III layout. Other comprehensive income (OCI), cash flow statement, statement of changes in equity and note disclosures are not yet generated.',
    ],
  },

  US_GAAP: {
    id: 'US_GAAP',
    name: 'US GAAP',
    long: 'US GAAP — classified balance sheet and functional income statement (ASC 210 / ASC 220)',
    ledger: 'US_GAAP',
    retainedKey: 'G_RE',
    retainedLabel: 'Retained earnings',
    bs: {
      assets: [
        {
          title: 'Current assets',
          lines: [
            ['G_CASH', 'Cash and cash equivalents'],
            ['G_AR', 'Accounts receivable, net'],
            ['G_INV', 'Inventories'],
            ['G_OTHER_CA', 'Prepaid expenses and other current assets'],
          ],
        },
        {
          title: 'Non-current assets',
          lines: [
            ['G_PPE', 'Property and equipment, net'],
            ['G_INTANG', 'Intangible assets, net'],
            ['G_OTHER_NCA', 'Other non-current assets'],
          ],
        },
      ],
      equityLiab: [
        {
          title: 'Current liabilities',
          lines: [
            ['G_AP', 'Accounts payable'],
            ['G_ACCRUED', 'Accrued and other current liabilities'],
            ['G_STD', 'Short-term debt'],
          ],
        },
        { title: 'Non-current liabilities', lines: [['G_LTD', 'Long-term debt']] },
        {
          title: "Stockholders' equity",
          lines: [
            ['G_COMMON', 'Common stock'],
            ['G_APIC', 'Additional paid-in capital'],
            ['G_RE', 'Retained earnings'],
          ],
        },
      ],
    },
    is: [
      { t: 'l', key: 'G_REV', label: 'Net revenue' },
      { t: 'l', key: 'G_COGS', label: 'Cost of revenue' },
      { t: 'c', id: 'GROSS', label: 'Gross profit', terms: [['G_REV', 1], ['G_COGS', -1]], total: true },
      { t: 'h', label: 'Operating expenses' },
      { t: 'l', key: 'G_SGA', label: 'Selling, general and administrative' },
      { t: 'l', key: 'G_RD', label: 'Research and development' },
      { t: 'l', key: 'G_DA', label: 'Depreciation and amortization' },
      { t: 'c', id: 'OPEX', label: 'Total operating expenses', terms: [['G_SGA', 1], ['G_RD', 1], ['G_DA', 1]] },
      { t: 'c', id: 'OPINC', label: 'Income from operations', terms: [['GROSS', 1], ['OPEX', -1]], total: true },
      { t: 'l', key: 'G_INT_EXP', label: 'Interest expense' },
      { t: 'l', key: 'G_OTHER_INC', label: 'Other income, net' },
      {
        t: 'c', id: 'PBT', label: 'Income before income taxes',
        terms: [['OPINC', 1], ['G_INT_EXP', -1], ['G_OTHER_INC', 1]], total: true,
      },
      { t: 'l', key: 'G_TAX', label: 'Provision for income taxes' },
      { t: 'c', id: 'NET', label: 'Net income', terms: [['PBT', 1], ['G_TAX', -1]], total: true },
    ],
    profitId: 'NET',
    revenueId: 'G_REV',
    expenseId: null,
    cashKey: 'G_CASH',
    receivablesKey: 'G_AR',
    payablesKey: 'G_AP',
    notes: [
      'Indicative US GAAP presentation. Comprehensive income, cash flows, statement of stockholders’ equity and footnote disclosures are not yet generated.',
    ],
  },
};

export const FRAMEWORK_IDS = Object.keys(FRAMEWORKS);

export function allLineKeys(frameworkId) {
  const f = FRAMEWORKS[frameworkId];
  const keys = new Set();
  [...f.bs.assets, ...f.bs.equityLiab].forEach((b) => b.lines.forEach(([k]) => keys.add(k)));
  f.is.filter((r) => r.t === 'l').forEach((r) => keys.add(r.key));
  return keys;
}

export function lineOptions(frameworkId) {
  const f = FRAMEWORKS[frameworkId];
  const out = [];
  [...f.bs.assets, ...f.bs.equityLiab].forEach((b) =>
    b.lines.forEach(([k, label]) => out.push({ key: k, label: `${b.title} — ${label}`, kind: 'bs' })),
  );
  f.is.filter((r) => r.t === 'l').forEach((r) => out.push({ key: r.key, label: `P&L — ${r.label}`, kind: 'pl' }));
  return out;
}

// ---- Line classification helpers ------------------------------------------------------
const INCOME_KEYS = new Set(['REV_OPS', 'OTHER_INCOME', 'G_REV', 'G_OTHER_INC']);

export function sideOfKey(frameworkId, key) {
  const f = FRAMEWORKS[frameworkId];
  if (f.bs.assets.some((b) => b.lines.some(([k]) => k === key))) return 'ASSET';
  if (f.bs.equityLiab.some((b) => b.lines.some(([k]) => k === key))) return 'EQLIAB';
  if (f.is.some((r) => r.t === 'l' && r.key === key)) return INCOME_KEYS.has(key) ? 'INCOME' : 'EXPENSE';
  return null;
}

// Account type (ASSET | LIABILITY | EQUITY | INCOME | EXPENSE) -> required line side.
export const requiredSide = (type) =>
  type === 'ASSET' ? 'ASSET' : type === 'LIABILITY' || type === 'EQUITY' ? 'EQLIAB' : type;

export const keyMatchesType = (frameworkId, key, type) => sideOfKey(frameworkId, key) === requiredSide(type);

export const lineLabel = (frameworkId, key) =>
  lineOptions(frameworkId).find((o) => o.key === key)?.label ?? key;

export const lineOptionsForType = (frameworkId, type) =>
  lineOptions(frameworkId).filter((o) => keyMatchesType(frameworkId, o.key, type));
