const DEFAULT_API = 'http://localhost:8080/api';

// Tabs
document.querySelectorAll('.tab').forEach((btn) => {
  btn.addEventListener('click', () => {
    document.querySelectorAll('.tab').forEach((t) => t.classList.remove('active'));
    document.querySelectorAll('.panel').forEach((p) => p.classList.remove('active'));
    btn.classList.add('active');
    document.getElementById(`panel-${btn.dataset.tab}`).classList.add('active');
  });
});

// Autofill DOM
const scanBtn = document.getElementById('scanBtn');
const logBtn = document.getElementById('logBtn');
const pdfRow = document.getElementById('pdfRow');
const pdfBtn = document.getElementById('pdfBtn');
const statusEl = document.getElementById('status');
const resultsEl = document.getElementById('results');

// LinkedIn Drafts DOM
const scanFeedBtn = document.getElementById('scanFeedBtn');
const clearDraftsBtn = document.getElementById('clearDraftsBtn');
const liStatusEl = document.getElementById('liStatus');
const draftListEl = document.getElementById('draftList');
const draftCountEl = document.getElementById('draftCount');

// Settings DOM
const passiveScanToggle = document.getElementById('passiveScanToggle');
const backendUrlInput = document.getElementById('backendUrlInput');
const geminiKeyInput = document.getElementById('geminiKeyInput');
const saveSettingsBtn = document.getElementById('saveSettingsBtn');
const settingsStatusEl = document.getElementById('settingsStatus');
const loginEmailInput = document.getElementById('loginEmailInput');
const loginPassInput = document.getElementById('loginPassInput');
const extLoginBtn = document.getElementById('extLoginBtn');
const extAuthStatusEl = document.getElementById('extAuthStatus');

let lastPdfUrl = null;

async function getConfig() {
  return chrome.storage.local.get({ backendUrl: DEFAULT_API, authToken: '', authEmail: '' });
}

function authHeaders(authToken) {
  const h = { 'Content-Type': 'application/json' };
  if (authToken) h['Authorization'] = `Bearer ${authToken}`;
  return h;
}

async function ensureContentScript(tabId) {
  await chrome.scripting.executeScript({ target: { tabId }, files: ['content.js'] });
}

// --- Tab 1: Form Autofill ---
scanBtn.addEventListener('click', async () => {
  scanBtn.disabled = true;
  resultsEl.innerHTML = '';
  statusEl.textContent = 'Scanning visible form UI on active tab...';

  try {
    const { backendUrl, authToken } = await getConfig();
    if (!authToken) {
      statusEl.textContent = 'Sign in under the Settings tab first so RolePulse knows which user profile to use.';
      return;
    }
    const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
    await ensureContentScript(tab.id);

    const scan = await chrome.tabs.sendMessage(tab.id, { action: 'SCAN_FIELDS' });
    if (!scan || !scan.fields || scan.fields.length === 0) {
      statusEl.textContent = 'No visible form inputs found on this page yet (click Apply first).';
      return;
    }

    statusEl.textContent = `Found ${scan.fields.length} fields. Planning autofill...`;
    const resp = await fetch(`${backendUrl}/extension/plan-autofill`, {
      method: 'POST',
      headers: authHeaders(authToken),
      body: JSON.stringify(scan)
    });
    if (!resp.ok) throw new Error(`Backend HTTP ${resp.status}`);

    const plan = await resp.json();
    const applied = await chrome.tabs.sendMessage(tab.id, { action: 'APPLY_PLAN', fields: plan.fields });

    if (plan.resumePdfDownloadUrl) {
      lastPdfUrl = `${plan.resumePdfDownloadUrl}?token=${encodeURIComponent(authToken)}`;
      pdfRow.style.display = 'flex';
    } else {
      pdfRow.style.display = 'none';
    }

    statusEl.textContent = `Filled ${applied.filledCount}/${plan.fields.length} fields (${plan.providerUsed}). Review green/amber fields and submit manually.`;

    for (const f of plan.fields) {
      const div = document.createElement('div');
      div.className = 'item';
      div.innerHTML = `
        <div><span class="badge ${f.status}">${f.status}</span><strong>${escapeHtml(f.label)}</strong></div>
        ${f.value ? `<div style="margin-top:3px;color:#cbd5e1;">${escapeHtml(f.value.slice(0, 140))}${f.value.length > 140 ? '...' : ''}</div>` : ''}
        <div style="margin-top:2px;color:#94a3b8;font-size:11px;">${escapeHtml(f.reason || '')}</div>
      `;
      resultsEl.appendChild(div);
    }
  } catch (err) {
    statusEl.textContent = `Error: ${err.message}. Ensure Spring Boot is running on localhost:8080.`;
  } finally {
    scanBtn.disabled = false;
  }
});

pdfBtn.addEventListener('click', () => {
  if (lastPdfUrl) chrome.tabs.create({ url: lastPdfUrl });
});

logBtn.addEventListener('click', async () => {
  logBtn.disabled = true;
  try {
    const { backendUrl, authToken } = await getConfig();
    const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
    const resp = await fetch(`${backendUrl}/extension/log-applied`, {
      method: 'POST',
      headers: authHeaders(authToken),
      body: JSON.stringify({
        pageUrl: tab.url,
        pageTitle: tab.title,
        company: '',
        roleTitle: tab.title,
        notes: 'Submitted manually via Chrome Extension'
      })
    });
    if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
    const data = await resp.json();
    statusEl.textContent = `Logged in ApplyPilot Tracker (${data.portal} lane, Application #${data.applicationId}).`;
  } catch (err) {
    statusEl.textContent = `Log failed: ${err.message}`;
  } finally {
    logBtn.disabled = false;
  }
});

// --- Tab 2: LinkedIn Feed Drafts ---
async function renderDrafts() {
  const { pendingDrafts = [] } = await chrome.storage.local.get({ pendingDrafts: [] });
  const validDrafts = pendingDrafts.filter((d) => d.recipient_email && d.recipient_email.includes('@'));
  draftCountEl.textContent = String(validDrafts.length);
  draftListEl.innerHTML = '';

  if (validDrafts.length === 0) {
    draftListEl.innerHTML = '<div class="sub">No LinkedIn hiring posts with an email captured yet. Browse LinkedIn feed or click "Scan Visible LinkedIn Feed".</div>';
    return;
  }

  for (const draft of validDrafts) {
    const card = document.createElement('div');
    card.className = 'item';
    card.innerHTML = `
      <div style="display:flex;justify-content:space-between;align-items:center;gap:6px;">
        <strong>${escapeHtml(draft.company_name)} — ${escapeHtml(draft.role_title)}</strong>
        <span class="badge ${draft.gmailDraftId ? 'FILLED_PROFILE' : 'FILLED_AI'}">
          ${draft.gmailDraftId ? 'GMAIL DRAFT SAVED' : escapeHtml(draft.providerUsed || 'DRAFT')}
        </span>
      </div>
      <div class="sub" style="margin:3px 0;">To: <strong>${escapeHtml(draft.recipient_email)}</strong> · Naturalness: ${draft.naturalnessScore || 95}/100</div>
      <label>Subject</label>
      <input type="text" class="draft-subject" value="${escapeHtml(draft.subject)}" />
      <label>Email Body</label>
      <textarea class="draft-body">${escapeHtml(draft.email_body)}</textarea>
      ${draft.resumePdfFilename ? `<label style="display:flex;align-items:center;gap:6px;color:#cbd5e1;margin-top:6px;"><input type="checkbox" class="attach-pdf" checked /> Attach ${escapeHtml(draft.resumePdfFilename)}</label>` : ''}
      <div class="row" style="margin-top:8px;margin-bottom:0;">
        <button class="action green create-draft-btn">${draft.gmailDraftId ? 'Recreate Gmail Draft' : 'Create Gmail Draft'}</button>
        <button class="action secondary open-gmail-btn">Open Gmail Compose ↗</button>
      </div>
    `;

    card.querySelector('.create-draft-btn').addEventListener('click', async (e) => {
      const btn = e.target;
      btn.disabled = true;
      const updatedDraft = {
        ...draft,
        subject: card.querySelector('.draft-subject').value,
        email_body: card.querySelector('.draft-body').value
      };
      const attachPdf = Boolean(card.querySelector('.attach-pdf')?.checked);

      liStatusEl.textContent = 'Creating Gmail Draft via Gmail API...';
      const res = await chrome.runtime.sendMessage({
        action: 'CREATE_GMAIL_DRAFT',
        draft: updatedDraft,
        attachPdf
      });
      btn.disabled = false;
      if (res?.ok) {
        liStatusEl.textContent = `Gmail Draft created (ID: ${res.draftId}). Open Gmail Drafts to review & send.`;
        await renderDrafts();
      } else {
        liStatusEl.textContent = res?.error || 'Failed to create Gmail draft.';
      }
    });

    card.querySelector('.open-gmail-btn').addEventListener('click', () => {
      const subj = encodeURIComponent(card.querySelector('.draft-subject').value);
      const body = encodeURIComponent(card.querySelector('.draft-body').value);
      const to = encodeURIComponent(draft.recipient_email);
      const gmailUrl = `https://mail.google.com/mail/?view=cm&fs=1&to=${to}&su=${subj}&body=${body}`;
      chrome.tabs.create({ url: gmailUrl });
    });

    draftListEl.appendChild(card);
  }
}

scanFeedBtn.addEventListener('click', async () => {
  scanFeedBtn.disabled = true;
  try {
    const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
    if (!tab?.url?.includes('linkedin.com')) {
      liStatusEl.textContent = 'Open LinkedIn (linkedin.com/feed) first, then click Scan Visible LinkedIn Feed.';
      return;
    }
    await chrome.scripting.executeScript({ target: { tabId: tab.id }, files: ['linkedin-feed.js'] });
    const res = await chrome.tabs.sendMessage(tab.id, { action: 'SCAN_VISIBLE_LINKEDIN_POSTS' });
    liStatusEl.textContent = `Scanned visible LinkedIn posts (queued ${res?.queued || 0} new post(s) with emails). Drafting...`;
    setTimeout(renderDrafts, 1400);
  } catch (err) {
    liStatusEl.textContent = `Scan failed: ${err.message}. Reload the LinkedIn tab after loading/updating the extension.`;
  } finally {
    scanFeedBtn.disabled = false;
  }
});

clearDraftsBtn.addEventListener('click', async () => {
  await chrome.storage.local.set({ pendingDrafts: [], seenPostUrns: [] });
  await chrome.action.setBadgeText({ text: '' });
  await renderDrafts();
  liStatusEl.textContent = 'Cleared captured drafts and deduplication cache.';
});

// --- Tab 3: Settings ---
async function loadSettings() {
  const s = await chrome.storage.local.get({
    passiveLinkedInScan: true,
    backendUrl: DEFAULT_API,
    geminiApiKey: '',
    authEmail: '',
    authToken: ''
  });
  passiveScanToggle.checked = Boolean(s.passiveLinkedInScan);
  backendUrlInput.value = s.backendUrl || DEFAULT_API;
  geminiKeyInput.value = s.geminiApiKey || '';
  extAuthStatusEl.textContent = s.authToken ? `Signed in as ${s.authEmail}` : 'Not signed in yet.';
}

extLoginBtn.addEventListener('click', async () => {
  extLoginBtn.disabled = true;
  try {
    const backendUrl = backendUrlInput.value.trim() || DEFAULT_API;
    const resp = await fetch(`${backendUrl}/auth/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        email: loginEmailInput.value.trim(),
        password: loginPassInput.value
      })
    });
    const data = await resp.json();
    if (!resp.ok) throw new Error(data.error || `HTTP ${resp.status}`);
    await chrome.storage.local.set({
      authToken: data.token,
      authEmail: data.user.email,
      backendUrl
    });
    extAuthStatusEl.textContent = `Signed in as ${data.user.email}`;
    loginPassInput.value = '';
  } catch (err) {
    extAuthStatusEl.textContent = `Sign in failed: ${err.message}`;
  } finally {
    extLoginBtn.disabled = false;
  }
});

saveSettingsBtn.addEventListener('click', async () => {
  await chrome.storage.local.set({
    passiveLinkedInScan: passiveScanToggle.checked,
    backendUrl: backendUrlInput.value.trim() || DEFAULT_API,
    geminiApiKey: geminiKeyInput.value.trim()
  });
  settingsStatusEl.textContent = 'Settings saved.';
});

function escapeHtml(str) {
  return String(str || '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

loadSettings();
renderDrafts();
