import { useState } from 'react';
import { Async, Card } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { useAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import { sd } from '../../docs/docApi.js';

/** Output (PDF, e-mail) and approval reasons for quotations, orders and billing documents. */
export function OutputExtras({ doc, kind }) {
  const { can } = useAuth();
  const [to, setTo] = useState('');
  const [run, st] = useAction();
  const reasons = useQuery(() => (can('sd.approval.read') ? sd.approvalCheck(kind, doc.number) : Promise.resolve(null)), [doc.number, doc.version]);
  const download = async () => {
    const r = await run(() => sd.outputPdf(kind, doc.number), 'PDF prepared.');
    if (!r) return;
    const bytes = Uint8Array.from(atob(r.base64), (c) => c.charCodeAt(0));
    const a = document.createElement('a');
    a.href = URL.createObjectURL(new Blob([bytes], { type: r.contentType }));
    a.download = r.filename; a.click();
  };
  return (
    <>
      <Async q={reasons}>{(r) => !r ? null : (
        <Card title="Approval check">
          <p role="status">{r.needsApproval ? `Needs approval before ${r.action}: ${r.reasons.join('; ')}` : 'No approval needed.'}</p>
        </Card>
      )}</Async>
      {(can('sd.output.print') || can('sd.output.send')) && (
        <Card title="Output">
          {can('sd.output.print') && <button type="button" className="btn" disabled={st.busy} onClick={download}>Download PDF</button>}
          {can('sd.output.send') && (
            <div className="form-grid" role="group" aria-label="Send">
              <label>Send to<input value={to} onChange={(e) => setTo(e.target.value)} placeholder="Default: customer e-mail" /></label>
              <button type="button" className="btn" disabled={st.busy} onClick={() => run(() => sd.outputSend(kind, doc.number, to || null), 'Output queued.')}>Send by e-mail</button>
            </div>
          )}
          <Feedback state={st} />
        </Card>
      )}
    </>
  );
}
