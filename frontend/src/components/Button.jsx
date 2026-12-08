import Icon from './Icon.jsx';

/** Button. variant: default | primary | ghost | danger. `busy` shows a spinner and disables the button. Defaults to type="button" (no accidental form submits). */
export function Button({ variant = 'default', size, icon, busy, children, className = '', type = 'button', disabled, ...rest }) {
  const cls = ['btn', variant !== 'default' && variant, size, className].filter(Boolean).join(' ');
  return (
    <button type={type} className={cls} disabled={disabled || busy} aria-busy={busy || undefined} {...rest}>
      {busy ? <span className="spinner" aria-hidden="true" /> : icon && <Icon name={icon} size={16} />}
      {children}
    </button>
  );
}

/** Icon-only button: `label` is required (it is the accessible name and the tooltip). */
export function IconButton({ icon, label, variant = 'ghost', size, className = '', type = 'button', badge, ...rest }) {
  const cls = ['btn', 'icon', variant !== 'default' && variant, size, className].filter(Boolean).join(' ');
  return (
    <button type={type} className={cls} aria-label={label} title={label} {...rest}>
      <Icon name={icon} size={18} />
      {badge ? <span className="icon-badge" aria-hidden="true">{badge}</span> : null}
    </button>
  );
}
