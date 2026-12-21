import { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { Navigate, useLocation, useNavigate } from 'react-router-dom';
import { completeLogin, isOidcReturn, startLogin } from './oidc.js';
import { auth } from './platformApi.js';
import { clearSession, getSession, onSessionChange, setSession, can } from '../session.js';
import { Errors } from '../components/ui.jsx';
import { Tile } from '../components/Tile.jsx';

const Ctx = createContext(null);
export const useAuth = () => useContext(Ctx);

export function AuthProvider({ children }) {
  const [me, setMe] = useState(() => getSession()?.user ?? null);
  const [booting, setBooting] = useState(() => !!getSession());

  // A stored token is re-validated (and the permission list refreshed) on load.
  useEffect(() => {
    if (!getSession()) { setBooting(false); return; }
    auth.me().then(setMe).catch(() => { clearSession(); setMe(null); }).finally(() => setBooting(false));
  }, []);
  useEffect(() => onSessionChange(() => { if (!getSession()) setMe(null); }), []);

  /** Starts a session from a login/MFA response. Returns the response when it is an MFA challenge instead (no session yet). */
  const accept = useCallback((r) => {
    if (r.mfaRequired) return r;
    setSession({ token: r.token, expiresAt: r.expiresAt, user: r.user });
    setMe(r.user);
    return null;
  }, []);
  const login = useCallback(async (username, password) => accept(await auth.login(username, password)), [accept]);
  // PLATFORM-022: the server ends its session first (best effort: signing out never fails because the call did), then the browser drops the token.
  const logout = useCallback(() => { auth.logout().catch(() => {}); clearSession(); setMe(null); }, []);

  return <Ctx.Provider value={{ me, booting, login, accept, logout, can: (c) => can(me, c) }}>{children}</Ctx.Provider>;
}

/** Renders children only when the user holds the permission (UI convenience; the API enforces it for real). */
export function Can({ permission, children, fallback = null }) {
  const { can: has } = useAuth();
  return has(permission) ? children : fallback;
}

/** A-820: shown instead of every page while the account must replace its password (administrator reset, handed-over login). The server holds back all permissions until it is done. */
function MustChangePassword() {
  const { me, logout } = useAuth();
  const [cur, setCur] = useState('');
  const [next, setNext] = useState('');
  const [err, setErr] = useState(null);
  const [busy, setBusy] = useState(false);
  const submit = async (e) => {
    e.preventDefault(); setBusy(true); setErr(null);
    try { await auth.changePassword(cur, next); logout(); window.location.assign('/#/login'); }
    catch (x) { setErr(x?.message ?? 'The password was not changed.'); } finally { setBusy(false); }
  };
  return (
    <div className="login-wrap" role="main">
      <Tile as="form" className="login" onSubmit={submit} aria-label="Replace your password">
        <h2>Choose your own password</h2>
        <p role="alert" data-testid="must-change">Hello {me?.displayName ?? me?.username}. The password you are using was set by someone else, so you must replace it before you can use the system. Nothing else is available until you do.</p>
        <label>Current password<input type="password" autoComplete="current-password" value={cur} onChange={(e) => setCur(e.target.value)} /></label>
        <label>New password<input type="password" autoComplete="new-password" value={next} onChange={(e) => setNext(e.target.value)} /></label>
        {err && <p role="alert" className="err">{err}</p>}
        <button className="btn primary" disabled={busy || !cur || !next}>{busy ? 'Saving…' : 'Change password'}</button>
        <button type="button" className="btn ghost" onClick={logout}>Sign out</button>
      </Tile>
    </div>
  );
}

export function RequireAuth({ children, permission }) {
  const { me, booting, can: has } = useAuth();
  const loc = useLocation();
  if (booting) return <div className="empty">Loading…</div>;
  if (!me) return <Navigate to="/login" replace state={{ from: loc.pathname }} />;
  if (me.passwordChangeRequired) return <MustChangePassword />;
  if (permission && !has(permission)) {
    return <div className="content"><Errors title="Not permitted" errors={[`Your roles do not include ${permission}.`]} /></div>;
  }
  return children;
}

export function Login() {
  const { me, login, accept } = useAuth();
  const loc = useLocation();
  const [u, setU] = useState('');
  const [p, setP] = useState('');
  const [errors, setErrors] = useState([]);
  const [busy, setBusy] = useState(false);
  const [mode, setMode] = useState(null);
  const [sso, setSso] = useState(null);                  // /api/auth/mode payload when the installation uses OIDC
  const [challenge, setChallenge] = useState(null);   // { mfaToken, enrolmentRequired } after the password step
  const [enrol, setEnrol] = useState(null);            // { secret, otpauthUri }
  const [codes, setCodes] = useState(null);            // recovery codes shown once, then the session starts
  const [pending, setPending] = useState(null);        // login response held back until the codes are acknowledged
  const [code, setCode] = useState('');
  const [useRecovery, setUseRecovery] = useState(false);
  useEffect(() => { auth.mode().then((m) => { setMode(m.mode); if (m.mode === 'oidc' && m.issuer) setSso(m); }).catch(() => setMode('local')); }, []);
  useEffect(() => {
    if (!challenge?.enrolmentRequired || enrol) return;
    auth.mfaEnrol(challenge.mfaToken).then(setEnrol).catch((err) => setErrors(err.errors ?? [String(err)]));
  }, [challenge, enrol]);
  if (me) return <Navigate to={loc.state?.from ?? '/'} replace />;

  const guard = (fn) => async (e) => {
    e?.preventDefault();
    setBusy(true); setErrors([]);
    try { await fn(); } catch (err) { setErrors(err.errors ?? [String(err)]); } finally { setBusy(false); }
  };
  const submit = guard(async () => { const r = await login(u.trim(), p); if (r) setChallenge(r); });
  const verify = guard(async () => {
    const r = await auth.mfaVerify(challenge.mfaToken, useRecovery ? null : code, useRecovery ? code : null);
    accept(r);
  });
  const confirm = guard(async () => {
    const r = await auth.mfaConfirm(challenge.mfaToken, code);
    setCodes(r.recoveryCodes); setPending(r.login);
  });
  const restart = () => { setChallenge(null); setEnrol(null); setCode(''); setErrors([]); setP(''); setUseRecovery(false); };

  const head = (
    <div className="brand login-brand">
      <div className="brand-mark">AV</div>
      <div><div className="brand-name" role="heading" aria-level="1">AlphaVyne</div><div className="brand-tag">The AI-Native ERP</div></div>
    </div>
  );

  if (codes) {
    return (
      <div className="login-wrap" role="main">
        <Tile className="login" role="region" aria-label="Recovery codes">
          {head}
          <div className="alert ok">Multi-factor authentication is on for this account.</div>
          <p>Save these recovery codes now. Each works once if you lose your authenticator. They are not shown again.</p>
          <pre className="mono" data-testid="recovery-codes">{codes.join('\n')}</pre>
          <button className="btn primary" onClick={() => accept(pending)}>I have saved them, continue</button>
        </Tile>
      </div>
    );
  }
  if (challenge?.enrolmentRequired) {
    return (
      <div className="login-wrap" role="main">
        <Tile as="form" className="login" onSubmit={confirm} aria-label="Set up multi-factor authentication">
          {head}
          <Errors errors={errors} title="Setup failed" />
          <p>Multi-factor authentication is required. Add this account to an authenticator app (Google Authenticator, Microsoft Authenticator, Authy, 1Password...), then enter the 6-digit code.</p>
          {enrol ? (
            <>
              <label>Setup key (enter it in the app)<input readOnly value={enrol.secret} data-testid="mfa-secret" onFocus={(e) => e.target.select()} /></label>
              <label>Or open this link on the phone<input readOnly value={enrol.otpauthUri} onFocus={(e) => e.target.select()} /></label>
            </>
          ) : <div className="empty">Preparing…</div>}
          <label>6-digit code<input autoFocus inputMode="numeric" autoComplete="one-time-code" value={code} onChange={(e) => setCode(e.target.value)} /></label>
          <button className="btn primary" disabled={busy || !enrol || code.trim().length < 6}>{busy ? 'Checking…' : 'Turn on and sign in'}</button>
          <button type="button" className="btn ghost" onClick={restart}>Cancel</button>
        </Tile>
      </div>
    );
  }
  if (challenge) {
    return (
      <div className="login-wrap" role="main">
        <Tile as="form" className="login" onSubmit={verify} aria-label="Verification code">
          {head}
          <Errors errors={errors} title="Verification failed" />
          <label>{useRecovery ? 'Recovery code' : 'Authenticator code (6 digits)'}
            <input autoFocus autoComplete="one-time-code" inputMode={useRecovery ? 'text' : 'numeric'} value={code} onChange={(e) => setCode(e.target.value)} /></label>
          <button className="btn primary" disabled={busy || !code.trim()}>{busy ? 'Checking…' : 'Verify'}</button>
          <button type="button" className="btn ghost" onClick={() => { setUseRecovery(!useRecovery); setCode(''); setErrors([]); }}>{useRecovery ? 'Use authenticator code' : 'Use a recovery code'}</button>
          <button type="button" className="btn ghost" onClick={restart}>Back to sign in</button>
        </Tile>
      </div>
    );
  }
  return (
    <div className="login-wrap" role="main">
      <Tile as="form" className="login" onSubmit={submit} aria-label="Sign in">
        {head}
        <Errors errors={errors} title="Sign-in failed" />
        {mode === 'oidc' && <div className="alert ok">This installation uses single sign-on. Sign in through your identity provider; the form below is for local accounts only.</div>}
        {sso && (
          <>
            <button type="button" className="btn primary" data-testid="sso-login" disabled={busy}
              onClick={guard(() => startLogin(sso, loc.state?.from ?? '/'))}>Sign in with single sign-on</button>
            <div className="muted" style={{ textAlign: 'center' }}>or with a local account</div>
          </>
        )}
        <label>Username<input autoFocus autoComplete="username" value={u} onChange={(e) => setU(e.target.value)} /></label>
        <label>Password<input type="password" autoComplete="current-password" value={p} onChange={(e) => setP(e.target.value)} /></label>
        <button className="btn primary" disabled={busy || !u || !p}>{busy ? 'Signing in…' : 'Sign in'}</button>
      </Tile>
    </div>
  );
}

/** Shown instead of the app when the IdP has just redirected back (see isOidcReturn): finishes the authorization code + PKCE sign-in, loads the user, starts the session. */
export function OidcCallback({ onDone }) {
  const nav = useNavigate();
  const { accept } = useAuth();
  const [errors, setErrors] = useState([]);
  useEffect(() => {
    let live = true;
    (async () => {
      try {
        const r = await completeLogin(window.location.search);
        setSession({ token: r.token, expiresAt: r.expiresAt, user: null });
        const user = await auth.me();                       // the API validates the token (signature, issuer, audience, MFA assertion)
        setSession({ token: r.token, expiresAt: r.expiresAt, user });
        window.history.replaceState(null, '', window.location.pathname);      // drop ?code=&state= from the address bar
        if (live) { accept({ token: r.token, expiresAt: r.expiresAt, user }); nav(r.from, { replace: true }); onDone?.(); }
      } catch (e) { clearSession(); if (live) setErrors(e.errors ?? [e.message ?? String(e)]); }
    })();
    return () => { live = false; };
  }, []);                                                   // eslint-disable-line react-hooks/exhaustive-deps
  return (
    <div className="login-wrap" role="main">
      <Tile className="login" role="region" aria-label="Single sign-on">
        {errors.length ? (
          <>
            <Errors errors={errors} title="Single sign-on failed" />
            <button className="btn primary" onClick={() => { window.history.replaceState(null, '', window.location.pathname); nav('/login', { replace: true }); onDone?.(); }}>Back to sign in</button>
          </>
        ) : <div className="empty">Signing you in…</div>}
      </Tile>
    </div>
  );
}
