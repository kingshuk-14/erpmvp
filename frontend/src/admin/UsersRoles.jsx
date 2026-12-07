import { memo, useMemo, useState } from 'react';
import { iam } from '../platform/platformApi.js';
import { useQuery } from '../api.js';
import { Async, Badge, Card, PageHeader } from '../components/ui.jsx';
import { useAuth } from '../platform/Auth.jsx';
import { Feedback, Field, useAction } from './common.jsx';
import { effective, groupPermissions, isDirty, parseList, toggle, toList } from './matrix.js';

const PermissionMatrix = memo(function PermissionMatrix() {
  const { can } = useAuth();
  const roles = useQuery(iam.roles, []);
  const perms = useQuery(iam.permissions, []);
  const [edits, setEdits] = useState({}); // {roleCode: {permission: bool}}
  const [run, st] = useAction();
  const canEdit = can('iam.role.update');

  const save = (role) => run(async () => {
    await iam.setRolePermissions(role.code, toList(role, edits[role.code] ?? {}));
    setEdits((e) => { const { [role.code]: _gone, ...rest } = e; return rest; });
  }, `${role.code} saved.`);

  return (
    <Card title="Permission matrix" right={<span className="muted small">Permission = module.object.action. ADMIN always holds every permission.</span>}>
      <Feedback state={st} />
      <Async q={{ data: roles.data && perms.data ? { r: roles.data, p: perms.data } : null, error: roles.error ?? perms.error }}>{({ r, p }) => (
        <div className="matrix-wrap">
          <table className="tbl compact matrix" aria-label="Permission matrix">
            <thead>
              <tr><th className="grow">Permission</th>{r.map((role) => <th key={role.code} className="c">{role.code}{isDirty(edits[role.code] ?? {}) && <span className="dirty" title="Unsaved changes"> *</span>}</th>)}</tr>
            </thead>
            <tbody>
              <MatrixBody roles={r} perms={p} edits={edits} canEdit={canEdit}
                onToggle={(role, code) => setEdits((e) => ({ ...e, [role.code]: toggle(role, e[role.code] ?? {}, code) }))} />
            </tbody>
            {canEdit && (
              <tfoot><tr><td />{r.map((role) => (
                <td key={role.code} className="c">
                  <button className="btn primary" disabled={st.busy || !isDirty(edits[role.code] ?? {})} onClick={() => save(role)} aria-label={`Save ${role.code}`}>Save</button>
                </td>))}</tr></tfoot>
            )}
          </table>
        </div>
      )}</Async>
    </Card>
  );
});

// The effective permission set of each role is computed once per render (not once per cell: with ~1000 permissions x ~20 roles
// that was ~10^7 Set operations and blocked the browser for tens of seconds), and the groups only when the catalogue changes.
function MatrixBody({ roles, perms, edits, canEdit, onToggle }) {
  const groups = useMemo(() => groupPermissions(perms), [perms]);
  const sets = useMemo(() => new Map(roles.map((role) => [role.code, effective(role, edits[role.code] ?? {})])), [roles, edits]);
  return groups.map((g) => <MatrixGroup key={g.module} group={g} roles={roles} sets={sets} canEdit={canEdit} onToggle={onToggle} />);
}

function MatrixGroup({ group, roles, sets, canEdit, onToggle }) {
  return (
    <>
      <tr className="group-row"><td colSpan={roles.length + 1}>{group.module}</td></tr>
      {group.items.map((p) => (
        <tr key={p.code}>
          <td className="indent"><span className="mono">{p.code}</span> <span className="muted small">{p.description}</span></td>
          {roles.map((role) => {
            const on = sets.get(role.code).has(p.code);
            return (
              <td key={role.code} className="c">
                <input type="checkbox" checked={on} disabled={!canEdit || role.code === 'ADMIN'} onChange={() => onToggle(role, p.code)}
                  aria-label={`${role.code} ${p.code}`} />
              </td>
            );
          })}
        </tr>
      ))}
    </>
  );
}

function NewRole() {
  const [f, setF] = useState({ code: '', name: '', description: '' });
  const [run, st] = useAction();
  const submit = async (e) => { e.preventDefault(); if (await run(() => iam.createRole({ ...f, code: f.code.trim().toUpperCase() }), 'Role created.')) setF({ code: '', name: '', description: '' }); };
  return (
    <Card title="New role">
      <Feedback state={st} />
      <form onSubmit={submit} className="form-grid" aria-label="New role">
        <Field label="Code"><input value={f.code} onChange={(e) => setF({ ...f, code: e.target.value })} placeholder="e.g. AP_CLERK" /></Field>
        <Field label="Name"><input value={f.name} onChange={(e) => setF({ ...f, name: e.target.value })} /></Field>
        <Field label="Description" className="span2"><input value={f.description} onChange={(e) => setF({ ...f, description: e.target.value })} /></Field>
        <div className="self-end"><button className="btn primary" disabled={st.busy || !f.code || !f.name}>Create role</button></div>
      </form>
    </Card>
  );
}

function Users() {
  const { can } = useAuth();
  const users = useQuery(iam.users, []);
  const roles = useQuery(iam.roles, []);
  const [run, st] = useAction();
  const [edit, setEdit] = useState(null);
  const blank = { username: '', displayName: '', email: '', password: '', roles: [], companyCodes: '*', plants: '*' };
  const [f, setF] = useState(blank);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const scopesOf = (x) => ({ COMPANY_CODE: parseList(x.companyCodes), PLANT: parseList(x.plants) });

  const create = async (e) => {
    e.preventDefault();
    const body = { username: f.username.trim(), displayName: f.displayName.trim(), email: f.email || null, password: f.password, roles: f.roles, scopes: scopesOf(f) };
    if (await run(() => iam.createUser(body), `${body.username} created.`)) setF(blank);
  };
  const startEdit = (u) => setEdit({ id: u.id, username: u.username, displayName: u.displayName, active: u.active, roles: u.roles,
    companyCodes: (u.scopes.COMPANY_CODE ?? []).join(', '), plants: (u.scopes.PLANT ?? []).join(', '), password: '' });
  const saveEdit = async () => {
    const ok = await run(async () => {
      await iam.updateUser(edit.id, { displayName: edit.displayName, active: edit.active, roles: edit.roles, scopes: scopesOf(edit) });
      if (edit.password) await iam.resetPassword(edit.id, edit.password);
    }, `${edit.username} saved.`);
    if (ok !== undefined) setEdit(null);
  };
  const roleBoxes = (state, setState) => (
    <fieldset className="roles"><legend>Roles</legend>
      {(roles.data ?? []).map((r) => (
        <label key={r.code} className="inline"><input type="checkbox" checked={state.roles.includes(r.code)}
          onChange={() => setState({ ...state, roles: state.roles.includes(r.code) ? state.roles.filter((x) => x !== r.code) : [...state.roles, r.code] })} />{r.code}</label>
      ))}
    </fieldset>
  );

  return (
    <>
      <Feedback state={st} />
      <Card title="Users">
        <Async q={users}>{(rows) => (
          <table className="tbl compact" aria-label="Users">
            <thead><tr><th>User</th><th>Name</th><th>Roles</th><th>Scope</th><th>Status</th><th>MFA</th><th /></tr></thead>
            <tbody>
              {rows.map((u) => (
                <tr key={u.id}>
                  <td className="mono">{u.username}</td><td>{u.displayName}</td>
                  <td>{u.roles.map((r) => <Badge key={r} tone="maroon">{r}</Badge>)}</td>
                  <td className="small">{Object.entries(u.scopes).map(([k, v]) => `${k.toLowerCase().replace('_', ' ')}: ${v.join(', ')}`).join(' | ') || 'none'}</td>
                  <td>{u.locked ? <Badge tone="red">Locked</Badge> : <Badge tone={u.active ? 'green' : 'gray'}>{u.active ? 'Active' : 'Disabled'}</Badge>}</td>
                  <td>{u.authSource === 'LOCAL' ? <Badge tone={u.mfaEnrolled ? 'green' : 'gray'}>{u.mfaEnrolled ? 'On' : 'Not set up'}</Badge> : <span className="small">by IdP</span>}</td>
                  <td className="r">
                    {can('iam.user.update') && u.mfaEnrolled && <button className="btn ghost" onClick={() => { if (window.confirm(`Remove the second factor of ${u.username}? They must set it up again at the next sign-in.`)) run(() => iam.resetMfa(u.id), `MFA of ${u.username} reset.`); }}>Reset MFA</button>}
                    {can('iam.user.update') && <button className="btn ghost" onClick={() => startEdit(u)}>Edit</button>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}</Async>
      </Card>
      {edit && (
        <Card title={`Edit ${edit.username}`}>
          <div className="form-grid">
            <Field label="Display name" className="span2"><input value={edit.displayName} onChange={(e) => setEdit({ ...edit, displayName: e.target.value })} /></Field>
            <Field label="Company codes (comma separated, * = all)"><input value={edit.companyCodes} onChange={(e) => setEdit({ ...edit, companyCodes: e.target.value })} /></Field>
            <Field label="Plants (comma separated, * = all)"><input value={edit.plants} onChange={(e) => setEdit({ ...edit, plants: e.target.value })} /></Field>
            {roleBoxes(edit, setEdit)}
            <label className="inline"><input type="checkbox" checked={edit.active} onChange={(e) => setEdit({ ...edit, active: e.target.checked })} />Active</label>
            {can('iam.user.reset_password') && <Field label="New password (optional)"><input type="password" autoComplete="new-password" value={edit.password} onChange={(e) => setEdit({ ...edit, password: e.target.value })} /></Field>}
          </div>
          <div className="actions"><button className="btn primary" disabled={st.busy} onClick={saveEdit}>Save user</button><button className="btn" onClick={() => setEdit(null)}>Cancel</button></div>
        </Card>
      )}
      {can('iam.user.create') && (
        <Card title="New user">
          <form onSubmit={create} className="form-grid" aria-label="New user">
            <Field label="Username"><input value={f.username} onChange={set('username')} autoComplete="off" /></Field>
            <Field label="Display name"><input value={f.displayName} onChange={set('displayName')} /></Field>
            <Field label="E-mail"><input value={f.email} onChange={set('email')} /></Field>
            <Field label="Initial password"><input type="password" autoComplete="new-password" value={f.password} onChange={set('password')} /></Field>
            <Field label="Company codes (* = all)"><input value={f.companyCodes} onChange={set('companyCodes')} /></Field>
            <Field label="Plants (* = all)"><input value={f.plants} onChange={set('plants')} /></Field>
            {roleBoxes(f, setF)}
            <div className="self-end"><button className="btn primary" disabled={st.busy || !f.username || !f.displayName || !f.password}>Create user</button></div>
          </form>
        </Card>
      )}
    </>
  );
}

export default function UsersRoles() {
  const { can } = useAuth();
  return (
    <>
      <PageHeader title="Users & roles" subtitle="Roles grant permissions; org scopes limit which company codes and plants a user can see. Changes apply to the next request." />
      {can('iam.user.read') && <Users />}
      {can('iam.role.read') && can('iam.permission.read') && <PermissionMatrix />}
      {can('iam.role.create') && <NewRole />}
    </>
  );
}
