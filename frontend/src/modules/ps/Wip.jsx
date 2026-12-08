import { useState } from 'react';
import { Async, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { useAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import { ps } from '../../docs/docApi.js';
import { showValue } from '../../docs/fields.js';
import { hoursText } from './labour.js';
import { lastMonth, reconciles, varianceText } from './wip.js';

const money = (v) => showValue({ type: 'MONEY' }, v);

/** Unbilled revenue and WIP (WP-07): read only report, journal template download. Nothing here posts. */
export function WipReport() {
  const { can } = useAuth();
  const init = lastMonth();
  const [f, setF] = useState({ company: '1000', from: init.from, to: init.to });
  const [run, st] = useAction();
  const q = useQuery(() => ps.wip(f), [f.company, f.from, f.to]);
  const download = async () => {
    const j = await run(() => ps.wipJournal(f), 'Journal template downloaded. It is a template only: nothing was posted.');
    if (!j) return;
    const url = URL.createObjectURL(new Blob([j.content], { type: j.mediaType }));
    const a = document.createElement('a'); a.href = url; a.download = j.filename; a.click(); URL.revokeObjectURL(url);
  };
  return (
    <>
      <PageHeader title="Unbilled revenue and work in progress" subtitle="Approved hours at bill rates and posted project costs not yet covered by project invoices, at a period end." />
      <Card>
        <div className="form-grid" role="group" aria-label="WIP period">
          <label>Company code<input aria-label="WIP company" value={f.company} onChange={(e) => setF({ ...f, company: e.target.value })} /></label>
          <label>From<input aria-label="WIP from" value={f.from} onChange={(e) => setF({ ...f, from: e.target.value })} placeholder="YYYY-MM-DD" /></label>
          <label>To<input aria-label="WIP to" value={f.to} onChange={(e) => setF({ ...f, to: e.target.value })} placeholder="YYYY-MM-DD" /></label>
        </div>
      </Card>
      <Async q={q}>{(r) => (
        <>
          <p role="alert" data-testid="wip-banner"><strong>{r.banner}</strong></p>
          {r.warnings.length > 0 && <ul role="alert" data-testid="wip-warnings">{r.warnings.map((w) => <li key={w}>{w}</li>)}</ul>}
          {r.projects.length === 0 ? <Card><Empty>No projects in this company.</Empty></Card> : r.projects.map((p) => (
            <Card key={p.project} title={`${p.project} ${p.name} (${p.currency})`}>
              <table className="tbl compact" aria-label={`WIP of ${p.project}`}>
                <thead><tr><th>Month</th><th className="r">Hours</th><th className="r">Cost value</th><th className="r">Work done</th><th className="r">Billed applied</th><th className="r">Unbilled</th></tr></thead>
                <tbody>{p.rows.map((x) => <tr key={x.month}><td>{x.month}{x.inPeriod ? '' : ' (earlier)'}</td><td className="r num">{hoursText(x.hoursMilli)}</td><td className="r num">{money(x.costValue)}</td><td className="r num">{money(x.workValue)}</td><td className="r num">{money(x.billedApplied)}</td><td className="r num">{money(x.unbilled)}</td></tr>)}</tbody>
              </table>
              <p data-testid={`wip-rec-${p.project}`}>Billed before the period {money(p.reconciliation.billedBeforePeriod)} + billed in the period {money(p.reconciliation.billedInPeriod)} + unbilled at the period end {money(p.reconciliation.unbilledAtPeriodEnd)} = revenue recognised to date {money(p.reconciliation.revenueRecognisedToDate)}{reconciles(p.reconciliation) ? '' : ' (DOES NOT ADD UP)'}. Work done to date {money(p.reconciliation.workValueToDate)}; variance {money(p.reconciliation.variance)}.</p>
              {varianceText(p.reconciliation) && <p role="note">{varianceText(p.reconciliation)}</p>}
            </Card>
          ))}
          {r.totals.map((t) => <p key={t.currency} role="status" data-testid={`wip-total-${t.currency}`}>Total {t.currency}: unbilled at the period end <strong className="num">{money(t.unbilledAtPeriodEnd)}</strong>, billed in the period {money(t.billedInPeriod)}, variance {money(t.variance)}.</p>)}
          <p role="note">{r.note}</p>
          {can('ps.wip.read') && <div className="actions"><button className="btn" disabled={st.busy} onClick={download}>Download journal template (CSV)</button></div>}
          <Feedback state={st} />
        </>
      )}</Async>
    </>
  );
}
