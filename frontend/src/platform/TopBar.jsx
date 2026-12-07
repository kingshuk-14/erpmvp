import { Link } from 'react-router-dom';
import { useAuth } from './Auth.jsx';
import { useAiPanel } from './AiPanel.jsx';

export default function TopBar({ title, children }) {
  const { me, logout, can } = useAuth();
  const ai = useAiPanel();
  return (
    <header className="topbar">
      <Link to="/" className="btn ghost" aria-label="All modules">All modules</Link>
      {title && <strong className="crumb">{title}</strong>}
      {children}
      <div className="spacer" />
      {can('workflow.inbox.read') && <Link to="/approvals" className="btn ghost">Approvals</Link>}
      {can('ai.copilot.use') && <button className="btn" onClick={ai.toggle} aria-pressed={ai.open}>AI assistant</button>}
      <span className="muted small" data-testid="whoami">{me.displayName} ({me.username})</span>
      <button className="btn ghost" onClick={logout}>Sign out</button>
    </header>
  );
}
