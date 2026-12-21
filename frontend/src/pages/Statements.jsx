import { useState } from 'react';
import { useView } from '../modules/finance/hooks.jsx';
import { api, useQuery } from '../api.js';
import { FRAMEWORKS } from '../modules/finance/frameworks.js';
import { fyLabel } from '../modules/finance/dates.js';
import { PageHeader, Card, Amt, Badge, Async, Empty, StatusChip } from '../components/ui.jsx';

function BalanceSheet({ bs, onDrill }) {
  const side = (blocks, total, label) => (
    <table className="tbl stmt">
      <tbody>
        {blocks.map((b) => (
          <FragmentRows key={b.title} b={b} onDrill={onDrill} />
        ))}
        <tr className="total grand"><td>{label}</td><td className="r"><Amt v={total} /></td></tr>
      </tbody>
    </table>
  );
  return (
    <div className="grid2">
      <div><h3>Assets</h3>{side(bs.assets, bs.totalAssets, 'Total assets')}</div>
      <div><h3>Equity and liabilities</h3>{side(bs.equityLiab, bs.totalEquityLiab, 'Total equity and liabilities')}</div>
    </div>
  );
}

function FragmentRows({ b, onDrill }) {
  return (
    <>
      <tr className="h"><td colSpan={2}>{b.title}</td></tr>
      {b.lines.map((l) => (
        <tr key={l.key} className={l.synthetic ? 'synthetic' : ''}>{l.synthetic ? <td className="indent">{l.label}</td> : <LabelCell row={l} onDrill={onDrill} indent />}<td className="r"><Amt v={l.amount} /></td></tr>
      ))}
      <tr className="subtotal"><td>Total {b.title.toLowerCase()}</td><td className="r"><Amt v={b.total} /></td></tr>
    </>
  );
}

const shiftYear = (iso) => `${Number(iso.slice(0, 4)) - 1}${iso.slice(4)}`;
const pct = (bp) => (bp == null ? '' : `${(bp / 100).toFixed(1)}%`);

function Drill({ view, line, onClose }) {
  const q = useQuery(() => api.drillDown(view.company, view.framework, line.key, view.from, view.to), [line.key, view.company, view.framework, view.from, view.to]);
  return (
    <Card title={`Accounts behind: ${line.label}`} right={<button className="btn ghost" onClick={onClose}>Close</button>}>
      <Async q={q}>{(d) => d.rows.length === 0 ? <Empty>No postings on this line.</Empty> : (
        <table className="tbl compact" aria-label="Drill-down">
          <thead><tr><th>Account</th><th>Name</th><th className="r">{d.basis === 'BALANCE' ? `Balance at ${d.to}` : 'Period amount'}</th></tr></thead>
          <tbody>{d.rows.map((r) => <tr key={r.account}><td className="mono">{r.account}</td><td>{r.name}</td><td className="r"><Amt v={r.amount} /></td></tr>)}
            <tr className="total"><td colSpan={2}>Total (equals the statement line)</td><td className="r"><Amt v={d.total} /></td></tr></tbody>
        </table>
      )}</Async>
    </Card>
  );
}

const LabelCell = ({ row, onDrill, indent }) => (row.key
  ? <td className={indent ? 'indent' : ''}><button className="linklike" aria-label={`Drill into ${row.label}`} onClick={() => onDrill({ key: row.key, label: row.label })}>{row.label}</button></td>
  : <td className={indent ? 'indent' : ''}>{row.label}</td>);

function ComparativeIncome({ view, onDrill }) {
  const q = useQuery(() => api.comparativeIncome(view.company, view.framework, view.from, view.to, shiftYear(view.from), shiftYear(view.to)), [view.company, view.framework, view.from, view.to]);
  return (
    <Async q={q}>{(c) => (
      <Card title={`Comparative: ${c.from} to ${c.to} against ${c.priorFrom} to ${c.priorTo}`}>
        <table className="tbl stmt" aria-label="Comparative income statement">
          <thead><tr><th /><th className="r">Current</th><th className="r">Prior year</th><th className="r">Change</th><th className="r">%</th></tr></thead>
          <tbody>{c.rows.map((r, i) => r.t === 'h'
            ? <tr key={i} className="h"><td colSpan={5}>{r.label}</td></tr>
            : <tr key={i} className={r.t === 'c' ? (r.total ? 'total' : 'subtotal') : ''}><LabelCell row={r} onDrill={onDrill} indent={r.t === 'l'} /><td className="r"><Amt v={r.amount} /></td><td className="r"><Amt v={r.prior} /></td><td className="r"><Amt v={r.change} /></td><td className="r">{pct(r.changeBp)}</td></tr>)}</tbody>
        </table>
      </Card>
    )}</Async>
  );
}

function ComparativeBalance({ view, onDrill }) {
  const q = useQuery(() => api.comparativeBalance(view.company, view.framework, view.to, shiftYear(view.to)), [view.company, view.framework, view.to]);
  const side = (blocks, label, total, prior) => (
    <table className="tbl stmt" aria-label={label}>
      <thead><tr><th>{label}</th><th className="r">{view.to}</th><th className="r">{shiftYear(view.to)}</th><th className="r">Change</th></tr></thead>
      <tbody>{blocks.map((b) => (
        <FragmentCmp key={b.title} b={b} onDrill={onDrill} />
      ))}<tr className="total grand"><td>Total {label.toLowerCase()}</td><td className="r"><Amt v={total} /></td><td className="r"><Amt v={prior} /></td><td className="r"><Amt v={total - prior} /></td></tr></tbody>
    </table>
  );
  return (
    <Async q={q}>{(c) => (
      <Card title="Comparative balance sheet" right={<Badge tone={c.balanced ? 'green' : 'red'}>{c.balanced ? 'Balanced' : 'OUT OF BALANCE'}</Badge>}>
        {side(c.assets, 'Assets', c.totalAssets, c.priorTotalAssets)}
        {side(c.equityLiab, 'Equity and liabilities', c.totalEquityLiab, c.priorTotalEquityLiab)}
      </Card>
    )}</Async>
  );
}

function FragmentCmp({ b, onDrill }) {
  return (
    <>
      <tr className="h"><td colSpan={4}>{b.title}</td></tr>
      {b.lines.map((l) => (
        <tr key={l.key} className={l.synthetic ? 'synthetic' : ''}>{l.synthetic ? <td className="indent">{l.label}</td> : <LabelCell row={l} onDrill={onDrill} indent />}<td className="r"><Amt v={l.amount} /></td><td className="r"><Amt v={l.prior} /></td><td className="r"><Amt v={l.change} /></td></tr>
      ))}
    </>
  );
}

function CashFlow({ view }) {
  const q = useQuery(() => api.cashFlow(view.company, view.framework, view.from, view.to), [view.company, view.framework, view.from, view.to]);
  const section = (cf, name, title, total) => (
    <>
      <tr className="h"><td colSpan={2}>{title}</td></tr>
      {cf.rows.filter((r) => r.section === name).map((r, i) => <tr key={name + i}><td className="indent">{r.label}</td><td className="r"><Amt v={r.amount} /></td></tr>)}
      <tr className="subtotal"><td>Net cash from {title.toLowerCase()}</td><td className="r"><Amt v={total} /></td></tr>
    </>
  );
  return (
    <Async q={q}>{(cf) => (
      <Card title={`Cash flow statement (indirect) ${cf.from ?? ''} to ${cf.to}`} right={<Badge tone={cf.reconciled ? 'green' : 'red'}>{cf.reconciled ? 'Reconciles to cash' : 'DOES NOT RECONCILE'}</Badge>}>
        {cf.reviewLabel && <div className="alert amber" role="note" data-testid="cf-review-label"><StatusChip tone="warning">Not reviewed by a CA</StatusChip> {cf.reviewLabel}</div>}
        <table className="tbl stmt narrow" aria-label="Cash flow statement"><tbody>
          {section(cf, 'OPERATING', 'Operating activities', cf.operating)}
          {section(cf, 'INVESTING', 'Investing activities', cf.investing)}
          {section(cf, 'FINANCING', 'Financing activities', cf.financing)}
          <tr className="total"><td>Net change in cash</td><td className="r"><Amt v={cf.netChange} /></td></tr>
          <tr><td>Opening cash and cash equivalents</td><td className="r"><Amt v={cf.openingCash} /></td></tr>
          <tr className="total grand"><td>Closing cash and cash equivalents</td><td className="r"><Amt v={cf.closingCash} /></td></tr>
        </tbody></table>
        {cf.notes.map((n) => <p key={n} className="muted small">{n}</p>)}
      </Card>
    )}</Async>
  );
}

export default function Statements() {
  const view = useView();
  const fw = FRAMEWORKS[view.framework];
  const [tab, setTab] = useState('bs');
  const [compare, setCompare] = useState(false);
  const [drill, setDrill] = useState(null);
  const bsQ = useQuery(() => api.balanceSheet(view.company, view.framework, view.to), [view.company, view.framework, view.to]);
  const isQ = useQuery(() => api.incomeStatement(view.company, view.framework, view.from, view.to), [view.company, view.framework, view.from, view.to]);

  return (
    <>
      <PageHeader title="Financial statements" subtitle={fw.long} />
      <div className="tabs" role="tablist">
        <button role="tab" aria-selected={tab === 'bs'} className={tab === 'bs' ? 'on' : ''} onClick={() => setTab('bs')}>Balance sheet</button>
        <button role="tab" aria-selected={tab === 'is'} className={tab === 'is' ? 'on' : ''} onClick={() => setTab('is')}>{view.framework === 'IND_AS' ? 'Statement of profit and loss' : 'Income statement'}</button>
        <button role="tab" aria-selected={tab === 'cf'} className={tab === 'cf' ? 'on' : ''} onClick={() => setTab('cf')}>Cash flow</button>
      </div>
      {tab !== 'cf' && <label className="inline"><input type="checkbox" checked={compare} onChange={(e) => setCompare(e.target.checked)} /> Compare with the previous year</label>}
      {drill && <Drill view={view} line={drill} onClose={() => setDrill(null)} />}
      {tab === 'cf' ? <CashFlow view={view} /> : compare ? (tab === 'bs' ? <ComparativeBalance view={view} onDrill={setDrill} /> : <ComparativeIncome view={view} onDrill={setDrill} />) : tab === 'bs' ? (
        <Async q={bsQ}>
          {(bs) => (
            <Card title={`Balance sheet as at ${view.to}`} right={<Badge tone={bs.balanced ? 'green' : 'red'}>{bs.balanced ? 'Balanced' : 'OUT OF BALANCE'}</Badge>}>
              <BalanceSheet bs={bs} onDrill={setDrill} />
            </Card>
          )}
        </Async>
      ) : (
        <Async q={isQ}>
          {(is) => (
            <Card title={`${view.framework === 'IND_AS' ? 'Statement of profit and loss' : 'Income statement'} — ${fyLabel(view.fy)}`}>
              <table className="tbl stmt narrow">
                <tbody>
                  {is.rows.map((r, i) => r.t === 'h'
                    ? <tr key={i} className="h"><td colSpan={2}>{r.label}</td></tr>
                    : <tr key={i} className={r.t === 'c' ? (r.total ? 'total' : 'subtotal') : ''}><LabelCell row={r} onDrill={setDrill} indent={r.t === 'l'} /><td className="r"><Amt v={r.amount} /></td></tr>)}
                </tbody>
              </table>
            </Card>
          )}
        </Async>
      )}
      {fw.notes.map((n) => <p key={n} className="muted small">{n}</p>)}
    </>
  );
}
