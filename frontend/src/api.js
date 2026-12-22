const BASE = '/api';
const TOKEN_KEY = 'rolepulse_token';

export function getToken() {
  return localStorage.getItem(TOKEN_KEY) || '';
}

export function setToken(token) {
  if (token) localStorage.setItem(TOKEN_KEY, token);
  else localStorage.removeItem(TOKEN_KEY);
}

async function request(path, options = {}) {
  const token = getToken();
  const headers = { ...(options.headers || {}) };
  if (token) {
    headers['Authorization'] = `Bearer ${token}`;
  }

  const res = await fetch(`${BASE}${path}`, { ...options, headers });
  if (res.status === 401 && !path.startsWith('/auth/')) {
    setToken('');
    window.dispatchEvent(new Event('rolepulse:unauthorized'));
  }
  if (!res.ok) {
    const text = await res.text();
    try {
      const parsed = JSON.parse(text);
      throw new Error(parsed.error || text || `HTTP ${res.status}`);
    } catch {
      throw new Error(text || `HTTP ${res.status}`);
    }
  }
  return res.json();
}

export const api = {
  health: () => request('/health'),
  setAiMode: (mode) =>
    request('/health/ai-mode', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ mode }),
    }),

  register: (payload) =>
    request('/auth/register', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    }),
  login: (payload) =>
    request('/auth/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    }),
  me: () => request('/auth/me'),

  getProfile: () => request('/profile'),
  saveProfile: (profile) =>
    request('/profile', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(profile),
    }),
  uploadCv: (file) => {
    const form = new FormData();
    form.append('file', file);
    return request('/profile/upload-cv', { method: 'POST', body: form });
  },
  formulateFromExperience: (profile) =>
    request('/profile/formulate-from-experience', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(profile),
    }),

  getPreferences: () => request('/preferences'),
  savePreferences: (prefs) =>
    request('/preferences', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(prefs),
    }),

  getJobsByPortal: () => request('/jobs/by-portal'),
  discoverJobs: (includeLivePublicFeed = true) =>
    request(`/jobs/discover?includeLivePublicFeed=${includeLivePublicFeed}`, { method: 'POST' }),
  runMatching: () => request('/jobs/match', { method: 'POST' }),
  importJobUrl: (payload) =>
    request('/jobs/import-url', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    }),
  extractLinkedInPosts: (rawText) =>
    request('/jobs/extract-linkedin-posts', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ rawText }),
    }),
  runScheduledNow: () => request('/jobs/run-scheduled-now', { method: 'POST' }),

  gmailStatus: () => request('/gmail/status'),
  gmailAuthUrl: () => request('/gmail/auth-url'),
  syncGmailAlerts: () => request('/gmail/sync-alerts', { method: 'POST' }),
  createServerGmailDraft: (id, recipientEmail = '') =>
    request(`/applications/${id}/gmail-draft`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ recipientEmail }),
    }),

  listApplications: () => request('/applications'),
  prepareApplication: (jobId, autoSubmitIfPermitted = false) =>
    request(`/applications/prepare/${jobId}?autoSubmitIfPermitted=${autoSubmitIfPermitted}`, {
      method: 'POST',
    }),
  prepareBatch: (jobIds, autoSubmitIfPermitted = false) =>
    request('/applications/prepare-batch', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ jobIds, autoSubmitIfPermitted }),
    }),
  updateApplicationStatus: (id, status, userNotes) =>
    request(`/applications/${id}/status`, {
      method: 'PATCH',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ status, userNotes }),
    }),
  updateDraft: (id, tailoredResumeMarkdown, coverLetterText) =>
    request(`/applications/${id}/draft`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ tailoredResumeMarkdown, coverLetterText }),
    }),
  launchPlaywrightAssist: (id) =>
    request(`/applications/${id}/launch-assist`, {
      method: 'POST',
    }),
  resumePdfUrl: (id) => `${BASE}/applications/${id}/resume-pdf?token=${encodeURIComponent(getToken())}`,
  resumeMdUrl: (id) => `${BASE}/applications/${id}/resume-md?token=${encodeURIComponent(getToken())}`,
};
