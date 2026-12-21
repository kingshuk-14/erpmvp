import { useEffect, useState } from 'react';
import { Card, PageHeader } from '../components/ui.jsx';
import { useQuery } from '../api.js';
import { Feedback, useAction } from '../admin/common.jsx';
import { settings } from '../docs/docApi.js';
import { sampleDate, sampleNumber, TIME_ZONES } from './prefsLogic.js';
import { availableLanguages } from './i18n.js';
import TopBar from './TopBar.jsx';

/** My preferences (PLATFORM-083/085/086): language, locale, date format, number grouping and time zone, kept on the account. The preview shows what they do. */
export default function PreferencesPage() {
  const [run, st] = useAction();
  const q = useQuery(() => settings.preferences(), [st.done]);
  const [f, setF] = useState(null);
  const [langs, setLangs] = useState(['en']);
  useEffect(() => { availableLanguages().then(setLangs); }, []);
  useEffect(() => { if (q.data) setF(q.data); }, [q.data]);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  return (
    <div className="solo">
      <TopBar title="My preferences" />
      <main className="content" id="main" tabIndex={-1}>
        <PageHeader title="My preferences" subtitle="How dates, numbers and times are shown to you. Screens use them as they are converted; the language list grows with the translations." />
        <Feedback state={st} />
        {f && (
          <Card title="Display">
            <form onSubmit={(e) => { e.preventDefault(); run(() => settings.savePreferences(f), 'Preferences saved.'); }}>
              <label>Language <select aria-label="Language" value={f.language} onChange={set('language')}>{[...new Set([...langs, f.language])].map((l) => <option key={l} value={l}>{l === 'en' ? 'English' : l}</option>)}</select></label>{' '}
              <label>Theme <select aria-label="Theme" value={f.theme || 'system'} onChange={set('theme')}><option value="system">Follow the system</option><option value="light">Light</option><option value="dark">Dark</option></select></label>{' '}
              <label>Density <select aria-label="Density" value={f.density || 'cozy'} onChange={set('density')}><option value="cozy">Cozy</option><option value="compact">Compact</option></select></label>{' '}
              <label>Landing page <input aria-label="Landing page" value={f.landingPage || ''} onChange={set('landingPage')} placeholder="/hcm" /></label>{' '}
              <label>Locale <select aria-label="Locale" value={f.locale} onChange={set('locale')}><option value="en-IN">English (India)</option><option value="en-US">English (United States)</option><option value="en-GB">English (United Kingdom)</option></select></label>{' '}
              <label>Date format <select aria-label="Date format" value={f.dateFormat} onChange={set('dateFormat')}><option value="DMY">Day-Month-Year</option><option value="MDY">Month-Day-Year</option><option value="YMD">Year-Month-Day</option></select></label>{' '}
              <label>Number grouping <select aria-label="Number grouping" value={f.numberGrouping} onChange={set('numberGrouping')}><option value="INDIAN">Indian (12,34,567)</option><option value="WESTERN">Western (1,234,567)</option></select></label>{' '}
              <label>Time zone <select aria-label="Time zone" value={f.timeZone} onChange={set('timeZone')}>{TIME_ZONES.map((z) => <option key={z}>{z}</option>)}</select></label>{' '}
              <button className="btn primary" type="submit" disabled={st.busy}>Save</button>
            </form>
            <p role="status" className="muted">Preview: {sampleDate(f)} · {sampleNumber(f)}</p>
          </Card>
        )}
      </main>
    </div>
  );
}
