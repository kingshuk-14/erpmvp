import { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Async, Badge, Card, Empty } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { useAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import { mm, src } from '../../docs/docApi.js';
import { handoff } from './handoffApi.js';
import { showValue } from '../../docs/fields.js';

export const money = (v) => showValue({ type: 'MONEY' }, v);
const pct = (bp) => (bp == null ? '–' : `${(bp / 100).toFixed(1)}%`);
const T = ({ label, cols, rows, empty = 'None.' }) => (rows ?? []).length === 0 ? <Empty>{empty}</Empty> : (
  <table className="tbl compact" aria-label={label}>
    <thead><tr>{cols.map(([, h, r]) => <th key={h} className={r ? 'r' : ''}>{h}</th>)}</tr></thead>
    <tbody>{rows.map((row, i) => <tr key={row.key ?? row.number ?? row.bid ?? i}>{cols.map(([k, h, r, fmt]) => <td key={h} className={r ? 'r num' : ''}>{fmt ? fmt(row[k], row) : String(row[k] ?? '')}</td>)}</tr>)}</tbody>
  </table>
);
export { T, pct };

/** Comparative statement with the five weighted criteria, disqualified bids, CSV export and the order raised from the award. */
export function Comparison({ doc }) {
  const { can } = useAuth();
  const [run, st] = useAction();
  const nav = useNavigate();
  const [plant, setPlant] = useState('');
  const [hand, setHand] = useState(null);
  const show = can('src.comparison.read') && ['PUBLISHED', 'CLOSED', 'AWARDED', 'COMPLETED'].includes(doc.status) && (doc.data.rfxType ?? 'RFQ') !== 'RFI';
  const q = useQuery(() => (show ? src.comparison(doc.number) : Promise.resolve(null)), [doc.number, doc.status, doc.version]);
  if (!q.data) return null;
  const c = q.data;
  const w = c.weights ?? {};
  const download = async () => {
    const f = await src.comparisonExport(doc.number);
    const url = URL.createObjectURL(new Blob([f.content], { type: f.mediaType ?? 'text/csv' }));
    const a = document.createElement('a'); a.href = url; a.download = f.filename; a.click(); URL.revokeObjectURL(url);
  };
  return (
    <Card title="Comparative statement" right={<><Badge tone="green">Recommended: {c.recommendedBid ?? 'none'}</Badge> <button className="btn" onClick={download}>Export CSV</button></>}>
      <Feedback state={st} />
      {c.bids.length === 0 ? <Empty>No submitted bids yet.</Empty> : (
        <>
          <table className="tbl compact" aria-label="Bid comparison">
            <thead><tr><th>Rank</th><th>Bid</th><th>Vendor</th><th className="r">Total</th><th className="r">Lead time (days)</th><th className="r">Technical</th><th className="r">Price score</th><th className="r">Technical score</th><th className="r">Delivery score</th><th className="r">Weighted</th></tr></thead>
            <tbody>{c.bids.map((b) => (
              <tr key={b.bid}><td>{b.rank ?? '–'}</td><td className="mono">{b.bid}</td>
                <td>{b.vendor}{!b.complete && <Badge tone="orange" title="Does not price every line">incomplete</Badge>}{b.disqualified && <Badge tone="red" title="A knock-out question was failed">disqualified</Badge>}</td>
                <td className="r num">{money(b.total)}</td><td className="r num">{b.leadTimeDays}</td>
                <td className="r num" title={b.technicalSource}>{b.technical}</td><td className="r num">{b.priceScoreBp / 100}</td><td className="r num">{b.technicalScoreBp / 100}</td><td className="r num">{b.deliveryScoreBp / 100}</td><td className="r num"><strong>{b.weightedBp / 100}</strong></td></tr>
            ))}</tbody>
          </table>
          <p className="muted small">Weights (Admin Console, Configuration items): price {w.price / 100}%, technical {w.technical / 100}%, delivery {w.delivery / 100}%{w.sustainability ? `, sustainability ${w.sustainability / 100}%` : ''}{w.performance ? `, past performance ${w.performance / 100}%` : ''}. Only bids that price every line are ranked; a disqualified bid is never recommended.</p>
        </>
      )}
      {doc.status === 'AWARDED' && can('mm.award.handoff') && (
        <div className="actions" aria-label="Hand-off to purchasing">
          <button className="btn" disabled={st.busy} onClick={async () => { const h = await run(() => handoff.award(doc.number), 'Handed over to purchasing.'); if (h) setHand(h); }}>Hand over price conditions and vendor data to purchasing</button>
          {hand && <span role="status" className="small">{hand.alreadyDone ? 'Already handed over: ' : 'Created: '}{(hand.priceConditions ?? []).map((n) => <Link key={n} className="mono" to={`/mm/pricecond/${n}`}>{n}</Link>)} {hand.vendorData && <Link className="mono" to={`/mm/vendorpurch/${hand.vendorData}`}>{hand.vendorData}</Link>}</span>}
        </div>
      )}
      {doc.status === 'AWARDED' && can('mm.po.convert') && (
        <form className="form-grid" aria-label="Order from award" onSubmit={async (e) => { e.preventDefault(); const po = await run(() => mm.fromAward({ event: doc.number, plant: plant || undefined }), 'Draft purchase order created.'); if (po) nav(`/mm/po/${po.number}`); }}>
          <label>Plant (if the event has none)<input value={plant} onChange={(e) => setPlant(e.target.value)} placeholder={doc.data.plant ?? '1010'} /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy}>Create purchase order from award</button></div>
        </form>
      )}
    </Card>
  );
}

/** Questionnaire evaluation: answers, automatic scores, free-text answers that need a hand score, knock-outs; follow-up event for an RFI/RFP. */
export function Evaluation({ doc }) {
  const { can } = useAuth();
  const nav = useNavigate();
  const [run, st] = useAction();
  const [scores, setScores] = useState({});
  const [fu, setFu] = useState({ rfxType: 'RFQ', topN: 2, deadline: '', title: '' });
  const has = (doc.data.questions ?? []).length > 0;
  const q = useQuery(() => (has && can('src.comparison.read') ? src.evaluation(doc.number) : Promise.resolve(null)), [doc.number, doc.version, doc.status]);
  if (!has || !q.data) return null;
  const ev = q.data;
  const resp = ev.responses ?? [];
  return (
    <Card title="Questionnaire evaluation">
      <Feedback state={st} />
      {resp.length === 0 ? <Empty>No responses yet.</Empty> : resp.map((r) => (
        <div key={r.response} className="subcard">
          <h4><Link className="mono" to={`/src/rfxresp/${r.response}`}>{r.response}</Link> {r.vendor} <Badge tone={r.status === 'SCORED' ? 'green' : 'gray'}>{r.status}</Badge> {r.disqualified && <Badge tone="red">disqualified</Badge>} {r.scoreBp != null && <strong>{r.scoreBp / 100} / 100</strong>}</h4>
          <table className="tbl compact" aria-label={`Answers of ${r.vendor}`}>
            <thead><tr><th>#</th><th>Section</th><th>Question</th><th>Answer</th><th className="r">Score</th></tr></thead>
            <tbody>{ev.questions.map((qu) => {
              const manual = (r.pendingManual ?? []).map(String).includes(String(qu.qNo)) && r.status === 'SUBMITTED';
              return (
                <tr key={qu.qNo}><td>{qu.qNo}</td><td>{qu.section}</td><td>{qu.question}{qu.knockout && <Badge tone="red" title="Knock-out">K.O.</Badge>}</td><td>{r.answers?.[qu.qNo] ?? ''}</td>
                  <td className="r">{manual && can('src.rfxresp.scores')
                    ? <input type="number" min="0" max="100" aria-label={`Score for ${r.response} question ${qu.qNo}`} style={{ width: '5em' }} value={scores[`${r.response}:${qu.qNo}`] ?? ''} onChange={(e) => setScores({ ...scores, [`${r.response}:${qu.qNo}`]: e.target.value })} />
                    : (r.scores?.[qu.qNo] ?? '')}</td></tr>
              );
            })}</tbody>
          </table>
          {r.sectionScoresBp && <p className="muted small">Sections: {Object.entries(r.sectionScoresBp).map(([k, v]) => `${k} ${pct(v)}`).join(' | ')}</p>}
          {(r.pendingManual ?? []).length > 0 && r.status === 'SUBMITTED' && can('src.rfxresp.scores') && (
            <button className="btn" onClick={() => run(() => src.enterScores(r.response, Object.fromEntries((r.pendingManual ?? []).map((n) => [String(n), Number(scores[`${r.response}:${n}`])]).filter(([, v]) => Number.isFinite(v)))), 'Scores saved.')}>Save hand scores of {r.vendor}</button>
          )}
        </div>
      ))}
      {['CLOSED', 'COMPLETED'].includes(doc.status) && can('src.rfq.create') && resp.some((r) => r.status === 'SCORED') && (
        <form className="form-grid" aria-label="Follow-up event" onSubmit={async (e) => { e.preventDefault(); const n = await run(() => src.followUp(doc.number, { rfxType: fu.rfxType, topN: Number(fu.topN), title: fu.title || undefined, deadline: fu.deadline }), 'Follow-up event created.'); if (n) nav(`/src/rfq/${n.number}`); }}>
          <label>Follow-up type<select value={fu.rfxType} onChange={(e) => setFu({ ...fu, rfxType: e.target.value })}><option>RFQ</option><option>RFP</option></select></label>
          <label>Suppliers that go through<input type="number" min="1" value={fu.topN} onChange={(e) => setFu({ ...fu, topN: e.target.value })} /></label>
          <label>Response deadline *<input value={fu.deadline} onChange={(e) => setFu({ ...fu, deadline: e.target.value })} placeholder="YYYY-MM-DD" /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !fu.deadline}>Create follow-up event with the best suppliers</button></div>
        </form>
      )}
    </Card>
  );
}

/** Guided onboarding checklist of a supplier registration. */
export function Onboarding({ doc }) {
  const { can } = useAuth();
  const q = useQuery(() => (can('src.onboarding.read') && !['APPROVED', 'REJECTED'].includes(doc.status) ? src.checklist(doc.number) : Promise.resolve(null)), [doc.number, doc.version, doc.status]);
  if (!q.data) return null;
  const c = q.data;
  const tone = { VERIFIED: 'green', RECEIVED: 'orange', MISSING: 'red', EXPIRED: 'red', REJECTED: 'red' };
  return (
    <Card title="Onboarding checklist" right={<Badge tone={c.canApprove ? 'green' : 'orange'}>{c.canApprove ? 'Ready to approve' : 'Not ready'}</Badge>}>
      <table className="tbl compact" aria-label="Onboarding documents">
        <thead><tr><th>Document type</th><th>Required</th><th>Status</th><th>Document</th></tr></thead>
        <tbody>{c.documents.map((d) => <tr key={d.docType}><td>{d.name}</td><td>{d.required ? 'Yes' : 'No'}</td><td><Badge tone={tone[d.status] ?? 'gray'}>{d.status}</Badge></td><td className="mono">{d.document ? <Link to={`/src/supdoc/${d.document}`}>{d.document}</Link> : ''}</td></tr>)}</tbody>
      </table>
      <p className="small">Compliance check: <strong>{c.complianceCheck ?? 'not recorded'}</strong>{c.complianceRequired ? ' (required before approval)' : ''}</p>
      {c.blockers.length > 0 && <ul className="small" aria-label="Approval blockers">{c.blockers.map((b) => <li key={b}>{b}</li>)}</ul>}
      {can('src.supdoc.create') && <p className="small"><Link to={`/src/supdoc/new`}>Enter a document received from the supplier</Link> (name this registration in the form).</p>}
    </Card>
  );
}

/** Live view of an auction for the buyer: refreshes every few seconds while the auction runs. */
export function AuctionLive({ doc }) {
  const { can } = useAuth();
  const [tick, setTick] = useState(0);
  const on = can('src.auction.live') && ['SCHEDULED', 'LIVE', 'CLOSED', 'AWARDED'].includes(doc.status);
  useEffect(() => {
    if (!on || !['SCHEDULED', 'LIVE'].includes(doc.status)) return undefined;
    const t = setInterval(() => setTick((x) => x + 1), 4000);
    return () => clearInterval(t);
  }, [on, doc.status]);
  const q = useQuery(() => (on ? src.auctionLive(doc.number) : Promise.resolve(null)), [doc.number, doc.version, doc.status, tick]);
  if (!q.data) return null;
  const v = q.data;
  return (
    <Card title="Live auction" right={<Badge tone={doc.status === 'LIVE' ? 'green' : 'gray'}>{doc.status}</Badge>}>
      <p className="small">Round {v.round}, ends <span className="mono">{v.endAt}</span>, {v.extensions} overtime extension(s). Starting price {money(v.startPrice)}{v.reservePrice != null ? `, reserve ${money(v.reservePrice)}` : ''}.</p>
      <T label="Auction ranking" cols={[['rank', 'Rank'], ['vendor', 'Vendor'], ['price', 'Best price', true, money], ['at', 'At']]} rows={v.ranking} empty="No bids in this round yet." />
      <details><summary className="small">All bids ({v.bids.length})</summary>
        <T label="Auction bids" cols={[['bid', 'Bid'], ['round', 'Round'], ['vendor', 'Vendor'], ['price', 'Price', true, money], ['at', 'At']]} rows={v.bids} />
      </details>
    </Card>
  );
}

/** Clauses, redlines, signatures and obligations of a contract. */
export function ContractPanels({ doc }) {
  const { can } = useAuth();
  const [run, st] = useAction();
  const nav = useNavigate();
  const [rel, setRel] = useState({ plant: '', upTo: '' });
  const d = doc.data;
  const clauses = d.clauses ?? [], reds = d.redlines ?? [], sigs = d.signatures ?? [], sched = d.schedule ?? [];
  const obl = useQuery(() => src.expiring(36500).then((l) => l.filter((x) => x.contract === doc.number)).catch(() => []), [doc.number, doc.version]);
  return (
    <>
      {d.kind === 'SCHEDULING_AGREEMENT' && (
        <Card title="Delivery schedule">
          <Feedback state={st} />
          <T label="Delivery schedule" cols={[['lineNo', '#'], ['material', 'Material'], ['date', 'Delivery date'], ['qtyMilli', 'Quantity', true, (v) => String(v / 1000)], ['status', 'Status'], ['po', 'Order']]} rows={sched} empty="No deliveries scheduled yet. Use the action Add a delivery to the schedule." />
          {doc.status === 'ACTIVE' && can('mm.schedule.release') && (
            <form className="form-grid" aria-label="Release schedule" onSubmit={async (e) => { e.preventDefault(); const po = await run(() => handoff.release(doc.number, { plant: rel.plant, upTo: rel.upTo || undefined }), 'Draft purchase order created from the schedule.'); if (po) nav(`/mm/po/${po.number}`); }}>
              <label>Plant *<input aria-label="Release plant" value={rel.plant} onChange={(e) => setRel({ ...rel, plant: e.target.value })} placeholder="1010" /></label>
              <label>Release deliveries due up to<input aria-label="Release up to" value={rel.upTo} onChange={(e) => setRel({ ...rel, upTo: e.target.value })} placeholder="YYYY-MM-DD" /></label>
              <div className="self-end"><button className="btn primary" disabled={st.busy || !rel.plant}>Release due deliveries as a purchase order</button></div>
            </form>
          )}
        </Card>
      )}
      {clauses.length === 0 && reds.length === 0 ? null : (
        <>
          <Card title={`Clauses${d.template ? ` (template ${d.template})` : ''}`}>
            {clauses.map((c) => <div key={c.code} className="clause"><strong>{c.code}</strong> {c.title} <span className="muted small">v{c.version}, {c.source}</span><p className="small">{c.text}</p></div>)}
          </Card>
          {reds.length > 0 && <Card title="Redlines"><T label="Redlines" cols={[['no', '#'], ['clause', 'Clause'], ['side', 'Proposed by'], ['text', 'Proposed wording'], ['status', 'Status']]} rows={reds} /></Card>}
          <Card title="Signatures">
            {sigs.length === 0 ? <Empty>Not signed.</Empty> : <T label="Signatures" cols={[['party', 'Party'], ['name', 'Signer'], ['by', 'Login'], ['at', 'At'], ['digest', 'SHA-256 of the signed wording', false, (v) => String(v).slice(0, 16) + '...']]} rows={sigs} />}
            <p className="muted small">A click-to-sign record with a digest of the wording; it is not a qualified electronic signature.</p>
          </Card>
          {obl.data && obl.data.length > 0 && <p className="small">Ends in {obl.data[0].daysLeft} days{obl.data[0].autoRenew ? '; renews automatically' : ''}.</p>}
        </>
      )}
    </>
  );
}

/** The message thread of a supplier query or dispute. */
export function QueryThread({ doc }) {
  const msgs = doc.data.messages ?? [];
  return (
    <Card title="Conversation">
      {msgs.map((m, i) => <div key={i} className={`msg ${m.side === 'SUPPLIER' ? 'in' : 'out'}`}><strong>{m.side === 'SUPPLIER' ? 'Supplier' : 'Buyer'}</strong> <span className="muted small">{m.by}, {m.at}</span><p>{m.text}</p></div>)}
    </Card>
  );
}
