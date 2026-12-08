import { useEffect, useId, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import Icon from './Icon.jsx';

const FOCUSABLE = 'a[href],button:not([disabled]),input:not([disabled]),select:not([disabled]),textarea:not([disabled]),[tabindex]:not([tabindex="-1"])';

/** Modal shell shared by Dialog and Drawer: portal, backdrop, focus trap, Esc to close, focus returns to the opener, page behind is inert for assistive tech. */
function Modal({ open, onClose, title, children, footer, side, width, initialFocus }) {
  const ref = useRef(null);
  const titleId = useId();
  useEffect(() => {
    if (!open) return undefined;
    const opener = document.activeElement;
    const root = ref.current;
    const first = (initialFocus && root.querySelector(initialFocus)) || root.querySelector('[data-autofocus]') || root.querySelector(FOCUSABLE) || root;
    first.focus();
    const app = document.getElementById('root');
    app?.setAttribute('aria-hidden', 'true');
    const onKey = (e) => {
      if (e.key === 'Escape') { e.stopPropagation(); onClose(); return; }
      if (e.key !== 'Tab') return;
      const items = [...root.querySelectorAll(FOCUSABLE)].filter((el) => el.offsetParent !== null);
      if (!items.length) { e.preventDefault(); return; }
      const a = items[0]; const z = items[items.length - 1];
      if (e.shiftKey && document.activeElement === a) { e.preventDefault(); z.focus(); }
      else if (!e.shiftKey && document.activeElement === z) { e.preventDefault(); a.focus(); }
    };
    document.addEventListener('keydown', onKey, true);
    return () => { document.removeEventListener('keydown', onKey, true); app?.removeAttribute('aria-hidden'); opener?.focus?.(); };
  }, [open, onClose, initialFocus]);
  if (!open) return null;
  return createPortal(
    <div className={`overlay ${side ? 'overlay-drawer' : ''}`} onMouseDown={(e) => { if (e.target === e.currentTarget) onClose(); }}>
      <div ref={ref} className={side ? 'drawer' : 'dialog'} role="dialog" aria-modal="true" aria-labelledby={titleId} tabIndex={-1} style={width ? { width } : undefined}>
        <header className="dialog-head">
          <h2 id={titleId}>{title}</h2>
          <button type="button" className="btn icon ghost" onClick={onClose} aria-label="Close"><Icon name="x" size={18} /></button>
        </header>
        <div className="dialog-body">{children}</div>
        {footer && <footer className="dialog-foot">{footer}</footer>}
      </div>
    </div>, document.body);
}
export const Dialog = (props) => <Modal {...props} />;
export const Drawer = (props) => <Modal {...props} side />;

/** Disclosure popover (menus, column chooser): button toggles a panel; Esc and outside click close it; focus returns to the button. */
export function Popover({ label, icon, buttonClass = 'btn', align = 'right', children, ariaLabel, buttonContent, onToggle }) {
  const [open, setOpen] = useState(false);
  const wrap = useRef(null); const btn = useRef(null);
  const id = useId();
  const set = (v) => { setOpen(v); onToggle?.(v); };
  useEffect(() => {
    if (!open) return undefined;
    const down = (e) => { if (!wrap.current?.contains(e.target)) set(false); };
    const key = (e) => { if (e.key === 'Escape') { set(false); btn.current?.focus(); } };
    document.addEventListener('mousedown', down); document.addEventListener('keydown', key);
    return () => { document.removeEventListener('mousedown', down); document.removeEventListener('keydown', key); };
  }, [open]);   // eslint-disable-line react-hooks/exhaustive-deps
  return (
    <div className="popover" ref={wrap}>
      <button type="button" ref={btn} className={buttonClass} aria-expanded={open} aria-controls={id} aria-haspopup="true" aria-label={ariaLabel} onClick={() => set(!open)}>
        {buttonContent ?? <>{icon && <Icon name={icon} size={16} />}{label}</>}
      </button>
      {open && <div id={id} className={`popover-panel ${align}`}>{typeof children === 'function' ? children(() => set(false)) : children}</div>}
    </div>
  );
}
