import { useState } from 'react';
import { masterdata } from '../platform/platformApi.js';
import { useQuery } from '../api.js';
import { Async, Badge, Card, PageHeader, TileGrid } from '../components/ui.jsx';
import { useAuth } from '../platform/Auth.jsx';
import { Feedback, Field, useAction } from './common.jsx';

const ROLES = ['CUSTOMER', 'VENDOR', 'EMPLOYEE', 'BANK'];

function Partners() {
  const { can } = useAuth();
  const [search, setSearch] = useState('');
  const q = useQuery(() => masterdata.partners(search), [search]);
  const [run, st] = useAction();
  const blank = { kind: 'ORGANISATION', name: '', taxId: '', country: 'IN', email: '', city: '', roles: [] };
  const [f, setF] = useState(blank);
  const [taxHint, setTaxHint] = useState([]);
  const checkTax = async () => {
    if (!f.taxId.trim()) { setTaxHint([]); return; }
    try { const r = await masterdata.taxIdCheck(f.taxId.trim(), f.country); setTaxHint(r.enabled && !r.ok ? r.problems : []); } catch { setTaxHint([]); }
  };
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const toggleRole = (r) => setF({ ...f, roles: f.roles.includes(r) ? f.roles.filter((x) => x !== r) : [...f.roles, r] });
  const add = async (e) => {
    e.preventDefault();
    const body = { ...f, name: f.name.trim(), taxId: f.taxId || null, email: f.email || null, city: f.city || null, country: f.country ? f.country.toUpperCase() : null, active: true };
    const created = await run(() => masterdata.createPartner(body), 'Business partner created.');
    if (created) setF(blank);
  };
  return (
    <>
      <Feedback state={st} />
      <Card title="Business partners" right={<input className="search" aria-label="Search partners" placeholder="Search name or number" value={search} onChange={(e) => setSearch(e.target.value)} />}>
        <Async q={q}>{(rows) => (
          <table className="tbl compact">
            <thead><tr><th>Number</th><th>Name</th><th>Kind</th><th>Roles</th><th>Country</th><th>City</th><th>Status</th></tr></thead>
            <tbody>
              {rows.map((p) => (
                <tr key={p.number}>
                  <td className="mono">{p.number}</td><td>{p.name}</td><td>{p.kind}</td>
                  <td>{p.roles.map((r) => <Badge key={r} tone="brown">{r}</Badge>)}</td><td>{p.country}</td><td>{p.city}</td>
                  <td><Badge tone={p.active ? 'green' : 'gray'}>{p.active ? 'Active' : 'Inactive'}</Badge></td>
                </tr>
              ))}
              {rows.length === 0 && <tr><td colSpan="7" className="muted">No business partners found.</td></tr>}
            </tbody>
          </table>
        )}</Async>
      </Card>
      {can('masterdata.business_partner.create') && (
        <Card title="New business partner">
          <p className="muted small">The number is assigned from the BUSINESS_PARTNER number range.</p>
          <form onSubmit={add} className="form-grid" aria-label="New business partner">
            <Field label="Kind"><select value={f.kind} onChange={set('kind')}><option>ORGANISATION</option><option>PERSON</option></select></Field>
            <Field label="Name" className="span2"><input value={f.name} onChange={set('name')} /></Field>
            <Field label="Country (ISO-2)"><input value={f.country} onChange={set('country')} maxLength={2} /></Field>
            <Field label="Tax ID"><input value={f.taxId} onChange={set('taxId')} onBlur={checkTax} /></Field>
            {taxHint.length > 0 && <ul className="span2 muted" role="status" aria-label="GSTIN and PAN check">{taxHint.map((t) => <li key={t}>{t}</li>)}</ul>}
            <Field label="E-mail"><input value={f.email} onChange={set('email')} /></Field>
            <Field label="City"><input value={f.city} onChange={set('city')} /></Field>
            <fieldset className="roles"><legend>Roles</legend>{ROLES.map((r) => <label key={r} className="inline"><input type="checkbox" checked={f.roles.includes(r)} onChange={() => toggleRole(r)} />{r}</label>)}</fieldset>
            <div className="self-end"><button className="btn primary" disabled={st.busy || !f.name.trim()}>Create</button></div>
          </form>
        </Card>
      )}
    </>
  );
}

function Materials() {
  const q = useQuery(() => masterdata.materials(''), []);
  return (
    <Card title="Materials">
      <Async q={q}>{(rows) => (
        <table className="tbl compact">
          <thead><tr><th>Number</th><th>Description</th><th>Type</th><th>Base UoM</th><th>Status</th></tr></thead>
          <tbody>{rows.map((m) => <tr key={m.number}><td className="mono">{m.number}</td><td>{m.description}</td><td>{m.materialType}</td><td>{m.baseUom}</td><td><Badge tone={m.active ? 'green' : 'gray'}>{m.active ? 'Active' : 'Inactive'}</Badge></td></tr>)}
            {rows.length === 0 && <tr><td colSpan="5" className="muted">No materials.</td></tr>}</tbody>
        </table>
      )}</Async>
    </Card>
  );
}

function Reference() {
  const { can } = useAuth();
  const cur = useQuery(() => (can('masterdata.currency.read') ? masterdata.currencies() : Promise.resolve([])), []);
  const uom = useQuery(() => (can('masterdata.uom.read') ? masterdata.uoms() : Promise.resolve([])), []);
  return (
    <TileGrid kind="chart">
      <Card span={2} title="Currencies"><Async q={cur}>{(rows) => (
        <table className="tbl compact"><thead><tr><th>Code</th><th>Name</th><th>Minor units</th></tr></thead>
          <tbody>{rows.map((c) => <tr key={c.code}><td className="mono">{c.code}</td><td>{c.name}</td><td>{c.minorUnits}</td></tr>)}</tbody></table>
      )}</Async></Card>
      <Card span={2} title="Units of measure"><Async q={uom}>{(rows) => (
        <table className="tbl compact"><thead><tr><th>Code</th><th>Name</th><th>Dimension</th></tr></thead>
          <tbody>{rows.map((u) => <tr key={u.code}><td className="mono">{u.code}</td><td>{u.name}</td><td>{u.dimension}</td></tr>)}</tbody></table>
      )}</Async></Card>
    </TileGrid>
  );
}

function Rates() {
  const { can } = useAuth();
  const cur = useQuery(() => (can('masterdata.currency.read') ? masterdata.currencies() : Promise.resolve([])), []);
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const q = useQuery(() => masterdata.rates(from, to), [from, to]);
  const [run, st] = useAction();
  const blank = { fromCurrency: '', toCurrency: 'INR', validFrom: '', rate: '' };
  const [f, setF] = useState(blank);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const add = async (e) => {
    e.preventDefault();
    const created = await run(() => masterdata.createRate({ ...f, rate: f.rate.trim() === '' ? null : f.rate.trim() }), 'Exchange rate saved.');
    if (created) setF({ ...blank, toCurrency: f.toCurrency });
  };
  const codes = (cur.data ?? []).map((c) => c.code);
  return (
    <>
      <Feedback state={st} />
      <Card title="Exchange rates (type M, standard)" right={<div className="row-gap">
        <select value={from} onChange={(e) => setFrom(e.target.value)} aria-label="Filter from currency"><option value="">Any from</option>{codes.map((c) => <option key={c}>{c}</option>)}</select>
        <select value={to} onChange={(e) => setTo(e.target.value)} aria-label="Filter to currency"><option value="">Any to</option>{codes.map((c) => <option key={c}>{c}</option>)}</select></div>}>
        <Async q={q}>{(rows) => (
          <table className="tbl compact">
            <thead><tr><th>From</th><th>To</th><th>Type</th><th>Valid from</th><th className="r">Rate (1 from = ? to)</th><th>Entered by</th></tr></thead>
            <tbody>
              {rows.map((r) => <tr key={`${r.fromCurrency}${r.toCurrency}${r.rateType}${r.validFrom}`}><td>{r.fromCurrency}</td><td>{r.toCurrency}</td><td>{r.rateType}</td><td>{r.validFrom}</td><td className="r mono">{r.rate}</td><td>{r.createdBy}</td></tr>)}
              {rows.length === 0 && <tr><td colSpan="6" className="muted">No exchange rates yet. Foreign-currency postings need one.</td></tr>}
            </tbody>
          </table>
        )}</Async>
        <p className="muted small">A rate is history: it cannot be changed, add a new one with a later valid-from date. The rate in force on the posting date is used; an inverse rate is derived when only the opposite direction is maintained. Rates are stored with 10 decimals and converted half-up to the currency's minor unit.</p>
      </Card>
      {can('masterdata.exchange_rate.create') && (
        <Card title="New exchange rate">
          <form onSubmit={add} className="form-grid" aria-label="New exchange rate">
            <Field label="From currency"><select value={f.fromCurrency} onChange={set('fromCurrency')}><option value="">Select…</option>{codes.map((c) => <option key={c}>{c}</option>)}</select></Field>
            <Field label="To currency"><select value={f.toCurrency} onChange={set('toCurrency')}>{codes.map((c) => <option key={c}>{c}</option>)}</select></Field>
            <Field label="Valid from"><input type="date" value={f.validFrom} onChange={set('validFrom')} /></Field>
            <Field label="Rate"><input value={f.rate} onChange={set('rate')} inputMode="decimal" placeholder="e.g. 83.25" /></Field>
            <div className="self-end"><button className="btn primary" disabled={st.busy || !f.fromCurrency || !f.validFrom || !f.rate}>Save rate</button></div>
          </form>
        </Card>
      )}
    </>
  );
}

export default function MasterData() {
  const { can } = useAuth();
  const tabs = [['bp', 'Business partners', 'masterdata.business_partner.read', Partners], ['mat', 'Materials', 'masterdata.material.read', Materials], ['ref', 'Currencies & units', 'masterdata.currency.read', Reference], ['fx', 'Exchange rates', 'masterdata.exchange_rate.read', Rates]]
    .filter(([, , p]) => can(p));
  const [tab, setTab] = useState(tabs[0]?.[0]);
  const Active = tabs.find((t) => t[0] === tab)?.[3];
  return (
    <>
      <PageHeader title="Master data" subtitle="Shared business partners, materials, currencies and units. Modules reference these by number; they never keep copies." />
      <div className="tabs" role="tablist">{tabs.map(([k, label]) => <button key={k} role="tab" aria-selected={tab === k} className={tab === k ? 'on' : ''} onClick={() => setTab(k)}>{label}</button>)}</div>
      {Active ? <Active /> : <div className="empty">No master data you may read.</div>}
    </>
  );
}
