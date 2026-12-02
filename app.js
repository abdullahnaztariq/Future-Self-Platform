'use strict';
/* Future Self Letter Platform — web port of the Java Swing app.
   Accounts and vaults live in this browser (localStorage). Letters are encrypted with
   AES-256-GCM using a PBKDF2-derived key; delivery "emails" go to the in-app outbox. */

/* ======================= helpers ======================= */
const $ = (s, r = document) => r.querySelector(s);
const $$ = (s, r = document) => Array.from(r.querySelectorAll(s));
const esc = s => String(s == null ? '' : s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
const DAY = 24 * 3600 * 1000;
const p2 = n => String(n).padStart(2, '0');
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
const MOODS = ['Reflection', 'Gratitude', 'Career', 'Milestone', 'Pep Talk', 'Year in Review'];
const GOAL_STATUSES = ['Not reviewed', 'Achieved', 'In progress', 'Dropped'];
const GOAL_COLOR = { 'Achieved': 'var(--success)', 'In progress': 'var(--info)', 'Dropped': 'var(--danger)', 'Not reviewed': 'var(--muted)' };
const CAT_LABEL = { DRAFT: 'DRAFT', SCHEDULED: 'SCHEDULED', SEALED: 'SEALED', DELIVERED: 'DELIVERED' };
const CAT_COLOR = { DRAFT: 'var(--info)', SCHEDULED: 'var(--warning)', SEALED: 'var(--accent)', DELIVERED: 'var(--success)' };
const PROMPTS = [
  'What challenge are you facing right now, and how do you hope you handled it?',
  'Describe a small ordinary moment from this week that you never want to forget.',
  'What are three things you are genuinely grateful for today?',
  'If you could give your future self one piece of honest advice, what would it be?',
  'What habit or fear do you hope you have outgrown by the time this letter arrives?'
];

const fmtDate = t => { if (!(t > 0)) return 'Unknown'; const d = new Date(t); return `${d.getDate()} ${MONTHS[d.getMonth()]} ${d.getFullYear()}`; };
const fmtDateTime = t => { if (!(t > 0)) return 'Unknown'; const d = new Date(t); return `${fmtDate(t)}, ${p2(d.getHours())}:${p2(d.getMinutes())}`; };
function countdown(ms) {
  if (ms <= 0) return 'due now';
  const m = Math.floor(ms / 60000), h = Math.floor(m / 60), d = Math.floor(h / 24);
  if (d >= 365) return `${Math.floor(d / 365)} y ${Math.floor((d % 365) / 30)} mo`;
  if (d >= 1) return `${d} d ${h % 24} h`;
  if (h >= 1) return `${h} h ${m % 60} min`;
  return `${Math.max(1, m)} min`;
}
function countdownDetailed(ms) {
  if (ms <= 0) return '0d : 00h : 00m : 00s';
  const t = Math.floor(ms / 1000);
  return `${Math.floor(t / 86400)}d : ${p2(Math.floor(t / 3600) % 24)}h : ${p2(Math.floor(t / 60) % 60)}m : ${p2(t % 60)}s`;
}
const toLocalInput = ms => { const d = new Date(ms); return `${d.getFullYear()}-${p2(d.getMonth() + 1)}-${p2(d.getDate())}T${p2(d.getHours())}:${p2(d.getMinutes())}`; };
const EMAIL_RE = /^[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}$/;
const isEmail = s => typeof s === 'string' && EMAIL_RE.test(s);
const uuid = () => (crypto.randomUUID ? crypto.randomUUID() : 'id-' + Date.now() + '-' + Math.random().toString(16).slice(2));
const download = (name, text, type) => {
  const a = document.createElement('a'); a.href = URL.createObjectURL(new Blob([text], { type }));
  a.download = name; document.body.appendChild(a); a.click(); a.remove(); setTimeout(() => URL.revokeObjectURL(a.href), 2000);
};

/* Strip anything executable from rich-text HTML before it is shown or stored. */
function sanitize(html) {
  const d = new DOMParser().parseFromString(html || '', 'text/html');
  d.querySelectorAll('script,style,iframe,object,embed,link,meta,base,form,svg,math').forEach(n => n.remove());
  d.querySelectorAll('*').forEach(n => Array.from(n.attributes).forEach(a => {
    const nm = a.name.toLowerCase();
    if (nm.startsWith('on') || ((nm === 'href' || nm === 'src' || nm === 'xlink:href' || nm === 'action') && /^\s*(javascript|vbscript):/i.test(a.value))) n.removeAttribute(a.name);
  }));
  return d.body.innerHTML;
}
function htmlToText(html) {
  const s = String(html || '').replace(/<(style|script)[\s\S]*?<\/\1>/gi, ' ').replace(/<br\s*\/?>/gi, ' ').replace(/<[^>]*>/g, ' ');
  const t = document.createElement('textarea'); t.innerHTML = s;
  return t.value.replace(/\s+/g, ' ').trim();
}

/* ======================= letter model ======================= */
const newLetter = () => ({
  id: uuid(), title: '', html: '', createdAt: Date.now(), deliverAt: 0, lockAt: 0, state: 'DRAFT',
  reminderSent: false, deliveredAt: 0, goals: [], attachments: [], reply: '', repliedAt: 0, mood: 'Reflection', pinned: false
});
const category = (l, now = Date.now()) => l.state === 'DRAFT' ? 'DRAFT' : l.state === 'DELIVERED' ? 'DELIVERED' : (now >= l.lockAt ? 'SEALED' : 'SCHEDULED');
const safeMood = l => (l.mood && l.mood.trim()) || 'Reflection';
const titleOf = l => (l.title && l.title.trim()) || '(untitled)';
const plainText = l => htmlToText(l.html);
const preview = (l, n) => { const p = plainText(l); if (!p) return 'No written body yet...'; return p.length <= n ? p : p.slice(0, n - 3).trim() + '...'; };
const wordCount = l => { const p = plainText(l); return p ? p.split(/\s+/).length : 0; };
const sortKey = l => l.state === 'DRAFT' ? l.createdAt : l.deliverAt;

/* ======================= crypto ======================= */
const enc = new TextEncoder(), dec = new TextDecoder();
const b64e = u8 => { let s = ''; for (let i = 0; i < u8.length; i += 0x8000) s += String.fromCharCode.apply(null, u8.subarray(i, i + 0x8000)); return btoa(s); };
const b64d = s => Uint8Array.from(atob(s), c => c.charCodeAt(0));
const Cx = {
  ITER: 120000,
  rand: n => crypto.getRandomValues(new Uint8Array(n)),
  async pbkdf2(pw, salt, bits) {
    const base = await crypto.subtle.importKey('raw', enc.encode(pw), 'PBKDF2', false, ['deriveBits']);
    return new Uint8Array(await crypto.subtle.deriveBits({ name: 'PBKDF2', hash: 'SHA-256', salt, iterations: Cx.ITER }, base, bits));
  },
  aesKey: raw => crypto.subtle.importKey('raw', raw, { name: 'AES-GCM' }, false, ['encrypt', 'decrypt']),
  async encrypt(key, data) { // 12-byte IV followed by ciphertext+tag
    const iv = Cx.rand(12);
    const ct = new Uint8Array(await crypto.subtle.encrypt({ name: 'AES-GCM', iv, tagLength: 128 }, key, data));
    const out = new Uint8Array(12 + ct.length); out.set(iv); out.set(ct, 12); return out;
  },
  async decrypt(key, data) {
    return new Uint8Array(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: data.subarray(0, 12), tagLength: 128 }, key, data.subarray(12)));
  },
  equal(a, b) { if (a.length !== b.length) return false; let r = 0; for (let i = 0; i < a.length; i++) r |= a[i] ^ b[i]; return r === 0; },
  strength(pw) {
    if (!pw) return 0;
    let s = 0; if (pw.length >= 6) s += 25; if (pw.length >= 10) s += 20;
    let up = false, lo = false, di = false, sy = false;
    for (const c of pw) { if (/[A-Z]/.test(c)) up = true; else if (/[a-z]/.test(c)) lo = true; else if (/[0-9]/.test(c)) di = true; else sy = true; }
    if (up) s += 15; if (lo) s += 10; if (di) s += 15; if (sy) s += 15;
    return Math.min(100, s);
  }
};

/* ======================= storage & session ======================= */
const K_USERS = 'fs.users', K_OUTBOX = 'fs.outbox', K_LAST = 'fs.lastuser', kVault = u => 'fs.vault.' + u;
const readJson = (k, d) => { try { return JSON.parse(localStorage.getItem(k) || ''); } catch (e) { return d; } };
let S = null; // { account, key, letters, uid }

async function signUp(username, pw, email, backup) {
  if (!/^[A-Za-z0-9_]{3,20}$/.test(username)) throw new Error('Username must be 3-20 letters, digits or _');
  if (pw.length < 6) throw new Error('Password must be at least 6 characters');
  if (!isEmail(email)) throw new Error('Please enter a valid email address');
  if (backup && !isEmail(backup)) throw new Error('Backup email is not valid');
  const users = readJson(K_USERS, {}), uid = username.toLowerCase();
  if (users[uid]) throw new Error('That username is taken');
  const authSalt = Cx.rand(16), keySalt = Cx.rand(16);
  const account = { username, authSalt: b64e(authSalt), keySalt: b64e(keySalt), authHash: b64e(await Cx.pbkdf2(pw, authSalt, 256)),
    email, backupEmail: backup || '', createdAt: Date.now() };
  const key = await Cx.aesKey(await Cx.pbkdf2(pw, keySalt, 256));
  S = { account, key, letters: [], uid };
  await doSave();
  return S;
}
async function logIn(username, pw) {
  const bad = new Error('Wrong username or password');
  if (!/^[A-Za-z0-9_]{3,20}$/.test(username)) throw bad;
  const uid = username.toLowerCase(), account = readJson(K_USERS, {})[uid];
  if (!account) throw bad;
  if (!Cx.equal(b64d(account.authHash), await Cx.pbkdf2(pw, b64d(account.authSalt), 256))) throw bad;
  const key = await Cx.aesKey(await Cx.pbkdf2(pw, b64d(account.keySalt), 256));
  let letters = [];
  const blob = localStorage.getItem(kVault(uid));
  if (blob) {
    try { letters = JSON.parse(dec.decode(await Cx.decrypt(key, b64d(blob)))); }
    catch (e) { throw new Error('Could not decrypt your vault.'); }
  }
  S = { account, key, letters, uid };
  return S;
}
async function doSave() {
  if (!S) return;
  const users = readJson(K_USERS, {}); users[S.uid] = S.account;
  const ct = await Cx.encrypt(S.key, enc.encode(JSON.stringify(S.letters)));
  localStorage.setItem(K_USERS, JSON.stringify(users));
  localStorage.setItem(kVault(S.uid), b64e(ct));
}
let saveChain = Promise.resolve();
function save() {
  saveChain = saveChain.then(doSave).catch(e => {
    const quota = e && (e.name === 'QuotaExceededError' || /quota/i.test(e.message || ''));
    toast(quota ? 'Browser storage is full. Remove some photos or old letters.' : 'Could not save: ' + (e.message || e), 'error');
  });
  return saveChain;
}
async function changePassword(cur, nw) {
  if (!nw || nw.length < 6) throw new Error('New password must be at least 6 characters.');
  if (!Cx.equal(b64d(S.account.authHash), await Cx.pbkdf2(cur, b64d(S.account.authSalt), 256))) throw new Error('Current password is incorrect.');
  const aS = Cx.rand(16), kS = Cx.rand(16);
  S.account.authSalt = b64e(aS); S.account.keySalt = b64e(kS);
  S.account.authHash = b64e(await Cx.pbkdf2(nw, aS, 256));
  S.key = await Cx.aesKey(await Cx.pbkdf2(nw, kS, 256));
  await save();
}

/* ======================= mailer (in-app outbox) ======================= */
const outboxAll = () => readJson(K_OUTBOX, []);
const outboxMine = () => outboxAll().filter(m => m.owner === S.uid);
function sendMail(to, subject, html) {
  if (!isEmail(to)) throw new Error('Invalid email address: ' + to);
  const box = outboxAll();
  box.unshift({ id: uuid(), ts: Date.now(), owner: S.uid, to, subject, html });
  localStorage.setItem(K_OUTBOX, JSON.stringify(box.slice(0, 300)));
  return 'saved to outbox';
}
const mailDoc = m => `<html><head><meta charset="UTF-8"></head><body style="font-family:Georgia,serif;background:#f8f5ed;padding:24px"><div style="max-width:680px;margin:0 auto;background:#fff;border:1px solid #e4dccb;border-radius:10px;padding:24px"><p style="color:#6b7280;font-size:12px;margin-top:0"><b>To:</b> ${esc(m.to)}<br><b>Subject:</b> ${esc(m.subject)}</p><hr style="border:none;border-top:1px solid #ece6d9">${m.html}</div></body></html>`;
function deliveryEmail(l) {
  let h = `<div style="font-family:Georgia,serif;max-width:640px;color:#222"><p style="text-transform:uppercase;letter-spacing:2px;font-size:11px;color:#997a3d;margin-bottom:4px">${esc(safeMood(l))}</p>`;
  h += `<h2 style="margin-top:0">A letter from your past self</h2><p style="color:#666">You wrote this on ${fmtDate(l.createdAt)}.</p><h3>${esc(titleOf(l))}</h3>${sanitize(l.html)}`;
  if (l.goals.length) h += '<h3>Goals you set</h3><ul>' + l.goals.map(g => `<li>${esc(g.text)}</li>`).join('') + '</ul>';
  if (l.attachments.length) h += `<p><i>${l.attachments.length} photo(s) are waiting for you in the app.</i></p>`;
  return h + '<hr><p style="font-size:13px;color:#555">Open <b>Future Self</b> and go to the <b>Delivered</b> section to review your goals and write a reply to your past self.</p></div>';
}
const reminderEmail = l => `<div style="font-family:Georgia,serif;color:#222"><h2>Your letter arrives soon</h2><p>Your letter <b>${esc(titleOf(l))}</b> will be delivered on <b>${fmtDateTime(l.deliverAt)}</b>.</p><p>If this address is no longer correct, open the app and update your email (or add a backup address) under <b>Account</b>.</p></div>`;
const recipients = () => { const r = [S.account.email]; if (S.account.backupEmail && S.account.backupEmail !== S.account.email) r.push(S.account.backupEmail); return r; };

function processDue() {
  const now = Date.now(), events = []; let changed = false;
  for (const l of S.letters.slice()) {
    if (l.state !== 'SCHEDULED') continue;
    try {
      if (l.deliverAt <= now) {
        let status = '';
        recipients().forEach(to => { status = sendMail(to, 'A letter from your past self: ' + titleOf(l), deliveryEmail(l)); });
        l.state = 'DELIVERED'; l.deliveredAt = Date.now(); changed = true;
        events.push(`Delivered "${titleOf(l)}" (${status}).`);
      } else if (!l.reminderSent && l.deliverAt - now <= 7 * DAY) {
        recipients().forEach(to => sendMail(to, 'Reminder: your letter arrives on ' + fmtDate(l.deliverAt), reminderEmail(l)));
        l.reminderSent = true; changed = true;
        events.push(`Reminder sent for "${titleOf(l)}" (arrives ${fmtDateTime(l.deliverAt)}).`);
      }
    } catch (e) { events.push(`Delivery of "${titleOf(l)}" failed, will retry: ${e.message}`); }
  }
  if (changed) save();
  return events;
}

/* ======================= exports ======================= */
function exportHtml(l) {
  let h = `<!DOCTYPE html><html><head><meta charset="UTF-8"><title>${esc(titleOf(l))}</title><style>body{font-family:Georgia,serif;background:#f7f4ec;color:#222;margin:40px auto;max-width:740px;line-height:1.65;padding:0 20px}.card{background:#fffdf8;border:1px solid #e2d9c5;border-radius:10px;padding:32px;box-shadow:0 8px 24px rgba(0,0,0,.06)}.meta{color:#6d6658;font-size:13px;margin-bottom:20px}.tag{display:inline-block;background:#f0e7d4;color:#6e5528;padding:3px 10px;border-radius:99px;font-size:12px}h1{margin-bottom:6px}hr{border:none;border-top:1px solid #e7dfd0;margin:24px 0}img{max-width:100%;border-radius:6px;margin:6px 0}</style></head><body><div class="card">`;
  h += `<span class="tag">${esc(safeMood(l))}</span><h1>${esc(titleOf(l))}</h1><div class="meta">Written ${fmtDateTime(l.createdAt)}${l.deliveredAt > 0 ? ' &middot; Delivered ' + fmtDateTime(l.deliveredAt) : ''}</div>${sanitize(l.html)}`;
  if (l.goals.length) h += '<hr><h3>Goals</h3><ul>' + l.goals.map(g => `<li><b>[${esc(g.status)}]</b> ${esc(g.text)}</li>`).join('') + '</ul>';
  if (l.reply && l.reply.trim()) h += `<hr><h3>Reflection Reply</h3><p>${esc(l.reply).replace(/\n/g, '<br>')}</p>`;
  if (l.attachments.length) h += '<hr><h3>Photos</h3>' + l.attachments.map(a => `<img src="${esc(a.data)}" alt="${esc(a.name)}">`).join('');
  return h + '</div></body></html>';
}
function exportText(l) {
  let t = `${titleOf(l)}\nMood: ${safeMood(l)}\nWritten: ${fmtDateTime(l.createdAt)}\n`;
  if (l.deliveredAt > 0) t += `Delivered: ${fmtDateTime(l.deliveredAt)}\n`;
  t += '--------------------------------------------------\n\n' + plainText(l) + '\n';
  if (l.goals.length) t += '\nGoals:\n' + l.goals.map(g => ` - [${g.status}] ${g.text}`).join('\n') + '\n';
  if (l.reply && l.reply.trim()) t += `\nReflection Reply:\n${l.reply}\n`;
  return t;
}
const safeFile = l => titleOf(l).replace(/[^A-Za-z0-9._-]/g, '_');

/* ======================= UI primitives ======================= */
let toastTimer = 0;
function toast(msg, kind) {
  const t = $('#toast'); t.textContent = msg; t.className = 'toast' + (kind === 'error' ? ' error' : ''); t.hidden = false;
  clearTimeout(toastTimer); toastTimer = setTimeout(() => { t.hidden = true; }, 4200);
}
function modal(html, { size = 'md', backdrop = true, onEsc } = {}) {
  const root = $('#modal-root'), ov = document.createElement('div');
  ov.className = 'overlay';
  ov.innerHTML = `<div class="modal modal-${size}" role="dialog" aria-modal="true">${html}</div>`;
  root.appendChild(ov); document.body.classList.add('no-scroll');
  const box = ov.firstElementChild;
  const api = { ov, box, close() { if (!ov.isConnected) return; ov.remove(); if (!root.children.length) document.body.classList.remove('no-scroll'); } };
  ov._esc = () => (onEsc || api.close)();
  ov.addEventListener('mousedown', e => { if (backdrop && e.target === ov) ov._esc(); });
  return api;
}
document.addEventListener('keydown', e => {
  if (e.key !== 'Escape') return;
  const last = $('#modal-root').lastElementChild; if (last && last._esc) last._esc();
});
function dialog(title, message, buttons) { // resolves with the clicked button value
  return new Promise(resolve => {
    const m = modal(`<h3>${esc(title)}</h3><div>${message.split('\n').map(p => `<p>${esc(p) || '&nbsp;'}</p>`).join('')}</div><div class="row-btns">${
      buttons.map((b, i) => `<button class="btn ${b.cls || 'btn-secondary'}" data-i="${i}">${esc(b.label)}</button>`).join('')}</div>`, { size: 'sm', onEsc: () => { m.close(); resolve(buttons[0].value); } });
    m.box.addEventListener('click', e => { const b = e.target.closest('[data-i]'); if (b) { m.close(); resolve(buttons[+b.dataset.i].value); } });
    const first = m.box.querySelector('.btn-primary,.btn-danger') || m.box.querySelector('.btn'); first && first.focus();
  });
}
const alertBox = (title, msg) => dialog(title, msg, [{ label: 'OK', value: true, cls: 'btn-primary' }]);
const confirmBox = (title, msg, ok = 'Continue', danger) => dialog(title, msg, [{ label: 'Cancel', value: false, cls: 'btn-ghost' }, { label: ok, value: true, cls: danger ? 'btn-danger' : 'btn-primary' }]);
const pill = (text, color) => `<span class="pill" style="--c:${color}">${esc(text)}</span>`;

/* ======================= login screen ======================= */
let signUpMode = false;
function setAuthMode(signup) {
  signUpMode = signup;
  $('#signup-extras').hidden = !signup;
  $('#submit-btn').textContent = signup ? 'Create Encrypted Vault' : 'Log in to Vault';
  $('#f-pass').autocomplete = signup ? 'new-password' : 'current-password';
  $('#tab-login').className = 'btn btn-sm ' + (signup ? 'btn-ghost' : 'btn-primary');
  $('#tab-signup').className = 'btn btn-sm ' + (signup ? 'btn-primary' : 'btn-ghost');
  $('#tab-login').setAttribute('aria-selected', String(!signup)); $('#tab-signup').setAttribute('aria-selected', String(signup));
  setStatus(' ');
}
function setStatus(msg, ok) { const s = $('#auth-status'); s.textContent = msg; s.className = 'status small' + (ok ? ' ok' : ''); }
function updateStrength() {
  const sc = Cx.strength($('#f-pass').value);
  const col = sc >= 75 ? 'var(--success)' : sc >= 45 ? 'var(--warning)' : 'var(--danger)';
  const label = sc === 0 ? 'Enter at least 6 characters' : sc >= 75 ? 'Strong password' : sc >= 45 ? 'Moderate password' : 'Weak password';
  const bar = $('#strength-bar'); bar.style.width = sc + '%'; bar.style.background = col;
  const l = $('#strength-label'); l.textContent = 'Password strength: ' + label; l.style.color = sc === 0 ? '' : col;
}
function initAuth() {
  $('#tab-login').onclick = () => setAuthMode(false);
  $('#tab-signup').onclick = () => setAuthMode(true);
  $('#f-pass').addEventListener('input', updateStrength);
  $('#toggle-pw').onclick = () => { const f = $('#f-pass'), hide = f.type === 'password'; f.type = hide ? 'text' : 'password'; $('#toggle-pw').textContent = hide ? 'Hide' : 'Show'; };
  $('#f-user').value = localStorage.getItem(K_LAST) || '';
  $('#auth-form').addEventListener('submit', async e => {
    e.preventDefault();
    if (!(window.crypto && crypto.subtle)) { setStatus('Encryption needs a secure (https) connection. Open the site over https.'); return; }
    const btn = $('#submit-btn'), u = $('#f-user').value.trim(), p = $('#f-pass').value;
    setStatus(signUpMode ? 'Creating encrypted vault...' : 'Unlocking vault...', true); btn.disabled = true;
    try {
      if (signUpMode) await signUp(u, p, $('#f-email').value.trim(), $('#f-backup').value.trim());
      else await logIn(u, p);
      localStorage.setItem(K_LAST, u);
      $('#f-pass').value = ''; setStatus(' ');
      enterApp();
    } catch (err) { setStatus(err.message || String(err)); }
    finally { btn.disabled = false; }
  });
  setAuthMode(false);
}

/* ======================= dashboard ======================= */
const ui = { nav: 'ALL', selectedId: null, sig: '', timers: [] };

function enterApp() {
  $('#auth').hidden = true; $('#app').hidden = false;
  $('#user-name').textContent = S.account.username; $('#user-mail').textContent = S.account.email;
  $('#avatar').textContent = S.account.username.charAt(0).toUpperCase();
  ui.nav = 'ALL'; ui.selectedId = null; ui.sig = '';
  $('#search').value = ''; $('#mood-filter').value = 'All Moods'; $('#sort').value = 'Newest First';
  $('#banner').hidden = true;
  showNav('ALL', true);
  tick();
  ui.timers.push(setInterval(tick, 20000), setInterval(clockTick, 1000));
}
function leaveApp() {
  ui.timers.forEach(clearInterval); ui.timers = [];
  $$('#modal-root .overlay').forEach(o => o.remove()); document.body.classList.remove('no-scroll');
  S = null; $('#app').hidden = true; $('#auth').hidden = false;
  $('#f-user').value = localStorage.getItem(K_LAST) || ''; $('#f-pass').value = ''; setAuthMode(false);
}
function tick() {
  if (!S) return;
  const events = processDue();
  render(false);
  if (events.length) { $('#banner-text').textContent = events.join('  •  '); $('#banner').hidden = false; }
}
function clockTick() {
  if (!S) return;
  const now = Date.now();
  $$('[data-live]').forEach(el => { el.textContent = countdownDetailed(+el.dataset.live - now); });
  $$('[data-short]').forEach(el => { el.textContent = countdown(+el.dataset.short - now); });
  render(false);
}
function showNav(nav, force) {
  ui.nav = nav;
  $$('.nav-btn').forEach(b => b.classList.toggle('active', b.dataset.nav === nav));
  const goals = nav === 'GOALS';
  $('#view-letters').hidden = goals; $('#view-goals').hidden = !goals;
  render(true);
}

function filteredLetters(now) {
  const q = $('#search').value.trim().toLowerCase(), mood = $('#mood-filter').value, sort = $('#sort').value;
  const out = S.letters.filter(l => {
    const c = category(l, now);
    if (['DRAFT', 'SCHEDULED', 'SEALED', 'DELIVERED'].includes(ui.nav) && c !== ui.nav) return false;
    if (mood && mood !== 'All Moods' && mood.toLowerCase() !== safeMood(l).toLowerCase()) return false;
    if (q) {
      let m = titleOf(l).toLowerCase().includes(q) || safeMood(l).toLowerCase().includes(q);
      if (!m && c !== 'SEALED') m = plainText(l).toLowerCase().includes(q);
      if (!m) m = l.goals.some(g => g.text.toLowerCase().includes(q));
      if (!m) return false;
    }
    return true;
  });
  const byKeyDesc = (a, b) => sortKey(b) - sortKey(a);
  if (sort === 'Title A-Z') out.sort((a, b) => titleOf(a).toLowerCase().localeCompare(titleOf(b).toLowerCase()));
  else if (sort === 'Delivery Date') out.sort((a, b) => (a.deliverAt || Infinity) - (b.deliverAt || Infinity));
  else if (sort === 'Pinned First') out.sort((a, b) => (b.pinned - a.pinned) || byKeyDesc(a, b));
  else out.sort(byKeyDesc);
  return out;
}

function render(force) {
  if (!S) return;
  const now = Date.now();
  const sig = S.letters.map(l => [l.id, category(l, now), l.title, l.deliverAt, l.reply ? l.reply.length : 0, l.pinned, safeMood(l), l.goals.map(g => g.status).join(',')].join('|')).join(';')
    + '#' + ui.nav + '#' + $('#search').value + $('#mood-filter').value + $('#sort').value + $('#goal-filter').value;
  if (!force && sig === ui.sig) return;
  ui.sig = sig;

  // counts + KPIs
  const cnt = { DRAFT: 0, SCHEDULED: 0, SEALED: 0, DELIVERED: 0 };
  let goalsTotal = 0, goalsDone = 0, replied = 0, nearest = Infinity, allGoals = 0;
  for (const l of S.letters) {
    const c = category(l, now); cnt[c]++; allGoals += l.goals.length;
    if (c === 'SEALED' && l.deliverAt > now && l.deliverAt < nearest) nearest = l.deliverAt;
    if (c === 'DELIVERED') {
      if (l.reply && l.reply.trim()) replied++;
      l.goals.forEach(g => { goalsTotal++; if (g.status === 'Achieved') goalsDone++; });
    }
  }
  const badge = { ALL: S.letters.length, ...cnt, GOALS: allGoals };
  $$('[data-badge]').forEach(b => { b.textContent = badge[b.dataset.badge]; });
  const pct = goalsTotal ? Math.floor(100 * goalsDone / goalsTotal) : 0;
  $('#kpi-total').textContent = S.letters.length;
  $('#kpi-total-sub').textContent = `${cnt.DRAFT} drafts, ${cnt.SCHEDULED} scheduled`;
  $('#kpi-sealed').textContent = cnt.SEALED;
  $('#kpi-sealed-sub').textContent = nearest === Infinity ? 'No sealed letters yet' : 'Next opens in ' + countdown(nearest - now);
  $('#kpi-goals').textContent = goalsTotal ? `${pct}% (${goalsDone}/${goalsTotal})` : '—';
  $('#kpi-goals-bar').style.width = pct + '%';
  $('#kpi-delivered').textContent = cnt.DELIVERED;
  $('#kpi-delivered-sub').textContent = replied + ' with written reflections';

  if (ui.nav === 'GOALS') { renderGoals(); return; }

  const items = filteredLetters(now);
  if (!items.some(l => l.id === ui.selectedId)) ui.selectedId = items.length ? items[0].id : null;
  $('#letter-list').innerHTML = items.length ? items.map(l => cardHtml(l, now)).join('') : '<li class="empty">No letters here yet.</li>';
  renderInspector();
}
function cardHtml(l, now) {
  const c = category(l, now); let sub, meta;
  if (c === 'DRAFT') { sub = preview(l, 72); meta = `Last edited ${fmtDateTime(l.createdAt)}  •  ${wordCount(l)} words`; }
  else if (c === 'SCHEDULED') { sub = preview(l, 72); meta = `Delivers ${fmtDateTime(l.deliverAt)}  •  Editable until ${fmtDateTime(l.lockAt)}`; }
  else if (c === 'SEALED') { sub = 'Contents sealed by time-lock until delivery date.'; meta = `Unlocks ${fmtDateTime(l.deliverAt)}  •  <span data-short="${l.deliverAt}">${countdown(l.deliverAt - now)}</span> left`; }
  else {
    const done = l.goals.filter(g => g.status === 'Achieved').length;
    sub = preview(l, 72);
    meta = `Delivered ${fmtDate(l.deliveredAt)}  •  ${l.goals.length ? `Goals ${done}/${l.goals.length}` : 'No goals'}  •  ${l.reply && l.reply.trim() ? 'Reflection saved' : 'No reply yet'}`;
  }
  return `<li class="letter-card${l.id === ui.selectedId ? ' selected' : ''}" data-id="${l.id}" tabindex="0">
    <div class="card-top"><span class="card-title">${l.pinned ? '★ ' : ''}${esc(titleOf(l))}</span><span class="pills">${pill(safeMood(l), 'var(--muted)')}${pill(CAT_LABEL[c], CAT_COLOR[c])}</span></div>
    <div class="card-sub">${esc(sub)}</div><div class="card-meta">${meta}</div></li>`;
}

function renderInspector() {
  const el = $('#inspector'), l = S.letters.find(x => x.id === ui.selectedId);
  if (!l) { el.innerHTML = '<div class="empty-state"><h3>Select a letter to inspect</h3><p>Or click \'+ New Letter\' to write to your future self.</p></div>'; return; }
  const now = Date.now(), c = category(l, now);
  let body;
  if (c === 'SEALED') {
    body = `<div class="vault-view"><svg viewBox="0 0 92 92" width="92" height="92" aria-hidden="true"><circle cx="46" cy="46" r="45" fill="rgba(212,175,106,.16)"/><circle cx="46" cy="46" r="40" fill="url(#waxg)"/><circle cx="46" cy="46" r="33" fill="none" stroke="rgba(255,255,255,.28)" stroke-width="1.5"/><path d="M38 41v-5a8 8 0 0 1 16 0v5" fill="none" stroke="#161922" stroke-width="2.4" stroke-linecap="round"/><rect x="34" y="40" width="24" height="18" rx="5" fill="#161922"/><circle cx="46" cy="48" r="2.7" fill="#D4AF6A"/></svg>
      <h3>Time-Locked Vault</h3><div class="live-cd" data-live="${l.deliverAt}">${countdownDetailed(l.deliverAt - now)}</div>
      <p>This letter was sealed on ${fmtDateTime(l.lockAt)}. It stays unreadable until it is delivered to ${esc(S.account.email)}.</p></div>`;
  } else {
    const goals = l.goals.length ? `<div class="goal-box"><span class="eyebrow">GOALS (${l.goals.length})</span>${
      l.goals.slice(0, 4).map(g => `<span style="color:${c === 'DELIVERED' ? GOAL_COLOR[g.status] : 'var(--text)'}">• ${esc(g.text)}${c === 'DELIVERED' ? `  [${esc(g.status)}]` : ''}</span>`).join('')
    }${l.goals.length > 4 ? `<span class="dim">+ ${l.goals.length - 4} more...</span>` : ''}</div>` : '';
    body = `<div class="paper">${sanitize(l.html) || '<i style="color:#777">No body written yet.</i>'}</div>${goals}`;
  }
  const mainBtn = c === 'DRAFT' || c === 'SCHEDULED' ? '<button class="btn btn-primary" data-act="open">Edit Letter</button>'
    : c === 'DELIVERED' ? '<button class="btn btn-primary" data-act="open">Open Review &amp; Reply</button>' : '';
  el.innerHTML = `<div><div class="insp-top"><span class="pills">${pill(CAT_LABEL[c], CAT_COLOR[c])}${pill(safeMood(l), 'var(--muted)')}${l.attachments.length ? pill(l.attachments.length + ' photo(s)', 'var(--info)') : ''}</span>
    <button class="btn btn-ghost btn-sm" data-act="pin">${l.pinned ? '★ Pinned' : '☆ Pin'}</button></div>
    <h2 class="insp-title">${esc(titleOf(l))}</h2>
    <p class="meta">Created ${fmtDateTime(l.createdAt)}${l.deliverAt > 0 ? '   •   Delivers ' + fmtDateTime(l.deliverAt) : ''}</p></div>
    <div class="insp-body">${body}</div>
    <div class="insp-foot"><div>${mainBtn}${c !== 'SEALED' ? '<button class="btn btn-secondary" data-act="export">Export</button>' : ''}</div><button class="btn btn-danger" data-act="delete">Delete</button></div>`;
}

function renderGoals() {
  const f = $('#goal-filter').value, rows = [];
  S.letters.forEach(l => l.goals.forEach(g => { if (f === 'All Statuses' || g.status === f) rows.push({ l, g }); }));
  $('#goal-list').innerHTML = rows.length ? rows.map(({ l, g }) => `<li class="goal-card" data-id="${l.id}" tabindex="0"><div><b>${esc(g.text)}</b><span class="small">From letter: ${esc(titleOf(l))}  •  ${fmtDate(l.createdAt)}</span></div>${pill(g.status.toUpperCase(), GOAL_COLOR[g.status])}</li>`).join('')
    : '<li class="empty">No goals to show.</li>';
}

async function openLetter(l) {
  if (!l) return;
  const c = category(l);
  if (c === 'DRAFT' || c === 'SCHEDULED') openEditor(l);
  else if (c === 'SEALED') await alertBox('Time-Sealed Letter', `"${titleOf(l)}" is time-sealed.\n\nIt will be delivered on ${fmtDateTime(l.deliverAt)} (${countdown(l.deliverAt - Date.now())} remaining).\n\nIts contents stay locked until delivery.`);
  else openReview(l);
}
async function deleteLetter(l) {
  const extra = category(l) === 'SEALED' ? '\nThis letter is sealed and will never be delivered if you delete it.' : '';
  if (await confirmBox('Confirm Delete', `Delete "${titleOf(l)}"?${extra}`, 'Delete', true)) {
    S.letters.splice(S.letters.indexOf(l), 1); save(); render(true);
  }
}
async function exportLetter(l) {
  if (category(l) === 'SEALED') { alertBox('Sealed', 'Sealed letters cannot be exported before delivery.'); return; }
  const pick = await dialog('Export letter', `Save "${titleOf(l)}" as a keepsake.`, [
    { label: 'Cancel', value: null, cls: 'btn-ghost' }, { label: 'Text (.txt)', value: 'txt' }, { label: 'HTML Keepsake (.html)', value: 'html', cls: 'btn-primary' }]);
  if (pick === 'html') download(safeFile(l) + '.html', exportHtml(l), 'text/html');
  else if (pick === 'txt') download(safeFile(l) + '.txt', exportText(l), 'text/plain');
  if (pick) { $('#banner-text').textContent = `Exported "${titleOf(l)}" as .${pick}`; $('#banner').hidden = false; }
}

/* ======================= editor ======================= */
function openEditor(letter) {
  const work = { goals: letter.goals.map(g => g.text), photos: letter.attachments.map(a => ({ ...a })) };
  const sched = letter.state === 'SCHEDULED';
  const m = modal(`
  <div class="editor-grid">
    <div class="editor-main">
      <div class="card head-card">
        <div class="title-row"><label class="lbl" for="ed-title">Title</label>
          <input id="ed-title" class="field serif-title" maxlength="120" value="${esc(letter.title)}" placeholder="Give this letter a title">
          <select id="ed-mood" class="field" aria-label="Mood">${MOODS.map(x => `<option${x === safeMood(letter) ? ' selected' : ''}>${x}</option>`).join('')}</select>
          <button class="btn btn-secondary btn-sm" id="ed-prompt" title="Insert a reflective writing prompt">Inspire Me</button></div>
        <div class="toolbar" id="ed-toolbar">
          <button class="btn btn-ghost" data-cmd="undo" title="Undo">↶</button><button class="btn btn-ghost" data-cmd="redo" title="Redo">↷</button><span class="sep"></span>
          <button class="btn btn-ghost" data-cmd="bold" title="Bold"><b>B</b></button><button class="btn btn-ghost" data-cmd="italic" title="Italic"><i>I</i></button>
          <button class="btn btn-ghost" data-cmd="underline" title="Underline"><u>U</u></button><button class="btn btn-ghost" data-cmd="strikeThrough" title="Strikethrough"><s>S</s></button><span class="sep"></span>
          <button class="btn btn-ghost" data-cmd="justifyLeft" title="Align left">≡L</button><button class="btn btn-ghost" data-cmd="justifyCenter" title="Align center">≡C</button><button class="btn btn-ghost" data-cmd="justifyRight" title="Align right">≡R</button><span class="sep"></span>
          <select class="field" id="ed-font" aria-label="Font"><option value="Georgia">Serif</option><option value="Arial">SansSerif</option><option value="Courier New">Monospaced</option></select>
          <select class="field" id="ed-size" aria-label="Size"><option value="2">Small</option><option value="3" selected>Normal</option><option value="4">Medium</option><option value="5">Large</option><option value="6">X-Large</option></select><span class="sep"></span>
          ${[['Ink Black', '#23252C'], ['Deep Navy', '#1F4E9E'], ['Forest', '#1E7B3A'], ['Crimson', '#B00020'], ['Amber Gold', '#996B1D']].map(([n, c]) => `<button class="dot" data-color="${c}" title="Text color: ${n}" aria-label="Text color ${n}" style="background:${c}"></button>`).join('')}
        </div>
      </div>
      <div id="ed-body" class="paper editor-paper" contenteditable="true" spellcheck="true" role="textbox" aria-multiline="true" aria-label="Letter body"></div>
    </div>
    <aside class="editor-side">
      <div class="card"><span class="eyebrow">GOALS FOR YOUR FUTURE SELF</span>
        <div class="inline-add"><input id="goal-in" class="field" placeholder="Add a goal" maxlength="160"><button class="btn btn-primary btn-sm" id="goal-add">Add</button></div>
        <ul class="mini-list" id="goal-ul"></ul></div>
      <div class="card"><span class="eyebrow">PHOTO ATTACHMENTS (MAX 5 MB)</span>
        <ul class="mini-list" id="photo-ul"></ul><div style="margin-top:8px"><button class="btn btn-secondary btn-sm" id="photo-add">Add Photo...</button>
        <input id="photo-file" type="file" accept="image/png,image/jpeg,image/gif,image/webp" hidden></div></div>
      <div class="card"><span class="eyebrow">DELIVERY &amp; SEAL SCHEDULE</span>
        <label class="small muted" for="ed-deliver">Deliver email on:</label><input id="ed-deliver" type="datetime-local" class="field">
        <label class="small muted" for="ed-lock" style="display:block;margin-top:8px">Lock &amp; seal edits on:</label><input id="ed-lock" type="datetime-local" class="field">
        <div class="presets">${[['1m (Demo)', 'm1'], ['1 Week', 'w1'], ['1 Month', 'M1'], ['3 Months', 'M3'], ['1 Year', 'y1'], ['5 Years', 'y5']].map(([l, k]) => `<button class="btn btn-secondary" data-preset="${k}">${l}</button>`).join('')}</div>
        <p class="small dim">Until the lock date you can keep editing. After it, the letter is sealed until delivery.</p></div>
    </aside>
  </div>
  <div class="card bottom-bar"><div class="stats"><b id="ed-count" class="small muted">0 words  •  0 chars</b><span id="ed-status" class="small dim">&nbsp;</span></div>
    <div class="btns"><button class="btn btn-secondary" id="ed-save">Save Draft</button><button class="btn btn-primary" id="ed-seal">${sched ? 'Update Schedule' : 'Seal &amp; Schedule'}</button><button class="btn btn-ghost" id="ed-close">Close</button></div></div>`,
    { size: 'xl', backdrop: false, onEsc: () => closeAndSave() });

  const $m = s => $(s, m.box), ed = $m('#ed-body');
  ed.innerHTML = sanitize(letter.html);
  $m('#ed-deliver').value = toLocalInput(sched ? letter.deliverAt : Date.now() + 365 * DAY);
  $m('#ed-lock').value = toLocalInput(sched ? letter.lockAt : Date.now() + 364 * DAY);
  document.execCommand('styleWithCSS', false, false);
  const status = t => { $m('#ed-status').textContent = t; };
  const now = () => { const d = new Date(); return `${p2(d.getHours())}:${p2(d.getMinutes())}:${p2(d.getSeconds())}`; };
  const bodyText = () => (ed.innerText || '').trim();
  const hasContent = () => !!($m('#ed-title').value.trim() || bodyText());
  const updateCounts = () => {
    const t = bodyText(), w = t ? t.split(/\s+/).length : 0;
    $m('#ed-count').textContent = `${w} words  •  ${t.length} chars` + (w ? `  •  ~${Math.max(1, Math.ceil(w / 200))} min read` : '');
  };
  ed.addEventListener('input', updateCounts); updateCounts();

  // toolbar (mousedown keeps the text selection inside the editor)
  $m('#ed-toolbar').addEventListener('mousedown', e => { if (e.target.closest('button')) e.preventDefault(); });
  $m('#ed-toolbar').addEventListener('click', e => {
    const b = e.target.closest('button'); if (!b) return; ed.focus();
    if (b.dataset.cmd) document.execCommand(b.dataset.cmd, false, null);
    else if (b.dataset.color) document.execCommand('foreColor', false, b.dataset.color);
    updateCounts();
  });
  $m('#ed-font').onchange = e => { ed.focus(); document.execCommand('fontName', false, e.target.value); };
  $m('#ed-size').onchange = e => { ed.focus(); document.execCommand('fontSize', false, e.target.value); };
  let promptIdx = 0;
  $m('#ed-prompt').onclick = () => {
    ed.focus(); document.execCommand('insertText', false, `\n• ${PROMPTS[promptIdx++ % PROMPTS.length]}\n`); updateCounts();
  };

  // goals
  const drawGoals = () => {
    $m('#goal-ul').innerHTML = work.goals.length ? work.goals.map((g, i) => `<li><span>${esc(g)}</span><button class="x" data-i="${i}" aria-label="Remove goal">×</button></li>`).join('') : '<li class="none">No goals yet</li>';
  };
  const addGoal = () => { const v = $m('#goal-in').value.trim(); if (v) { work.goals.push(v); $m('#goal-in').value = ''; drawGoals(); } };
  $m('#goal-add').onclick = addGoal;
  $m('#goal-in').addEventListener('keydown', e => { if (e.key === 'Enter') { e.preventDefault(); addGoal(); } });
  $m('#goal-ul').onclick = e => { const x = e.target.closest('.x'); if (x) { work.goals.splice(+x.dataset.i, 1); drawGoals(); } };
  drawGoals();

  // photos
  const drawPhotos = () => {
    $m('#photo-ul').innerHTML = work.photos.length ? work.photos.map((a, i) => `<li class="photo-row" data-i="${i}"><span><img src="${esc(a.data)}" alt=""><span>${esc(a.name)} <small>(${Math.max(1, Math.round(a.size / 1024))} KB)</small></span></span><button class="x" data-del="${i}" aria-label="Remove photo">×</button></li>`).join('') : '<li class="none">No photos yet</li>';
  };
  $m('#photo-ul').onclick = e => {
    const del = e.target.closest('[data-del]');
    if (del) { work.photos.splice(+del.dataset.del, 1); drawPhotos(); return; }
    const row = e.target.closest('.photo-row'); if (row) openLightbox(work.photos[+row.dataset.i]);
  };
  $m('#photo-add').onclick = () => $m('#photo-file').click();
  $m('#photo-file').onchange = async e => {
    const f = e.target.files[0]; e.target.value = ''; if (!f) return;
    if (f.size > 5 * 1024 * 1024) { alertBox('Letter Editor', 'That photo is larger than 5 MB.'); return; }
    try { work.photos.push(await readPhoto(f)); drawPhotos(); }
    catch (err) { alertBox('Letter Editor', 'That file is not a readable image.'); }
  };
  drawPhotos();

  // schedule presets
  $m('.presets').onclick = e => {
    const b = e.target.closest('[data-preset]'); if (!b) return;
    const d = new Date(), k = b.dataset.preset;
    if (k === 'm1') d.setMinutes(d.getMinutes() + 1); else if (k === 'w1') d.setDate(d.getDate() + 7);
    else if (k === 'M1') d.setMonth(d.getMonth() + 1); else if (k === 'M3') d.setMonth(d.getMonth() + 3);
    else if (k === 'y1') d.setFullYear(d.getFullYear() + 1); else if (k === 'y5') d.setFullYear(d.getFullYear() + 5);
    $m('#ed-deliver').value = toLocalInput(d.getTime());
    $m('#ed-lock').value = toLocalInput(Math.max(Date.now(), d.getTime() - DAY));
  };

  const persist = () => {
    letter.title = $m('#ed-title').value.trim();
    letter.html = sanitize(ed.innerHTML);
    letter.mood = $m('#ed-mood').value;
    const old = new Map(letter.goals.map(g => [g.text, g.status]));
    letter.goals = work.goals.map(t => ({ text: t, status: old.get(t) || 'Not reviewed' }));
    letter.attachments = work.photos.map(a => ({ ...a }));
    if (letter.state === 'DRAFT') letter.createdAt = Date.now();
    if (!S.letters.includes(letter)) S.letters.push(letter);
    save();
  };
  const finish = () => { clearInterval(auto); m.close(); render(true); };
  const closeAndSave = () => { if (hasContent() || S.letters.includes(letter)) persist(); finish(); };
  m.box._close = closeAndSave;
  const auto = setInterval(() => { if (!m.ov.isConnected) { clearInterval(auto); return; } if (hasContent()) { persist(); status('Draft autosaved at ' + now()); } }, 10000);

  $m('#ed-save').onclick = () => { if (!hasContent()) { alertBox('Letter Editor', 'Write something first.'); return; } persist(); status('Saved at ' + now()); };
  $m('#ed-close').onclick = closeAndSave;
  $m('#ed-seal').onclick = async () => {
    const t = Date.now(), dt = new Date($m('#ed-deliver').value).getTime(), lk = new Date($m('#ed-lock').value).getTime();
    const warn = msg => alertBox('Letter Editor', msg);
    if (!$m('#ed-title').value.trim()) return warn('Please give your letter a title.');
    if (!bodyText()) return warn('Your letter is empty.');
    if (!(dt > t)) return warn('The delivery date must be in the future.');
    if (isNaN(lk)) return warn('Please choose a lock date.');
    if (lk > dt) return warn('The lock date cannot be after the delivery date.');
    const lockAt = Math.max(lk, t);
    const ok = await confirmBox('Seal Letter', `Your letter will be delivered to ${S.account.email} on ${fmtDateTime(dt)}.\nIt becomes sealed (unreadable and uneditable) ${lockAt <= t ? 'right now' : 'on ' + fmtDateTime(lockAt)}.\n\nContinue?`, 'Seal & Schedule');
    if (!ok) return;
    persist();
    Object.assign(letter, { deliverAt: dt, lockAt, state: 'SCHEDULED', reminderSent: false });
    save(); finish(); toast('Letter scheduled.');
  };
  $m('#ed-title').focus();
}

/* Read an image file, downscaling big photos so the encrypted vault stays small. */
function readPhoto(file) {
  return new Promise((resolve, reject) => {
    const fr = new FileReader();
    fr.onerror = () => reject(new Error('read failed'));
    fr.onload = () => {
      const url = fr.result, img = new Image();
      img.onerror = () => reject(new Error('not an image'));
      img.onload = () => {
        const max = 1600, big = Math.max(img.naturalWidth, img.naturalHeight) > max;
        if (!big && file.size < 600 * 1024) return resolve({ name: file.name, data: url, size: file.size });
        const s = big ? max / Math.max(img.naturalWidth, img.naturalHeight) : 1, c = document.createElement('canvas');
        c.width = Math.max(1, Math.round(img.naturalWidth * s)); c.height = Math.max(1, Math.round(img.naturalHeight * s));
        const g = c.getContext('2d'); g.fillStyle = '#fff'; g.fillRect(0, 0, c.width, c.height); g.drawImage(img, 0, 0, c.width, c.height);
        const out = c.toDataURL('image/jpeg', 0.85);
        resolve({ name: file.name, data: out, size: Math.round(out.length * 0.75) });
      };
      img.src = url;
    };
    fr.readAsDataURL(file);
  });
}
function openLightbox(a) {
  if (!a) return;
  const m = modal(`<h3>${esc(a.name)}</h3><div class="lightbox"><img src="${esc(a.data)}" alt="${esc(a.name)}"></div><div class="row-btns"><button class="btn btn-secondary" data-x>Close</button></div>`, { size: 'lg' });
  m.box.querySelector('[data-x]').onclick = m.close;
}

/* ======================= review & reply ======================= */
function openReview(l) {
  const m = modal(`
  <div class="card head-line"><div><h3>${esc(titleOf(l))}</h3><p class="meta">Written ${fmtDateTime(l.createdAt)}   •   Delivered ${fmtDateTime(l.deliveredAt)}   •   Mood: ${esc(safeMood(l))}</p></div>
    <button class="btn btn-secondary" id="rv-export">Export Keepsake</button></div>
  <div class="review-split">
    <div class="card"><span class="eyebrow">YOUR PAST SELF WROTE</span><div class="paper">${sanitize(l.html) || '<i style="color:#777">(Empty body)</i>'}</div></div>
    <div class="card"><span class="eyebrow" style="color:var(--success)">${l.repliedAt ? 'YOUR REFLECTION (SAVED ' + esc(fmtDateTime(l.repliedAt).toUpperCase()) + ')' : 'YOUR REFLECTION TODAY'}</span>
      <textarea id="rv-reply" aria-label="Your reflection"></textarea></div>
  </div>
  ${l.goals.length ? `<div class="card" style="margin-bottom:8px"><span class="eyebrow">DID YOU REACH YOUR GOALS?</span><div class="goal-review">${l.goals.map((g, i) => `<span>•  ${esc(g.text)}</span><select class="field" data-g="${i}">${GOAL_STATUSES.map(s => `<option${s === g.status ? ' selected' : ''}>${s}</option>`).join('')}</select>`).join('')}</div></div>` : ''}
  ${l.attachments.length ? `<div class="card" style="margin-bottom:8px"><span class="eyebrow" style="color:var(--info)">ATTACHED PHOTOS (CLICK TO ENLARGE)</span><div class="thumbs">${l.attachments.map((a, i) => `<img src="${esc(a.data)}" alt="${esc(a.name)}" title="${esc(a.name)}" data-p="${i}">`).join('')}</div></div>` : ''}
  <div class="row-btns"><button class="btn btn-ghost" id="rv-close">Close</button><button class="btn btn-primary" id="rv-save">Save Reflection</button></div>`, { size: 'lg', backdrop: false });
  const $m = s => $(s, m.box);
  $m('#rv-reply').value = l.reply || '';
  $m('#rv-export').onclick = () => exportLetter(l);
  $m('#rv-close').onclick = () => { m.close(); render(true); };
  m.box.addEventListener('click', e => { const im = e.target.closest('[data-p]'); if (im) openLightbox(l.attachments[+im.dataset.p]); });
  $m('#rv-save').onclick = () => {
    $$('[data-g]', m.box).forEach(sel => { l.goals[+sel.dataset.g].status = sel.value; });
    l.reply = $m('#rv-reply').value.trim();
    if (l.reply) l.repliedAt = Date.now();
    save(); m.close(); render(true); toast('Reflection saved.');
  };
}

/* ======================= outbox, email info, account ======================= */
function openOutbox() {
  const m = modal(`<div class="head-line"><h3>Saved Outbox Messages</h3><div style="display:flex;gap:8px;flex-wrap:wrap;align-items:center">
      <input id="ob-filter" class="field" style="width:220px" placeholder="Filter" aria-label="Filter messages">
      <button class="btn btn-secondary" id="ob-open">Open in New Tab</button><button class="btn btn-danger" id="ob-del">Delete</button></div></div>
    <div class="outbox-grid"><ul class="outbox-list" id="ob-list"></ul><iframe class="outbox-view" id="ob-view" sandbox title="Email preview"></iframe></div>
    <p class="small dim">Delivery emails are written to this in-app outbox. Browsers cannot connect to mail servers directly.</p>
    <div class="row-btns" style="margin-top:6px"><button class="btn btn-ghost" data-x>Close</button></div>`, { size: 'lg' });
  const $m = s => $(s, m.box); let sel = null;
  const view = $m('#ob-view'), empty = '<html><body style="font-family:sans-serif;color:#555;padding:16px"><i>Select an email to preview.</i></body></html>';
  view.srcdoc = empty;
  const draw = () => {
    const q = $m('#ob-filter').value.trim().toLowerCase();
    const list = outboxMine().filter(x => !q || (x.subject + ' ' + x.to).toLowerCase().includes(q));
    $m('#ob-list').innerHTML = list.length ? list.map(x => `<li data-id="${x.id}" class="${x.id === sel ? 'sel' : ''}"><b>${esc(x.subject)}</b><small>${fmtDateTime(x.ts)}  •  ${esc(x.to)}</small></li>`).join('') : '<li style="cursor:default"><small>No messages yet.</small></li>';
  };
  $m('#ob-filter').oninput = draw;
  $m('#ob-list').onclick = e => {
    const li = e.target.closest('[data-id]'); if (!li) return; sel = li.dataset.id;
    const msg = outboxMine().find(x => x.id === sel); view.srcdoc = msg ? mailDoc(msg) : empty; draw();
  };
  $m('#ob-open').onclick = () => {
    const msg = outboxMine().find(x => x.id === sel); if (!msg) return;
    const url = URL.createObjectURL(new Blob([mailDoc(msg)], { type: 'text/html' }));
    window.open(url, '_blank', 'noopener'); setTimeout(() => URL.revokeObjectURL(url), 60000);
  };
  $m('#ob-del').onclick = () => {
    if (!sel) return;
    localStorage.setItem(K_OUTBOX, JSON.stringify(outboxAll().filter(x => x.id !== sel))); sel = null; view.srcdoc = empty; draw();
  };
  $m('[data-x]').onclick = m.close;
  draw();
}
function openEmailInfo() {
  alertBox('Email delivery', 'On the web, delivered letters and reminders are written to your in-app Outbox (to your delivery and backup addresses). A website cannot open SMTP connections to a mail server.\n\nLetters are delivered while this site is open in your browser. If the delivery date passes while it is closed, the letter is delivered the next time you log in.');
}
function openAccount() {
  const m = modal(`<h3>Account &amp; Vault Security</h3>
    <p class="accent small"><b>Signed in as ${esc(S.account.username)}${S.account.createdAt ? '  •  Joined ' + fmtDate(S.account.createdAt) : ''}</b></p>
    <label class="lbl" for="ac-email">Primary Delivery Email</label><input id="ac-email" class="field" type="email" value="${esc(S.account.email)}">
    <label class="lbl" for="ac-backup">Backup Email (optional)</label><input id="ac-backup" class="field" type="email" value="${esc(S.account.backupEmail)}">
    <p class="eyebrow" style="margin-top:18px">CHANGE VAULT PASSWORD (OPTIONAL)</p>
    <label class="lbl" for="ac-cur">Current Password</label><input id="ac-cur" class="field" type="password" autocomplete="current-password">
    <label class="lbl" for="ac-new">New Password (min 6 chars)</label><input id="ac-new" class="field" type="password" autocomplete="new-password">
    <p class="msg" id="ac-msg" role="alert"></p>
    <div class="row-btns"><button class="btn btn-ghost" data-x>Cancel</button><button class="btn btn-primary" id="ac-save">Save Changes</button></div>`, { size: 'sm' });
  const $m = s => $(s, m.box);
  $m('[data-x]').onclick = m.close;
  $m('#ac-save').onclick = async () => {
    const em = $m('#ac-email').value.trim(), bk = $m('#ac-backup').value.trim(), cur = $m('#ac-cur').value, nw = $m('#ac-new').value;
    if (!isEmail(em) || (bk && !isEmail(bk))) { $m('#ac-msg').textContent = 'Please enter valid email addresses.'; return; }
    try {
      if (cur || nw) await changePassword(cur, nw);
      S.account.email = em; S.account.backupEmail = bk;
      $('#user-mail').textContent = em;
      await save(); m.close(); render(true); toast('Account updated.');
    } catch (err) { $m('#ac-msg').textContent = err.message || String(err); }
  };
}

/* ======================= wiring ======================= */
function initApp() {
  $('#mood-filter').innerHTML = ['All Moods', ...MOODS].map(m => `<option>${m}</option>`).join('');
  $$('.nav-btn').forEach(b => b.onclick = () => showNav(b.dataset.nav));
  ['#search', '#mood-filter', '#sort', '#goal-filter'].forEach(s => $(s).addEventListener(s === '#search' ? 'input' : 'change', () => render(true)));
  $('#btn-new').onclick = () => openEditor(newLetter());
  $('#btn-outbox').onclick = openOutbox;
  $('#btn-account').onclick = openAccount;
  $('#btn-email').onclick = openEmailInfo;
  $('#btn-logout').onclick = async () => { if (S) { await saveChain; await save(); } leaveApp(); };
  $('#banner-close').onclick = () => { $('#banner').hidden = true; };

  const list = $('#letter-list');
  const idOf = e => { const c = e.target.closest('.letter-card'); return c ? c.dataset.id : null; };
  list.addEventListener('click', e => {
    const id = idOf(e); if (!id) return; ui.selectedId = id;
    $$('.letter-card', list).forEach(c => c.classList.toggle('selected', c.dataset.id === id)); renderInspector();
  });
  list.addEventListener('dblclick', e => { const id = idOf(e); if (id) openLetter(S.letters.find(l => l.id === id)); });
  list.addEventListener('keydown', e => { if (e.key === 'Enter') { const id = idOf(e); if (id) openLetter(S.letters.find(l => l.id === id)); } });

  $('#inspector').addEventListener('click', e => {
    const b = e.target.closest('[data-act]'); if (!b) return;
    const l = S.letters.find(x => x.id === ui.selectedId); if (!l) return;
    if (b.dataset.act === 'open') openLetter(l);
    else if (b.dataset.act === 'delete') deleteLetter(l);
    else if (b.dataset.act === 'export') exportLetter(l);
    else if (b.dataset.act === 'pin') { l.pinned = !l.pinned; save(); render(true); }
  });
  const goalList = $('#goal-list');
  const openGoal = e => { const c = e.target.closest('.goal-card'); if (c) openLetter(S.letters.find(l => l.id === c.dataset.id)); };
  goalList.addEventListener('click', openGoal);
  goalList.addEventListener('keydown', e => { if (e.key === 'Enter') openGoal(e); });

  window.addEventListener('beforeunload', () => { /* vault is saved on every change */ });
}

document.addEventListener('DOMContentLoaded', () => { initApp(); initAuth(); });
