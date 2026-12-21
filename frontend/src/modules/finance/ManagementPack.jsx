import { useState } from 'react';
import { Button, Card, EmptyState, ErrorState, PageHeader, StatusChip } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { fiPacks } from '../../docs/docApi.js';
import { showValue } from '../../docs/fields.js';
import { useView } from './hooks.jsx';
import { downloadText } from '../../docs/download.js';

const m = (v) => (v == null ? '' : showValue({ type: 'MONEY' }, v));

function Rows({ rows, comparative }) {
  return rows.map((r, i) => (
    <tr key={i} className={r.total ? 'total' : ''}><td>{r.label}</td><td className="r num">{m(r.amount)}</td>{comparative && <td className="r num">{m(r.prior)}</td>}</tr>
  ));
}

function Block({ b, comparative }) {
  return (
    <>
      <tr className="h"><td colSpan={comparative ? 3 : 2}>{b.title}</td></tr>
      {b.lines.map((l) => <tr key={l.key}><td className="indent">{l.label}</td><td className="r num">{m(l.amount)}</td>{comparative && <td className="r num">{m(l.prior)}</td>}</tr>)}
      <tr className="subtotal"><td>Total {b.title.toLowerCase()}</td><td className="r num">{m(b.total)}</td>{comparative && <td className="r num">{m(b.priorTotal)}</td>}</tr>
    </>
  );
}

/**
 * Management pack (FI-012): the income statement, balance sheet and cash flow of one company for one period in one framework, with the labels the pack carries: a management
 * pack, statutory layouts held (A-304), and, on the cash flow, that its presentation mapping is not yet reviewed by a chartered accountant. CSV export carries the same labels.
 */
export function ManagementPackPage() {
  const view = useView();
  const { company } = view;
  const [code, setCode] = useState('');
  const [period, setPeriod] = useState({ from: '', to: '' });
  const [asked, setAsked] = useState(null);
  const packs = useQuery(() => (company ? fiPacks.list(company) : Promise.resolve([])), [company]);
  const list = packs.data ?? [];
  const chosen = code || list[0]?.code || '';
  const from = period.from || view.from, to = period.to || view.to;
  const q = useQuery(() => (asked ? fiPacks.run(asked.code, asked.company, asked.from, asked.to) : Promise.resolve(null)), [asked?.code, asked?.company, asked?.from, asked?.to]);
  const r = q.data;
  const cmp = !!r?.pack.comparative;
  const exp = async () => { const x = await fiPacks.exportCsv(asked.code, asked.company, asked.from, asked.to); downloadText(x.filename, x.content, x.mediaType); };
  return (
    <>
      <PageHeader title="Management pack" subtitle="Income statement, balance sheet and cash flow for a period, with comparatives. Management information: statutory layouts are held for chartered accountant sign-off (approval A-304)." />
      <Card>
        <div className="form-grid">
          <label>Pack<select aria-label="Pack" value={chosen} onChange={(e) => setCode(e.target.value)}>{list.map((p) => <option key={p.code} value={p.code}>{p.name ?? p.code}{p.builtIn ? ' (built in)' : ''}</option>)}</select></label>
          <label>From<input type="date" aria-label="Pack from" value={from} onChange={(e) => setPeriod({ ...period, from: e.target.value })} /></label>
          <label>To<input type="date" aria-label="Pack to" value={to} onChange={(e) => setPeriod({ ...period, to: e.target.value })} /></label>
          <div className="self-end"><Button variant="primary" disabled={!chosen || !from || !to} onClick={() => setAsked({ code: chosen, company, from, to })}>Run pack</Button></div>
        </div>
      </Card>
      {packs.error && <ErrorState errors={packs.error.errors ?? [String(packs.error)]} />}
      {!asked && !packs.loading && <EmptyState title="No pack run yet" icon="inbox">Pick a pack and a period, then run it.</EmptyState>}
      {q.error && <ErrorState errors={q.error.errors ?? [String(q.error)]} />}
      {r && (
        <>
          <div className="alert amber" role="note" data-testid="pack-labels">{r.labels.map((l) => <p key={l}><StatusChip tone="warning">Label</StatusChip> {l}</p>)}</div>
          <Card title={`${r.pack.name ?? r.pack.code}: ${r.companyCode}, ${r.currency}, ${r.from} to ${r.to}`} right={<Button size="sm" onClick={exp}>Download CSV</Button>}>
            {r.incomeStatement && (
              <table className="tbl stmt narrow" aria-label="Pack income statement"><caption>Income statement</caption>
                <thead><tr><th /><th className="r">Period</th>{cmp && <th className="r">Prior period</th>}</tr></thead><tbody><Rows rows={r.incomeStatement.rows} comparative={cmp} /></tbody></table>
            )}
            {r.balanceSheet && (
              <table className="tbl stmt narrow" aria-label="Pack balance sheet"><caption>Balance sheet at {r.balanceSheet.asOf ?? r.to}</caption>
                <thead><tr><th /><th className="r">Amount</th>{cmp && <th className="r">Prior</th>}</tr></thead>
                <tbody>{[...r.balanceSheet.assets, ...r.balanceSheet.equityLiab].map((b) => <Block key={b.title} b={b} comparative={cmp} />)}</tbody></table>
            )}
            {r.cashFlow && (
              <table className="tbl stmt narrow" aria-label="Pack cash flow"><caption>Cash flow (indirect): <StatusChip tone="warning">mapping not reviewed by a CA</StatusChip></caption>
                <tbody>
                  {r.cashFlow.rows.map((x, i) => <tr key={i}><td>{x.section.toLowerCase()}: {x.label}</td><td className="r num">{m(x.amount)}</td></tr>)}
                  <tr className="total"><td>Net change in cash</td><td className="r num">{m(r.cashFlow.netChange)}</td></tr>
                  <tr><td>Reconciles to cash</td><td className="r">{r.cashFlow.reconciled ? 'yes' : 'NO'}</td></tr>
                </tbody></table>
            )}
          </Card>
        </>
      )}
    </>
  );
}
