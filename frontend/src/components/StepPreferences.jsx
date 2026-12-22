import { useState } from 'react';
import { api } from '../api';

const PORTALS = [
  { id: 'PUBLIC_FEED', label: 'Live India ATS & 24h Public Feeds (Groww, Stripe, CRED, Remotive, Jobicy, WWR, HN)' },
  { id: 'LINKEDIN', label: 'LinkedIn Jobs & Posts (Separated, 24h Post Extractor)' },
  { id: 'NAUKRI', label: 'Naukri.com India (Separated)' },
  { id: 'FOUNDIT', label: 'Foundit.in India (Separated)' },
  { id: 'INDEED', label: 'Indeed India (Separated)' },
];

export default function StepPreferences({ prefs, setPrefs, onDiscoverAndNext }) {
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState('');

  const enabledSet = new Set(
    (prefs.enabledPortals || 'PUBLIC_FEED,LINKEDIN,NAUKRI,FOUNDIT,INDEED')
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean)
  );

  function togglePortal(id) {
    const next = new Set(enabledSet);
    if (next.has(id)) next.delete(id);
    else next.add(id);
    setPrefs({ ...prefs, enabledPortals: Array.from(next).join(',') });
  }

  async function handleSave(runDiscoveryAfter) {
    setBusy(true);
    setMsg('');
    try {
      const saved = await api.savePreferences(prefs);
      setPrefs(saved);
      if (runDiscoveryAfter) {
        await onDiscoverAndNext();
      } else {
        setMsg('Preferences saved to PostgreSQL.');
      }
    } catch (err) {
      setMsg(`Error: ${err.message}`);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="card">
      <h2>Step 2 — Job Preferences &amp; Hours-Based Freshness Filter</h2>
      <p className="muted">
        Configure roles, Singapore salary target, experience, and how recently jobs were posted (in hours).
      </p>

      {msg && <div className="banner info">{msg}</div>}

      <div className="grid-2">
        <div>
          <label>Target Job Titles (comma-separated)</label>
          <input
            type="text"
            value={prefs.targetTitles || ''}
            onChange={(e) => setPrefs({ ...prefs, targetTitles: e.target.value })}
            placeholder="Java Developer, Backend Engineer, AI Engineer"
          />

          <label>Target Location</label>
          <input
            type="text"
            value={prefs.location || ''}
            onChange={(e) => setPrefs({ ...prefs, location: e.target.value })}
            placeholder="India"
          />

          <div className="grid-2">
            <div>
              <label>Min Annual CTC (INR)</label>
              <input
                type="number"
                value={prefs.minSalary ?? 800000}
                onChange={(e) => setPrefs({ ...prefs, minSalary: Number(e.target.value) })}
              />
            </div>
            <div>
              <label>Max Annual CTC (INR)</label>
              <input
                type="number"
                value={prefs.maxSalary ?? 2500000}
                onChange={(e) => setPrefs({ ...prefs, maxSalary: Number(e.target.value) })}
              />
            </div>
          </div>
        </div>

        <div>
          <label>Posted Within (Hours) — Freshness Window</label>
          <div style={{ display: 'flex', gap: 10, alignItems: 'center' }}>
            <select
              value={prefs.maxPostedHoursAgo ?? 24}
              onChange={(e) => setPrefs({ ...prefs, maxPostedHoursAgo: Number(e.target.value) })}
            >
              <option value={6}>Last 6 hours (Ultra-fresh)</option>
              <option value={12}>Last 12 hours</option>
              <option value={24}>Last 24 hours (Recommended)</option>
              <option value={48}>Last 48 hours</option>
              <option value={72}>Last 72 hours</option>
              <option value={168}>Last 168 hours (7 days)</option>
            </select>
            <input
              type="number"
              style={{ maxWidth: 110 }}
              value={prefs.maxPostedHoursAgo ?? 24}
              onChange={(e) => setPrefs({ ...prefs, maxPostedHoursAgo: Number(e.target.value) })}
            />
          </div>

          <label>Minimum Experience (Years)</label>
          <input
            type="number"
            value={prefs.minExperienceYears ?? 3}
            onChange={(e) => setPrefs({ ...prefs, minExperienceYears: Number(e.target.value) })}
          />

          <label>Enabled Portals (Each kept in an isolated lane)</label>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 6, marginTop: 6 }}>
            {PORTALS.map((p) => (
              <label key={p.id} style={{ display: 'flex', alignItems: 'center', gap: 8, margin: 0, cursor: 'pointer', color: 'var(--text)' }}>
                <input
                  type="checkbox"
                  checked={enabledSet.has(p.id)}
                  onChange={() => togglePortal(p.id)}
                />
                <span>{p.label}</span>
              </label>
            ))}
          </div>
        </div>
      </div>

      <div className="btn-row">
        <button className="btn secondary" onClick={() => handleSave(false)} disabled={busy}>
          Save Preferences
        </button>
        <button className="btn green" onClick={() => handleSave(true)} disabled={busy}>
          Save &amp; Discover Portal-Separated Jobs →
        </button>
      </div>
    </div>
  );
}
