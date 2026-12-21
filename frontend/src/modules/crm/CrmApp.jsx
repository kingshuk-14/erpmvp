import { useState } from 'react';
import { Link, Navigate, Route, Routes, useNavigate } from 'react-router-dom';
import { Async, Badge, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { RequireAuth, useAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import ModuleShell from '../../docs/ModuleShell.jsx';
import { DocDetail, DocForm, DocList } from '../../docs/DocPages.jsx';
import { crm } from '../../docs/docApi.js';
import { FieldInput } from '../../docs/Inputs.jsx';
import { showValue } from '../../docs/fields.js';
import { QuoteExtras, Renewals, Workload } from './CrmA1.jsx';
import { a1Page } from '../a1/A1Reports.jsx';
import { w2ActionPage } from '../w2/actions.jsx';
import { w4ActionPage } from '../w4/actions.jsx';

const CrmWinLoss = a1Page('crm-winloss'), CrmCredit = a1Page('crm-credit'), CrmTicketAnalysis = a1Page('crm-ticket-analysis'), CrmCsat = a1Page('crm-csat'), CrmHistory = a1Page('crm-history');
const CrmKbSearch = a1Page('crm-kb-search'), CrmSuggest = a1Page('crm-ticket-suggestions'), CrmContactAccounts = a1Page('crm-contact-accounts'), CrmAccountContacts = a1Page('crm-account-contacts'), CrmTerritories = a1Page('crm-territories'), CrmNps = a1Page('crm-nps');
const CrmTicketTime = a1Page('crm-ticket-time'), CrmSubject = a1Page('crm-subject'), CrmOptOut = w2ActionPage('crm-optout'), CrmErase = w2ActionPage('crm-erase'), CrmEmailLead = w2ActionPage('crm-email-lead'), CrmReply = w2ActionPage('crm-reply'), CrmBillTime = w2ActionPage('crm-bill-time');
const CrmSurveyPending = a1Page('crm-survey-pending'), CrmSurveySend = w4ActionPage('crm-survey-send');
const CrmAnalytics = a1Page('crm-analytics'), CrmDuplicates = a1Page('crm-duplicates'), CrmTasks = a1Page('crm-tasks');

const NAV = [
  ['/crm/forecast', 'Pipeline forecast', 'crm.forecast.read'],
  ['/crm/lead', 'Leads', 'crm.lead.read'],
  ['/crm/opportunity', 'Opportunities', 'crm.opportunity.read'],
  ['/crm/contact', 'Contacts', 'crm.contact.read'],
  ['/crm/activity', 'Activities', 'crm.activity.read'],
  ['/crm/ticket', 'Service tickets', 'crm.ticket.read'],
  ['/crm/sla', 'SLA overview', 'crm.sla.read'],
  ['/crm/campaign', 'Campaigns', 'crm.campaign.read'],
  ['/crm/channels', 'Channel response', 'crm.campaignresponse.read'],
  ['/crm/touch', 'Campaign touches', 'crm.touch.read'],
  ['/crm/account_link', 'Account hierarchy', 'crm.account_link.read'],
  ['/crm/customer', 'Customer 360', 'crm.customer360.read'],
  ['/crm/account', 'Accounts', 'crm.account.read'],
  ['/crm/entitlement', 'Service entitlements', 'crm.entitlement.read'],
  ['/crm/quote', 'Quotes', 'crm.quote.read'],
  ['/crm/workload', 'Ticket workload', 'crm.ticket.workload'],
  ['/crm/renewals', 'Renewals', 'crm.renewal.read'],
  ['/crm/analytics', 'Sales analytics', 'crm.analytics.read'],
  ['/crm/duplicates', 'Possible duplicates', 'crm.duplicates.read'],
  ['/crm/tasks', 'Due tasks', 'crm.tasks.read'],
  ['/crm/winloss', 'Win/loss analysis', 'crm.winloss.read'],
  ['/crm/credit', 'Sales credit by team member', 'crm.salescredit.read'],
  ['/crm/ticket-analysis', 'Ticket analysis', 'crm.ticketanalysis.read'],
  ['/crm/csat-report', 'Customer satisfaction', 'crm.csatreport.read'],
  ['/crm/history', 'Field history', 'crm.history.read'],
  ['/crm/oppteam', 'Opportunity teams', 'crm.oppteam.read'],
  ['/crm/csat', 'Satisfaction surveys', 'crm.csat.read'],
  ['/crm/survey-pending', 'Surveys to send', 'crm.survey.read'],
  ['/crm/survey-send', 'Send a survey', 'crm.survey.send'],
  ['/crm/nps', 'Net promoter score', 'crm.csatreport.read'],
  ['/crm/contact_link', 'Contact links (several accounts)', 'crm.contact_link.read'],
  ['/crm/account-contacts', 'Contacts of an account', 'crm.contact.read'],
  ['/crm/contact-accounts', 'Accounts of a contact', 'crm.contact.read'],
  ['/crm/installed_asset', 'Installed assets', 'crm.installed_asset.read'],
  ['/crm/kb_article', 'Knowledge articles', 'crm.kb_article.read'],
  ['/crm/kb-search', 'Knowledge base search', 'crm.kb.search'],
  ['/crm/suggestions', 'Suggestions for a ticket', 'crm.kb.search'],
  ['/crm/territories', 'Territories', 'crm.territory.report'],
  ['/crm/target_group', 'Target groups', 'crm.target_group.read'],
  ['/crm/mailing', 'Mailings', 'crm.mailing.read'],
  ['/crm/opt-out', 'Record an opt-out', 'crm.consent.optout'],
  ['/crm/subject', 'Data held about a person', 'crm.subject.export'],
  ['/crm/erase', 'Erase a person', 'crm.subject.erase'],
  ['/crm/email-lead', 'Lead from an e-mail', 'crm.lead.intake'],
  ['/crm/ticket_time', 'Ticket time', 'crm.ticket_time.read'],
  ['/crm/ticket-time-report', 'Time and cost report', 'crm.tickettime.report'],
  ['/crm/bill-time', 'Bill ticket time', 'crm.tickettime.bill'],
  ['/crm/ticket-reply', 'Reply from a canned response', 'crm.ticket.template_reply'],
];
const R = '/crm';
const money = (v) => showValue({ type: 'MONEY' }, v);
const today = () => new Date().toISOString().slice(0, 10);

function Attainment() {
  const year = new Date().getFullYear();
  const [from, setFrom] = useState(`${year}-01`);
  const [to, setTo] = useState(`${year}-12`);
  const q = useQuery(() => crm.attainment(from, to), [from, to]);
  const pct = (bp) => (bp == null ? 'n/a' : `${(bp / 100).toFixed(1)}%`);
  return (
    <Card title="Quota attainment and forecast categories">
      <div className="form-grid">
        <label>From month<input aria-label="From month" value={from} onChange={(e) => setFrom(e.target.value)} /></label>
        <label>To month<input aria-label="To month" value={to} onChange={(e) => setTo(e.target.value)} /></label>
      </div>
      <Async q={q}>{(a) => a.rows.length === 0 ? <Empty>No quotas or opportunities in this range. Quotas are kept in the Admin Console (Sales quotas).</Empty> : (
        <table className="tbl compact" aria-label="Quota attainment">
          <thead><tr><th>Owner</th><th>Month</th><th>Cur.</th><th className="r">Quota</th><th className="r">Won</th><th className="r">Attained</th><th className="r">Commit</th><th className="r">Best case</th><th className="r">Pipeline</th><th className="r">Projected (won + commit)</th></tr></thead>
          <tbody>{a.rows.map((r) => <tr key={r.owner + r.currency + r.month}><td>{r.owner}</td><td>{r.month}</td><td>{r.currency}</td><td className="r num">{money(r.quota)}</td><td className="r num">{money(r.won)}</td><td className="r">{pct(r.attainmentBp)}</td><td className="r num">{money(r.commit)}</td><td className="r num">{money(r.bestCase)}</td><td className="r num">{money(r.pipeline)}</td><td className="r">{pct(r.projectedBp)}</td></tr>)}</tbody>
        </table>
      )}</Async>
      <p className="muted small">COMMIT and BEST_CASE follow the stage win probability against crm.forecast.commit_from_bp and best_case_from_bp unless the opportunity sets its own category. Owner = the user who created the opportunity.</p>
    </Card>
  );
}

function Forecast() {
  const q = useQuery(() => crm.forecast(), []);
  return (
    <>
      <PageHeader title="Pipeline forecast" subtitle="Open opportunities by stage and by expected close month. Weighted = amount times the win probability of the stage (Admin Console, Pipeline stages)." />
      <Attainment />
      <Async q={q}>{(f) => (
        <>
          {[['byStage', 'By stage', 'stage'], ['byMonth', 'By expected close month', 'month']].map(([key, title, col]) => (
            <Card key={key} title={title}>
              {f[key].length === 0 ? <Empty>No open opportunities.</Empty> : (
                <table className="tbl compact" aria-label={title}>
                  <thead><tr><th>{col === 'stage' ? 'Stage' : 'Month'}</th><th>Currency</th><th className="r">Count</th><th className="r">Amount</th><th className="r">Weighted</th></tr></thead>
                  <tbody>{f[key].map((r) => <tr key={r.currency + r[col]}><td>{r[col]}</td><td>{r.currency}</td><td className="r">{r.count}</td><td className="r num">{money(r.amount)}</td><td className="r num">{money(r.weighted)}</td></tr>)}</tbody>
                </table>
              )}
            </Card>
          ))}
          <Card title="Won so far">
            {f.won.length === 0 ? <Empty>Nothing won yet.</Empty> : <table className="tbl compact" aria-label="Won"><thead><tr><th>Currency</th><th className="r">Count</th><th className="r">Amount</th></tr></thead><tbody>{f.won.map((w) => <tr key={w.currency}><td>{w.currency}</td><td className="r">{w.count}</td><td className="r num">{money(w.amount)}</td></tr>)}</tbody></table>}
          </Card>
        </>
      )}</Async>
    </>
  );
}

const TONE = { OK: 'green', DONE: 'green', AT_RISK: 'orange', BREACHED: 'red', NO_SLA: 'gray' };
function SlaOverview() {
  const q = useQuery(() => crm.sla(), []);
  return (
    <>
      <PageHeader title="SLA overview" subtitle="Unresolved tickets against their response and resolution deadlines (calendar hours, not business hours)." />
      <Card>
        <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No unresolved tickets.</Empty> : (
          <table className="tbl compact" aria-label="SLA overview">
            <thead><tr><th>Ticket</th><th>Customer</th><th>Priority</th><th>Status</th><th>Response</th><th>Resolution</th><th>Respond by</th><th>Resolve by</th></tr></thead>
            <tbody>{rows.map((r) => (
              <tr key={r.number}><td><Link className="mono" to={`${R}/ticket/${r.number}`}>{r.number}</Link></td><td className="mono">{r.customer}</td><td>{r.priority}</td><td>{r.status}</td>
                <td><Badge tone={TONE[r.response]}>{r.response}</Badge></td><td><Badge tone={TONE[r.resolution]}>{r.resolution}</Badge></td><td className="mono">{r.respondBy ?? ''}</td><td className="mono">{r.resolveBy ?? ''}</td></tr>
            ))}</tbody>
          </table>
        )}</Async>
      </Card>
    </>
  );
}

function Customer360() {
  const [f, setF] = useState({ customer: '', company: '1000' });
  const [run, st] = useAction();
  const [res, setRes] = useState(null);
  const { can } = useAuth();
  const [extra, setExtra] = useState({});
  const cf = { name: 'customer', label: 'Customer', type: 'PARTNER', required: true, options: [] };
  const section = (title, rows, cols) => (
    <Card title={title}>
      {(rows ?? []).length === 0 ? <Empty>None.</Empty> : (
        <table className="tbl compact" aria-label={title}><thead><tr>{cols.map(([, h]) => <th key={h}>{h}</th>)}</tr></thead>
          <tbody>{rows.map((r) => <tr key={r.number}>{cols.map(([k]) => <td key={k} className={k === 'amount' ? 'r num' : ''}>{k === 'amount' ? money(r[k]) : String(r[k] ?? '')}</td>)}</tr>)}</tbody></table>
      )}
    </Card>
  );
  return (
    <>
      <PageHeader title="Customer 360" subtitle="Contacts, opportunities, tickets, activities, sales documents and the receivable balance of one customer account, limited to what you may see." />
      <Feedback state={st} />
      <Card>
        <form className="form-grid" aria-label="Customer 360 lookup" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => crm.customer360(f.customer, f.company), 'Customer loaded.'); setRes(r); setExtra({});
          if (r && can('crm.churn.read')) { try { setExtra({ churn: await crm.churnRisk(f.customer, f.company), group: await crm.accountGroup(f.customer, f.company) }); } catch { /* partial view */ } } }}>
          <label>Customer *<FieldInput field={cf} value={f.customer} onChange={(v) => setF({ ...f, customer: v })} moduleId="crm" /></label>
          <label>Company code<input value={f.company} onChange={(e) => setF({ ...f, company: e.target.value })} /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !f.customer}>Show</button></div>
        </form>
      </Card>
      {res && (
        <>
          {extra.churn && (
            <Card title="Churn and renewal risk">
              <p role="status" aria-label="Churn risk">Risk <Badge tone={extra.churn.band === 'HIGH' ? 'red' : extra.churn.band === 'MEDIUM' ? 'brown' : 'green'}>{extra.churn.band}</Badge> score {extra.churn.score} of 100.</p>
              {extra.churn.reasons.length > 0 && <table className="tbl compact" aria-label="Churn reasons"><thead><tr><th>Signal</th><th className="r">Points</th></tr></thead><tbody>{extra.churn.reasons.map((r) => <tr key={r.rule}><td>{r.rule}</td><td className="r">{r.points}</td></tr>)}</tbody></table>}
              <p className="muted small">{extra.churn.notes.join(' ')}</p>
            </Card>
          )}
          {extra.group && extra.group.accounts.length > 0 && (
            <Card title="Account hierarchy">
              <p className="muted small">{extra.group.ancestors.length > 0 ? `Part of the group of ${extra.group.topAccount} (parents: ${extra.group.ancestors.join(' > ')}).` : 'Top of its hierarchy.'}</p>
              <table className="tbl compact" aria-label="Account hierarchy"><thead><tr><th>Account</th><th>Relationship</th><th className="r">Open opportunities</th><th className="r">Open pipeline</th><th className="r">Open tickets</th><th className="r">Receivable</th></tr></thead>
                <tbody>{extra.group.accounts.map((a) => <tr key={a.account}><td className="mono" style={{ paddingLeft: 8 + a.depth * 16 }}>{a.account}</td><td>{a.relation}</td><td className="r num">{a.openOpportunities}</td><td className="r num">{money(a.openPipeline)}</td><td className="r num">{a.openTickets}</td><td className="r num">{a.receivableBalance == null ? '' : money(a.receivableBalance)}</td></tr>)}</tbody></table>
            </Card>
          )}
          {res.receivableBalance !== undefined && <div className="alert ok" role="status">Receivable balance <strong className="num">{money(res.receivableBalance)}</strong> across {res.openInvoices} open item(s).</div>}
          {section('Contacts', res.contacts, [['number', 'Contact'], ['name', 'Name'], ['role', 'Role'], ['email', 'Email'], ['status', 'Status']])}
          {section('Opportunities', res.opportunities, [['number', 'Opportunity'], ['name', 'Name'], ['stage', 'Stage'], ['amount', 'Amount'], ['status', 'Status']])}
          {section('Service tickets', res.tickets, [['number', 'Ticket'], ['subject', 'Subject'], ['priority', 'Priority'], ['status', 'Status']])}
          {section('Activities', res.activities, [['number', 'Activity'], ['type', 'Type'], ['subject', 'Subject'], ['status', 'Status']])}
          {Object.entries(res.sales ?? {}).map(([k, rows]) => section(`Sales: ${k}`, rows, [['number', 'Document'], ['status', 'Status'], ['amount', 'Amount'], ['date', 'Date']]))}
        </>
      )}
    </>
  );
}

function LeadExtras({ doc }) {
  const { can } = useAuth();
  const nav = useNavigate();
  const [run, st] = useAction();
  const [f, setF] = useState({ customer: '', stage: '', currency: 'INR', expectedClose: '' });
  const reasons = doc.data.scoreReasons ?? [];
  const stage = { name: 'stage', label: 'Pipeline stage', type: 'REF', required: true, ref: 'PIPELINE_STAGE', options: [] };
  const cust = { name: 'customer', label: 'Customer account (optional)', type: 'PARTNER', required: false, options: [] };
  return (
    <>
      <Card title={`Lead score ${doc.data.score ?? 0} (${doc.data.scoreBand ?? ''})`} right={can('crm.lead.update') && ['NEW', 'QUALIFIED'].includes(doc.status) && <button className="btn" onClick={() => run(() => crm.rescore(doc.number), 'Score recalculated.')}>Recalculate</button>}>
        <Feedback state={st} />
        <table className="tbl compact" aria-label="Score reasons"><thead><tr><th>Rule</th><th className="r">Points</th></tr></thead><tbody>{reasons.map((r) => <tr key={r.rule}><td>{r.rule}</td><td className="r">{r.points}</td></tr>)}</tbody></table>
        <p className="muted small">A transparent points table (Admin Console, Configuration items crm.scoring.*), not a trained model. Churn and renewal risk is shown on Customer 360 (also a points table).</p>
      </Card>
      {can('crm.flow.create') && ['NEW', 'QUALIFIED'].includes(doc.status) && (
        <Card title="Convert to opportunity">
          <form className="form-grid" aria-label="Convert lead" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => crm.convert({ lead: doc.number, customer: f.customer || undefined, stage: f.stage, currency: f.currency, expectedClose: f.expectedClose || undefined }), 'Lead converted.'); if (r) nav(`${R}/opportunity/${r.opportunity}`); }}>
            <label>Pipeline stage *<FieldInput field={stage} value={f.stage} onChange={(v) => setF({ ...f, stage: v })} moduleId="crm" /></label>
            <label>Customer account (optional)<FieldInput field={cust} value={f.customer} onChange={(v) => setF({ ...f, customer: v })} moduleId="crm" /></label>
            <label>Currency<input value={f.currency} onChange={(e) => setF({ ...f, currency: e.target.value })} /></label>
            <label>Expected close<input value={f.expectedClose} onChange={(e) => setF({ ...f, expectedClose: e.target.value })} placeholder="YYYY-MM-DD" /></label>
            <div className="self-end"><button className="btn primary" disabled={st.busy || !f.stage}>Create opportunity and contact</button></div>
          </form>
        </Card>
      )}
    </>
  );
}

function OpportunityExtras({ doc }) {
  const { can } = useAuth();
  const nav = useNavigate();
  const [run, st] = useAction();
  const [f, setF] = useState({ companyCode: '1000', plant: '1010', storageLocation: '0001', own: false });
  if (!can('crm.flow.create') || !['OPEN', 'WON'].includes(doc.status)) return null;
  const order = doc.status === 'WON';
  return (
    <Card title={order ? 'Create sales order' : 'Create quotation'}>
      <Feedback state={st} />
      <p className="muted small">{order ? 'A draft sales order is created in Sales from this won opportunity; credit and availability are checked when it is confirmed there.' : 'A draft quotation is created in Sales; prices come from the Sales pricing conditions unless you ask for this opportunity\'s prices.'}</p>
      <form className="form-grid" aria-label="Sales hand-off" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => crm.handoff({ opportunity: doc.number, kind: order ? 'ORDER' : 'QUOTATION', companyCode: f.companyCode, plant: f.plant, storageLocation: order ? f.storageLocation : undefined, useOpportunityPrices: f.own }), 'Draft created in Sales.'); if (r) nav(`/sd/${order ? 'order' : 'quotation'}/${r.number}`); }}>
        <label>Company code<input value={f.companyCode} onChange={(e) => setF({ ...f, companyCode: e.target.value })} /></label>
        <label>Plant<input value={f.plant} onChange={(e) => setF({ ...f, plant: e.target.value })} /></label>
        {order && <label>Shipping storage location<input value={f.storageLocation} onChange={(e) => setF({ ...f, storageLocation: e.target.value })} /></label>}
        <label className="inline"><input type="checkbox" checked={f.own} onChange={(e) => setF({ ...f, own: e.target.checked })} /> Use this opportunity's prices</label>
        <div className="self-end"><button className="btn primary" disabled={st.busy}>{order ? 'Create sales order' : 'Create quotation'}</button></div>
      </form>
      {(doc.data.salesDocuments ?? []).length > 0 && <p className="muted small">Already handed over: {doc.data.salesDocuments.join(', ')}</p>}
    </Card>
  );
}

function Attribution({ doc }) {
  const [model, setModel] = useState('LINEAR');
  const q = useQuery(() => crm.attribution(doc.number, model), [doc.number, doc.version, model]);
  return (
    <Card title="Multi-touch attribution (programme including sub-campaigns)">
      <label>Model <select aria-label="Attribution model" value={model} onChange={(e) => setModel(e.target.value)}><option>FIRST</option><option>LAST</option><option>LINEAR</option></select></label>
      <Async q={q}>{(a) => (
        <>
          <p role="status" aria-label="Attribution result">{a.campaigns.length} campaign(s), {a.touches} touch(es), budget <span className="num">{money(a.budget)}</span>.{' '}
            {a.attribution.length === 0 ? 'No won value is attributed yet.' : a.attribution.map((r) => <span key={r.currency}>Attributed won value <strong className="num">{money(r.attributedWonValue)}</strong> {r.currency}{r.returnBp != null && <> (return {(r.returnBp / 100).toFixed(1)}%)</>}. </span>)}
            {a.unattributedWon.map((u) => <span key={u.currency} className="muted">Unattributed won: {money(u.wonValue)} {u.currency}. </span>)}</p>
        </>
      )}</Async>
    </Card>
  );
}

export function Channels() {
  const [model, setModel] = useState('LINEAR');
  const q = useQuery(() => crm.channels(model), [model]);
  return (
    <>
      <PageHeader title="Channel response" subtitle="Campaigns, touches, budget and attributed won value by channel, under the chosen attribution model." />
      <Card>
        <label>Model <select aria-label="Attribution model" value={model} onChange={(e) => setModel(e.target.value)}><option>FIRST</option><option>LAST</option><option>LINEAR</option></select></label>
        <Async q={q}>{(r) => r.channels.length === 0 ? <Empty>No campaigns yet.</Empty> : (
          <table className="tbl compact" aria-label="Channels"><thead><tr><th>Channel</th><th className="r">Campaigns</th><th className="r">Touches</th><th className="r">Budget</th><th className="r">Attributed won value</th></tr></thead>
            <tbody>{r.channels.map((c) => <tr key={c.channel}><td>{c.channel}</td><td className="r num">{c.campaigns}</td><td className="r num">{c.touches}</td><td className="r num">{money(c.budget)}</td><td className="r num">{c.attribution.map((a) => `${money(a.attributedWonValue)} ${a.currency}`).join(', ') || '0.00'}</td></tr>)}</tbody></table>
        )}</Async>
      </Card>
    </>
  );
}

function CampaignExtras({ doc }) {
  const { can } = useAuth();
  const q = useQuery(() => (can('crm.campaignresponse.read') ? crm.campaignResponse(doc.number) : Promise.resolve(null)), [doc.number, doc.version]);
  if (!can('crm.campaignresponse.read')) return null;
  return (
    <>
    <Card title="Response">
      <Async q={q}>{(r) => r && (
        <p role="status">Leads <strong>{r.leads}</strong>, opportunities {r.opportunities}, won {r.opportunitiesWon} worth <span className="num">{money(r.wonValue)}</span>. Budget <span className="num">{money(r.budget)}</span>, cost per lead <span className="num">{money(r.costPerLead)}</span>
          {r.conversionBp != null && <>, lead-to-opportunity {(r.conversionBp / 100).toFixed(1)}%</>}{r.costPerWin != null && <>, cost per win <span className="num">{money(r.costPerWin)}</span></>}{r.roiBp != null && <>, return {(r.roiBp / 100).toFixed(1)}% of budget</>}. <span className="muted small">{r.attribution}</span></p>
      )}</Async>
    </Card>
    <Attribution doc={doc} />
    </>
  );
}

const extras = (doc, type) => {
  if (type.kind === 'LEAD') return <LeadExtras doc={doc} />;
  if (type.kind === 'OPPORTUNITY') return <OpportunityExtras doc={doc} />;
  if (type.kind === 'CAMPAIGN') return <CampaignExtras doc={doc} />;
  if (type.kind === 'QUOTE') return <QuoteExtras doc={doc} />;
  return null;
};

export default function CrmApp() {
  return (
    <RequireAuth permission="crm.module.access">
      <Routes>
        <Route element={<ModuleShell title="Customer Relationship (CRM)" tag="Leads, pipeline, tickets, campaigns, customer 360" nav={NAV} />}>
          <Route index element={<Navigate to="forecast" replace />} />
          <Route path="forecast" element={<Forecast />} />
          <Route path="sla" element={<SlaOverview />} />
          <Route path="channels" element={<Channels />} />
          <Route path="customer" element={<Customer360 />} />
          <Route path="workload" element={<Workload />} />
          <Route path="renewals" element={<Renewals />} />
          <Route path="analytics" element={<CrmAnalytics />} />
          <Route path="duplicates" element={<CrmDuplicates />} />
          <Route path="tasks" element={<CrmTasks />} />
          <Route path="winloss" element={<CrmWinLoss />} />
          <Route path="credit" element={<CrmCredit />} />
          <Route path="ticket-analysis" element={<CrmTicketAnalysis />} />
          <Route path="csat-report" element={<CrmCsat />} />
          <Route path="history" element={<CrmHistory />} />
          <Route path="survey-pending" element={<CrmSurveyPending />} />
          <Route path="survey-send" element={<CrmSurveySend />} />
          <Route path="nps" element={<CrmNps />} />
          <Route path="account-contacts" element={<CrmAccountContacts />} />
          <Route path="contact-accounts" element={<CrmContactAccounts />} />
          <Route path="kb-search" element={<CrmKbSearch />} />
          <Route path="suggestions" element={<CrmSuggest />} />
          <Route path="territories" element={<CrmTerritories />} />
          <Route path="opt-out" element={<CrmOptOut />} />
          <Route path="subject" element={<CrmSubject />} />
          <Route path="erase" element={<CrmErase />} />
          <Route path="email-lead" element={<CrmEmailLead />} />
          <Route path="ticket-time-report" element={<CrmTicketTime />} />
          <Route path="bill-time" element={<CrmBillTime />} />
          <Route path="ticket-reply" element={<CrmReply />} />
          <Route path=":kind" element={<DocList module="crm" route={R} />} />
          <Route path=":kind/new" element={<DocForm module="crm" route={R} defaults={() => ({ currency: 'INR', dueDate: today() })} />} />
          <Route path=":kind/:number" element={<DocDetail module="crm" route={R} extras={extras} hideActions={['LEAD.convert', 'OPPORTUNITY.to_quotation', 'OPPORTUNITY.to_order']} />} />
          <Route path=":kind/:number/edit" element={<DocForm module="crm" route={R} />} />
        </Route>
      </Routes>
    </RequireAuth>
  );
}
