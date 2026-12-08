import { Outlet } from 'react-router-dom';
import AppShell from '../shell/AppShell.jsx';
import { platform } from '../platform/platformApi.js';
import { useQuery } from '../api.js';
import { ParkedBanner } from '../components/amber.jsx';

/** Sidebar + shell bar of a module. `nav` entries: [path, label, permission, exact?, icon?, group?]; entries the user cannot use, or that configuration hides (nav.hidden), are not listed (the API enforces permissions anyway). `module` is the module id; when it is in the module.parked list a banner is shown on every page. */
export default function ModuleShell({ title, tag, nav, module }) {
  const cfg = useQuery(platform.parkedModules, []).data;
  const hidden = cfg?.hiddenNavigation ?? [];
  const parked = !!module && (cfg?.modules ?? []).includes(module);
  const root = '/' + (nav[0]?.[0] ?? '/').split('/')[1];
  const visible = nav.filter(([to]) => !hidden.includes(to.toLowerCase()));
  return (
    <AppShell module={{ title, root }} nav={visible} tag={tag}>
      {parked && <ParkedBanner message={cfg.message} />}
      <Outlet />
    </AppShell>
  );
}
