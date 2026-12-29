// أدوات الواجهة: التنقل بين الشاشات، النوافذ، القوائم، الرسائل
export const $ = (s, root = document) => root.querySelector(s);
export const $$ = (s, root = document) => Array.from(root.querySelectorAll(s));

export function h(html) {
  const t = document.createElement("template");
  t.innerHTML = html.trim();
  return t.content.firstElementChild;
}

export const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
export const tick = (ms = 30) => new Promise((r) => setTimeout(r, ms));

/* ---------- رسالة قصيرة ---------- */
export function toast(msg, ms = 2200) {
  let t = $("#toast");
  if (!t) { t = h(`<div id="toast" class="toast"></div>`); document.body.appendChild(t); }
  t.textContent = msg; t.hidden = false;
  clearTimeout(toast._t);
  toast._t = setTimeout(() => (t.hidden = true), ms);
}

/* ---------- مؤشر انشغال ---------- */
export function busy(on, text = "") {
  let b = $("#busyOverlay");
  if (!b) { b = h(`<div id="busyOverlay" class="busy-overlay" hidden><div class="spinner"></div><div class="busy-text"></div></div>`); document.body.appendChild(b); }
  b.hidden = !on;
  $(".busy-text", b).textContent = text;
}

/* ---------- التنقل بين الشاشات مع دعم زر الرجوع في الجوال ---------- */
const stack = [];
let popGuard = 0;

export function push(screen) {
  // screen: { el, onShow?, onBack?(): boolean, onClose? }
  const prev = stack[stack.length - 1];
  if (prev) prev.el.classList.remove("active");
  document.getElementById("app").appendChild(screen.el);
  screen.el.classList.add("screen", "active");
  stack.push(screen);
  history.pushState({ depth: stack.length }, "");
  screen.onShow && screen.onShow();
  return screen;
}

/** يستبدل الشاشة الحالية دون إضافة خطوة رجوع */
export function replace(screen) {
  const cur = stack.pop();
  if (cur) { cur.el.remove(); cur.onClose && cur.onClose(); }
  document.getElementById("app").appendChild(screen.el);
  screen.el.classList.add("screen", "active");
  stack.push(screen);
  screen.onShow && screen.onShow();
  return screen;
}

export function current() { return stack[stack.length - 1]; }

function popInternal() {
  const cur = stack.pop();
  if (!cur) return;
  cur.el.remove();
  cur.onClose && cur.onClose();
  const prev = stack[stack.length - 1];
  if (prev) { prev.el.classList.add("active"); prev.onShow && prev.onShow(); }
}

/** رجوع برمجي (مثل زر ← في الشريط العلوي) */
export function back() {
  if (closeTopOverlay()) return;
  const cur = current();
  if (cur && cur.onBack && cur.onBack() === false) return;
  if (stack.length <= 1) return;
  popGuard++;
  history.back();
  popInternal();
}

/** إغلاق شاشات حتى نصل لشاشة معيّنة */
export function popTo(predicate) {
  while (stack.length > 1 && !predicate(current())) { popGuard++; history.back(); popInternal(); }
}

window.addEventListener("popstate", () => {
  if (popGuard > 0) { popGuard--; return; }
  // زر الرجوع في الجوال
  if (overlays.length) { closeTopOverlay(); history.pushState({ depth: stack.length }, ""); return; }
  const cur = current();
  if (cur && cur.onBack && cur.onBack() === false) { history.pushState({ depth: stack.length }, ""); return; }
  if (stack.length <= 1) { askExit(); return; }
  popInternal();
});

/* ---------- تأكيد الخروج من الموقع عند الرجوع من الشاشة الرئيسية ---------- */
let exitOpen = false;
async function askExit() {
  if (exitOpen) return;
  exitOpen = true;
  // نعيد خطوة الحماية فوراً: ضغط رجوع أثناء ظهور الرسالة يغلق الرسالة فقط
  history.pushState({ depth: stack.length }, "");
  const ok = await dialog({
    title: "الخروج من الموقع؟",
    body: `<p>هل تريد الخروج من T Scanner؟</p><p class="hint-text">مستنداتك محفوظة على جهازك ولن تضيع.</p>`,
    buttons: [{ label: "البقاء", value: false, primary: true }, { label: "خروج", value: true, danger: true }],
  });
  exitOpen = false;
  if (!ok) return;
  // تجاوز خطوة الحماية والرجوع للصفحة التي قبل الموقع
  let left = false;
  addEventListener("pagehide", () => (left = true), { once: true });
  popGuard++;
  history.go(-2);
  setTimeout(() => {
    if (left || document.visibilityState !== "visible") return;
    // لا توجد صفحة قبل الموقع: نزيل خطوة الحماية فتغلقه ضغطة الرجوع التالية
    history.back();
    toast("اضغط رجوع مرة أخرى للخروج", 2500);
    const rearm = () => history.pushState({ depth: stack.length }, "");
    document.addEventListener("pointerdown", rearm, { once: true, capture: true });
  }, 700);
}

/* ---------- تنبيه المتصفح عند الإغلاق أو التحديث مع وجود عمل غير محفوظ ---------- */
window.addEventListener("beforeunload", (e) => {
  if (stack.some((sc) => sc.unsaved && sc.unsaved())) { e.preventDefault(); e.returnValue = ""; }
});

/* ---------- النوافذ المنبثقة ---------- */
const overlays = [];
function closeTopOverlay() {
  const o = overlays[overlays.length - 1];
  if (!o) return false;
  o.close(); return true;
}

function overlay(el, onClose) {
  document.body.appendChild(el);
  const o = { el, close: () => { const i = overlays.indexOf(o); if (i >= 0) overlays.splice(i, 1); el.remove(); onClose && onClose(); } };
  overlays.push(o);
  el.addEventListener("click", (e) => { if (e.target === el) o.close(); });
  return o;
}

/** نافذة حوار عامة. buttons: [{label, value, primary, danger}] */
export function dialog({ title = "", body = "", buttons = [{ label: "حسناً", value: true }], onMount } = {}) {
  return new Promise((resolve) => {
    const el = h(`<div class="dlg-wrap"><div class="dlg"><h3></h3><div class="dlg-body"></div><div class="dlg-actions"></div></div></div>`);
    $("h3", el).textContent = title;
    if (!title) $("h3", el).remove();
    const bodyEl = $(".dlg-body", el);
    if (typeof body === "string") bodyEl.innerHTML = body; else if (body) bodyEl.appendChild(body);
    let result;
    const o = overlay(el, () => resolve(result));
    for (const b of buttons) {
      const btn = h(`<button class="dlg-btn${b.primary ? " primary" : ""}${b.danger ? " danger" : ""}"></button>`);
      btn.textContent = b.label;
      btn.onclick = async () => {
        if (b.action) { const r = await b.action(bodyEl); if (r === false) return; result = r === undefined ? b.value : r; }
        else result = b.value;
        o.close();
      };
      $(".dlg-actions", el).appendChild(btn);
    }
    onMount && onMount(bodyEl, (v) => { result = v; o.close(); });
  });
}

export const alertDlg = (title, text) => dialog({ title, body: `<p>${esc(text)}</p>` });

export function confirmDlg(title, text, okLabel = "حذف", danger = true) {
  return dialog({ title, body: text ? `<p>${esc(text)}</p>` : "", buttons: [{ label: "إلغاء", value: false }, { label: okLabel, value: true, primary: !danger, danger }] });
}

export function promptDlg(title, value = "", hint = "", { type = "text", placeholder = "" } = {}) {
  return dialog({
    title,
    body: `<input class="field-input" type="${type}" value="${esc(value)}" placeholder="${esc(placeholder)}">${hint ? `<p class="hint-text">${esc(hint)}</p>` : ""}`,
    buttons: [{ label: "إلغاء", value: null }, { label: "حفظ", primary: true, action: (b) => $("input", b).value }],
    onMount: (b, done) => {
      const i = $("input", b); setTimeout(() => { i.focus(); i.select(); }, 50);
      i.addEventListener("keydown", (e) => { if (e.key === "Enter") done(i.value); });
    },
  });
}

/** اختيار واحد من قائمة (أزرار راديو) */
export function choiceDlg(title, options, selectedIndex) {
  return dialog({
    title,
    body: `<div class="radio-list">${options.map((o, i) => `<button class="radio-row${i === selectedIndex ? " on" : ""}" data-i="${i}"><span class="radio"></span><span>${esc(o)}</span></button>`).join("")}</div>`,
    buttons: [{ label: "إلغاء", value: null }],
    onMount: (b, done) => $$(".radio-row", b).forEach((r) => (r.onclick = () => done(+r.dataset.i))),
  });
}

/** قائمة خيارات تظهر من الأسفل. items: [{icon,label,action,danger,disabled}] أو "-" للفاصل */
export function menu(items, title = "") {
  return new Promise((resolve) => {
    const el = h(`<div class="sheet"><div class="sheet-card"><div class="sheet-handle"></div>${title ? `<h3 class="sheet-title"></h3>` : ""}<div class="menu-list"></div></div></div>`);
    if (title) $(".sheet-title", el).textContent = title;
    const list = $(".menu-list", el);
    const o = overlay(el, () => resolve());
    for (const it of items) {
      if (it === "-") { list.appendChild(h(`<div class="menu-sep"></div>`)); continue; }
      if (!it) continue;
      const b = h(`<button class="menu-item${it.danger ? " danger" : ""}"><span class="mi-ic">${it.icon || ""}</span><span class="mi-lb"></span></button>`);
      $(".mi-lb", b).textContent = it.label;
      b.disabled = !!it.disabled;
      b.onclick = () => { o.close(); setTimeout(() => it.action && it.action(), 10); };
      list.appendChild(b);
    }
  });
}

/** لوحة جانبية (قائمة التطبيق) */
export function drawer(contentEl) {
  const el = h(`<div class="drawer-wrap"><div class="drawer"></div></div>`);
  $(".drawer", el).appendChild(contentEl);
  const o = overlay(el);
  return o;
}

/** صفحة كاملة داخل نافذة (لعرض نص طويل مثلاً) */
export function sheet(contentEl, title = "") {
  return new Promise((resolve) => {
    const el = h(`<div class="sheet"><div class="sheet-card tall"><div class="sheet-handle"></div>${title ? `<h3 class="sheet-title"></h3>` : ""}</div></div>`);
    if (title) $(".sheet-title", el).textContent = title;
    $(".sheet-card", el).appendChild(contentEl);
    const o = overlay(el, () => resolve());
    contentEl.closeSheet = () => o.close();
  });
}

/* ---------- تواريخ وأحجام ---------- */
export function fmtDate(t) {
  const d = new Date(t), z = (n) => String(n).padStart(2, "0");
  return `${d.getFullYear()}/${z(d.getMonth() + 1)}/${z(d.getDate())} ${z(d.getHours())}:${z(d.getMinutes())}`;
}
export function fmtSize(b) {
  if (b >= 1048576) return (b / 1048576).toFixed(1) + " MB";
  return Math.max(1, Math.round(b / 1024)) + " KB";
}
export function plural(n) { return n === 1 ? "صفحة واحدة" : n === 2 ? "صفحتان" : n >= 3 && n <= 10 ? `${n} صفحات` : `${n} صفحة`; }
export const safeName = (n) => (n || "T Scanner").replace(/[\\/:*?"<>|#&']/g, "_").trim() || "T Scanner";

export function downloadBlob(blob, name) {
  const a = document.createElement("a");
  a.href = URL.createObjectURL(blob); a.download = name;
  document.body.appendChild(a); a.click(); a.remove();
  setTimeout(() => URL.revokeObjectURL(a.href), 20000);
}

/** يفتح منتقي ملفات ويعيد الملفات المختارة */
export function pickFiles({ accept = "image/*", multiple = false, capture = null } = {}) {
  return new Promise((resolve) => {
    const i = document.createElement("input");
    i.type = "file"; i.accept = accept; i.multiple = multiple;
    if (capture) i.setAttribute("capture", capture);
    i.style.display = "none";
    i.onchange = () => { resolve(Array.from(i.files || [])); i.remove(); };
    i.addEventListener("cancel", () => { resolve([]); i.remove(); });
    document.body.appendChild(i);
    i.click();
  });
}
