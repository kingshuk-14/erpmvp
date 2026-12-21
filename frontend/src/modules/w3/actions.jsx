import { W2Action } from '../w2/actions.jsx';

// Wave W3 action pages (CRM, Sales, Materials, Sourcing): the same form-and-POST page as the wave W2 ones. A field named in the path (":name") goes into the path, the others into the JSON body.
export const W3_ACTIONS = {
  'sd-copy': { title: 'Copy a sales document (copy control)', subtitle: 'Makes a quotation or order from an earlier document by the copy control rule SOURCE-TARGET (Reference data, Copy control). Needs sd.copycontrol.enabled.',
    path: '/api/sd/w3/copy', fields: [['sourceKind', 'Copy from (QUOTATION, ORDER or SCHED_AGREEMENT)', 'QUOTATION'], ['number', 'Number of the source document', ''], ['targetKind', 'Make a (QUOTATION or ORDER)', 'ORDER']] },
  'sd-variant-check': { title: 'Check a variant configuration', subtitle: 'Checks CHARACTERISTIC=VALUE pairs (separated by semicolons) against the characteristics and rules of the material and shows the surcharge. Needs sd.config.enabled.',
    path: '/api/sd/w3/variants/check', fields: [['material', 'Material', ''], ['configuration', 'Configuration (COLOUR=RED;SIZE=L)', '']] },
};
export const w3ActionPage = (key) => () => <W2Action key={key} spec={W3_ACTIONS[key]} />;
