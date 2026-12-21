import { W2Action } from '../w2/actions.jsx';

// Wave W3 Controlling and Project System action pages: the same form-and-POST page as the wave W2 ones. A field named in the path (":name") goes into the path, the others into the JSON body.
export const W3P_ACTIONS = {
  'co-pa-transfer': { title: 'Transfer facts to an operating concern', subtitle: 'Reads sales, project and cost-centre facts of the period into the lines of the operating concern, once per fact. Needs co.pa.enabled.',
    path: '/api/co/w3/pa/transfer', fields: [['concern', 'Operating concern', ''], ['company', 'Company code', '1000'], ['from', 'From (YYYY-MM-DD)', ''], ['to', 'To (YYYY-MM-DD)', '']] },
  'co-hierarchy-copy': { title: 'Copy a hierarchy', subtitle: 'Makes a new hierarchy from an existing one (a what-if, or next year\'s version). The source is not changed.',
    path: '/api/co/w3/hierarchies/:number/copy', fields: [['number', 'Hierarchy to copy', ''], ['name', 'Name of the copy', '']] },
  'co-hierarchy-mass-change': { title: 'Change many nodes of a hierarchy', subtitle: 'Replaces a member (cost centre or profit centre) wherever it occurs and/or moves every node under one parent to another parent (blank = to the root). The result is checked like a hierarchy saved by hand; nothing changes if it is refused.',
    path: '/api/co/w3/hierarchies/:number/mass-change', fields: [['number', 'Hierarchy', ''], ['memberFrom', 'Replace this member', ''], ['memberTo', 'with', ''], ['parentFrom', 'Move the nodes under this parent', ''], ['parentTo', 'to this parent (blank = root)', '']] },
  'ps-cross-recharge-draft': { title: 'Draft intercompany recharges from project labour', subtitle: 'Creates one recharge draft per provider company with an agreement, once per project and period. Posting a draft is the intercompany recharge document. Needs ps.recharge.cross_entity_enabled.',
    path: '/api/ps/w3/projects/:number/cross-recharge/draft', fields: [['number', 'Project number', ''], ['from', 'From (YYYY-MM-DD)', ''], ['to', 'To (YYYY-MM-DD)', ''], ['postingDate', 'Posting date of the drafts (blank = period end)', '']] },
};
export const w3pActionPage = (key) => () => <W2Action key={key} spec={W3P_ACTIONS[key]} />;
