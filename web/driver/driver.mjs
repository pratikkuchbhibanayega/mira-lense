// Mira Lens for the web: the hands. One page at a phone size, read into elements and acted on by index.
// The brain is the same Java core the Android build uses; this only replaces the accessibility service.
import { chromium } from 'playwright-core';
import http from 'node:http';

const PORT = Number(process.env.MIRA_DRIVER_PORT || 7777);
const CHROME = process.env.MIRA_CHROME || '/usr/bin/google-chrome';

let browser = null, context = null, page = null, startUrl = '';

const COLLECT = () => {
  const mainEl = document.querySelector('main,[role=main],article');
  const regionOf = (el) => {
    if (el.closest('nav,header,aside,[role=navigation],[role=banner],[role=complementary]')) return 'nav';
    if (el.closest('footer,[role=contentinfo]')) return 'footer';
    // Outside the page's own content region and not chrome: a sidebar, a banner, a promo. Counted as chrome,
    // so a page's nav and promos do not fill the checklist of every screen.
    if (mainEl && !mainEl.contains(el)) return 'nav';
    return 'content';
  };
  const nodes = [];
  const seen = new Set();
  const out = [];
  // What a person cannot see is not on the screen: parked panels, closed drawers and aria-hidden copies of the
  // same UI were being collected, and every one of them looked like a screen of its own.
  const hiddenByAncestor = (el) => {
    for (let e = el; e && e !== document.documentElement; e = e.parentElement) {
      const st = getComputedStyle(e);
      if (st.display === 'none' || st.visibility === 'hidden' || Number(st.opacity) === 0) return true;
      if (e.hasAttribute('hidden') || e.hasAttribute('inert') || e.getAttribute('aria-hidden') === 'true') return true;
      const ar = e.getBoundingClientRect();
      if (ar.width === 0 && ar.height === 0) return true;
      if (ar.right < -200 || ar.bottom < -200 || ar.left > innerWidth + 200) return true;
    }
    return false;
  };
  const push = (el, kind) => {
    if (seen.has(el)) return;
    if (hiddenByAncestor(el)) return;
    const r = el.getBoundingClientRect();
    if (r.width < 2 || r.height < 2) return;
    const st = getComputedStyle(el);
    if (st.visibility === 'hidden' || st.display === 'none' || Number(st.opacity) === 0) return;
    // The whole DOM counts, not just the viewport: a page does not become a different page because it
    // scrolled, and an element below the fold is still on the page. Scrolling is for making lazy content
    // exist, not for discovering what is already there.
    seen.add(el);
    const tag = el.tagName.toLowerCase();
    const role = (el.getAttribute('role') || '').toLowerCase();
    const type = (el.getAttribute('type') || '').toLowerCase();
    let text = '', desc = el.getAttribute('aria-label') || el.getAttribute('title') || '';
    let hint = el.getAttribute('placeholder') || '';
    let clickable = kind === 'act', editable = false, checkable = false, checked = false;
    const enabled = !el.disabled;
    text = ((kind === 'act' ? (el.innerText || el.value || '') : el.innerText) || '')
      .trim().replace(/\s+/g, ' ').slice(0, 200);
    if (tag === 'input' || tag === 'textarea') {
      editable = !(type === 'checkbox' || type === 'radio' || type === 'submit' || type === 'button');
      clickable = true;
      if (type === 'checkbox' || type === 'radio') { checkable = true; checked = !!el.checked; }
      if (type === 'password') hint = hint || 'password';
      const ac = (el.getAttribute('autocomplete') || '').toLowerCase();
      const nameish = (hint + ' ' + desc + ' ' + (el.name || '') + ' ' + (el.id || '')).toLowerCase();
      if (ac === 'one-time-code' || /otp|one[- ]time|verification code|6[- ]digit|passcode/.test(nameish)) {
        hint = hint || 'one-time code';
      }
      if (/password|passcode/.test(nameish) && !hint) hint = 'password';
    }
    if (tag === 'select') { clickable = true; editable = false; }
    if (role === 'checkbox' || role === 'switch') { checkable = true; checked = el.getAttribute('aria-checked') === 'true'; }
    if (role === 'textbox' || role === 'combobox') editable = true;
    // A control with no name at all is not something a person (or a model) can choose deliberately: an
    // unnamed icon button would only ever be "the thing with no label". Skip it rather than pad the checklist.
    if (kind === 'act' && text.length === 0 && desc.length === 0 && hint.length === 0) return;
    const cls = kind === 'text' ? 'text'
      : tag + (role ? ' role-' + role : '') + (type ? ' type-' + type : '');
    const id = (el.id ? '#' + el.id : '') + (el.getAttribute('name') ? '@' + el.getAttribute('name') : '');
    nodes.push(el);
    out.push({ index: out.length, region: regionOf(el), cls, id, text,
      desc: desc.slice(0, 120), hint: hint.slice(0, 120),
      l: Math.round(r.left), t: Math.round(r.top), r: Math.round(r.right), b: Math.round(r.bottom),
      clickable, editable, scrollable: false, checkable, checked, enabled, visible: true });
  };
  const ACT = 'a,button,input,select,textarea,summary,[role=button],[role=link],[role=tab],' +
    '[role=switch],[role=checkbox],[role=menuitem],[role=radio],[onclick],[tabindex]';
  let acts = 0;
  for (const el of document.querySelectorAll(ACT)) { if (acts++ > 160) break; push(el, 'act'); }
  const TEXT = 'h1,h2,h3,h4,h5,h6,p,li,label,span,div,strong,em,td,th,dt,dd,blockquote';
  let texts = 0;
  for (const el of document.querySelectorAll(TEXT)) {
    if (texts > 160) break;
    if (el.closest('a,button,[role=button],[role=link],select,textarea')) continue;
    let childText = false;
    for (const c of el.children) { if ((c.innerText || '').trim().length) { childText = true; break; } }
    if (childText) continue;
    const t = (el.innerText || '').trim();
    if (t.length === 0 || t.length > 300) continue;
    if (t.length < 1) continue;
    texts++;
    push(el, 'text');
  }
  // Reading order, top to bottom: the checklist cap keeps the first 30, and those must be the ones a person
  // would meet first, not whatever order the DOM happened to store them in.
  const pairs = out.map((e, i) => ({ e, n: nodes[i] }));
  pairs.sort((a, b) => (a.e.t - b.e.t) || (a.e.l - b.e.l));
  window.__miraNodes = pairs.map((p) => p.n);
  return pairs.map((p, i) => Object.assign({}, p.e, { index: i }));
};

async function settle(ms = 600) {
  try { await page.waitForLoadState('domcontentloaded', { timeout: 5000 }); } catch (e) {}
  await page.waitForTimeout(ms);
}

function readBody(req) {
  return new Promise((resolve) => {
    let b = '';
    req.on('data', (c) => { b += c; });
    req.on('end', () => {
      try { resolve(b ? JSON.parse(b) : {}); } catch (e) { resolve({}); }
    });
  });
}

function send(res, code, obj, type = 'application/json') {
  const body = type === 'application/json' ? Buffer.from(JSON.stringify(obj)) : obj;
  res.writeHead(code, { 'content-type': type, 'content-length': body.length });
  res.end(body);
}

/** A dialog or sheet covering the page: it is its own screen, and it gets its own name. */
const OVERLAY = () => {
  const cands = document.querySelectorAll(
    '[role=dialog],[aria-modal=true],dialog[open],[class*=modal],[class*=drawer],[class*=sheet],[class*=overlay],[class*=popover]');
  for (const el of cands) {
    const r = el.getBoundingClientRect();
    if (r.width < 140 || r.height < 90) continue;
    const st = getComputedStyle(el);
    if (st.display === 'none' || st.visibility === 'hidden' || Number(st.opacity) < 0.2) continue;
    if (r.bottom < 0 || r.top > innerHeight) continue;
    let label = (el.getAttribute('aria-label') || '').trim();
    if (!label) {
      const h = el.querySelector('h1,h2,h3,[role=heading]');
      if (h) label = (h.innerText || '').trim();
    }
    if (!label) {
      const i = el.querySelector('input,textarea');
      if (i) label = (i.getAttribute('placeholder') || i.getAttribute('aria-label') || '').trim();
    }
    if (!label) {
      const b = el.querySelector('button');
      if (b) label = (b.innerText || '').trim();
    }
    label = label.replace(/\s+/g, ' ').slice(0, 40);
    return label.length() > 0 ? label : 'dialog';
  }
  // A sheet does not have to call itself a dialog: a fixed panel over a good part of the screen with a field
  // or a couple of buttons in it is a screen of its own too.
  const panel = document.querySelectorAll('div,section,aside,form');
  let seen = 0;
  for (const el of panel) {
    if (seen++ > 400) break;
    const st = getComputedStyle(el);
    if (st.position !== 'fixed' && st.position !== 'sticky') continue;
    if (st.display === 'none' || st.visibility === 'hidden' || Number(st.opacity) < 0.2) continue;
    const r = el.getBoundingClientRect();
    if (r.width < 200 || r.height < 150) continue;
    if (r.width * r.height < innerWidth * innerHeight * 0.2) continue;
    if (r.top > innerHeight || r.bottom < 0) continue;
    const field = el.querySelector('input,textarea');
    if (!field && el.querySelectorAll('button,a').length < 2) continue;
    let label = (el.getAttribute('aria-label') || '').trim();
    if (!label && field) label = (field.getAttribute('placeholder') || field.getAttribute('aria-label') || '').trim();
    if (!label) {
      const h = el.querySelector('h1,h2,h3,[role=heading]');
      if (h) label = (h.innerText || '').trim();
    }
    if (!label) {
      const b = el.querySelector('button');
      if (b) label = (b.innerText || '').trim();
    }
    label = label.replace(/\s+/g, ' ').slice(0, 40);
    return label.length() > 0 ? label : 'panel';
  }
  return '';
};

async function observe() {
  // A single-page app can answer before its main region exists; without it the whole page looks like content.
  const hasMain = await page.evaluate(() => !!document.querySelector('main,[role=main],article')).catch(() => true);
  if (!hasMain) await page.waitForTimeout(600);
  const els = await page.evaluate(COLLECT);
  const heading = await page.evaluate(() => {
    const h = document.querySelector('h1');
    return h ? (h.innerText || '').trim().replace(/\s+/g, ' ').slice(0, 60) : '';
  }).catch(() => '');
  const overlay = await page.evaluate(OVERLAY).catch(() => '');
  return { url: page.url(), title: await page.title(), heading, overlay, screen: page.url(),
    width: page.viewportSize().width, height: page.viewportSize().height, els };
}

const server = http.createServer(async (req, res) => {
  try {
    if (req.method === 'POST' && req.url === '/open') {
      const b = await readBody(req);
      if (browser) { try { await browser.close(); } catch (e) {} }
      browser = await chromium.launch({ executablePath: CHROME, args: ['--no-sandbox', '--disable-dev-shm-usage'] });
      context = await browser.newContext({
        viewport: { width: b.width || 390, height: b.height || 844 },
        deviceScaleFactor: 2, isMobile: true, hasTouch: true,
        userAgent: 'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) ' +
          'Chrome/124.0.0.0 Mobile Safari/537.36'
      });
      page = await context.newPage();
      startUrl = b.url || 'about:blank';
      try { await page.goto(startUrl, { waitUntil: 'domcontentloaded', timeout: 45000 }); } catch (e) {
        return send(res, 200, { ok: false, error: String(e).slice(0, 300), url: startUrl });
      }
      await settle(700);
      return send(res, 200, { ok: true, ...(await observe()) });
    }
    if (req.method === 'POST' && req.url === '/observe') {
      if (!page) return send(res, 200, { ok: false, error: 'no page' });
      await settle(180);
      return send(res, 200, { ok: true, ...(await observe()) });
    }
    if (req.method === 'POST' && req.url === '/act') {
      const b = await readBody(req);
      if (!page) return send(res, 200, { ok: false });
      const kind = b.kind || 'tap';
      if (kind === 'scroll') {
        await page.evaluate(() => window.scrollBy(0, Math.round(innerHeight * 0.85)));
        await settle(220);
        return send(res, 200, { ok: true });
      }
      if (kind === 'top') {
        await page.evaluate(() => window.scrollTo(0, 0));
        await settle(250);
        return send(res, 200, { ok: true });
      }
      if (kind === 'back') {
        let ok = true;
        await page.goBack({ timeout: 15000 }).catch(() => { ok = false; });
        await settle(500);
        return send(res, 200, { ok });
      }
      const idx = Number(b.index);
      if (kind === 'type') {
        const ok = await page.evaluate(({ idx, text }) => {
          const el = (window.__miraNodes || [])[idx];
          if (!el) return false;
          el.scrollIntoView({ block: 'center' });
          el.focus();
          const proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
          const setter = Object.getOwnPropertyDescriptor(proto, 'value');
          if (setter && setter.set) setter.set.call(el, text); else el.value = text;
          el.dispatchEvent(new Event('input', { bubbles: true }));
          el.dispatchEvent(new Event('change', { bubbles: true }));
          return true;
        }, { idx, text: b.text || '' });
        await settle(500);
        return send(res, 200, { ok });
      }
      const ok = await page.evaluate((idx) => {
        const el = (window.__miraNodes || [])[idx];
        if (!el) return false;
        el.scrollIntoView({ block: 'center' });
        el.click();
        return true;
      }, idx).catch(() => false);
      await settle(450);
      return send(res, 200, { ok });
    }
    if (req.method === 'GET' && req.url === '/shot') {
      if (!page) return send(res, 404, 'no page', 'text/plain');
      const png = await page.screenshot({ type: 'png' });
      return send(res, 200, png, 'image/png');
    }
    if (req.method === 'POST' && req.url === '/close') {
      if (browser) { try { await browser.close(); } catch (e) {} }
      browser = null; page = null;
      return send(res, 200, { ok: true });
    }
    if (req.method === 'GET' && req.url === '/health') {
      return send(res, 200, { ok: true, page: page ? page.url() : '' });
    }
    return send(res, 404, { ok: false });
  } catch (e) {
    return send(res, 200, { ok: false, error: String(e).slice(0, 300) });
  }
});

server.listen(PORT, () => console.log('mira driver on ' + PORT));
