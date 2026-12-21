import { useState } from 'react';
import { Card, PageHeader } from '../../components/ui.jsx';
import { send } from '../../api.js';
import { Feedback, useAction } from '../../admin/common.jsx';
import { Result } from '../a1/A1Reports.jsx';

// Wave W2 action pages (CRM, Sales, Materials, Sourcing): a form, one POST, and the answer shown like a report. A field named in the path (":name") goes into the path, the others into the JSON body;
// a field with the options ['true', 'false'] is sent as a boolean and a blank field is left out.
export const W2_ACTIONS = {
  'crm-optout': { title: 'Record an opt-out', subtitle: 'Marks every lead and contact with this e-mail address as opted out of marketing messages. Works whether or not consent checking is on.', path: '/api/crm/w2/consent/opt-out',
    fields: [['email', 'E-mail address', ''], ['reason', 'Reason or channel it came in on', '']] },
  'crm-erase': { title: 'Erase a person (data-subject request)', subtitle: 'Removes name, organisation, e-mail, phone and notes from the person\'s leads and contacts. The records stay so that opportunities and tickets keep their references. Switched on by crm.subject.erase_enabled.',
    path: '/api/crm/w2/subject/erase', fields: [['email', 'E-mail address', ''], ['number', 'Lead or contact number (instead)', ''], ['reason', 'Reason (request reference)', '']] },
  'crm-email-lead': { title: 'Lead from an e-mail', subtitle: 'Creates a lead from a received e-mail: the sender becomes the contact and the subject and text the note. A second mail from the same address only counts on the open lead. Switched on by crm.intake.enabled.',
    path: '/api/crm/w2/leads/from-email', fields: [['from', 'From ("Name <address>")', ''], ['subject', 'Subject', ''], ['body', 'Text', ''], ['form', 'Web form code (optional)', '']] },
  'crm-reply': { title: 'Reply to a ticket from a canned response', subtitle: 'Writes the ticket message from the canned response; {ticket}, {subject}, {customer} and {agent} are filled in. Switched on by crm.ticket.template_reply_enabled.',
    path: '/api/crm/w2/tickets/:number/reply', fields: [['number', 'Ticket number', ''], ['template', 'Canned response code', ''], ['internal', 'Internal note (the customer does not see it)', 'false', ['false', 'true']]] },
  'crm-bill-time': { title: 'Bill ticket time', subtitle: 'Turns the approved billable time of a ticket or customer into a draft service invoice in Sales (one per customer and currency). Sales posts it. Needs sd.service_billing.enabled.',
    path: '/api/crm/w2/ticket-time/bill', fields: [['company', 'Company code', '1000'], ['ticket', 'Ticket (or a customer below)', ''], ['customer', 'Customer (business partner number)', '']] },
  'sd-commission-build': { title: 'Build a commission statement', subtitle: 'Creates a draft statement from the preview: every posted invoice of the salesperson in the period that is on no other statement. Another person approves it. Needs sd.commission.enabled.',
    path: '/api/sd/w2/commission/statements', fields: [['company', 'Company code', '1000'], ['salesperson', 'Salesperson (user name)', ''], ['currency', 'Currency', 'INR'], ['from', 'From (YYYY-MM-DD)', ''], ['to', 'To (YYYY-MM-DD)', '']] },
  'src-guided': { title: 'Guided request for a service', subtitle: 'Pick a service from the services catalogue. The catalogue\'s limits are checked and a draft purchase requisition is created for you. Needs src.guided.enabled. Quantity is in thousandths (5 days = 5000).',
    path: '/api/src/w2/guided/requests', fields: [['service', 'Service (catalogue code)', ''], ['qtyMilli', 'Quantity in thousandths', ''], ['companyCode', 'Company code', '1000'], ['plant', 'Plant', '1010'], ['currency', 'Currency', 'INR'], ['neededBy', 'Needed by (YYYY-MM-DD)', ''], ['costObject', 'Cost object (cost centre or project)', ''], ['justification', 'Why it is needed', '']] },
  'mm-plan-requisitions': { title: 'Requisitions from planned requirements', subtitle: 'Creates one draft requisition from the open planned requirements of production planning for the plant, rounded to the material lot size. Needs mm.plan.create_requisitions and a planning source.',
    path: '/api/mm/w2/plan/requisitions', fields: [['companyCode', 'Company code', '1000'], ['plant', 'Plant', '1010'], ['currency', 'Currency', 'INR']] },
};

const resolvePath = (base, v) => {
  let path = base; const used = new Set();
  for (const m of base.matchAll(/:(\w+)/g)) { path = path.replace(m[0], encodeURIComponent(v[m[1]] ?? '')); used.add(m[1]); }
  return [path, used];
};

export function W2Action({ spec }) {
  const [f, setF] = useState(() => Object.fromEntries(spec.fields.map(([k, , d]) => [k, d])));
  const [run, st] = useAction();
  const [answer, setAnswer] = useState(null);
  const go = (e) => {
    e.preventDefault();
    const [path, used] = resolvePath(spec.path, f);
    const body = {};
    for (const [k, , , options] of spec.fields) {
      if (used.has(k) || f[k] === '' || f[k] == null) continue;
      body[k] = spec.lists?.includes(k) ? String(f[k]).split(',').map((x) => x.trim()).filter(Boolean) : options && options.join() === 'false,true' ? f[k] === 'true' : f[k];
    }
    run(async () => { const r = await send('POST', path, body); setAnswer(r); return r; }, 'Done.');
  };
  return (
    <>
      <PageHeader title={spec.title} subtitle={spec.subtitle} />
      <Card>
        <form className="form-grid" aria-label="Action" onSubmit={go}>
          {spec.fields.map(([k, l, , options]) => (
            <label key={k}>{l}
              {options ? <select value={f[k]} onChange={(e) => setF({ ...f, [k]: e.target.value })}>{options.map((o) => <option key={o} value={o}>{o}</option>)}</select>
                : <input value={f[k]} onChange={(e) => setF({ ...f, [k]: e.target.value })} />}
            </label>
          ))}
          <button type="submit" className="btn primary" disabled={st.busy}>Run</button>
        </form>
        <Feedback state={st} />
      </Card>
      {answer != null && <Result data={answer} />}
    </>
  );
}

export const w2ActionPage = (key) => () => <W2Action key={key} spec={W2_ACTIONS[key]} />;
