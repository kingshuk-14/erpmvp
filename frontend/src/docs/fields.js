// Pure helpers of the generic document screens: field values to and from form text, request bodies, available actions.
import { parseAmount } from '../modules/finance/money.js';

export const MONEY_DECIMALS = 2; // INR, USD, EUR; zero-decimal currencies are not supported by the generic form yet.

const EMPTY = (v) => v === undefined || v === null || v === '';

/** Value of a document field as form text. */
export function toInput(field, value) {
  if (EMPTY(value)) return field.type === 'BOOL' ? false : '';
  switch (field.type) {
    case 'MONEY': return (Number(value) / 10 ** MONEY_DECIMALS).toFixed(MONEY_DECIMALS);
    case 'BOOL': return value === true;
    default: return String(value);
  }
}

/** Form text to the JSON value the API expects; `undefined` leaves the field out. Throws Error with a readable message for bad input. */
export function fromInput(field, text) {
  if (field.type === 'BOOL') return text === true ? true : undefined;
  if (EMPTY(text) || (typeof text === 'string' && text.trim() === '')) return undefined;
  const s = typeof text === 'string' ? text.trim() : text;
  switch (field.type) {
    case 'MONEY': {
      const n = parseAmount(s, MONEY_DECIMALS);
      if (Number.isNaN(n)) throw new Error(`${field.label}: enter an amount like 1250.50.`);
      return n;
    }
    case 'QTY': {
      if (!/^\d+(\.\d{1,3})?$/.test(String(s))) throw new Error(`${field.label}: enter a number with at most 3 decimals.`);
      return Number(s);
    }
    case 'NUMBER': {
      if (!/^-?\d+(\.\d+)?$/.test(String(s))) throw new Error(`${field.label}: enter a number.`);
      return Number(s);
    }
    default: return s;
  }
}

export const blankRow = (fields) => Object.fromEntries(fields.map((f) => [f.name, f.type === 'BOOL' ? false : '']));

/** Form state from an existing document (header fields from data, lines from data.lines). */
export function stateFromDoc(type, doc) {
  const header = Object.fromEntries(type.fields.map((f) => [f.name, toInput(f, doc.data?.[f.name])]));
  const lines = (doc.data?.lines ?? []).map((l) => Object.fromEntries(type.lineFields.map((f) => [f.name, toInput(f, l[f.name])])));
  return { header, lines };
}

/** Request body {header, lines} from form state; collects every input problem instead of stopping at the first. */
export function buildBody(type, header, lines) {
  const errors = [];
  const conv = (fields, row, where) => {
    const out = {};
    for (const f of fields) {
      try { const v = fromInput(f, row[f.name]); if (v !== undefined) out[f.name] = v; } catch (e) { errors.push(where + e.message); }
    }
    return out;
  };
  const h = conv(type.fields, header, '');
  const ls = lines.map((r, i) => conv(type.lineFields, r, `Line ${i + 1}: `));
  return { header: h, lines: type.lineFields.length ? ls : undefined, errors };
}

export const STATUS_TONE = {
  DRAFT: 'gray', SUBMITTED: 'gray', OPEN: 'gray', PROPOSED: 'orange', IN_APPROVAL: 'orange', UNDER_REVIEW: 'orange', BLOCKED: 'red',
  APPROVED: 'green', RELEASED: 'green', ACTIVE: 'green', POSTED: 'green', CONFIRMED: 'green', AWARDED: 'green', RECEIVED: 'green', PARTIALLY_RECEIVED: 'orange', PUBLISHED: 'green', CONVERTED: 'brown', CLOSED: 'brown',
  CANCELLED: 'red', REJECTED: 'red', REVERSED: 'red', WITHDRAWN: 'red', DISPOSED: 'brown',
};
export const statusTone = (s) => STATUS_TONE[s] ?? 'gray';

/** Transitions the user may trigger on a document right now (status allows it and the user holds the permission). */
export const availableActions = (type, doc, can) => (type?.transitions ?? []).filter((t) => t.from.includes(doc.status) && can(t.permission));

export const canEdit = (type, doc, can) => !!type && type.editableStatuses.includes(doc.status) && can(type.createPermission);

/** Kind from a URL segment (case-insensitive). */
export const findType = (meta, seg) => meta?.types.find((t) => t.kind.toLowerCase() === String(seg).toLowerCase());

/** Extra values the engine stored on a document that are not declared fields (numbers of follow-on documents, results, ...). */
export function extraEntries(type, doc) {
  const declared = new Set([...type.fields.map((f) => f.name), 'lines', 'approval', 'key']);
  return Object.entries(doc.data ?? {}).filter(([k, v]) => !declared.has(k) && v !== null && v !== undefined);
}

export const humanize = (k) => k.replace(/([A-Z])/g, ' $1').replace(/^./, (c) => c.toUpperCase());

/** Display text of a value of a field (money in major units, quantity as is). */
export function showValue(field, v) {
  if (EMPTY(v)) return '';
  if (field?.type === 'MONEY') return new Intl.NumberFormat('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(Number(v) / 100);
  if (field?.type === 'BOOL') return v ? 'Yes' : 'No';
  return String(v);
}

/** Money text for extras (minor units known to be money by their key). */
export const MONEY_KEYS = /(amount|value|price|total|variance|net|tax|gross|cost|clearing|paid|poValue|invValue)$/i;
