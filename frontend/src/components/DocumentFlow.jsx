import { api, useQuery } from '../api.js';
import { useAuth } from '../platform/Auth.jsx';
import { Badge } from './ui.jsx';

const KIND = { FOLLOW_ON: ['green', 'follows'], REVERSAL: ['red', 'reversed by'], CLEARING: ['brown', 'cleared with'], REFERENCE: ['gray', 'refers to'] };
const name = (type, id) => `${type} ${id.includes(':') ? id.split(':')[1] : id}`;

/** Minimal document-flow viewer: every document linked (directly or through others) to the given one. Hidden without documents.flow.read. */
export default function DocumentFlow({ type, id }) {
  const { can } = useAuth();
  const allowed = can('documents.flow.read');
  const q = useQuery(() => (allowed ? api.documentFlow(type, id) : Promise.resolve(null)), [type, id, allowed]);
  if (!allowed || q.error || !q.data) return null;
  const { links } = q.data;
  return (
    <div className="doc-flow" aria-label="Document flow">
      <h4>Document flow</h4>
      {links.length === 0 ? <p className="muted small">No linked documents.</p> : (
        <ul className="plain">
          {links.map((l, i) => {
            const [tone, verb] = KIND[l.kind] ?? ['gray', l.kind];
            return (
              <li key={i} className="small">
                <span className="mono">{name(l.sourceType, l.sourceId)}</span> <Badge tone={tone}>{verb}</Badge> <span className="mono">{name(l.targetType, l.targetId)}</span>
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}
