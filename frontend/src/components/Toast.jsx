import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';
import Icon from './Icon.jsx';

const Ctx = createContext({ push: () => {}, dismiss: () => {} });
export const useToast = () => useContext(Ctx);
const ICON = { success: 'check-circle', error: 'x-circle', warning: 'alert', info: 'info' };

/** Toasts: polite live region (errors are announced assertively). Auto-dismiss after 6 s unless `sticky`; hovering or focusing pauses nothing (kept simple), the close button always works. */
export function ToastProvider({ children }) {
  const [items, setItems] = useState([]);
  const seq = useRef(0);
  const dismiss = useCallback((id) => setItems((l) => l.filter((t) => t.id !== id)), []);
  const push = useCallback((t) => {
    const id = ++seq.current;
    setItems((l) => [...l.slice(-3), { id, tone: 'info', ...t }]);
    return id;
  }, []);
  const value = useMemo(() => ({ push, dismiss }), [push, dismiss]);
  return (
    <Ctx.Provider value={value}>
      {children}
      <div className="toasts" aria-label="Notifications">
        {items.map((t) => <ToastItem key={t.id} t={t} onClose={() => dismiss(t.id)} />)}
      </div>
    </Ctx.Provider>
  );
}

function ToastItem({ t, onClose }) {
  useEffect(() => { if (t.sticky) return undefined; const h = setTimeout(onClose, t.ms ?? 6000); return () => clearTimeout(h); }, [t, onClose]);
  return (
    <div className={`toast toast-${t.tone}`} role={t.tone === 'error' ? 'alert' : 'status'}>
      <Icon name={ICON[t.tone] ?? 'info'} size={18} />
      <div className="toast-text">{t.title && <strong>{t.title}</strong>}{t.message && <div>{t.message}</div>}</div>
      <button type="button" className="btn icon ghost sm" onClick={onClose} aria-label="Dismiss notification"><Icon name="x" size={14} /></button>
    </div>
  );
}
