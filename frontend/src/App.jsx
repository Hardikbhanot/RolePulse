import { useEffect, useState } from 'react';
import { api, getToken, setToken } from './api';
import AuthScreen from './components/AuthScreen';
import StepResumeBuilder from './components/StepResumeBuilder';
import StepPreferences from './components/StepPreferences';
import StepPortalDiscovery from './components/StepPortalDiscovery';
import StepMatchingAndApply from './components/StepMatchingAndApply';
import StepTracker from './components/StepTracker';

const STEPS = [
  { id: 1, num: 'Step 1 + Bonus', title: 'Resume & Experience' },
  { id: 2, num: 'Step 2', title: 'Preferences & Hours' },
  { id: 3, num: 'Step 3', title: 'Portal-Separated Jobs' },
  { id: 4, num: 'Step 4 & 5', title: 'Natural Tailor & Apply' },
  { id: 5, num: 'Step 6', title: 'Application Tracker' },
];

export default function App() {
  const [user, setUser] = useState(null);
  const [authChecked, setAuthChecked] = useState(false);
  const [step, setStep] = useState(1);
  const [health, setHealth] = useState(null);
  const [profile, setProfile] = useState({});
  const [prefs, setPrefs] = useState({});
  const [portals, setPortals] = useState({});
  const [applications, setApplications] = useState([]);
  const [error, setError] = useState('');

  async function loadHealth() {
    try {
      const h = await api.health();
      setHealth(h);
    } catch {
      setHealth(null);
    }
  }

  async function loadWorkspace() {
    try {
      const [h, p, pr, jb, apps] = await Promise.all([
        api.health(),
        api.getProfile(),
        api.getPreferences(),
        api.getJobsByPortal(),
        api.listApplications(),
      ]);
      setHealth(h);
      setProfile(p);
      setPrefs(pr);
      setPortals(jb);
      setApplications(apps);
      setError('');
    } catch (err) {
      setError(`Backend unavailable (${err.message}).`);
    }
  }

  useEffect(() => {
    const onUnauth = () => {
      setUser(null);
      setProfile({});
      setPrefs({});
      setPortals({});
      setApplications([]);
    };
    window.addEventListener('rolepulse:unauthorized', onUnauth);
    return () => window.removeEventListener('rolepulse:unauthorized', onUnauth);
  }, []);

  useEffect(() => {
    (async () => {
      await loadHealth();
      if (getToken()) {
        try {
          const me = await api.me();
          setUser(me);
          await loadWorkspace();
        } catch {
          setToken('');
          setUser(null);
        }
      }
      setAuthChecked(true);
    })();
  }, []);

  async function handleAuthenticated(loggedInUser) {
    setUser(loggedInUser);
    setStep(1);
    await loadWorkspace();
  }

  function handleLogout() {
    setToken('');
    setUser(null);
    setProfile({});
    setPrefs({});
    setPortals({});
    setApplications([]);
  }

  async function handleRunDiscovery(includeLivePublicFeed = true) {
    const res = await api.discoverJobs(includeLivePublicFeed);
    setPortals(res.portals);
  }

  async function handlePrepareJob(jobId) {
    await api.prepareApplication(jobId, false);
    const apps = await api.listApplications();
    setApplications(apps);
    setStep(4);
  }

  async function handleAiModeChange(mode) {
    try {
      const ai = await api.setAiMode(mode);
      setHealth((prev) => (prev ? { ...prev, ai } : prev));
    } catch (err) {
      setError(`AI mode switch failed: ${err.message}`);
    }
  }

  if (!authChecked) {
    return (
      <div className="auth-wrap">
        <div className="card">Loading RolePulse...</div>
      </div>
    );
  }

  if (!user) {
    return <AuthScreen health={health} onAuthenticated={handleAuthenticated} />;
  }

  return (
    <div className="app-shell">
      <header className="topbar">
        <div className="brand-row">
          <div className="brand-mark">RP</div>
          <div className="brand">
            <h1>RolePulse</h1>
            <p>
              24h portal-isolated discovery · Natural resume tailoring · Gmail alerts &amp; drafts
            </p>
          </div>
        </div>
        <div className="status-pills">
          <span className={`pill ${health ? 'green' : 'red'}`}>
            {health ? `API UP · ${health.database}` : 'Backend Offline'}
          </span>
          {health?.ai && (
            <span className="pill purple">{health.ai.modeDescription}</span>
          )}
          {health?.gmail && (
            <span className={`pill ${health.gmail.connected ? 'green' : 'amber'}`}>
              {health.gmail.connected ? `Gmail: ${health.gmail.userEmail}` : 'Gmail: Not Connected'}
            </span>
          )}
          <select
            style={{ width: 'auto', padding: '5px 9px', fontSize: 12 }}
            value={health?.ai?.configuredMode || 'ollama'}
            onChange={(e) => handleAiModeChange(e.target.value)}
            title="Switch AI provider preference"
          >
            <option value="ollama">Local Mode (Ollama)</option>
            <option value="gemini">Deployed Mode (Gemini)</option>
            <option value="offline">Offline Engine</option>
          </select>
          <div className="user-chip">
            <span>{user.name}</span>
            <button
              className="btn secondary"
              style={{ padding: '4px 9px', fontSize: 11.5 }}
              onClick={handleLogout}
            >
              Sign Out
            </button>
          </div>
        </div>
      </header>

      {error && <div className="banner warn">{error}</div>}

      <nav className="stepper">
        {STEPS.map((s) => (
          <button
            key={s.id}
            className={`step-btn ${step === s.id ? 'active' : ''}`}
            onClick={() => setStep(s.id)}
          >
            <span className="step-num">{s.num}</span>
            <span className="step-title">{s.title}</span>
          </button>
        ))}
      </nav>

      {step === 1 && (
        <StepResumeBuilder
          profile={profile}
          setProfile={setProfile}
          onNext={() => setStep(2)}
        />
      )}

      {step === 2 && (
        <StepPreferences
          prefs={prefs}
          setPrefs={setPrefs}
          onDiscoverAndNext={async () => {
            await handleRunDiscovery(true);
            setStep(3);
          }}
        />
      )}

      {step === 3 && (
        <StepPortalDiscovery
          portals={portals}
          setPortals={setPortals}
          prefs={prefs}
          health={health}
          onRunDiscovery={handleRunDiscovery}
          onRefreshAll={loadWorkspace}
          onPrepareJob={handlePrepareJob}
          onNext={() => setStep(4)}
        />
      )}

      {step === 4 && (
        <StepMatchingAndApply
          portals={portals}
          applications={applications}
          setApplications={setApplications}
          prefs={prefs}
          onRefreshAll={loadWorkspace}
          onNext={() => setStep(5)}
        />
      )}

      {step === 5 && (
        <StepTracker
          applications={applications}
          onRefreshAll={loadWorkspace}
        />
      )}
    </div>
  );
}
