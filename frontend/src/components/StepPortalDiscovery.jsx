import { useState } from 'react';
import { api } from '../api';

const PORTAL_ORDER = ['PUBLIC_FEED', 'LINKEDIN', 'NAUKRI', 'FOUNDIT', 'INDEED'];

export default function StepPortalDiscovery({
  portals,
  setPortals,
  prefs,
  health,
  onRunDiscovery,
  onRefreshAll,
  onPrepareJob,
  onNext,
}) {
  const [activePortal, setActivePortal] = useState('PUBLIC_FEED');
  const [includeLive, setIncludeLive] = useState(true);
  const [onlyWithinHours, setOnlyWithinHours] = useState(false);
  const [linkedInRawText, setLinkedInRawText] = useState('');
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState('');
  const [importForm, setImportForm] = useState({
    applyUrl: '',
    title: '',
    company: '',
    location: 'India',
    salaryMin: 1000000,
    salaryMax: 2000000,
    postedHoursAgo: 4,
    description: '',
  });

  const bucket = portals?.[activePortal];
  const maxHours = prefs?.maxPostedHoursAgo ?? 24;
  const displayedJobs = bucket
    ? (onlyWithinHours
        ? bucket.jobs.filter((j) => (j.postedHoursAgo ?? 999) <= maxHours)
        : bucket.jobs)
    : [];

  async function handleDiscover() {
    setBusy(true);
    setMsg('');
    try {
      await onRunDiscovery(includeLive);
      setMsg('Live India ATS + 24h public feeds + portal lanes updated and scored against your resume.');
    } catch (err) {
      setMsg(`Error: ${err.message}`);
    } finally {
      setBusy(false);
    }
  }

  async function handleExtractLinkedInPosts() {
    if (!linkedInRawText.trim()) return;
    setBusy(true);
    setMsg('');
    try {
      const res = await api.extractLinkedInPosts(linkedInRawText);
      setPortals(res.portals);
      setActivePortal('LINKEDIN');
      setLinkedInRawText('');
      setMsg(`Extracted ${res.extractedCount} LinkedIn post/job link(s) into the isolated LinkedIn lane.`);
    } catch (err) {
      setMsg(`Extract failed: ${err.message}`);
    } finally {
      setBusy(false);
    }
  }

  async function handleImportUrl(e) {
    e.preventDefault();
    if (!importForm.applyUrl || !importForm.title || !importForm.company) return;
    setBusy(true);
    setMsg('');
    try {
      const res = await api.importJobUrl(importForm);
      setPortals(res.portals);
      setActivePortal(res.assignedPortal);
      setMsg(`Imported into isolated "${res.assignedPortal}" lane!`);
      setImportForm({
        applyUrl: '',
        title: '',
        company: '',
        location: 'India',
        salaryMin: 1000000,
        salaryMax: 2000000,
        postedHoursAgo: 4,
        description: '',
      });
    } catch (err) {
      setMsg(`Import failed: ${err.message}`);
    } finally {
      setBusy(false);
    }
  }

  async function handleConnectGmail() {
    setBusy(true);
    setMsg('');
    try {
      const { url } = await api.gmailAuthUrl();
      window.open(url, '_blank', 'noopener,noreferrer');
      setMsg('Opened Google OAuth window. Complete login, then click Sync 24h Email Alerts.');
    } catch (err) {
      setMsg(`Gmail OAuth not ready: ${err.message}. Set GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET on backend.`);
    } finally {
      setBusy(false);
    }
  }

  async function handleSyncGmail() {
    setBusy(true);
    setMsg('');
    try {
      const res = await api.syncGmailAlerts();
      setPortals(res.portals);
      await onRefreshAll();
      setMsg(`Scanned ${res.sync.emailsScanned} alert email(s), imported ${res.sync.jobsImported} job(s) into separated portals.`);
    } catch (err) {
      setMsg(`Gmail sync failed: ${err.message}`);
    } finally {
      setBusy(false);
    }
  }

  async function handleRunScheduledNow() {
    setBusy(true);
    setMsg('');
    try {
      const res = await api.runScheduledNow();
      setPortals(res.portals);
      await onRefreshAll();
      setMsg(`Auto-pipeline finished: ${res.summary}`);
    } catch (err) {
      setMsg(`Pipeline failed: ${err.message}`);
    } finally {
      setBusy(false);
    }
  }

  function safetyClass(mode) {
    if (mode === 'SAFE_PUBLIC_API') return 'pill green';
    if (mode === 'APPROVAL_REQUIRED') return 'pill red';
    return 'pill amber';
  }

  return (
    <div>
      <div className="banner info">
        <strong>India 24h Live Discovery + Portal Isolation:</strong> Click{' '}
        <strong>Run Discovery &amp; Score</strong> to fetch live India company ATS boards (Groww, Stripe,
        CRED, Coinbase, MongoDB, Rubrik, Zscaler) + 24h public APIs/RSS (Remotive, Jobicy, Himalayas,
        WeWorkRemotely, HN India) matched to your PDF resume. Use the <strong>LinkedIn</strong> tab for
        24h LinkedIn Posts extraction.
      </div>

      <div className="card">
        <div style={{ display: 'flex', flexWrap: 'wrap', justifyContent: 'space-between', alignItems: 'center', gap: 12 }}>
          <div>
            <h2 style={{ marginBottom: 4 }}>Step 3 — Portal-Separated Job Discovery</h2>
            <p className="muted" style={{ margin: 0 }}>
              Hours freshness filter: <strong>≤ {maxHours}h ago</strong> · Matched against your uploaded CV.
            </p>
          </div>
          <div style={{ display: 'flex', gap: 10, alignItems: 'center', flexWrap: 'wrap' }}>
            <label style={{ margin: 0, display: 'flex', alignItems: 'center', gap: 6, cursor: 'pointer' }}>
              <input
                type="checkbox"
                checked={includeLive}
                onChange={(e) => setIncludeLive(e.target.checked)}
              />
              <span>Fetch Live 24h Public Feeds</span>
            </label>
            <label style={{ margin: 0, display: 'flex', alignItems: 'center', gap: 6, cursor: 'pointer' }}>
              <input
                type="checkbox"
                checked={onlyWithinHours}
                onChange={(e) => setOnlyWithinHours(e.target.checked)}
              />
              <span>Show ≤{maxHours}h only</span>
            </label>
            <button className="btn" onClick={handleDiscover} disabled={busy}>
              Run Discovery &amp; Score
            </button>
            <button className="btn green" onClick={onNext}>
              Next: AI Match &amp; Tailor →
            </button>
          </div>
        </div>
        <div className="btn-row" style={{ marginTop: 10 }}>
          <button className="btn secondary" onClick={handleRunScheduledNow} disabled={busy}>
            Run Full 24h Scheduled Pipeline Now
          </button>
          {health?.gmail?.connected ? (
            <button className="btn green" onClick={handleSyncGmail} disabled={busy}>
              Sync 24h Gmail Alerts ({health.gmail.userEmail})
            </button>
          ) : (
            <button className="btn secondary" onClick={handleConnectGmail} disabled={busy}>
              Connect Gmail Alerts (LinkedIn / Naukri / Indeed)
            </button>
          )}
          {health?.scheduler?.lastRunSummary && (
            <span className="muted" style={{ fontSize: 12 }}>
              Cron ({health.scheduler.cron}): {health.scheduler.lastRunSummary}
            </span>
          )}
        </div>
        {msg && <div className="banner success" style={{ marginTop: 12, marginBottom: 0 }}>{msg}</div>}
      </div>

      {/* Portal Tabs */}
      <div className="portal-tabs">
        {PORTAL_ORDER.map((key) => {
          const b = portals?.[key];
          if (!b) return null;
          return (
            <button
              key={key}
              className={`portal-tab ${activePortal === key ? 'active' : ''}`}
              onClick={() => setActivePortal(key)}
            >
              <span>{b.displayName}</span>
              <span className="pill blue">
                {b.withinHoursFilterCount}/{b.totalDiscovered} ≤{maxHours}h
              </span>
            </button>
          );
        })}
      </div>

      {bucket && (
        <div className="card">
          <div className="job-header" style={{ marginBottom: 12 }}>
            <div>
              <h3 style={{ marginBottom: 4 }}>
                {bucket.displayName} Lane{' '}
                <span className={safetyClass(bucket.safetyMode)}>{bucket.safetyLabel}</span>
              </h3>
              <p className="muted" style={{ margin: 0 }}>
                Domain Lock: <code>{bucket.expectedDomain}</code> · {bucket.complianceNote}
              </p>
            </div>
            <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
              {bucket.linkedInPostsSearchUrl && (
                <a
                  className="btn"
                  href={bucket.linkedInPostsSearchUrl}
                  target="_blank"
                  rel="noreferrer"
                  style={{ textDecoration: 'none' }}
                >
                  Open 24h LinkedIn Posts Search ↗
                </a>
              )}
              <a
                className="btn secondary"
                href={bucket.permittedSearchUrl}
                target="_blank"
                rel="noreferrer"
                style={{ textDecoration: 'none' }}
              >
                Open 24h {bucket.displayName} Search ↗
              </a>
            </div>
          </div>

          {activePortal === 'LINKEDIN' && (
            <div className="banner info" style={{ marginBottom: 16 }}>
              <strong>LinkedIn Posts 24h Extractor (Safe, Zero Account Ban Risk):</strong> Click{' '}
              <em>Open 24h LinkedIn Posts Search ↗</em> above (pre-filled with your resume skills &amp; Past 24h),
              copy any hiring post URLs or text blocks, and paste below to auto-extract post links, recruiter emails,
              and skills into this isolated LinkedIn lane.
              <textarea
                style={{ minHeight: 80, marginTop: 8 }}
                value={linkedInRawText}
                onChange={(e) => setLinkedInRawText(e.target.value)}
                placeholder="Paste LinkedIn post URLs (https://www.linkedin.com/posts/...) or copied post text with recruiter emails..."
              />
              <div className="btn-row" style={{ marginTop: 8 }}>
                <button className="btn" onClick={handleExtractLinkedInPosts} disabled={busy || !linkedInRawText.trim()}>
                  Extract LinkedIn Post Links
                </button>
              </div>
            </div>
          )}

          <div className="job-list">
            {displayedJobs.length === 0 && (
              <p className="muted">
                No jobs match the current view. Uncheck "Show ≤{maxHours}h only" or click "Run Discovery &amp; Score".
              </p>
            )}
            {displayedJobs.map((job) => {
              const withinHours = job.postedHoursAgo <= maxHours;
              return (
                <div
                  key={job.id}
                  className={`job-card ${job.suitable ? 'suitable' : 'filtered'}`}
                >
                  <div className="job-header">
                    <div>
                      <div className="job-title">
                        {job.title} — <span style={{ color: '#93c5fd' }}>{job.company}</span>
                      </div>
                      <div className="job-meta">
                        <span className="pill">{bucket.displayName}</span>
                        <span className={`pill ${withinHours ? 'green' : 'amber'}`}>
                          Posted {job.postedHoursAgo}h ago
                        </span>
                        <span>{job.location}</span>
                        <span>{job.salaryDisplay}</span>
                        <span>Source: {job.sourceMethod}</span>
                      </div>
                    </div>
                    <div style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
                      <span className={`pill ${job.matchScore >= 75 ? 'green' : job.matchScore >= 60 ? 'amber' : 'red'}`}>
                        Match: {job.matchScore ?? 0}%
                      </span>
                      <button
                        className="btn"
                        onClick={() => onPrepareJob(job.id)}
                      >
                        Tailor Naturally
                      </button>
                    </div>
                  </div>
                  <p style={{ margin: '10px 0 6px', fontSize: 13 }}>{job.description}</p>
                  <div className="job-meta">
                    <span>
                      <strong>Link ({bucket.expectedDomain}):</strong>{' '}
                      <a href={job.applyUrl} target="_blank" rel="noreferrer" style={{ color: '#93c5fd' }}>
                        {job.applyUrl}
                      </a>
                    </span>
                  </div>
                  {job.matchedSkills && (
                    <div className="muted" style={{ marginTop: 4, fontSize: 12 }}>
                      <strong>Matched CV Skills:</strong> {job.matchedSkills}
                    </div>
                  )}
                  {job.matchReason && (
                    <div className="muted" style={{ marginTop: 2, fontSize: 12 }}>
                      <strong>Filter Note:</strong> {job.matchReason}
                    </div>
                  )}
                </div>
              );
            })}
          </div>
        </div>
      )}

      {/* Import Permitted URL */}
      <div className="card">
        <h3>Paste Any Job Link (Auto-routed to its isolated portal lane)</h3>
        <form onSubmit={handleImportUrl}>
          <div className="grid-2">
            <div>
              <label>Job URL (Naukri / LinkedIn / Foundit / Indeed / Company ATS)</label>
              <input
                type="url"
                required
                placeholder="https://www.naukri.com/job-listings-..."
                value={importForm.applyUrl}
                onChange={(e) => setImportForm({ ...importForm, applyUrl: e.target.value })}
              />
            </div>
            <div>
              <label>Role Title</label>
              <input
                type="text"
                required
                placeholder="Backend Engineer (Java / Node.js)"
                value={importForm.title}
                onChange={(e) => setImportForm({ ...importForm, title: e.target.value })}
              />
            </div>
          </div>
          <div className="grid-2">
            <div>
              <label>Company</label>
              <input
                type="text"
                required
                placeholder="Razorpay"
                value={importForm.company}
                onChange={(e) => setImportForm({ ...importForm, company: e.target.value })}
              />
            </div>
            <div>
              <label>Posted Hours Ago</label>
              <input
                type="number"
                value={importForm.postedHoursAgo}
                onChange={(e) => setImportForm({ ...importForm, postedHoursAgo: Number(e.target.value) })}
              />
            </div>
          </div>
          <label>Job Description Snippet</label>
          <textarea
            style={{ minHeight: 70 }}
            placeholder="Paste key requirements (Java, Spring Boot, Node.js, PostgreSQL, Kafka...)"
            value={importForm.description}
            onChange={(e) => setImportForm({ ...importForm, description: e.target.value })}
          />
          <div className="btn-row">
            <button type="submit" className="btn secondary" disabled={busy}>
              Import URL into Portal Lane
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
