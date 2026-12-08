// Picks an icon for a navigation entry from its label (module apps declare [path, label, permission] only). First match wins; the fallback is a list icon.
const RULES = [
  [/dashboard|overview|home/i, 'bars'], [/journal|ledger|chart of accounts|trial|statement|account/i, 'ledger'], [/receivable|customer|invoice|billing|receipt/i, 'receipt'],
  [/payable|vendor|supplier/i, 'coins'], [/bank|treasury|cash|payment|payrun/i, 'coins'], [/tax|gst/i, 'scale'], [/asset|depreciation/i, 'building'],
  [/period|close|year/i, 'clock'], [/stock|material|inventory|batch|serial|bin|warehouse|putaway|pick/i, 'box'], [/purchase|order|requisition|rfq|catalog|shop/i, 'cart'],
  [/delivery|shipment|transport|goods|transfer|movement/i, 'truck'], [/employee|people|workforce|talent|recruit|candidate|team|learning|leave|time/i, 'users'],
  [/project|wbs|network|portfolio|milestone/i, 'folder'], [/lead|opportunit|pipeline|campaign|forecast|sales|quotation/i, 'funnel'], [/ticket|service|support/i, 'inbox'],
  [/quality|inspection|calibration|capa|spc/i, 'shield'], [/maintenance|equipment|repair|spare/i, 'wrench'], [/production|bom|routing|mrp|work centre|plan/i, 'factory'],
  [/cost|variance|profitab|activity|allocation/i, 'calc'], [/contract|document|file|report|audit/i, 'file'], [/setting|config|setup|rule|policy|security/i, 'settings'],
  [/user|role|access/i, 'key'], [/ai|assistant/i, 'sparkles'], [/import|migration|data|master/i, 'database'], [/org|company|plant/i, 'building'], [/approval|chain/i, 'check-circle'],
];
export const iconFor = (label) => RULES.find(([re]) => re.test(label))?.[1] ?? 'list';
/** Icon of a platform module id (launcher tiles and the palette). */
export const MODULE_ICONS = { fi: 'finance', mm: 'box', wm: 'warehouse', crm: 'handshake', src: 'cart', 'src-portal': 'globe', sd: 'receipt', pp: 'factory', qm: 'shield', pm: 'wrench', plm: 'flask', ps: 'folder', hcm: 'users', co: 'calc', ewm: 'warehouse', tm: 'truck', mobile: 'mobile' };
export const moduleIcon = (id) => MODULE_ICONS[id] ?? 'grid';
