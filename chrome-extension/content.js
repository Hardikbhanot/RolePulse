(() => {
  if (window.__applyPilotExtInstalled) return;
  window.__applyPilotExtInstalled = true;

  function collectDocs(rootDoc) {
    const docs = [rootDoc];
    const iframes = rootDoc.querySelectorAll('iframe');
    for (const frame of iframes) {
      try {
        if (frame.contentDocument) {
          docs.push(frame.contentDocument);
        }
      } catch {
        // Cross-origin iframe cannot be read directly
      }
    }
    return docs;
  }

  function isVisible(el) {
    if (!el || el.disabled) return false;
    const style = window.getComputedStyle(el);
    if (style.display === 'none' || style.visibility === 'hidden' || style.opacity === '0') {
      return false;
    }
    const rect = el.getBoundingClientRect();
    return rect.width > 0 && rect.height > 0;
  }

  function resolveLabel(doc, el) {
    if (el.id) {
      const explicit = doc.querySelector(`label[for="${CSS.escape(el.id)}"]`);
      if (explicit && explicit.innerText.trim()) return explicit.innerText.trim();
    }
    const parentLabel = el.closest('label');
    if (parentLabel && parentLabel.innerText.trim()) {
      return parentLabel.innerText.trim().replace(/\s+/g, ' ');
    }
    const aria = el.getAttribute('aria-label');
    if (aria && aria.trim()) return aria.trim();

    const labelledBy = el.getAttribute('aria-labelledby');
    if (labelledBy) {
      const ref = doc.getElementById(labelledBy);
      if (ref && ref.innerText.trim()) return ref.innerText.trim();
    }

    const container = el.closest('div, fieldset, li, tr, section');
    if (container) {
      const lbl = container.querySelector('label, legend, span, p');
      if (lbl && lbl !== el && lbl.innerText.trim().length > 1 && lbl.innerText.trim().length < 180) {
        return lbl.innerText.trim().replace(/\s+/g, ' ');
      }
    }
    return '';
  }

  function scanFields() {
    const docs = collectDocs(document);
    const fields = [];
    let counter = 1;

    for (const doc of docs) {
      const elements = doc.querySelectorAll('input, textarea, select');
      for (const el of elements) {
        const tag = el.tagName.toLowerCase();
        const type = (el.getAttribute('type') || (tag === 'textarea' ? 'textarea' : tag)).toLowerCase();
        if (['hidden', 'submit', 'button', 'reset', 'image', 'password'].includes(type)) continue;
        if (!isVisible(el)) continue;

        const fieldId = `apf-${counter++}`;
        el.setAttribute('data-applypilot-id', fieldId);

        let options = [];
        if (tag === 'select') {
          options = Array.from(el.options)
            .map((o) => o.text.trim())
            .filter((t) => t.length > 0)
            .slice(0, 40);
        }

        fields.push({
          fieldId,
          tagName: tag,
          inputType: type,
          name: el.getAttribute('name') || el.getAttribute('id') || '',
          label: resolveLabel(doc, el),
          placeholder: el.getAttribute('placeholder') || '',
          required: Boolean(el.required || el.getAttribute('aria-required') === 'true'),
          options,
        });
      }
    }

    return {
      pageUrl: window.location.href,
      pageTitle: document.title,
      fields,
    };
  }

  function setNativeValue(el, value) {
    const tag = el.tagName.toLowerCase();
    const proto =
      tag === 'textarea'
        ? HTMLTextAreaElement.prototype
        : tag === 'select'
        ? HTMLSelectElement.prototype
        : HTMLInputElement.prototype;
    const descriptor = Object.getOwnPropertyDescriptor(proto, 'value');
    if (descriptor && descriptor.set) {
      descriptor.set.call(el, value);
    } else {
      el.value = value;
    }
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
  }

  function applyPlan(planFields) {
    const docs = collectDocs(document);
    let filledCount = 0;

    for (const item of planFields) {
      let target = null;
      for (const doc of docs) {
        target = doc.querySelector(`[data-applypilot-id="${CSS.escape(item.fieldId)}"]`);
        if (target) break;
      }
      if (!target) continue;

      if ((item.status === 'FILLED_PROFILE' || item.status === 'FILLED_AI') && item.value) {
        if (target.tagName.toLowerCase() === 'select') {
          const matchOpt = Array.from(target.options).find(
            (o) =>
              o.text.trim().toLowerCase() === item.value.trim().toLowerCase() ||
              o.text.trim().toLowerCase().includes(item.value.trim().toLowerCase())
          );
          if (matchOpt) {
            setNativeValue(target, matchOpt.value);
            target.style.outline = '2px solid #10b981';
            filledCount++;
          }
        } else if ((target.getAttribute('type') || '').toLowerCase() !== 'file') {
          setNativeValue(target, item.value);
          target.style.outline = '2px solid #10b981';
          filledCount++;
        }
      } else if (item.status === 'NEEDS_USER_INPUT' || item.status === 'FILE_MANUAL_PDF') {
        target.style.outline = '2px dashed #f59e0b';
      }
    }

    return { filledCount };
  }

  chrome.runtime.onMessage.addListener((msg, _sender, sendResponse) => {
    if (msg.action === 'SCAN_FIELDS') {
      sendResponse(scanFields());
    } else if (msg.action === 'APPLY_PLAN') {
      sendResponse(applyPlan(msg.fields || []));
    }
  });
})();
