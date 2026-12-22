import { chromium } from 'playwright';
import fs from 'node:fs';
import path from 'node:path';

function parseArgs(argv) {
  const args = {};
  for (let i = 2; i < argv.length; i++) {
    if (argv[i].startsWith('--')) {
      const key = argv[i].slice(2);
      args[key] = argv[i + 1] && !argv[i + 1].startsWith('--') ? argv[++i] : 'true';
    }
  }
  return args;
}

function validatePortalDomain(portal, url) {
  const host = new URL(url).hostname.toLowerCase();
  const rules = {
    NAUKRI: (h) => h.includes('naukri.'),
    LINKEDIN: (h) => h.includes('linkedin.com'),
    FOUNDIT: (h) => h.includes('foundit.'),
    INDEED: (h) => h.includes('indeed.'),
    PUBLIC_FEED: () => true,
  };
  const check = rules[(portal || '').toUpperCase()];
  if (check && !check(host)) {
    throw new Error(`Portal isolation check failed: URL host "${host}" does not match portal "${portal}"`);
  }
}

async function tryFill(locator, value) {
  if (!value) return false;
  try {
    const count = await locator.count();
    if (count > 0 && (await locator.first().isVisible())) {
      const existing = await locator.first().inputValue().catch(() => '');
      if (!existing) {
        await locator.first().fill(value);
        return true;
      }
    }
  } catch {
    // ignore element interaction failures
  }
  return false;
}

async function hasSecurityGate(page) {
  const bodyText = (await page.locator('body').innerText().catch(() => '')).toLowerCase();
  const currentUrl = page.url().toLowerCase();

  if (
    currentUrl.includes('/login') ||
    currentUrl.includes('/signin') ||
    currentUrl.includes('authwall') ||
    bodyText.includes('sign in to apply') ||
    bodyText.includes('join now to apply')
  ) {
    return { blocked: true, reason: 'LOGIN_WALL' };
  }

  if (
    bodyText.includes('verify you are human') ||
    bodyText.includes('performing security verification') ||
    bodyText.includes('checking your browser') ||
    (await page.locator('iframe[src*="captcha"], iframe[src*="turnstile"], iframe[src*="recaptcha"]').count()) > 0
  ) {
    return { blocked: true, reason: 'ANTI_BOT_GATE' };
  }

  return { blocked: false, reason: null };
}

async function findFormRoot(page) {
  const ghIframe = page.frameLocator('iframe[id*="grnhse"], iframe[src*="greenhouse"], iframe[title*="Greenhouse"]');
  const hasIframeFile = (await ghIframe.locator('input[type="file"]').count().catch(() => 0)) > 0;
  if (hasIframeFile) {
    return { root: ghIframe, isIframe: true };
  }
  return { root: page, isIframe: false };
}

async function prefillForm(root, opts) {
  const prefilledFields = [];
  let resumeAttached = false;

  const hasFileOrName =
    (await root.locator('input[type="file"], input[name*="first_name" i], input[name*="name" i]').count().catch(() => 0)) > 0;
  if (!hasFileOrName) {
    return { prefilledFields, resumeAttached };
  }

  const fullName = (opts.name || '').trim();
  const [firstName, ...rest] = fullName.split(/\s+/);
  const lastName = rest.join(' ');

  if (await tryFill(root.locator('input[name*="first_name" i], input[id*="first_name" i], input[autocomplete="given-name"]'), firstName)) {
    prefilledFields.push('first_name');
  }
  if (await tryFill(root.locator('input[name*="last_name" i], input[id*="last_name" i], input[autocomplete="family-name"]'), lastName)) {
    prefilledFields.push('last_name');
  }
  if (await tryFill(root.locator('input[name="name" i], input[placeholder*="full name" i], input[autocomplete="name"]'), fullName)) {
    prefilledFields.push('full_name');
  }
  if (await tryFill(root.locator('input[type="email"], input[name*="email" i], input[id*="email" i]'), opts.email)) {
    prefilledFields.push('email');
  }
  if (await tryFill(root.locator('input[type="tel"], input[name*="phone" i], input[id*="phone" i]'), opts.phone)) {
    prefilledFields.push('phone');
  }

  if (opts.coverFile && fs.existsSync(opts.coverFile)) {
    const coverText = fs.readFileSync(opts.coverFile, 'utf8');
    if (await tryFill(root.locator('textarea[name*="cover" i], textarea[id*="cover" i], textarea[placeholder*="cover" i]'), coverText)) {
      prefilledFields.push('cover_letter');
    }
  }

  if (opts.resumePdf && fs.existsSync(opts.resumePdf)) {
    const fileInput = root.locator('input[type="file"]').first();
    if ((await fileInput.count().catch(() => 0)) > 0) {
      try {
        await fileInput.setInputFiles(opts.resumePdf);
        resumeAttached = true;
      } catch {
        // ignore if file input is restricted
      }
    }
  }

  return { prefilledFields, resumeAttached };
}

async function inspectAndPrefill(page, opts) {
  const gate = await hasSecurityGate(page);
  if (gate.blocked) {
    console.log(`[ApplyPilot Safe Assist] ${gate.reason} detected — stopping automation. Review manually.`);
    return {
      url: page.url(),
      loginWallDetected: gate.reason === 'LOGIN_WALL',
      antiBotDetected: gate.reason === 'ANTI_BOT_GATE',
      prefilledFields: [],
      resumeAttached: false,
    };
  }

  // If no application form is visible yet on a public ATS page, click "Apply for this role" / "Apply now" once
  let { root } = await findFormRoot(page);
  const formAlreadyPresent = (await root.locator('input[type="file"]').count().catch(() => 0)) > 0;

  if (!formAlreadyPresent && (opts.portal || '').toUpperCase() === 'PUBLIC_FEED') {
    const applyBtn = page
      .locator('a:has-text("Apply for this role"), a:has-text("Apply for this job"), button:has-text("Apply for this role"), button:has-text("Apply for this job"), a:has-text("Apply now"), button:has-text("Apply now")')
      .first();
    if ((await applyBtn.count()) > 0 && (await applyBtn.isVisible().catch(() => false))) {
      console.log('[ApplyPilot Safe Assist] Navigating to application form via Apply button...');
      await Promise.all([
        page.waitForLoadState('domcontentloaded').catch(() => {}),
        applyBtn.click().catch(() => {}),
      ]);
      await page.waitForTimeout(2000);
    }
  }

  const gateAfter = await hasSecurityGate(page);
  if (gateAfter.blocked) {
    console.log(`[ApplyPilot Safe Assist] ${gateAfter.reason} detected on form page — stopping automation.`);
    return {
      url: page.url(),
      loginWallDetected: gateAfter.reason === 'LOGIN_WALL',
      antiBotDetected: gateAfter.reason === 'ANTI_BOT_GATE',
      prefilledFields: [],
      resumeAttached: false,
    };
  }

  ({ root } = await findFormRoot(page));
  const filled = await prefillForm(root, opts);

  return {
    url: page.url(),
    loginWallDetected: false,
    antiBotDetected: false,
    prefilledFields: filled.prefilledFields,
    resumeAttached: filled.resumeAttached,
  };
}

async function main() {
  const args = parseArgs(process.argv);
  const { url, portal = 'PUBLIC_FEED' } = args;

  if (!url) {
    console.error('Usage: node assist-apply.mjs --url <job-url> --portal <PORTAL> [--resumePdf <path>]');
    process.exit(1);
  }

  validatePortalDomain(portal, url);

  const profileDir = path.resolve(process.cwd(), '.pw-profiles', portal.toLowerCase());
  console.log(`[ApplyPilot Safe Assist] Portal: ${portal}`);
  console.log(`[ApplyPilot Safe Assist] Target URL: ${url}`);
  console.log(`[ApplyPilot Safe Assist] Isolated Chrome profile: ${profileDir}`);

  let browserToClose = null;
  let context;
  try {
    context = await chromium.launchPersistentContext(profileDir, {
      channel: 'chrome',
      headless: false,
      viewport: { width: 1360, height: 900 },
    });
  } catch (err) {
    console.warn(`[ApplyPilot Safe Assist] Persistent profile busy (${err.message.split('\n')[0]}). Launching fresh isolated window...`);
    browserToClose = await chromium.launch({
      channel: 'chrome',
      headless: false,
    });
    context = await browserToClose.newContext({
      viewport: { width: 1360, height: 900 },
    });
  }

  const page = context.pages()[0] || (await context.newPage());
  await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 30000 });
  await page.waitForTimeout(1500);

  const report = await inspectAndPrefill(page, args);
  console.log('[ApplyPilot Safe Assist] Prefill report:', JSON.stringify(report, null, 2));
  console.log('[ApplyPilot Safe Assist] Browser left open for your review. NEVER auto-submits.');

  await new Promise((resolve) => {
    context.on('close', resolve);
    if (browserToClose) browserToClose.on('disconnected', resolve);
  });
}

main().catch((err) => {
  console.error('[ApplyPilot Safe Assist] Error:', err.message);
  process.exit(1);
});
