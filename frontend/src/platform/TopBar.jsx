import ShellBar from '../shell/ShellBar.jsx';

/** Kept for pages that render their own layout (Approvals, Planned, Launchpad): the shell bar without side navigation. */
export default function TopBar({ title, children }) {
  return (
    <>
      <a className="skip-link" href="#main" onClick={(e) => { e.preventDefault(); document.getElementById('main')?.focus(); }}>Skip to main content</a>
      <ShellBar title={title}>{children}</ShellBar>
    </>
  );
}
