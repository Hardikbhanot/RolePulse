import { useState } from 'react';
import { api } from '../api';

const PORTALS = ['PUBLIC_FEED', 'LINKEDIN', 'NAUKRI', 'FOUNDIT', 'INDEED'];

export default function StepMatchingAndApply({
  portals,
  applications,
  setApplications,
  prefs,
  onRefreshAll,
  onNext,
}) {
  const [selectedAppId, setSelectedAppId] = useState(null);
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState('');

  const allSuitableJobs = PORTALS.flatMap((p) => (portals?.[p]?.jobs || []).filter((j) => j.suitable));
  const selectedApp =
    applications.find((a) => a.id === selectedAppId) || applications[0] || null;

  async function handlePrepareAllSuitable() {
    if (allSuitableJobs.length === 0) return;
    setBusy(true);
    setMsg('');
    try {
      const res = await api.prepareBatch(
        allSuitableJobs.map((j) => j.id),
        false
      );
      await onRefreshAll();
      if (res.length > 0) setSelectedAppId(res[0].id);
      setMsg(`Prepared ${res.length} naturally tailored resumes & cover letters for review.`);
    } catch (err) {
      setMsg(`Error: ${err.message}`);
    } finally {
      setBusy(false);
    }
  }

  async function handleStatus(appId, status) {
    setBusy(true);
    setMsg('');
    try {
      await api.updateApplicationStatus(appId, status, null);
      await onRefreshAll();
      setMsg(`Application #${appId} marked as ${status}.`);
    } catch (err) {
      setMsg(`Update failed: ${err.message}`);
    } finally {
      setBusy(false);
    }
  }

  async function handleSaveDraft(app) {
    setBusy(true);
    setMsg('');
    try {
      const updated = await api.updateDraft(
        app.id,
        app.tailoredResumeMarkdown,
        app.coverLetterText
      );
      setApplications((prev) => prev.map((a) => (a.id === updated.id ? updated : a)));
      setMsg('Draft edits saved.');
    } catch (err) {
      setMsg(`Save failed: ${err.message}`);
    } finally {
      setBusy(false);
    }
  }

  async function handleLaunchPlaywright(appId) {
    setBusy(true);
    setMsg('');
    try {
      const res = await api.launchPlaywrightAssist(appId);
      if (res.launched) {
        setMsg(`${res.message} (PDF exported to ${res.resumePdfPath})`);
      } else {
        setMsg(`Playwright launch error: ${res.error}`);
      }
    } catch (err) {
      setMsg(`Playwright launch failed: ${err.message}`);
    } finally {
      setBusy(false);
    }
  }

  async function handleSaveServerGmailDraft(app) {
    if (!app?.recipientEmail) return;
    setBusy(true);
    setMsg('');
    try {
      const res = await api.createServerGmailDraft(app.id, app.recipientEmail);
      setMsg(`Saved Gmail Draft (ID: ${res.draftId}) to ${app.recipientEmail} with your PDF resume attached!`);
    } catch (err) {
      setMsg(`Gmail Draft failed: ${err.message}`);
    } finally {
      setBusy(false);
    }
  }

  function updateLocalApp(id, field, value) {
    setApplications((prev) =>
      prev.map((a) => (a.id === id ? { ...a, [field]: value } : a))
    );
  }

  return (
    <div>
      {msg && <div className="banner info">{msg}</div>}

      <div className="card">
        <div style={{ display: 'flex', flexWrap: 'wrap', justifyContent: 'space-between', alignItems: 'center', gap: 12 }}>
          <div>
            <h2 style={{ marginBottom: 4 }}>Step 4 &amp; 5 — AI Matching, Natural Tailoring &amp; Approval Queue</h2>
            <p className="muted" style={{ margin: 0 }}>
              {allSuitableJobs.length} suitable jobs passed your ≤ {prefs?.maxPostedHoursAgo ?? 24}h &amp; resume-match filters.
              Each portal keeps its own separate approval flow.
            </p>
          </div>
          <div style={{ display: 'flex', gap: 10 }}>
            <button
              className="btn"
              onClick={handlePrepareAllSuitable}
              disabled={busy || allSuitableJobs.length === 0}
            >
              Tailor All {allSuitableJobs.length} Suitable Jobs Naturally
            </button>
            <button className="btn green" onClick={onNext}>
              Next: Tracker →
            </button>
          </div>
        </div>
      </div>

      {/* Portal-separated suitable summary */}
      <div className="grid-2">
        <div className="card">
          <h3>Prepared Applications (Separated by Portal)</h3>
          {applications.length === 0 ? (
            <p className="muted">
              Click "Tailor All Suitable Jobs Naturally" above (or "Tailor Naturally" on any job in Step 3) to generate natural resumes &amp; cover letters.
            </p>
          ) : (
            <div className="job-list">
              {PORTALS.map((portalKey) => {
                const portalApps = applications.filter((a) => a.portal === portalKey);
                if (portalApps.length === 0) return null;
                return (
                  <div key={portalKey} style={{ marginBottom: 10 }}>
                    <div style={{ fontSize: 12, fontWeight: 700, color: '#93c5fd', marginBottom: 6 }}>
                      {portalKey} LANE ({portalApps.length})
                    </div>
                    {portalApps.map((app) => (
                      <div
                        key={app.id}
                        className="job-card"
                        style={{
                          cursor: 'pointer',
                          marginBottom: 8,
                          borderColor: selectedApp?.id === app.id ? 'var(--accent)' : undefined,
                        }}
                        onClick={() => setSelectedAppId(app.id)}
                      >
                        <div className="job-header">
                          <div>
                            <strong>{app.company}</strong> — {app.roleTitle}
                            <div className="job-meta">
                              <span className="pill blue">{app.portal}</span>
                              <span className="pill green">Naturalness: {app.naturalnessScore}/100</span>
                              <span className="pill amber">{app.status}</span>
                            </div>
                          </div>
                          <span>Match {app.matchScore}%</span>
                        </div>
                      </div>
                    ))}
                  </div>
                );
              })}
            </div>
          )}
        </div>

        <div className="card">
          <h3>Review &amp; Approve Tailored Package</h3>
          {!selectedApp ? (
            <p className="muted">Select a prepared application on the left to inspect its natural resume, cover letter, and Playwright assist command.</p>
          ) : (
            <div>
              <div className="banner success">
                <strong>{selectedApp.company}</strong> · {selectedApp.roleTitle} ·{' '}
                <strong>Portal:</strong> {selectedApp.portal} ·{' '}
                <strong>Naturalness:</strong> {selectedApp.naturalnessScore}/100
                <div style={{ marginTop: 4, fontSize: 12 }}>
                  Cliché flags: {selectedApp.aiClicheFlags}
                </div>
                {selectedApp.recipientEmail && (
                  <div style={{ marginTop: 4, fontSize: 12 }}>
                    Recruiter Email: <strong>{selectedApp.recipientEmail}</strong>
                  </div>
                )}
                {selectedApp.storedResumePdfPath && (
                  <div style={{ marginTop: 4, fontSize: 12 }}>
                    Stored resume PDF in PostgreSQL &amp; disk: <code>{selectedApp.storedResumePdfPath}</code>
                  </div>
                )}
              </div>

              <label>Tailored Resume (Grounded &amp; Editable)</label>
              <textarea
                style={{ minHeight: 170 }}
                value={selectedApp.tailoredResumeMarkdown || ''}
                onChange={(e) => updateLocalApp(selectedApp.id, 'tailoredResumeMarkdown', e.target.value)}
              />

              <label>Natural Cover Letter (Human Tone)</label>
              <textarea
                style={{ minHeight: 130 }}
                value={selectedApp.coverLetterText || ''}
                onChange={(e) => updateLocalApp(selectedApp.id, 'coverLetterText', e.target.value)}
              />

              <label>Safe Playwright Assisted-Review Command (Opens portal in visible browser, waits for your click)</label>
              <div className="code-box">
                node playwright-worker/assist-apply.mjs --url "{selectedApp.applyUrl}" --portal {selectedApp.portal}
              </div>

              <div className="btn-row">
                <button className="btn secondary" onClick={() => handleSaveDraft(selectedApp)} disabled={busy}>
                  Save Edits
                </button>
                <a
                  className="btn secondary"
                  href={api.resumePdfUrl(selectedApp.id)}
                  download
                  style={{ textDecoration: 'none' }}
                >
                  Download Tailored PDF
                </a>
                <a
                  className="btn secondary"
                  href={api.resumeMdUrl(selectedApp.id)}
                  download
                  style={{ textDecoration: 'none' }}
                >
                  Download .MD
                </a>
                <button
                  className="btn amber"
                  onClick={() => handleLaunchPlaywright(selectedApp.id)}
                  disabled={busy}
                >
                  Launch Playwright Chrome Assist
                </button>
                {selectedApp.recipientEmail && (
                  <button
                    className="btn"
                    onClick={() => handleSaveServerGmailDraft(selectedApp)}
                    disabled={busy}
                  >
                    Save to Gmail Drafts ({selectedApp.recipientEmail})
                  </button>
                )}
                <a
                  className="btn secondary"
                  href={selectedApp.applyUrl}
                  target="_blank"
                  rel="noreferrer"
                  style={{ textDecoration: 'none' }}
                >
                  Open {selectedApp.portal} Link ↗
                </a>
                <button
                  className="btn green"
                  onClick={() => handleStatus(selectedApp.id, 'APPLIED')}
                  disabled={busy}
                >
                  Approve &amp; Mark Applied
                </button>
                <button
                  className="btn red"
                  onClick={() => handleStatus(selectedApp.id, 'SKIPPED')}
                  disabled={busy}
                >
                  Skip
                </button>
              </div>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
