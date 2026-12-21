import { W2Action } from '../w2/actions.jsx';

// Wave W4 action pages (Materials, CRM, Sourcing, Plant Maintenance, Product Lifecycle): the same form-and-POST page as the wave W2 ones. A field named in the path (":name") goes into the path, the others into the JSON body.
export const W4_ACTIONS = {
  'mm-ers-draft': { title: 'Draft an ERS invoice', subtitle: 'Makes a DRAFT supplier invoice from one goods receipt of a supplier enabled for evaluated receipt settlement (one per receipt). A person still reviews and posts it. Needs mm.w4.ers_enabled.',
    path: '/api/mm/w4/ers/:goodsReceipt/draft', fields: [['goodsReceipt', 'Goods receipt number', '']] },
  'mm-reval-proposal': { title: 'Revaluation proposal', subtitle: 'Compares stock value with the basis in Reference data (Revaluation basis) and shows the differences above the threshold. Set "Create the draft" to true to make a DRAFT revaluation document. Needs mm.w4.reval_proposal and mm.revaluation.enabled.',
    path: '/api/mm/w4/revaluation-proposal', fields: [['company', 'Company code', '1000'], ['plant', 'Plant (blank = all)', ''], ['create', 'Create the draft', 'false', ['false', 'true']]] },
  'mm-simulate': { title: 'Simulate a goods movement', subtitle: 'Shows the ledger postings a movement would make, and what would stop it, without posting anything. Needs mm.w4.movement_simulation.',
    path: '/api/mm/w4/movements/simulate', fields: [['company', 'Company code', '1000'], ['movementType', 'Movement type', ''], ['plant', 'Plant', '1010'], ['material', 'Material', ''], ['amount', 'Amount in minor units', '1'], ['date', 'Date (YYYY-MM-DD)', '']] },
  'crm-survey-send': { title: 'Send a satisfaction survey', subtitle: 'Sends the survey link by e-mail for a resolved or closed ticket, once per ticket. The address is the one below or the customer\'s on file. Needs crm.w4.survey_send.',
    path: '/api/crm/w4/surveys/:ticket/send', fields: [['ticket', 'Ticket number', ''], ['to', 'E-mail address (blank = customer on file)', '']] },
  'src-invite-email': { title: 'Invite a supplier by e-mail', subtitle: 'Invites a supplier that is not yet in the master data to a sourcing event by e-mail. Needs src.rfq.invite_email.',
    path: '/api/src/w2/events/:number/invite-email', fields: [['number', 'Event number', ''], ['email', 'E-mail address', ''], ['name', 'Supplier name', '']] },
  'pm-settle-run': { title: 'Settle completed maintenance orders', subtitle: 'Settles every completed order of the company up to the date, one order after another; an order that fails is reported and the others go on. Needs the settlement-run switch.',
    path: '/api/pm/w4/orders/settle-run', fields: [['company', 'Company code', '1000'], ['completedUntil', 'Completed until (YYYY-MM-DD)', '']] },
  'plm-bom-copy': { title: 'Copy a bill of material', subtitle: 'Makes a new draft bill of material from an existing one, for another material, plant, version or alternative. Needs the BOM tools switch.',
    path: '/api/plm/w4/bom-copy', fields: [['bom', 'Copy from (BOM number)', ''], ['material', 'New material (blank = same)', ''], ['plant', 'Plant (blank = same)', ''], ['version', 'Version', ''], ['validFrom', 'Valid from (YYYY-MM-DD)', ''], ['alternative', 'Alternative', ''], ['note', 'Note', '']] },
  'plm-bom-mass-replace': { title: 'Replace a component in many bills of material', subtitle: 'Makes draft copies of the listed bills of material (comma-separated) with one component replaced; one refusal stops the whole run. Needs the BOM tools switch.',
    path: '/api/plm/w4/bom-mass-replace', lists: ['boms'], fields: [['boms', 'BOM numbers (comma-separated)', ''], ['from', 'Replace component', ''], ['to', 'By component', ''], ['version', 'Version', ''], ['validFrom', 'Valid from (YYYY-MM-DD)', '']] },
};
export const w4ActionPage = (key) => () => <W2Action key={key} spec={W4_ACTIONS[key]} />;
