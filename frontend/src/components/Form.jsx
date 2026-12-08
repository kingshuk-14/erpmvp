import { cloneElement, isValidElement, useId } from 'react';

/** Label + control + hint + validation message wired together with ids (aria-describedby, aria-invalid). `children` is ONE control element. */
export function FormField({ label, hint, error, required, className = '', children }) {
  const id = useId();
  const describedBy = [hint && `${id}-hint`, error && `${id}-err`].filter(Boolean).join(' ') || undefined;
  const control = isValidElement(children)
    ? cloneElement(children, { id: children.props.id ?? id, 'aria-describedby': describedBy, 'aria-invalid': error ? true : undefined, required: required || children.props.required })
    : children;
  const cid = isValidElement(children) ? (children.props.id ?? id) : id;
  return (
    <div className={`field ${error ? 'has-error' : ''} ${className}`}>
      <label htmlFor={cid} className="field-label">{label}{required && <span className="req" aria-hidden="true"> *</span>}</label>
      {control}
      {hint && <div id={`${id}-hint`} className="field-hint">{hint}</div>}
      {error && <div id={`${id}-err`} className="field-error"><span aria-hidden="true">! </span>{error}</div>}
    </div>
  );
}
