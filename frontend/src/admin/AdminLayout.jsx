import AppShell from '../shell/AppShell.jsx';
import { ADMIN_SECTIONS } from './sections.js';

export { ADMIN_SECTIONS };

export default function AdminLayout() {
  return <AppShell module={{ title: 'Admin Console', root: '/admin' }} nav={ADMIN_SECTIONS} tag="Configuration is data. Changes are audited." />;
}
