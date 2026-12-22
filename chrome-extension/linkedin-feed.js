(() => {
  if (window.__applyPilotLinkedInFeedObserver) return;
  window.__applyPilotLinkedInFeedObserver = true;

  const EMAIL_REGEX = /[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}/;
  const HIRING_TERMS = [
    'hiring', 'role', 'apply', 'resume', 'resumes', 'cv', 'engineer',
    'developer', 'opening', 'openings', 'internship', 'vacancy', 'looking for',
    'fresher', 'freshers', 'share your', 'careers', 'opportunity'
  ];

  const sessionSeen = new Set();

  function isHiringCandidate(text) {
    if (!text || !EMAIL_REGEX.test(text)) return false;
    const low = text.toLowerCase();
    return HIRING_TERMS.some((term) => low.includes(term));
  }

  function hashString(str) {
    let h = 0;
    for (let i = 0; i < str.length; i++) {
      h = ((h << 5) - h + str.charCodeAt(i)) | 0;
    }
    return 'li-hash-' + Math.abs(h).toString(16);
  }

  function collectCandidateContainers(root) {
    const found = new Set();
    const selectors = [
      '[data-urn^="urn:li:activity"]',
      '[data-urn^="urn:li:ugcPost"]',
      '[data-chameleon-result-urn]',
      '[data-entity-urn*="activity"]',
      'div.feed-shared-update-v2',
      'li.reusable-search__result-container',
      'main [role="listitem"]'
    ];
    for (const sel of selectors) {
      root.querySelectorAll(sel).forEach((el) => found.add(el));
    }

    // Universal fallback: find mailto links inside <main> and walk up to the enclosing post card
    const mainRoot = root.querySelector('main') || root.body || root;
    mainRoot.querySelectorAll('a[href^="mailto:"]').forEach((a) => {
      const container =
        a.closest('[data-urn], [data-chameleon-result-urn], .feed-shared-update-v2, .reusable-search__result-container, [role="listitem"], article') ||
        findReasonablePostAncestor(a);
      if (container) found.add(container);
    });

    // If still sparse on LinkedIn Search SDUI DOM, walk text blocks containing '@'
    const walker = document.createTreeWalker(mainRoot, NodeFilter.SHOW_TEXT);
    let node;
    while ((node = walker.nextNode())) {
      if (node.nodeValue && EMAIL_REGEX.test(node.nodeValue) && node.parentElement) {
        const container =
          node.parentElement.closest('[data-urn], [data-chameleon-result-urn], .feed-shared-update-v2, .reusable-search__result-container, [role="listitem"], article') ||
          findReasonablePostAncestor(node.parentElement);
        if (container) found.add(container);
      }
    }

    return Array.from(found);
  }

  function findReasonablePostAncestor(el) {
    let cur = el.parentElement;
    while (cur && cur !== document.body && cur.tagName.toLowerCase() !== 'main') {
      const txt = (cur.innerText || '').trim();
      if (txt.length >= 120 && txt.length <= 6000) {
        // Stop before grabbing the whole feed list container
        const emailMatches = txt.match(new RegExp(EMAIL_REGEX.source, 'g')) || [];
        if (emailMatches.length <= 3) {
          return cur;
        }
      }
      cur = cur.parentElement;
    }
    return null;
  }

  function extractUrnOrId(postEl, postText) {
    const direct =
      postEl.getAttribute('data-urn') ||
      postEl.getAttribute('data-chameleon-result-urn') ||
      postEl.getAttribute('data-entity-urn') ||
      postEl.getAttribute('data-id');
    if (direct) return direct;

    const childUrnEl = postEl.querySelector('[data-urn], [data-chameleon-result-urn]');
    if (childUrnEl) {
      return childUrnEl.getAttribute('data-urn') || childUrnEl.getAttribute('data-chameleon-result-urn');
    }

    const link = postEl.querySelector('a[href*="/posts/"], a[href*="/feed/update/"]');
    if (link && link.href) {
      return link.href.split('?')[0];
    }

    const emailMatch = postText.match(EMAIL_REGEX);
    return hashString((emailMatch ? emailMatch[0] : '') + '|' + postText.slice(0, 140));
  }

  function extractPostPayload(postEl) {
    const postText = (postEl.innerText || '').trim();
    if (!isHiringCandidate(postText)) return null;

    const urn = extractUrnOrId(postEl, postText);
    if (!urn || sessionSeen.has(urn)) return null;

    const authorNode = postEl.querySelector(
      '.update-components-actor__title span[aria-hidden="true"], .feed-shared-actor__name, a[href*="/in/"] span[aria-hidden="true"], a[href*="/company/"] span[aria-hidden="true"]'
    );
    const authorName = (authorNode?.innerText || 'Hiring Team').trim();

    let postUrl = window.location.href;
    const linkNode = postEl.querySelector('a[href*="/posts/"], a[href*="/feed/update/"]');
    if (linkNode && linkNode.href) {
      postUrl = linkNode.href.split('?')[0];
    } else if (urn.startsWith('urn:li:')) {
      postUrl = `https://www.linkedin.com/feed/update/${urn}`;
    }

    return { postUrn: urn, postUrl, authorName, postText: postText.slice(0, 3500) };
  }

  async function scanContainer(root) {
    const settings = await chrome.storage.local.get({
      passiveLinkedInScan: true,
      seenPostUrns: []
    });

    const seenSet = new Set(settings.seenPostUrns || []);
    const candidates = collectCandidateContainers(root);
    let queued = 0;

    for (const el of candidates) {
      const payload = extractPostPayload(el);
      if (!payload) continue;
      if (seenSet.has(payload.postUrn)) {
        sessionSeen.add(payload.postUrn);
        continue;
      }

      sessionSeen.add(payload.postUrn);
      seenSet.add(payload.postUrn);
      queued++;

      chrome.runtime.sendMessage({
        action: 'LINKEDIN_HIRING_POST_DETECTED',
        payload
      });
    }

    if (queued > 0) {
      const trimmed = Array.from(seenSet).slice(-500);
      await chrome.storage.local.set({ seenPostUrns: trimmed });
    }
    return queued;
  }

  let debounceTimer = null;
  async function scheduleScan() {
    const { passiveLinkedInScan } = await chrome.storage.local.get({ passiveLinkedInScan: true });
    if (!passiveLinkedInScan) return;
    clearTimeout(debounceTimer);
    debounceTimer = setTimeout(() => {
      scanContainer(document);
    }, 900);
  }

  function startObserver() {
    const target = document.querySelector('main') || document.body;
    if (!target) return;
    const observer = new MutationObserver(() => scheduleScan());
    observer.observe(target, { childList: true, subtree: true });
    scheduleScan();
  }

  chrome.runtime.onMessage.addListener((msg, _sender, sendResponse) => {
    if (msg.action === 'SCAN_VISIBLE_LINKEDIN_POSTS') {
      scanContainer(document)
        .then((count) => sendResponse({ queued: count }))
        .catch((err) => sendResponse({ queued: 0, error: err.message }));
      return true;
    }
  });

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', startObserver);
  } else {
    startObserver();
  }
})();
