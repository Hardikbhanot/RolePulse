import { useState } from 'react';
import { api } from '../api';

export default function StepResumeBuilder({ profile, setProfile, onNext }) {
  const [busy, setBusy] = useState(false);
  const [auditInfo, setAuditInfo] = useState(null);
  const [msg, setMsg] = useState('');

  async function handleFileUpload(e) {
    const file = e.target.files?.[0];
    if (!file) return;
    setBusy(true);
    setMsg('');
    try {
      const res = await api.uploadCv(file);
      setProfile(res.profile);
      setMsg(`Uploaded "${file.name}" — extracted ${res.extractedSkills.length} skills.`);
    } catch (err) {
      setMsg(`Upload failed: ${err.message}`);
    } finally {
      setBusy(false);
    }
  }

  async function handleFormulate() {
    setBusy(true);
    setMsg('');
    try {
      const res = await api.formulateFromExperience(profile);
      setProfile(res.profile);
      setAuditInfo({
        naturalnessScore: res.naturalnessScore,
        flaggedCliches: res.flaggedCliches,
        providerUsed: res.providerUsed,
      });
      setMsg(`Resume formulated from your raw notes using ${res.providerUsed}.`);
    } catch (err) {
      setMsg(`Error: ${err.message}`);
    } finally {
      setBusy(false);
    }
  }

  async function handleSave() {
    setBusy(true);
    setMsg('');
    try {
      const saved = await api.saveProfile(profile);
      setProfile(saved);
      setMsg('Profile & resume saved to PostgreSQL.');
    } catch (err) {
      setMsg(`Save failed: ${err.message}`);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div>
      {msg && <div className="banner info">{msg}</div>}

      <div className="grid-2">
        <div className="card">
          <h3>Step 1A — Candidate Details &amp; Existing CV Upload</h3>
          <p className="muted">
            Upload your existing CV once (.pdf, .txt, .md) or edit your profile details below.
          </p>

          <label>Upload CV File (PDF / TXT / MD)</label>
          <input type="file" accept=".pdf,.txt,.md" onChange={handleFileUpload} disabled={busy} />
          {profile.rawCvFilename && (
            <p className="muted" style={{ marginTop: 6 }}>
              Uploaded file: <strong>{profile.rawCvFilename}</strong>
            </p>
          )}

          <div className="grid-2">
            <div>
              <label>Full Name</label>
              <input
                type="text"
                value={profile.fullName || ''}
                onChange={(e) => setProfile({ ...profile, fullName: e.target.value })}
              />
            </div>
            <div>
              <label>Location</label>
              <input
                type="text"
                value={profile.location || ''}
                onChange={(e) => setProfile({ ...profile, location: e.target.value })}
              />
            </div>
          </div>

          <div className="grid-2">
            <div>
              <label>Email</label>
              <input
                type="email"
                value={profile.email || ''}
                onChange={(e) => setProfile({ ...profile, email: e.target.value })}
              />
            </div>
            <div>
              <label>Years of Experience</label>
              <input
                type="number"
                value={profile.yearsOfExperience ?? 4}
                onChange={(e) => setProfile({ ...profile, yearsOfExperience: Number(e.target.value) })}
              />
            </div>
          </div>

          <label>Extracted Skills (auto-detected from CV + Experience)</label>
          <input
            type="text"
            readOnly
            value={profile.extractedSkills || 'Upload CV or formulate experience notes...'}
          />

          <label>Raw Uploaded CV Text</label>
          <textarea
            style={{ minHeight: 110 }}
            value={profile.rawCvText || ''}
            onChange={(e) => setProfile({ ...profile, rawCvText: e.target.value })}
            placeholder="Uploaded PDF/TXT text appears here..."
          />
        </div>

        <div className="card">
          <h3>Step 1B (Bonus) — Brain-Dump Work Experience → Natural Resume</h3>
          <p className="muted">
            Throw in messy notes of what you actually built, fixed, and shipped. ApplyPilot structures
            them into a real-sounding resume with zero AI buzzwords ("spearheaded", "leveraged", etc.).
          </p>

          <label>What You Actually Did at Work (Rough Notes)</label>
          <textarea
            style={{ minHeight: 200 }}
            value={profile.rawExperienceDump || ''}
            onChange={(e) => setProfile({ ...profile, rawExperienceDump: e.target.value })}
            placeholder="e.g. Backend Engineer @ FinPay (2023-present)&#10;- built Java Spring Boot settlement APIs&#10;- cut Kafka lag p99 from 920ms to 180ms..."
          />

          <div className="btn-row">
            <button className="btn" onClick={handleFormulate} disabled={busy}>
              Formulate Natural Resume from Notes
            </button>
            <button className="btn secondary" onClick={handleSave} disabled={busy}>
              Save Profile
            </button>
            <button className="btn green" onClick={onNext}>
              Next: Preferences →
            </button>
          </div>

          {auditInfo && (
            <div className="banner success" style={{ marginTop: 14 }}>
              <strong>Anti-AI-Slop Check:</strong> Naturalness Score{' '}
              <strong>{auditInfo.naturalnessScore}/100</strong> · Provider:{' '}
              <code>{auditInfo.providerUsed}</code> · Flagged clichés stripped:{' '}
              {auditInfo.flaggedCliches.length === 0 ? 'None' : auditInfo.flaggedCliches.join(', ')}
            </div>
          )}
        </div>
      </div>

      <div className="card">
        <h3>Step 1C — AI Knowledge Base (Used by Chrome Extension to Answer Any Form UI)</h3>
        <p className="muted">
          Extra context so the ApplyPilot Chrome Extension can accurately answer screening questions
          across different job forms without guessing.
        </p>
        <div className="grid-2">
          <div>
            <label>Phone Number</label>
            <input
              type="text"
              value={profile.phone || ''}
              onChange={(e) => setProfile({ ...profile, phone: e.target.value })}
            />
            <label>LinkedIn URL</label>
            <input
              type="url"
              value={profile.linkedinUrl || ''}
              onChange={(e) => setProfile({ ...profile, linkedinUrl: e.target.value })}
              placeholder="https://www.linkedin.com/in/..."
            />
            <label>GitHub URL</label>
            <input
              type="url"
              value={profile.githubUrl || ''}
              onChange={(e) => setProfile({ ...profile, githubUrl: e.target.value })}
              placeholder="https://github.com/..."
            />
            <label>Portfolio / Website URL</label>
            <input
              type="url"
              value={profile.portfolioUrl || ''}
              onChange={(e) => setProfile({ ...profile, portfolioUrl: e.target.value })}
            />
          </div>
          <div>
            <label>Work Authorization / Visa Status</label>
            <input
              type="text"
              value={profile.workAuthorization || ''}
              onChange={(e) => setProfile({ ...profile, workAuthorization: e.target.value })}
              placeholder="e.g. Singapore Citizen / PR / Employment Pass"
            />
            <label>Notice Period / Availability</label>
            <input
              type="text"
              value={profile.noticePeriod || ''}
              onChange={(e) => setProfile({ ...profile, noticePeriod: e.target.value })}
              placeholder="e.g. 1 month / Immediate"
            />
            <label>Expected Salary</label>
            <input
              type="text"
              value={profile.expectedSalary || ''}
              onChange={(e) => setProfile({ ...profile, expectedSalary: e.target.value })}
              placeholder="e.g. S$10,500/month"
            />
            <label>Willing to Relocate / Work Mode</label>
            <input
              type="text"
              value={profile.willingToRelocate || ''}
              onChange={(e) => setProfile({ ...profile, willingToRelocate: e.target.value })}
              placeholder="e.g. Yes, open to hybrid/onsite in Singapore"
            />
          </div>
        </div>
        <label>More About You (Free-Form Context for Custom AI Questions)</label>
        <textarea
          style={{ minHeight: 90 }}
          value={profile.additionalContext || ''}
          onChange={(e) => setProfile({ ...profile, additionalContext: e.target.value })}
          placeholder="Projects, leadership, domain interests, why you're looking, languages spoken..."
        />
        <div className="btn-row">
          <button className="btn secondary" onClick={handleSave} disabled={busy}>
            Save Knowledge Base
          </button>
        </div>
      </div>

      <div className="card">
        <h3>Formulated Base Resume (Human-Voiced Markdown)</h3>
        <textarea
          style={{ minHeight: 220 }}
          value={profile.formulatedResumeMarkdown || ''}
          onChange={(e) => setProfile({ ...profile, formulatedResumeMarkdown: e.target.value })}
        />
      </div>
    </div>
  );
}
