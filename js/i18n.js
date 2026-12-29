// لغة الواجهة: العربية (الأصل) أو الإنجليزية — الترجمة تتم على النصوص الظاهرة دون المساس بمحتوى المستخدم
import { EN } from "./i18n-en.js";

const KEY = "tscanner-lang";
const AR = /[\u0600-\u06FF]/;
export const lang = () => { try { return localStorage.getItem(KEY) === "en" ? "en" : "ar"; } catch (_) { return "ar"; } };
export const isEn = () => lang() === "en";

export function setLang(l) {
  try { localStorage.setItem(KEY, l); } catch (_) {}
  location.reload();
}

/* ---------- القاموس ---------- */
const norm = (s) => s.replace(/\s+/g, " ").trim();
// رموز وعلامات في أول النص وآخره (إيموجي، أسهم، ✓) تبقى كما هي وتُترجم الكلمات فقط
const EDGE = /^([^\p{L}\p{N}("«{]*)([\s\S]*?)([^\p{L}\p{N})"»}.:؟?!…]*)$/u;
const SWAP = { "→": "←", "←": "→", "‹": "›", "›": "‹", "⇤": "⇥", "⇥": "⇤" };
const swapArrows = (s) => s.replace(/[→←‹›⇤⇥]/g, (c) => SWAP[c]);

const exact = new Map();
const patterns = [];
for (const [ar, en] of Object.entries(EN)) {
  const k = norm(ar);
  if (/\{\d+\}/.test(k)) {
    const names = [];
    const src = k.replace(/[.*+?^$()|[\]\\]/g, "\\$&").replace(/\{(\d+)\}/g, (_, n) => { names.push(n); return "([\\s\\S]*?)"; });
    patterns.push({ re: new RegExp("^" + src + "$"), names, en, weight: k.replace(/\{\d+\}/g, "").length });
  } else exact.set(k, en);
}
patterns.sort((a, b) => b.weight - a.weight);

function lookup(core) {
  const k = norm(core);
  if (exact.has(k)) return exact.get(k);
  for (const p of patterns) {
    const m = k.match(p.re);
    if (!m) continue;
    let out = p.en, ok = true;
    p.names.forEach((n, i) => {
      let v = m[i + 1];
      if (AR.test(v)) { v = tr(v); if (AR.test(v)) ok = false; } // جزء عربي غير معروف ← لا نترجم نصف جملة
      out = out.split("{" + n + "}").join(v);
    });
    if (ok) return out;
  }
  return null;
}

/** يترجم نصاً عربياً للإنجليزية (إن كانت الواجهة إنجليزية)؛ وإلا يعيده كما هو */
export function tr(s) {
  if (!isEn() || typeof s !== "string" || !AR.test(s)) return s;
  const whole = lookup(s);
  if (whole != null) return keepSpaces(s, whole);
  const m = s.match(EDGE);
  if (m && m[2]) {
    const core = lookup(m[2]);
    if (core != null) return keepSpaces(s, swapArrows(m[1]) + core + swapArrows(m[3]));
  }
  return s;
}
function keepSpaces(orig, t) {
  const lead = orig.match(/^\s*/)[0], tail = orig.match(/\s*$/)[0];
  return lead + t.trim() + tail;
}

/* ---------- ترجمة الصفحة ---------- */
const ATTRS = ["title", "placeholder", "aria-label", "alt"];
// محتوى المستخدم لا يُترجم: أسماء المستندات والمجلدات والنصوص المكتوبة
const SKIP = "[data-notr], input, textarea, script, style, .ocr-text";

const done = new WeakMap(); // آخر قيمة كتبناها في كل عقدة — حتى لا نعيد ترجمتها (ولا نقلب الأسهم مرتين)
function fixText(node) {
  const v = node.nodeValue;
  if (!v || !v.trim() || done.get(node) === v) return;
  const p = node.parentElement;
  if (!p || p.closest(SKIP)) return;
  let t = AR.test(v) ? tr(v) : v;
  if (/^\s*[→←‹›⇤⇥]\s*$/.test(v)) t = swapArrows(v); // أزرار الرجوع والتنقل
  if (t !== v) { done.set(node, t); node.nodeValue = t; }
}
function fixAttrs(el) {
  if (el.closest(SKIP) && !el.matches("input, textarea")) return;
  for (const a of ATTRS) {
    const v = el.getAttribute(a);
    if (v && AR.test(v)) { const t = tr(v); if (t !== v) el.setAttribute(a, t); }
  }
}
function walk(root) {
  if (root.nodeType === 3) return fixText(root);
  if (root.nodeType !== 1) return;
  fixAttrs(root);
  const it = document.createTreeWalker(root, NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT);
  for (let n = it.nextNode(); n; n = it.nextNode()) n.nodeType === 3 ? fixText(n) : fixAttrs(n);
}

export function initI18n() {
  const root = document.documentElement;
  if (!isEn()) return;
  root.lang = "en"; root.dir = "ltr"; root.classList.add("lang-en");
  document.title = tr(document.title);
  walk(document.body);
  new MutationObserver((list) => {
    for (const m of list) {
      if (m.type === "characterData") fixText(m.target);
      else if (m.type === "attributes") fixAttrs(m.target);
      else m.addedNodes.forEach(walk);
    }
  }).observe(document.body, { subtree: true, childList: true, characterData: true, attributes: true, attributeFilter: ATTRS });
}
