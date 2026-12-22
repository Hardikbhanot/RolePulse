import { useState } from 'react';
import { api, setToken } from '../api';

export default function AuthScreen({ health, onAuthenticated }) {
  const [mode, setMode] = useState('login');
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  async function handleSubmit(e) {
    e.preventDefault();
    setBusy(true);
    setError('');
    try {
      const res =
        mode === 'register'
          ? await api.register({ name, email, password })
          : await api.login({ email, password });
      setToken(res.token);
      onAuthenticated(res.user);
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="auth-wrap">
      <div className="auth-shell">
        <div className="auth-hero">
          <div className="brand-row">
            <div className="brand-mark">RP</div>
            <div>
              <span className="pill blue">RolePulse Workspace</span>
            </div>
          </div>
          <h1>Discover fresh roles. Keep portals separate. Tailor naturally.</h1>
          <p className="muted" style={{ fontSize: 14.5 }}>
            Your personal multi-portal job search workspace. Create an account to keep your own
            CV, preferences, 24h alerts, Gmail drafts, and application tracker completely isolated.
          </p>
          <ul className="feature-list">
            <li><span className="pill green">✓</span><span>Upload your CV or brain-dump raw experience into a human-voiced resume</span></li>
            <li><span className="pill green">✓</span><span>24-hour live discovery across public ATS boards, job APIs &amp; Gmail alerts</span></li>
            <li><span className="pill green">✓</span><span>Strict portal isolation across Public Feeds, LinkedIn, Naukri, Foundit &amp; Indeed</span></li>
            <li><span className="pill green">✓</span><span>Local Ollama or Deployed Gemini AI with anti-AI-slop naturalness checks</span></li>
          </ul>
          {health && (
            <div className="status-pills" style={{ marginTop: 18 }}>
              <span className="pill green">API UP · {health.database}</span>
              {health.ai && <span className="pill purple">{health.ai.modeDescription}</span>}
            </div>
          )}
        </div>

        <div className="card" style={{ marginBottom: 0 }}>
          <div className="auth-tabs">
            <button
              type="button"
              className={`btn ${mode === 'login' ? '' : 'secondary'}`}
              onClick={() => { setMode('login'); setError(''); }}
            >
              Sign In
            </button>
            <button
              type="button"
              className={`btn ${mode === 'register' ? '' : 'secondary'}`}
              onClick={() => { setMode('register'); setError(''); }}
            >
              Create Account
            </button>
          </div>

          {error && <div className="banner warn">{error}</div>}

          <form onSubmit={handleSubmit}>
            {mode === 'register' && (
              <div>
                <label>Full Name</label>
                <input
                  type="text"
                  required
                  placeholder="Alex Sharma"
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                />
              </div>
            )}

            <label>Email Address</label>
            <input
              type="email"
              required
              placeholder="you@example.com"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
            />

            <label>Password (min 6 characters)</label>
            <input
              type="password"
              required
              minLength={6}
              placeholder="••••••••"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
            />

            <div className="btn-row" style={{ marginTop: 18 }}>
              <button type="submit" className="btn" style={{ width: '100%' }} disabled={busy}>
                {busy
                  ? 'Please wait...'
                  : mode === 'register'
                  ? 'Create Workspace →'
                  : 'Sign In to Workspace →'}
              </button>
            </div>
          </form>
        </div>
      </div>
    </div>
  );
}
