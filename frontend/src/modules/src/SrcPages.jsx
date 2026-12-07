import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { Async, Badge, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { useAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import { src } from '../../docs/docApi.js';
import { T, money, pct } from './SrcExtras.jsx';

const TONE = { LOW: 'green', MEDIUM: 'orange', HIGH: 'red', A: 'green', B: 'orange', C: 'red' };
const Period = ({ f, setF, onGo }) => (
  <form className="form-grid" aria-label="Period" onSubmit={(e) => { e.preventDefault(); onGo(); }}>
    <label>From<input value={f.from} onChange={(e) => setF({ ...f, from: e.target.value })} placeholder="YYYY-MM-DD" /></label>
    <label>To<input value={f.to} onChange={(e) => setF({ ...f, to: e.target.value })} placeholder="YYYY-MM-DD" /></label>
    <label>Company code<input value={f.company} onChange={(e) => setF({ ...f, company: e.target.value })} /></label>
    <div className="self-end"><button className="btn primary">Show</button></div>
  </form>
);

/** Spend by category, vendor and month, contract compliance, savings and ESG: the same figures the copilot reads. */
export function Analytics() {
  const { can } = useAuth();
  const [f, setF] = useState({ from: '', to: '', company: '' });
  const [applied, setApplied] = useState(f);
  const [run, st] = useAction();
  const spend = useQuery(() => src.spend(applied), [JSON.stringify(applied)]);
  const comp = useQuery(() => src.compliance(applied), [JSON.stringify(applied)]);
  const sav = useQuery(() => src.savings(), []);
  const esg = useQuery(() => src.esg({ from: applied.from, to: applied.to }), [JSON.stringify(applied)]);
  return (
    <>
      <PageHeader title="Spend and compliance" subtitle="Ordered and invoiced spend from purchase orders (excluding drafts and cancelled), compared with contracts, with savings and supplier sustainability data. Amounts in order currency." />
      <Period f={f} setF={setF} onGo={() => setApplied(f)} />
      <Feedback state={st} />
      <Card title="Spend">
        <Async q={spend}>{(s) => (
          <>
            <p role="status">Ordered <strong className="num">{money(s.totalOrdered)}</strong>, invoiced <strong className="num">{money(s.totalInvoiced)}</strong> over {s.lines} order line(s).{s.mixedCurrencies && <Badge tone="orange" title={s.currencies.join(', ')}>mixed currencies: totals are not converted</Badge>}</p>
            <div className="cols">
              <div><h4>By category</h4><T label="Spend by category" cols={[['category', 'Category'], ['ordered', 'Ordered', true, money], ['shareBp', 'Share', true, (v) => pct(v)]]} rows={s.byCategory} /></div>
              <div><h4>By vendor</h4><T label="Spend by vendor" cols={[['vendor', 'Vendor'], ['ordered', 'Ordered', true, money], ['shareBp', 'Share', true, (v) => pct(v)]]} rows={s.byVendor} /></div>
            </div>
            <h4>By month</h4><T label="Spend by month" cols={[['month', 'Month'], ['ordered', 'Ordered', true, money], ['invoiced', 'Invoiced', true, money]]} rows={s.byMonth} />
          </>
        )}</Async>
      </Card>
      <Card title="Contract compliance" right={can('src.compliance.scan') && <button className="btn" onClick={() => run(() => src.scan({ from: applied.from, to: applied.to }), 'Scan finished; alerts raised for new findings.')}>Raise alerts for findings</button>}>
        <Async q={comp}>{(c) => (
          <>
            <p role="status">Spend under contract coverage: {pct(c.underManagementBp)}. Maverick spend <strong className="num">{money(c.maverickSpend)}</strong> ({pct(c.maverickBp)} of total).</p>
            <T label="Compliance findings" cols={[['type', 'Finding'], ['po', 'Order'], ['vendor', 'Vendor'], ['material', 'Material'], ['value', 'Value', true, money], ['impact', 'Estimated impact', true, money], ['message', 'Detail']]} rows={c.findings} empty="No findings." />
            <h4>Contract utilisation</h4>
            <T label="Contract utilisation" cols={[['contract', 'Contract'], ['vendor', 'Vendor'], ['material', 'Material'], ['utilisationBp', 'Used', true, (v) => pct(v)], ['over', 'Over limit', false, (v) => (v ? 'YES' : '')]]} rows={c.utilisation} empty="No contract has a maximum quantity." />
          </>
        )}</Async>
      </Card>
      <Card title="Savings tracking">
        <Async q={sav}>{(s) => (
          <>
            <p role="status">Negotiated savings <strong className="num">{money(s.negotiatedTotal)}</strong>, realised so far <strong className="num">{money(s.realisedTotal)}</strong> (from actual order lines at the negotiated price).</p>
            <T label="Savings initiatives" cols={[['saving', 'Initiative'], ['title', 'Title'], ['vendor', 'Vendor'], ['status', 'Status'], ['negotiated', 'Negotiated', true, money], ['realised', 'Realised', true, money]]} rows={s.initiatives} empty="No savings initiatives." />
          </>
        )}</Async>
      </Card>
      <Card title="Sustainability and diversity">
        <Async q={esg}>{(e) => (
          <>
            <T label="Sustainability and diversity" cols={[['group', 'Group'], ['spend', 'Spend', true, money], ['profileCoverageBp', 'Spend with a profile', true, pct], ['smallEnterpriseBp', 'Small', true, pct], ['minorityOwnedBp', 'Minority-owned', true, pct], ['womenOwnedBp', 'Women-owned', true, pct], ['localSupplierBp', 'Local', true, pct], ['esgScoreAvg', 'Avg ESG score', true], ['estimatedEmissionsKg', 'Est. kg CO2e', true]]} rows={e.groups} empty="No spend in the period." />
            <p className="muted small">{e.note}</p>
          </>
        )}</Async>
      </Card>
    </>
  );
}

/** Everything about one supplier on a page: profile, scorecard, risk, spend, contracts, open orders, quality and alerts. */
export function Supplier360() {
  const [sp, setSp] = useSearchParams();
  const [vendor, setVendor] = useState(sp.get('vendor') ?? '');
  const [run, st] = useAction();
  const [res, setRes] = useState(null);
  const load = async (v) => setRes(await run(() => src.supplier360(v), 'Supplier loaded.'));
  return (
    <>
      <PageHeader title="Supplier 360" subtitle="Qualification, scorecard, risk, spend, contracts, open orders, quality notifications and alerts of one supplier." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Supplier lookup" onSubmit={(e) => { e.preventDefault(); setSp({ vendor }); load(vendor); }}>
          <label>Vendor number *<input aria-label="Vendor" value={vendor} onChange={(e) => setVendor(e.target.value)} placeholder="BP00000002" /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !vendor}>Show</button></div>
        </form>
      </Card>
      {res && (
        <>
          <Card title={`Supplier ${res.vendor}`}>
            <p role="status">Qualification <Badge tone={res.profile?.status === 'QUALIFIED' ? 'green' : 'orange'}>{res.profile?.status ?? 'no profile'}</Badge> {res.scorecard && <>Scorecard <Badge tone={TONE[res.scorecard.tier]}>{res.scorecard.tier}</Badge> {res.scorecard.overall}/100</>} {res.risk && <>Risk <Badge tone={TONE[res.risk.tier]}>{res.risk.tier}</Badge> {res.risk.score}/100</>}</p>
            <p className="small">Spend in the last {res.spendMonths} months <strong className="num">{money(res.spend)}</strong> (invoiced {money(res.invoiced)}) on {res.orders} order(s), {res.openOrderLines} line(s) not yet fully received. Invited to {res.eventsInvited} event(s), submitted {res.bidsSubmitted} bid(s), won {res.bidsWon}. Open queries {res.openQueries}, open alerts {res.openAlerts}.</p>
            {res.risk?.notes?.length > 0 && <ul className="small" aria-label="Risk notes">{res.risk.notes.map((n) => <li key={n}>{n}</li>)}</ul>}
          </Card>
          <Card title="Top materials"><T label="Top materials of the supplier" cols={[['material', 'Material'], ['spend', 'Spend', true, money]]} rows={res.topMaterials} /></Card>
          <Card title="Contracts"><T label="Contracts of the supplier" cols={[['contract', 'Contract'], ['status', 'Status'], ['validTo', 'Valid until']]} rows={res.contracts} /></Card>
          <Card title="Equipment from this supplier (Plant Maintenance)"><T label="Equipment of the supplier" cols={[['equipment', 'Equipment'], ['name', 'Name'], ['plant', 'Plant'], ['status', 'Status'], ['breakdowns', 'Breakdowns', true], ['openNotifications', 'Open notifications', true], ['lastBreakdown', 'Last breakdown']]} rows={res.assets} empty="No equipment in the asset register names this supplier." /></Card>
          <Card title="Documents"><T label="Documents of the supplier" cols={[['document', 'Document'], ['docType', 'Type'], ['status', 'Status'], ['validTo', 'Valid until']]} rows={res.documents} /></Card>
        </>
      )}
    </>
  );
}

/** Scorecards and risk of every supplier, with the runs that compute them. */
export function RiskAndScorecards() {
  const { can } = useAuth();
  const [run, st] = useAction();
  const risk = useQuery(() => src.riskOverview(), []);
  const [period, setPeriod] = useState({ from: '', to: '' });
  const [sweep, setSweep] = useState(null);
  return (
    <>
      <PageHeader title="Supplier risk and scorecards" subtitle="Risk combines financial health, country, ESG and compliance, and single-source dependency with the weights in the configuration; scorecards weigh on-time delivery, quality acceptance and responsiveness. Scores are calculated from your own data and rules, not from a rating agency." />
      <Feedback state={st} />
      <Card title="Runs">
        <div className="actions">
          {can('src.risk.run') && <button className="btn" onClick={() => run(() => src.refreshRisk(), 'Risk scores refreshed.')}>Refresh risk scores</button>}
          {can('src.contract.sweep') && <button className="btn" onClick={async () => setSweep(await run(() => src.contractSweep(), 'Contract sweep finished.'))}>Run contract expiry sweep</button>}
          {can('src.compliance.scan') && <button className="btn" onClick={async () => setSweep(await run(() => src.onboardingSweep(), 'Document and qualification sweep finished.'))}>Run document and qualification sweep</button>}
        </div>
        {can('src.scorecard.run') && (
          <form className="form-grid" aria-label="Scorecard run" onSubmit={(e) => { e.preventDefault(); run(() => src.runScorecards(period), 'Scorecards calculated.'); }}>
            <label>From<input value={period.from} onChange={(e) => setPeriod({ ...period, from: e.target.value })} placeholder="YYYY-MM-DD (default: 12 months ago)" /></label>
            <label>To<input value={period.to} onChange={(e) => setPeriod({ ...period, to: e.target.value })} placeholder="YYYY-MM-DD (default: today)" /></label>
            <div className="self-end"><button className="btn primary" disabled={st.busy}>Calculate scorecards</button></div>
          </form>
        )}
        {sweep && <pre className="small" aria-label="Sweep result">{JSON.stringify(sweep)}</pre>}
      </Card>
      <Card title="Risk ranking">
        <Async q={risk}>{(rows) => rows.length === 0 ? <Empty>No risk scores yet; refresh them.</Empty> : (
          <table className="tbl compact" aria-label="Risk ranking">
            <thead><tr><th>Vendor</th><th className="r">Score</th><th>Tier</th><th>Signals</th><th>Notes</th></tr></thead>
            <tbody>{rows.map((r) => (
              <tr key={r.vendor}><td><Link to={`/src/supplier360?vendor=${r.vendor}`}>{r.vendor}</Link></td><td className="r num">{r.score}</td><td><Badge tone={TONE[r.tier]}>{r.tier}</Badge></td>
                <td className="small">{Object.entries(r.signals ?? {}).map(([k, v]) => `${k} ${v}`).join(', ')}</td><td className="small">{(r.notes ?? []).join('; ')}</td></tr>
            ))}</tbody>
          </table>
        )}</Async>
      </Card>
      <p className="small"><Link to="/src/scorecard">Scorecards list</Link> | <Link to="/src/srcalert">Alerts</Link></p>
    </>
  );
}

/** Supplier shortlist with the points behind every score, and price benchmarking against what was paid, contracted and awarded before (SRC-006). */
export function Shortlist() {
  const [f, setF] = useState({ material: '', category: '' });
  const [bm, setBm] = useState({ material: '', offered: '' });
  const [run, st] = useAction();
  const [rows, setRows] = useState(null);
  const [bench, setBench] = useState(null);
  return (
    <>
      <PageHeader title="Supplier shortlist and price benchmark" subtitle="Ranks the supplier base for a material or category by qualification, track record, contracts, scorecard and risk. The points of every factor are configuration (Admin Console, src.shortlist.*) and are shown so the ranking can be explained. The ranking is rule-based, not machine learning." />
      <Feedback state={st} />
      <Card title="Shortlist">
        <form className="form-grid" aria-label="Shortlist form" onSubmit={async (e) => { e.preventDefault(); setRows(await run(() => src.shortlist({ material: f.material || undefined, category: f.category || undefined }), 'Shortlist ready.')); }}>
          <label>Material<input aria-label="Shortlist material" value={f.material} onChange={(e) => setF({ ...f, material: e.target.value })} /></label>
          <label>Category<input aria-label="Shortlist category" value={f.category} onChange={(e) => setF({ ...f, category: e.target.value })} /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || (!f.material && !f.category)}>Shortlist suppliers</button></div>
        </form>
        {rows && (rows.length === 0 ? <Empty>No supplier matches.</Empty> : rows.map((r, i) => (
          <div key={r.vendor} className="subcard">
            <h4>{i + 1}. {r.vendor} <Badge tone={r.status === 'QUALIFIED' ? 'green' : 'orange'}>{r.status}</Badge> <strong className="num">{r.score} points</strong></h4>
            <T label={`Factors of ${r.vendor}`} cols={[['factor', 'Factor'], ['points', 'Points', true], ['detail', 'Why']]} rows={r.factors} />
          </div>
        )))}
      </Card>
      <Card title="Price benchmark">
        <form className="form-grid" aria-label="Benchmark form" onSubmit={async (e) => { e.preventDefault(); setBench(await run(() => src.benchmark(bm.material, bm.offered ? Number(bm.offered) : undefined), 'Benchmark ready.')); }}>
          <label>Material *<input aria-label="Benchmark material" value={bm.material} onChange={(e) => setBm({ ...bm, material: e.target.value })} /></label>
          <label>Offered unit price (minor units)<input aria-label="Offered price" value={bm.offered} onChange={(e) => setBm({ ...bm, offered: e.target.value })} /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !bm.material}>Benchmark</button></div>
        </form>
        {bench && (
          <p role="status" className="small" aria-label="Benchmark result">Verdict <Badge tone={bench.verdict === 'IN_RANGE' ? 'green' : 'orange'}>{bench.verdict ?? 'n/a'}</Badge> from {bench.samples} past order line(s). Median {bench.median ?? '–'}, last {bench.last ?? '–'}; contract prices {(bench.contractPrices ?? []).join(', ') || 'none'}; awarded prices {(bench.awardedPrices ?? []).join(', ') || 'none'}.</p>
        )}
      </Card>
    </>
  );
}
