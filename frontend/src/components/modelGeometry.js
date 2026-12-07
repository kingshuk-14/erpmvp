// Geometry readers for the shop-floor viewer (PLM-005). Pure functions, no dependency: each returns
// { tris: number[] (9 per triangle), lines: number[] (6 per segment), name } or throws Error with a plain message.
const MAX_TRIS = 120000;

export function parseStl(buf) {
  const dv = new DataView(buf);
  const head = new TextDecoder().decode(new Uint8Array(buf, 0, Math.min(80, buf.byteLength)));
  const n = buf.byteLength >= 84 ? dv.getUint32(80, true) : 0;
  const binary = buf.byteLength === 84 + 50 * n && n > 0;
  const tris = [];
  if (binary || !/^\s*solid/i.test(head)) {
    if (!binary) throw new Error('The STL is neither a valid binary nor an ASCII file.');
    const step = Math.max(1, Math.ceil(n / MAX_TRIS));
    for (let t = 0; t < n; t += step) { const o = 84 + 50 * t + 12; for (let k = 0; k < 9; k++) tris.push(dv.getFloat32(o + 4 * k, true)); }
  } else {
    const re = /vertex\s+(\S+)\s+(\S+)\s+(\S+)/gi; const txt = new TextDecoder().decode(buf); let m;
    while ((m = re.exec(txt))) tris.push(+m[1], +m[2], +m[3]);
    tris.length -= tris.length % 9;
  }
  if (!tris.length) throw new Error('The STL has no triangles.');
  return { tris, lines: [], name: 'STL' };
}

export function parseObj(text) {
  const v = [], tris = [];
  for (const raw of text.split(/\r?\n/)) {
    const l = raw.trim();
    if (l.startsWith('v ')) { const p = l.split(/\s+/); v.push([+p[1], +p[2], +p[3]]); }
    else if (l.startsWith('f ')) {
      const idx = l.slice(2).trim().split(/\s+/).map((s) => { const i = parseInt(s.split('/')[0], 10); return i < 0 ? v.length + i : i - 1; });
      for (let k = 1; k + 1 < idx.length; k++) for (const i of [idx[0], idx[k], idx[k + 1]]) { const p = v[i]; if (!p) throw new Error('A face refers to a vertex that does not exist.'); tris.push(...p); }
    }
  }
  if (!tris.length) throw new Error('The OBJ has no faces.');
  return { tris: tris.length / 9 > MAX_TRIS ? decimate(tris) : tris, lines: [], name: 'OBJ' };
}

function decimate(tris) { const step = Math.ceil(tris.length / 9 / MAX_TRIS), out = []; for (let t = 0; t < tris.length / 9; t += step) out.push(...tris.slice(t * 9, t * 9 + 9)); return out; }

const CT = { 5120: [Int8Array, 1], 5121: [Uint8Array, 1], 5122: [Int16Array, 2], 5123: [Uint16Array, 2], 5125: [Uint32Array, 4], 5126: [Float32Array, 4] };
const NC = { SCALAR: 1, VEC2: 2, VEC3: 3, VEC4: 4, MAT4: 16 };

const mul = (a, b) => { const r = new Array(16).fill(0); for (let c = 0; c < 4; c++) for (let rr = 0; rr < 4; rr++) for (let k = 0; k < 4; k++) r[c * 4 + rr] += a[k * 4 + rr] * b[c * 4 + k]; return r; };
function local(n) {
  if (n.matrix) return n.matrix;
  const [x, y, z, w] = n.rotation ?? [0, 0, 0, 1], [sx, sy, sz] = n.scale ?? [1, 1, 1], [tx, ty, tz] = n.translation ?? [0, 0, 0];
  return [(1 - 2 * (y * y + z * z)) * sx, 2 * (x * y + z * w) * sx, 2 * (x * z - y * w) * sx, 0, 2 * (x * y - z * w) * sy, (1 - 2 * (x * x + z * z)) * sy, 2 * (y * z + x * w) * sy, 0, 2 * (x * z + y * w) * sz, 2 * (y * z - x * w) * sz, (1 - 2 * (x * x + y * y)) * sz, 0, tx, ty, tz, 1];
}

export function parseGltf(buf) {
  let json, bin = null;
  const dv = new DataView(buf);
  if (buf.byteLength > 20 && dv.getUint32(0, true) === 0x46546c67) {
    const jl = dv.getUint32(12, true);
    json = JSON.parse(new TextDecoder().decode(new Uint8Array(buf, 20, jl)));
    const bo = 20 + jl; if (bo + 8 <= buf.byteLength) bin = buf.slice(bo + 8, bo + 8 + dv.getUint32(bo, true));
  } else json = JSON.parse(new TextDecoder().decode(buf));
  if (!json.asset || !/^2\./.test(json.asset.version)) throw new Error('Only glTF 2.x is supported.');
  const buffers = (json.buffers ?? []).map((b, i) => {
    if (i === 0 && bin) return bin;
    if (typeof b.uri === 'string' && b.uri.startsWith('data:')) { const s = atob(b.uri.split(',')[1]); const u = new Uint8Array(s.length); for (let k = 0; k < s.length; k++) u[k] = s.charCodeAt(k); return u.buffer; }
    throw new Error('The glTF refers to an external file; export it as .glb or with embedded buffers.');
  });
  const read = (ai) => {
    const a = json.accessors[ai], bv = json.bufferViews[a.bufferView], [T, size] = CT[a.componentType], nc = NC[a.type];
    const stride = bv.byteStride || size * nc, base = (bv.byteOffset ?? 0) + (a.byteOffset ?? 0), out = [];
    const view = new DataView(buffers[bv.buffer]);
    const get = { 5126: 'getFloat32', 5125: 'getUint32', 5123: 'getUint16', 5121: 'getUint8', 5122: 'getInt16', 5120: 'getInt8' }[a.componentType];
    for (let i = 0; i < a.count; i++) for (let c = 0; c < nc; c++) out.push(view[get](base + i * stride + c * size, true));
    void T; return out;
  };
  const tris = [];
  const visit = (ni, parent, depth) => {
    if (depth > 40) return;
    const n = json.nodes[ni], m = mul(parent, local(n));
    if (n.mesh !== undefined) for (const p of json.meshes[n.mesh].primitives ?? []) {
      if ((p.mode ?? 4) !== 4 || p.attributes?.POSITION === undefined) continue;
      const pos = read(p.attributes.POSITION), idx = p.indices !== undefined ? read(p.indices) : [...pos.keys()].map((k) => k / 3).filter((k) => Number.isInteger(k)).map((k) => k);
      const pt = (i) => { const x = pos[i * 3], y = pos[i * 3 + 1], z = pos[i * 3 + 2]; return [m[0] * x + m[4] * y + m[8] * z + m[12], m[1] * x + m[5] * y + m[9] * z + m[13], m[2] * x + m[6] * y + m[10] * z + m[14]]; };
      for (let k = 0; k + 2 < idx.length; k += 3) tris.push(...pt(idx[k]), ...pt(idx[k + 1]), ...pt(idx[k + 2]));
    }
    for (const c of n.children ?? []) visit(c, m, depth + 1);
  };
  const I = [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1];
  const roots = json.scenes?.[json.scene ?? 0]?.nodes ?? (json.nodes ?? []).map((_, i) => i);
  for (const r of roots) visit(r, I, 0);
  if (!tris.length) throw new Error('The glTF has no triangle meshes.');
  return { tris: tris.length / 9 > MAX_TRIS ? decimate(tris) : tris, lines: [], name: 'glTF' };
}

export function parseDxf(text) {
  const rows = text.split(/\r?\n/), lines = [];
  let inEnt = false, cur = null;
  const flush = () => {
    if (!cur) return;
    const g = cur.g, f = (c, i = 0) => (g[c] ?? [])[i];
    const seg = (a, b, c, d) => lines.push(a, b, 0, c, d, 0);
    if (cur.t === 'LINE') seg(+f(10), +f(20), +f(11), +f(21));
    else if (cur.t === 'LWPOLYLINE') { const xs = g[10] ?? [], ys = g[20] ?? []; for (let i = 0; i + 1 < xs.length; i++) seg(+xs[i], +ys[i], +xs[i + 1], +ys[i + 1]); if ((+f(70) & 1) && xs.length > 2) seg(+xs[xs.length - 1], +ys[ys.length - 1], +xs[0], +ys[0]); }
    else if (cur.t === 'CIRCLE' || cur.t === 'ARC') {
      const cx = +f(10), cy = +f(20), r = +f(40); let a0 = cur.t === 'ARC' ? (+f(50) * Math.PI) / 180 : 0, a1 = cur.t === 'ARC' ? (+f(51) * Math.PI) / 180 : 2 * Math.PI;
      if (a1 <= a0) a1 += 2 * Math.PI;
      const N = 48; for (let i = 0; i < N; i++) { const t0 = a0 + ((a1 - a0) * i) / N, t1 = a0 + ((a1 - a0) * (i + 1)) / N; seg(cx + r * Math.cos(t0), cy + r * Math.sin(t0), cx + r * Math.cos(t1), cy + r * Math.sin(t1)); }
    }
    cur = null;
  };
  for (let i = 0; i + 1 < rows.length; i += 2) {
    const code = parseInt(rows[i].trim(), 10), val = rows[i + 1].trim();
    if (code === 0) { flush(); if (val === 'ENDSEC') inEnt = false; else if (inEnt) cur = { t: val, g: {} }; }
    else if (code === 2 && val === 'ENTITIES' && !cur) inEnt = true;
    else if (cur) (cur.g[code] ??= []).push(val);
  }
  flush();
  const ok = lines.every(Number.isFinite);
  if (!lines.length || !ok) throw new Error('The DXF has no drawable LINE, LWPOLYLINE, CIRCLE or ARC entities.');
  return { tris: [], lines, name: 'DXF' };
}

export function bounds(g) {
  const lo = [Infinity, Infinity, Infinity], hi = [-Infinity, -Infinity, -Infinity];
  for (const arr of [g.tris, g.lines]) for (let i = 0; i < arr.length; i += 3) for (let k = 0; k < 3; k++) { lo[k] = Math.min(lo[k], arr[i + k]); hi[k] = Math.max(hi[k], arr[i + k]); }
  return { lo, hi, size: hi.map((h, k) => h - lo[k]) };
}

export function parseByFormat(format, buf) {
  switch (format) {
    case 'STL': return parseStl(buf);
    case 'OBJ': return parseObj(new TextDecoder().decode(buf));
    case 'GLTF': return parseGltf(buf);
    case 'DXF': return parseDxf(new TextDecoder().decode(buf));
    default: throw new Error(`No geometry reader for ${format}.`);
  }
}

/** Projects with yaw/pitch, returns draw lists. Pure so it can be unit-tested without a canvas. */
export function project(g, view, w, h) {
  const { lo, hi } = bounds(g), c = lo.map((l, k) => (l + hi[k]) / 2), R = Math.max(...hi.map((x, k) => x - lo[k])) || 1;
  const cy = Math.cos(view.yaw), sy = Math.sin(view.yaw), cp = Math.cos(view.pitch), sp = Math.sin(view.pitch), s = (Math.min(w, h) * 0.45 * view.zoom) / (R / 2 * 1.732);
  const P = (x, y, z) => { x -= c[0]; y -= c[1]; z -= c[2]; const x1 = x * cy - y * sy, y1 = x * sy + y * cy, y2 = y1 * cp - z * sp, z2 = y1 * sp + z * cp; return [w / 2 + view.panX + x1 * s, h / 2 + view.panY - y2 * s, z2]; };
  const flat = g.tris.length === 0, out = { tris: [], lines: [] };
  if (flat) { const p2 = (x, y) => [w / 2 + view.panX + (x - c[0]) * ((Math.min(w, h) * 0.9 * view.zoom) / R), h / 2 + view.panY - (y - c[1]) * ((Math.min(w, h) * 0.9 * view.zoom) / R)]; for (let i = 0; i < g.lines.length; i += 6) out.lines.push([...p2(g.lines[i], g.lines[i + 1]), ...p2(g.lines[i + 3], g.lines[i + 4])]); return out; }
  for (let i = 0; i < g.tris.length; i += 9) {
    const a = P(g.tris[i], g.tris[i + 1], g.tris[i + 2]), b = P(g.tris[i + 3], g.tris[i + 4], g.tris[i + 5]), d = P(g.tris[i + 6], g.tris[i + 7], g.tris[i + 8]);
    const ux = b[0] - a[0], uy = b[1] - a[1], vx = d[0] - a[0], vy = d[1] - a[1], nz = ux * vy - uy * vx;
    const l1 = [b[0] - a[0], b[1] - a[1], b[2] - a[2]], l2 = [d[0] - a[0], d[1] - a[1], d[2] - a[2]], nx = l1[1] * l2[2] - l1[2] * l2[1], ny = l1[2] * l2[0] - l1[0] * l2[2], nzz = l1[0] * l2[1] - l1[1] * l2[0], len = Math.hypot(nx, ny, nzz) || 1;
    void nz; out.tris.push({ p: [a, b, d], depth: (a[2] + b[2] + d[2]) / 3, shade: Math.abs(nzz / len) });
  }
  out.tris.sort((p, q) => p.depth - q.depth);
  return out;
}
