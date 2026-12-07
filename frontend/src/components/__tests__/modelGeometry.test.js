import { describe, expect, it } from 'vitest';
import { bounds, parseDxf, parseGltf, parseObj, parseStl, project } from '../modelGeometry.js';

const enc = (s) => new TextEncoder().encode(s).buffer;

describe('modelGeometry', () => {
  it('reads ASCII and binary STL', () => {
    const a = parseStl(enc('solid t\nvertex 0 0 0\nvertex 10 0 0\nvertex 0 5 2\nendsolid'));
    expect(a.tris.length).toBe(9);
    expect(bounds(a).size).toEqual([10, 5, 2]);
    const b = new ArrayBuffer(84 + 50); const dv = new DataView(b); dv.setUint32(80, 1, true); for (let k = 0; k < 9; k++) dv.setFloat32(84 + 12 + 4 * k, k, true);
    expect(parseStl(b).tris.length).toBe(9);
    expect(() => parseStl(enc('hello'))).toThrow();
  });
  it('reads OBJ with quads triangulated and rejects a missing vertex', () => {
    expect(parseObj('v 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\nf 1 2 3 4\n').tris.length).toBe(18);
    expect(() => parseObj('v 0 0 0\nf 1 2 3\n')).toThrow(/vertex/);
  });
  it('reads glTF with node transforms and refuses version 1 or external buffers', () => {
    const pos = new Float32Array([0, 0, 0, 1, 0, 0, 0, 1, 0]);
    const uri = 'data:application/octet-stream;base64,' + btoa(String.fromCharCode(...new Uint8Array(pos.buffer)));
    const g = { asset: { version: '2.0' }, scenes: [{ nodes: [0] }], nodes: [{ translation: [10, 0, 0], children: [1] }, { mesh: 0 }], meshes: [{ primitives: [{ attributes: { POSITION: 0 } }] }],
      accessors: [{ bufferView: 0, componentType: 5126, count: 3, type: 'VEC3' }], bufferViews: [{ buffer: 0, byteLength: 36 }], buffers: [{ uri, byteLength: 36 }] };
    const r = parseGltf(enc(JSON.stringify(g)));
    expect(bounds(r).lo[0]).toBe(10);
    expect(() => parseGltf(enc(JSON.stringify({ ...g, asset: { version: '1.0' } })))).toThrow(/2/);
    expect(() => parseGltf(enc(JSON.stringify({ ...g, buffers: [{ uri: 'a.bin' }] })))).toThrow(/external/);
  });
  it('reads DXF lines, closed polylines and circles; refuses an empty drawing', () => {
    const d = ['0', 'SECTION', '2', 'ENTITIES', '0', 'LINE', '10', '0', '20', '0', '11', '5', '21', '5', '0', 'CIRCLE', '10', '0', '20', '0', '40', '2', '0', 'ENDSEC'].join('\n');
    expect(parseDxf(d).lines.length).toBe(6 + 48 * 6);
    expect(() => parseDxf('0\nSECTION\n2\nENTITIES\n0\nENDSEC\n')).toThrow();
  });
  it('projects deterministically and keeps points on the canvas', () => {
    const g = parseObj('v 0 0 0\nv 4 0 0\nv 0 4 0\nf 1 2 3\n');
    const p = project(g, { yaw: 0, pitch: 0.5, zoom: 1, panX: 0, panY: 0 }, 640, 420);
    expect(p.tris.length).toBe(1);
    for (const v of p.tris[0].p) { expect(v[0]).toBeGreaterThan(0); expect(v[0]).toBeLessThan(640); }
  });
});
