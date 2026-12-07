import { createContext, useContext, useRef, useState } from 'react';
import { ai } from './platformApi.js';
import { Errors } from '../components/ui.jsx';

const Ctx = createContext({ open: false, toggle: () => {} });
export const useAiPanel = () => useContext(Ctx);

export function AiProvider({ children }) {
  const [open, setOpen] = useState(false);
  return (
    <Ctx.Provider value={{ open, toggle: () => setOpen((o) => !o) }}>
      <div className={open ? 'with-ai' : ''}>{children}</div>
      {open && <AiPanel onClose={() => setOpen(false)} />}
    </Ctx.Provider>
  );
}

/**
 * Side panel for the platform.ai gateway. It sends the question to /api/ai/chat; the server decides which tools the
 * model may use (only those this user is permitted), runs them as this user and audits everything. The panel shows
 * the answer AND which tools were called, so the user can see where an answer came from.
 */
export function AiPanel({ onClose }) {
  const [msgs, setMsgs] = useState([{ role: 'system', text: 'Ask about the trial balance or search business partners. I can only use data you are permitted to see.' }]);
  const [text, setText] = useState('');
  const [busy, setBusy] = useState(false);
  const [errors, setErrors] = useState([]);
  const end = useRef(null);

  const ask = async (e) => {
    e.preventDefault();
    const m = text.trim();
    if (!m || busy) return;
    setText(''); setErrors([]); setBusy(true);
    setMsgs((x) => [...x, { role: 'user', text: m }]);
    try {
      const r = await ai.chat(m);
      setMsgs((x) => [...x, { role: 'assistant', text: r.answer, steps: r.steps, provider: r.provider }]);
    } catch (err) { setErrors(err.errors ?? [String(err)]); } finally {
      setBusy(false);
      setTimeout(() => end.current?.scrollIntoView?.({ block: 'end' }), 0);
    }
  };

  return (
    <aside className="ai-panel" aria-label="AI assistant">
      <header className="card-head"><h2>AI assistant</h2><button className="btn ghost" onClick={onClose} aria-label="Close assistant">Close</button></header>
      <div className="ai-log" aria-live="polite">
        {msgs.map((m, i) => (
          <div key={i} className={`ai-msg ${m.role}`}>
            <div className="ai-text">{m.text}</div>
            {m.steps?.length > 0 && (
              <ul className="ai-steps">
                {m.steps.map((s, j) => <li key={j}><span className="mono">{s.tool}</span> <span className="muted">{s.status}</span>{s.summary ? ` – ${s.summary}` : ''}</li>)}
              </ul>
            )}
            {m.provider && <div className="muted small">provider: {m.provider}</div>}
          </div>
        ))}
        <div ref={end} />
      </div>
      <Errors errors={errors} title="The assistant could not answer" />
      <form onSubmit={ask} className="ai-form">
        <input aria-label="Message" value={text} onChange={(e) => setText(e.target.value)} placeholder="e.g. show the trial balance" />
        <button className="btn primary" disabled={busy || !text.trim()}>{busy ? '…' : 'Ask'}</button>
      </form>
    </aside>
  );
}
