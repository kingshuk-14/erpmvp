import { useState } from 'react';
import { Badge, Card, PageHeader } from '../components/ui.jsx';
import { importer } from '../docs/docApi.js';
import { Feedback, useAction } from './common.jsx';

const ENTITIES = {
  BUSINESS_PARTNER: 'kind, name, taxId, country, email, phone, city, address, roles (roles separated by |, e.g. VENDOR|CUSTOMER)',
  MATERIAL: 'description, materialType, baseUom',
};

export default function CsvImport() {
  const [entity, setEntity] = useState('BUSINESS_PARTNER');
  const [csv, setCsv] = useState('');
  const [run, st] = useAction();
  const [report, setReport] = useState(null);
  const go = async (dry) => { const r = await run(() => importer.run(entity, csv, dry), dry ? 'Dry run finished; nothing was written.' : 'Import finished.'); if (r) setReport(r); };
  return (
    <>
      <PageHeader title="CSV import" subtitle="Paste a CSV with a header row. A dry run validates every row and writes nothing; a real import is all-or-nothing, so one bad row stops it." />
      <Feedback state={st} />
      <Card>
        <div className="form-grid">
          <label>Entity<select value={entity} onChange={(e) => setEntity(e.target.value)}>{Object.keys(ENTITIES).map((k) => <option key={k}>{k}</option>)}</select></label>
          <p className="muted small span2">Columns: {ENTITIES[entity]}</p>
          <label className="wide">CSV<textarea rows={8} className="mono" value={csv} onChange={(e) => setCsv(e.target.value)} aria-label="CSV text" /></label>
        </div>
        <div className="actions"><button className="btn" disabled={st.busy || !csv.trim()} onClick={() => go(true)}>Dry run</button><button className="btn primary" disabled={st.busy || !csv.trim()} onClick={() => go(false)}>Import</button></div>
      </Card>
      {report && (
        <Card title={report.dryRun ? 'Dry run result' : 'Import result'} right={<Badge tone={report.invalid ? 'red' : 'green'}>{report.valid} valid · {report.invalid} invalid{report.dryRun ? '' : ` · ${report.created} created`}</Badge>}>
          <table className="tbl compact" aria-label="Import rows"><thead><tr><th>Row</th><th>Result</th><th>Problems</th><th>Created</th></tr></thead>
            <tbody>{report.results.map((r) => <tr key={r.row}><td>{r.row}</td><td><Badge tone={r.ok ? 'green' : 'red'}>{r.ok ? 'OK' : 'Invalid'}</Badge></td><td>{(r.errors ?? []).join('; ')}</td><td className="mono">{r.created ?? ''}</td></tr>)}</tbody></table>
        </Card>
      )}
    </>
  );
}
