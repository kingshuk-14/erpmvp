#!/usr/bin/env node
// Role / permission matrix export: one row per permission, one column per role (X = the role holds it), from the live catalogue and roles of a running system.
//   AV_ADMIN_PASSWORD=... node ops/permission-matrix.mjs [--base http://localhost:8080] [--user admin] [--csv out.csv] [--md out.md]
// Auditors: run it before go-live and after every role change and keep the files with the change record.
import { writeFileSync } from 'node:fs';
const args = process.argv.slice(2);
const opt = (n, d) => { const i = args.indexOf(`--${n}`); return i >= 0 ? args[i + 1] : d; };
const base = opt('base', 'http://localhost:8080'), password = process.env.AV_ADMIN_PASSWORD;
if (!password) { console.error('AV_ADMIN_PASSWORD is required'); process.exit(2); }
const call = async (path, token) => { const r = await fetch(base + path, { headers: token ? { Authorization: `Bearer ${token}` } : {} }); if (!r.ok) throw new Error(`${path} -> HTTP ${r.status}`); return r.json(); };
const login = await (await fetch(base + '/api/auth/login', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ username: opt('user', 'admin'), password }) })).json();
if (!login.token) { console.error('Login failed'); process.exit(2); }
const [perms, roles] = await Promise.all([call('/api/iam/permissions', login.token), call('/api/iam/roles', login.token)]);
const cols = roles.filter((r) => r.code !== 'ADMIN');
const has = (r, p) => new Set(r.permissions).has(p);
const csv = [['permission', 'module', 'description', 'ADMIN', ...cols.map((r) => r.code)].join(',')];
perms.sort((a, b) => a.code.localeCompare(b.code)).forEach((p) => csv.push([p.code, p.module, JSON.stringify(p.description ?? ''), 'X', ...cols.map((r) => (has(r, p.code) ? 'X' : ''))].join(',')));
writeFileSync(opt('csv', 'role-permission-matrix.csv'), csv.join('\n') + '\n');
const md = ['# Role and permission matrix', '', `Generated from the live catalogue: ${perms.length} permissions, ${roles.length} roles. ADMIN holds every permission automatically.`, '',
  '## Roles', '', '| Role | Name | Permissions | Purpose |', '|---|---|---|---|', ...roles.map((r) => `| ${r.code} | ${r.name} | ${r.permissions.length} | ${String(r.description ?? '').replace(/\|/g, '/')} |`), '',
  '## Permissions held by each role other than ADMIN', ''];
for (const r of cols) {
  md.push(`### ${r.code}`, '');
  const byModule = {};
  r.permissions.forEach((p) => { (byModule[p.split('.')[0]] ??= []).push(p.split('.').slice(1).join('.')); });
  Object.keys(byModule).sort().forEach((m) => md.push(`- **${m}**: ${byModule[m].join(', ')}`));
  md.push('');
}
writeFileSync(opt('md', 'role-permission-matrix.md'), md.join('\n'));
console.log(`${perms.length} permissions x ${roles.length} roles written`);
