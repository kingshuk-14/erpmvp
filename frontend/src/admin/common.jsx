import { useState } from 'react';
import { Errors } from '../components/ui.jsx';

/** Runs an async action, collecting API errors for display. Returns [run, {errors, busy, done}]. */
export function useAction() {
  const [errors, setErrors] = useState([]);
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState('');
  const run = async (fn, okMessage = 'Saved.') => {
    setBusy(true); setErrors([]); setDone('');
    try { const r = await fn(); setDone(okMessage); return r; }
    catch (e) { setErrors(e.errors ?? [String(e)]); return undefined; }
    finally { setBusy(false); }
  };
  return [run, { errors, busy, done }];
}

export const Feedback = ({ state }) => (
  <>
    <Errors errors={state.errors} />
    {state.done && <div className="alert ok" role="status">{state.done}</div>}
  </>
);

export const Field = ({ label, children, className = '' }) => <label className={className}>{label}{children}</label>;
