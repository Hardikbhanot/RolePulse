import { useState } from 'react';
import { api } from '../api';

const STATUSES = ['PENDING_APPROVAL', 'APPLIED', 'INTERVIEW', 'REJECTED', 'SKIPPED'];

export default function StepTracker({ applications, onRefreshAll }) {
  const [portalFilter, setPortalFilter] = useState('ALL');
  const [expandedId, setExpandedId] = useState(null);
  const [busyId, setBusyId] = useState(null);

  const filtered = portalFilter === 'ALL'
    ? applications
    : applications.filter((a) => a.portal === portalFilter);

  const countBy = (st) => applications.filter((a) => a.status === st).length;

  async function changeStatus(app, status) {
    setBusyId(app.id);
    try {
      await api.updateApplicationStatus(app.id, status, app.userNotes || '');
      await onRefreshAll();
    } finally {
      setBusyId(null);
    }
  }

  return (
    <div>
      <div className="stat-grid">
        <div className="stat-card">
          <div className="val">{countBy('PENDING_APPROVAL')}</div>
          <div className="lbl">Waiting Your Approval</div>
        </div>
        <div className="stat-card">
          <div className="val" style={{ color: '#6ee7b7' }}>{countBy('APPLIED')}</div>
          <div className="lbl">Submitted / Applied</div>
        </div>
        <div className="stat-card">
          <div className="val" style={{ color: '#93c5fd' }}>{countBy('INTERVIEW')}</div>
          <div className="lbl">Interview Invitations</div>
        </div>
        <div className="stat-card">
          <div className="val" style={{ color: '#fca5a5' }}>{countBy('REJECTED')}</div>
          <div className="lbl">Rejections</div>
        </div>
      </div>

      <div className="card">
        <div style={{ display: 'flex', flexWrap: 'wrap', justifyContent: 'space-between', alignItems: 'center', gap: 10 }}>
          <div>
            <h2 style={{ marginBottom: 4 }}>Step 6 — Application Tracker &amp; Stored Resumes</h2>
            <p className="muted" style={{ margin: 0 }}>
              Every application keeps its own stored tailored resume (PDF + Markdown) in PostgreSQL so you can re-download it anytime.
            </p>
          </div>
          <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
            {['ALL', 'PUBLIC_FEED', 'LINKEDIN', 'NAUKRI', 'FOUNDIT', 'INDEED'].map((p) => (
              <button
                key={p}
                className={`btn ${portalFilter === p ? '' : 'secondary'}`}
                onClick={() => setPortalFilter(p)}
              >
                {p}
              </button>
            ))}
          </div>
        </div>

        <div className="job-list" style={{ marginTop: 16 }}>
          {filtered.length === 0 && (
            <p className="muted">No applications in this filter yet.</p>
          )}
          {filtered.map((app) => {
            const isOpen = expandedId === app.id;
            return (
              <div key={app.id} className="job-card">
                <div className="job-header">
                  <div>
                    <div className="job-title">
                      {app.company} — {app.roleTitle}
                    </div>
                    <div className="job-meta">
                      <span className="pill blue">{app.portal}</span>
                      <span className="pill green">Naturalness {app.naturalnessScore}/100</span>
                      {app.hasStoredPdf && <span className="pill purple">Stored Resume PDF</span>}
                      <span>Match {app.matchScore}%</span>
                      <a href={app.applyUrl} target="_blank" rel="noreferrer" style={{ color: '#93c5fd' }}>
                        {app.applyUrl}
                      </a>
                    </div>
                  </div>
                  <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap', alignItems: 'center' }}>
                    <a
                      className="btn secondary"
                      href={api.resumePdfUrl(app.id)}
                      download
                      style={{ padding: '6px 10px', fontSize: 12, textDecoration: 'none' }}
                    >
                      Download PDF
                    </a>
                    <a
                      className="btn secondary"
                      href={api.resumeMdUrl(app.id)}
                      download
                      style={{ padding: '6px 10px', fontSize: 12, textDecoration: 'none' }}
                    >
                      Download .MD
                    </a>
                    <button
                      className="btn secondary"
                      style={{ padding: '6px 10px', fontSize: 12 }}
                      onClick={() => setExpandedId(isOpen ? null : app.id)}
                    >
                      {isOpen ? 'Hide Resume' : 'View Resume'}
                    </button>
                    {STATUSES.map((st) => (
                      <button
                        key={st}
                        disabled={busyId === app.id}
                        className={`btn ${app.status === st ? 'green' : 'secondary'}`}
                        style={{ padding: '6px 10px', fontSize: 12 }}
                        onClick={() => changeStatus(app, st)}
                      >
                        {st}
                      </button>
                    ))}
                  </div>
                </div>

                {isOpen && (
                  <div style={{ marginTop: 12 }}>
                    {app.storedResumePdfPath && (
                      <div className="muted" style={{ marginBottom: 6, fontSize: 12 }}>
                        Stored file: <code>{app.storedResumePdfPath}</code>
                      </div>
                    )}
                    <div className="code-box" style={{ whiteSpace: 'pre-wrap', maxHeight: 280, overflowY: 'auto' }}>
                      {app.tailoredResumeMarkdown}
                    </div>
                  </div>
                )}
              </div>
            );
          })}
        </div>
      </div>
    </div>
  );
}
