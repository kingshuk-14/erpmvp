import { useEffect, useState } from 'react';
import { masterdata, org } from '../platform/platformApi.js';
import { records } from './docApi.js';

// Pick-list sources, cached per page load. A failed or forbidden lookup falls back to a plain text input (the server validates anyway).
const cache = new Map();
function load(key, fetcher) {
  if (!cache.has(key)) cache.set(key, fetcher().catch(() => null));
  return cache.get(key);
}
export const resetLookupCache = () => cache.clear();

function useOptions(key, fetcher) {
  const [opts, setOpts] = useState(undefined);
  useEffect(() => { let live = true; load(key, fetcher).then((o) => live && setOpts(o)); return () => { live = false; }; }, [key]);
  return opts;
}

const sourceFor = (field) => {
  switch (field.type) {
    case 'PARTNER': {
      // fields named vendor / customer only offer partners with that role (the server checks the role again)
      const role = /vendor/i.test(field.name) ? 'VENDOR' : /customer/i.test(field.name) ? 'CUSTOMER' : '';
      return [`partners:${role}`, () => masterdata.partners('', role).then((r) => r.map((p) => [p.number, `${p.number} · ${p.name}`]))];
    }
    case 'MATERIAL': return ['materials', () => masterdata.materials('').then((r) => r.map((m) => [m.number, `${m.number} · ${m.description}`]))];
    case 'CURRENCY': return ['currencies', () => masterdata.currencies().then((r) => r.filter((c) => c.active !== false).map((c) => [c.code, `${c.code} · ${c.name}`]))];
    case 'UOM': return ['uoms', () => masterdata.uoms().then((r) => r.map((u) => [u.code, `${u.code} · ${u.name}`]))];
    case 'COMPANY': return ['company', () => org.units('COMPANY_CODE').then((r) => r.map((u) => [u.key, `${u.key} · ${u.name}`]))];
    case 'PLANT': return ['plant', () => org.units('PLANT').then((r) => r.map((u) => [u.key, `${u.key} · ${u.name}`]))];
    case 'REF': return [`ref:${field.ref}`, null];
    default: return [null, null];
  }
};

/** One input of a document field, by the field's type. `moduleId` is needed for configuration pick lists (REF fields). */
export function FieldInput({ field, value, onChange, moduleId, disabled, id }) {
  const [key, fetcher] = sourceFor(field);
  const opts = useOptions(key ?? 'none', field.type === 'REF' ? () => records.lookup(moduleId, field.ref).then((r) => r.map((c) => [c.code, `${c.code} · ${c.name}`])) : (fetcher ?? (() => Promise.resolve(undefined))));
  const common = { id, disabled, 'aria-label': field.label, 'aria-required': field.required || undefined };
  switch (field.type) {
    case 'BOOL': return <input type="checkbox" {...common} checked={value === true} onChange={(e) => onChange(e.target.checked)} />;
    case 'DATE': return <input type="date" {...common} value={value} onChange={(e) => onChange(e.target.value)} />;
    case 'TEXTAREA': return <textarea rows={3} {...common} value={value} onChange={(e) => onChange(e.target.value)} />;
    case 'ENUM':
      return (
        <select {...common} value={value} onChange={(e) => onChange(e.target.value)}>
          <option value="">{field.required ? 'Select…' : '(none)'}</option>
          {field.options.map((o) => <option key={o} value={o}>{o}</option>)}
        </select>
      );
    case 'MONEY': case 'QTY': case 'NUMBER':
      return <input inputMode="decimal" className="amt" {...common} value={value} onChange={(e) => onChange(e.target.value)} placeholder={field.type === 'MONEY' ? '0.00' : ''} />;
    case 'PARTNER': case 'MATERIAL': case 'CURRENCY': case 'UOM': case 'COMPANY': case 'PLANT': case 'REF':
      if (Array.isArray(opts) && opts.length > 0) {
        return (
          <select {...common} value={value} onChange={(e) => onChange(e.target.value)}>
            <option value="">{field.required ? 'Select…' : '(none)'}</option>
            {opts.map(([v, label]) => <option key={v} value={v}>{label}</option>)}
            {value && !opts.some(([v]) => v === value) && <option value={value}>{value}</option>}
          </select>
        );
      }
      return <input {...common} value={value} onChange={(e) => onChange(e.target.value)} />;
    default: return <input {...common} value={value} onChange={(e) => onChange(e.target.value)} />;
  }
}
