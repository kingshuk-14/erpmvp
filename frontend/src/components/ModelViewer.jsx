import { useEffect, useRef, useState } from 'react';
import { plm } from '../docs/docApi.js';
import { bounds, parseByFormat, project } from './modelGeometry.js';

const fromB64 = (s) => { const b = atob(s), u = new Uint8Array(b.length); for (let i = 0; i < b.length; i++) u[i] = b.charCodeAt(i); return u; };
const MIME = { PDF: 'application/pdf' };

/** Shop-floor viewer for a PLM document revision (PLM-005): STL, OBJ, glTF/GLB, DXF drawn on a canvas; PDF and images shown by the browser. No CAD licence, no external library. */
export default function ModelViewer({ document, rev, onClose }) {
  const ref = useRef(null);
  const [state, setState] = useState({ loading: true });
  const view = useRef({ yaw: -0.6, pitch: 1.0, zoom: 1, panX: 0, panY: 0 });
  const geo = useRef(null);
  const [tick, setTick] = useState(0);

  useEffect(() => {
    let dead = false, url = null;
    (async () => {
      try {
        const v = await plm.docView(document, rev);
        if (!v.viewable) { if (!dead) setState({ error: v.reason || 'This file cannot be shown.', manifest: v }); return; }
        const c = await plm.docContent(document, v.rev);
        const bytes = fromB64(c.content);
        if (v.kind === 'PDF' || v.kind === 'IMAGE') {
          const type = v.kind === 'PDF' ? MIME.PDF : /\.svg$/i.test(v.fileName) ? 'image/svg+xml' : /\.png$/i.test(v.fileName) ? 'image/png' : /\.gif$/i.test(v.fileName) ? 'image/gif' : 'image/jpeg';
          url = URL.createObjectURL(new Blob([bytes], { type }));
          if (!dead) setState({ manifest: v, url });
        } else {
          geo.current = parseByFormat(v.format, bytes.buffer);
          if (!dead) setState({ manifest: v, size: bounds(geo.current).size, triangles: geo.current.tris.length / 9, segments: geo.current.lines.length / 6 });
        }
      } catch (e) { if (!dead) setState({ error: e.message || String(e) }); }
    })();
    return () => { dead = true; if (url) URL.revokeObjectURL(url); };
  }, [document, rev]);

  useEffect(() => {
    const cv = ref.current; if (!cv || !geo.current) return;
    const ctx = cv.getContext('2d'), w = cv.width, h = cv.height;
    ctx.fillStyle = '#f4f6f8'; ctx.fillRect(0, 0, w, h);
    const pr = project(geo.current, view.current, w, h);
    for (const t of pr.tris) { const k = Math.round(70 + 150 * t.shade); ctx.fillStyle = `rgb(${k},${k + 8},${k + 20})`; ctx.strokeStyle = ctx.fillStyle; ctx.lineWidth = 0.5; ctx.beginPath(); ctx.moveTo(...t.p[0].slice(0, 2)); ctx.lineTo(...t.p[1].slice(0, 2)); ctx.lineTo(...t.p[2].slice(0, 2)); ctx.closePath(); ctx.fill(); ctx.stroke(); }
    ctx.strokeStyle = '#1f2d3d'; ctx.lineWidth = 1.2; ctx.beginPath(); for (const l of pr.lines) { ctx.moveTo(l[0], l[1]); ctx.lineTo(l[2], l[3]); } ctx.stroke();
    cv.dataset.drawn = String(pr.tris.length + pr.lines.length);
  }, [state, tick]);

  const drag = useRef(null);
  const flat = geo.current && geo.current.tris.length === 0;
  const down = (e) => { drag.current = { x: e.clientX, y: e.clientY, pan: e.shiftKey || flat }; };
  const move = (e) => {
    if (!drag.current) return;
    const dx = e.clientX - drag.current.x, dy = e.clientY - drag.current.y; drag.current.x = e.clientX; drag.current.y = e.clientY;
    const v = view.current;
    if (drag.current.pan) { v.panX += dx; v.panY += dy; } else { v.yaw += dx * 0.01; v.pitch = Math.max(-1.6, Math.min(1.6, v.pitch + dy * 0.01)); }
    setTick((t) => t + 1);
  };
  const zoom = (f) => { view.current.zoom = Math.max(0.2, Math.min(20, view.current.zoom * f)); setTick((t) => t + 1); };
  const reset = () => { view.current = { yaw: -0.6, pitch: 1.0, zoom: 1, panX: 0, panY: 0 }; setTick((t) => t + 1); };
  const m = state.manifest;

  return (
    <div role="region" aria-label="Document viewer" style={{ border: '1px solid #ccd', borderRadius: 6, padding: 8, margin: '8px 0' }}>
      <div style={{ display: 'flex', gap: 8, alignItems: 'center', flexWrap: 'wrap' }}>
        <strong>{document}{m ? `, revision ${m.rev}, ${m.fileName}` : ''}</strong>
        {geo.current && <>
          <button className="btn" aria-label="Zoom in" onClick={() => zoom(1.25)}>+</button>
          <button className="btn" aria-label="Zoom out" onClick={() => zoom(0.8)}>-</button>
          <button className="btn" aria-label="Reset view" onClick={reset}>Reset</button>
        </>}
        {onClose && <button className="btn ghost" aria-label="Close viewer" onClick={onClose}>Close</button>}
      </div>
      {state.loading && <p className="muted small" role="status">Loading the file.</p>}
      {state.error && <p role="alert" className="small">{state.error}</p>}
      {geo.current && !state.error && <>
        <canvas ref={ref} width={640} height={420} aria-label="Model view" data-testid="viewer-canvas" style={{ width: '100%', maxWidth: 640, touchAction: 'none', cursor: 'grab', background: '#f4f6f8' }}
          onPointerDown={down} onPointerMove={move} onPointerUp={() => { drag.current = null; }} onPointerLeave={() => { drag.current = null; }}
          onWheel={(e) => { e.preventDefault?.(); zoom(e.deltaY < 0 ? 1.15 : 0.87); }} />
        <p className="muted small" data-testid="viewer-info">{state.triangles ? `${state.triangles} triangles` : `${state.segments} line segments`}; size {state.size.map((x) => Math.round(x * 1000) / 1000).join(' x ')} (file units). Drag to rotate (2D: pan), shift-drag to pan, wheel or buttons to zoom.</p>
      </>}
      {state.url && m.kind === 'PDF' && <iframe title="PDF view" src={state.url} style={{ width: '100%', height: 480, border: 0 }} />}
      {state.url && m.kind === 'IMAGE' && <img alt={`Image ${m.fileName}`} src={state.url} style={{ maxWidth: '100%' }} />}
    </div>
  );
}
