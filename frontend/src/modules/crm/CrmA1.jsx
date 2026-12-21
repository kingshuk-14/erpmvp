import { Async, Card, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { Feedback, useAction } from '../../admin/common.jsx';
import { crm } from '../../docs/docApi.js';
import { downloadPdf } from '../../docs/pdfDownload.js';
import { DataTable } from '../ps/PsA1.jsx';

export function Workload() {
  const q = useQuery(() => crm.workload(), []);
  const [run, st] = useAction();
  return (
    <>
      <PageHeader title="Ticket workload" subtitle="Open tickets per agent and queue." />
      <Card><button type="button" className="btn" disabled={st.busy} onClick={() => run(() => crm.slaSweep(), 'SLA sweep done.')}>Run SLA sweep</button><Feedback state={st} /></Card>
      <Async q={q}>{(r) => <Card><DataTable rows={r} label="Workload" /></Card>}</Async>
    </>
  );
}

export function Renewals() {
  const q = useQuery(() => crm.renewals(), []);
  const [run, st] = useAction();
  return (
    <>
      <PageHeader title="Renewals" subtitle="Contracts inside the renewal window. The list below is a preview; running creates renewal opportunities." />
      <Card><button type="button" className="btn" disabled={st.busy} onClick={() => run(() => crm.runRenewals(), 'Renewal run done.')}>Create renewal opportunities</button><Feedback state={st} /></Card>
      <Async q={q}>{(r) => <Card><DataTable rows={r.rows ?? r.candidates ?? r.created ?? []} label="Renewals" /></Card>}</Async>
    </>
  );
}

export function QuoteExtras({ doc }) {
  const [run, st] = useAction();
  return (
    <Card title="Hand-off to Sales">
      <button type="button" className="btn" disabled={st.busy} onClick={() => run(async () => downloadPdf(await crm.quotePdf(doc.number)), 'PDF downloaded.')}>Download quote PDF</button>{' '}
      <button type="button" className="btn" disabled={st.busy} onClick={() => run(async () => { const r = await crm.quoteEmail(doc.number); if (!r.sent) throw new Error(r.detail || 'The mail was not sent.'); return r; }, 'Quote PDF e-mailed.')}>E-mail quote PDF</button>{' '}
      <button type="button" className="btn" disabled={st.busy} onClick={() => run(() => crm.quoteHandoff(doc.number, { companyCode: doc.data?.companyCode ?? '1000', plant: doc.data?.plant ?? '' }), 'Draft quotation created in Sales.')}>Create SD quotation</button>
      <Feedback state={st} />
    </Card>
  );
}
