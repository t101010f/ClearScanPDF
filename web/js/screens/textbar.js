// شريط تنسيق النص العائم: صغير، يُسحب لأي مكان، وكل أداة تفتح خياراتها وحدها
import { $, $$, h, esc } from "../ui.js";
import { Imaging } from "../imaging.js";

export const TEXT_PX = 96;             // دقة رسم النص
export const PAGE_PT = 842;            // ارتفاع صفحة A4 بالنقاط: حجم الخط نسبةً لارتفاع الصفحة

export const FONTS = [
  ["Cairo", "القاهرة"], ["Tajawal", "تجوّل"], ["Amiri", "أميري"], ["Markazi Text", "مركزي"],
  ["Reem Kufi", "ريم كوفي"], ["Aref Ruqaa", "رقعة"], ["Lalezar", "لاله‌زار"],
];
const NO_BOLD = new Set(["Lalezar"]);
const COLORS = ["#000000", "#ffffff", "#1a3fbf", "#d32f2f", "#2e7d32", "#ff9800", "#9c27b0", "#795548", "#607d8b", "#00838f", "#c2185b", "#fbc02d"];
const BGS = ["none", "#ffffff", "#fff176", "#a5d6a7", "#90caf9", "#f48fb1", "#ffcc80", "#000000"];
const SIZES = [12, 16, 20, 24, 32, 40, 56, 72];

const KEY = "tscanner-textstyle";
export function defaultTextStyle() {
  const d = { font: "Cairo", size: 24, color: "#000000", bold: true, italic: false, underline: false, bg: "none", bgAlpha: 0.85, frame: false, align: "center" };
  try { return { ...d, ...JSON.parse(localStorage.getItem(KEY) || "{}"), text: "" }; } catch (_) { return { ...d, text: "" }; }
}
export function rememberTextStyle(st) {
  const { text, icon, ...rest } = st;
  try { localStorage.setItem(KEY, JSON.stringify(rest)); } catch (_) {}
}

const hasArabic = (t) => /[؀-ۿ]/.test(t);
const fontCss = (st, px = TEXT_PX) => `${st.italic ? "italic " : ""}${st.bold && !NO_BOLD.has(st.font) ? 700 : 400} ${px}px "${st.font}", Cairo, sans-serif`;

function roundRect(x, l, t, w, h, r) {
  x.beginPath(); x.moveTo(l + r, t); x.arcTo(l + w, t, l + w, t + h, r); x.arcTo(l + w, t + h, l, t + h, r);
  x.arcTo(l, t + h, l, t, r); x.arcTo(l, t, l + w, t, r); x.closePath();
}

/** يرسم النص صورةً شفافة الخلفية بالتنسيق المختار.
 *  يُرسم أولاً على مساحة واسعة ثم تُحسب حدود الحبر الفعلية، حتى لا تُقص الرموز التعبيرية والحروف المائلة */
export async function renderText(st) {
  try { await document.fonts.load(fontCss(st), st.text || "نص"); } catch (_) {}
  const lines = (st.text || " ").split(/\n/);
  const m = document.createElement("canvas").getContext("2d");
  m.font = fontCss(st);
  const lh = TEXT_PX * 1.5, M = TEXT_PX;                           // هامش واسع للرسم الأولي
  const metrics = lines.map((l) => m.measureText(l));
  const lineW = metrics.map((mt) => Math.max(mt.width, (mt.actualBoundingBoxLeft || 0) + (mt.actualBoundingBoxRight || 0)));
  const colW = Math.max(...lineW, 10);
  const big = Imaging.makeCanvas(colW + M * 2, lines.length * lh + M * 2), x = big.getContext("2d");
  x.font = fontCss(st); x.fillStyle = st.color; x.textBaseline = "top";
  lines.forEach((l, i) => {
    x.direction = hasArabic(l) ? "rtl" : "ltr";
    const align = st.align || "center"; x.textAlign = align;
    const ax = align === "center" ? M + colW / 2 : align === "right" ? M + colW : M;
    const y = M + i * lh;
    x.fillText(l, ax, y);
    if (st.underline) {
      const lw = metrics[i].width, sx = align === "center" ? ax - lw / 2 : align === "right" ? ax - lw : ax;
      x.fillRect(sx, y + TEXT_PX * 1.12, lw, Math.max(4, TEXT_PX * 0.06));
    }
  });
  // حدود الحبر الفعلية
  const d = x.getImageData(0, 0, big.width, big.height).data;
  let x0 = big.width, y0 = big.height, x1 = -1, y1 = -1;
  for (let yy = 0; yy < big.height; yy++) for (let xx = 0; xx < big.width; xx++) if (d[(yy * big.width + xx) * 4 + 3] > 6) {
    if (xx < x0) x0 = xx; if (xx > x1) x1 = xx; if (yy < y0) y0 = yy; if (yy > y1) y1 = yy;
  }
  if (x1 < 0) { x0 = M; y0 = M; x1 = M + colW; y1 = M + lh; }
  // للنص العادي نستخدم ارتفاع السطر كاملاً حتى لا يتغير الحجم مع كل حرف
  y0 = Math.min(y0, M - TEXT_PX * 0.05); y1 = Math.max(y1, M + (lines.length - 1) * lh + TEXT_PX * 1.25);
  const hasBox = st.bg !== "none" || st.frame;
  const pad = st.frame === "double" ? 46 : hasBox ? 28 : 8;
  const w = Math.ceil(x1 - x0 + 1 + pad * 2), hh = Math.ceil(y1 - y0 + 1 + pad * 2);
  const c = Imaging.makeCanvas(w, hh), o = c.getContext("2d");
  if (st.bg !== "none") { o.globalAlpha = st.bgAlpha ?? 0.85; o.fillStyle = st.bg; roundRect(o, 0, 0, w, hh, 18); o.fill(); o.globalAlpha = 1; }
  if (st.frame === "double") {
    o.strokeStyle = st.color; o.lineWidth = 9; roundRect(o, 5, 5, w - 10, hh - 10, 22); o.stroke();
    o.lineWidth = 3; roundRect(o, 19, 19, w - 38, hh - 38, 14); o.stroke();
  } else if (st.frame) { o.lineWidth = 6; o.strokeStyle = st.color; roundRect(o, 3, 3, w - 6, hh - 6, 16); o.stroke(); }
  o.drawImage(big, x0 - pad, y0 - pad, w, hh, 0, 0, w, hh);
  return c;
}

/**
 * ينشئ الشريط العائم داخل container.
 * hooks: { onChange(patch, live) — تغيير التنسيق، onEdit() — تعديل نص الجملة }
 */
export function createTextBar(container, hooks, opts = {}) {
  const bar = h(`<div class="tbar" data-nozoom hidden>
    <div class="tb-row">
      <span class="tb-grip" title="اسحب لتحريك الشريط">⠿</span>
      <button data-tb="font" title="نوع الخط"><span class="tb-font">Aa</span></button>
      <button data-tb="size" title="حجم الخط"><span class="tb-size">24</span></button>
      <button data-tb="color" title="لون الخط"><span class="tb-dot"></span></button>
      <button data-tb="weight" title="سمك ونمط الخط"><b>B</b></button>
      <button data-tb="bg" title="خلفية الخط"><span class="tb-bgic">A</span></button>
      <button data-tb="align" title="المحاذاة"><span class="tb-align">≡</span></button>
      <button data-tb="opacity" title="الشفافية"><span class="tb-op">◐</span></button>
      <button data-tb="edit" title="تعديل النص">✏️</button>
      <button data-tb="crop" title="قص الصورة">✂️</button>
      <button data-tb="eraser" title="ممحاة">🧽</button>
      <button data-tb="eye" title="التقاط لون من الصورة" aria-label="قطارة الألوان"><svg viewBox="0 0 24 24" width="24" height="24" fill="currentColor" aria-hidden="true"><path d="M9.6 3.2C9.6 1.6 10.6.6 12 .6s2.4 1 2.4 2.6v3.7c0 .5.3.7.7.9.4.1.7.4.7.8v.6H8.2v-.6c0-.4.3-.7.7-.8.4-.2.7-.4.7-.9z"/><rect x="9.2" y="9.8" width="5.6" height="1.1" rx=".4"/><path d="M12 23.4c-.7 0-1.2-.5-1.2-1.2v-1.4l-.4-1V11.6h3.2v8.2l-.4 1v1.4c0 .7-.5 1.2-1.2 1.2zm0-1.1c.1 0 .2-.1.2-.2v-1.5l.4-1v-7.4h-1.2v7.4l.4 1v1.5c0 .1.1.2.2.2z"/><path d="M11.4 15.4c.4-.1.8-.2 1.2-.1v4.3l-.4 1v1.3h-.4v-1.3l-.4-1z"/></svg></button>
      <button data-tb="done" class="tb-done" title="إنهاء القلم">✓</button>
      <button data-tb="min" class="tb-min" title="تصغير الشريط">‹</button>
    </div>
    <div class="tb-panel" hidden></div>
  </div>`);
  container.appendChild(bar);
  const panel = $(".tb-panel", bar);
  let st = null, open = null, kind = "text";

  /* ---------- السحب ---------- */
  const POS = opts.posKey || "tscanner-tbar-pos";
  function place(x, y) {
    const cw = container.clientWidth, ch = container.clientHeight, bw = bar.offsetWidth, bh = $(".tb-row", bar).offsetHeight;
    x = Math.max(4, Math.min(cw - bw - 4, x)); y = Math.max(4, Math.min(ch - bh - 4, y));
    bar.style.left = x + "px"; bar.style.top = y + "px";
    // اللوحة تفتح للأسفل، أو للأعلى إذا لم يكن هناك مكان
    bar.classList.toggle("up", y + bh + 230 > ch && y > 230);
    return { x, y };
  }
  function restore() {
    let p = null; try { p = JSON.parse(localStorage.getItem(POS)); } catch (_) {}
    const cw = container.clientWidth;
    if (p) place(p.x * cw, p.y); else place((cw - bar.offsetWidth) / 2, 70);
  }
  const grip = $(".tb-grip", bar);
  grip.addEventListener("pointerdown", (e) => {
    e.preventDefault(); e.stopPropagation();
    grip.setPointerCapture(e.pointerId);
    const r0 = bar.getBoundingClientRect(), cr = container.getBoundingClientRect(), dx = e.clientX - r0.left, dy = e.clientY - r0.top;
    const move = (ev) => { const p = place(ev.clientX - cr.left - dx, ev.clientY - cr.top - dy); bar._pos = p; };
    const up = () => {
      grip.removeEventListener("pointermove", move); grip.removeEventListener("pointerup", up);
      if (bar._pos) try { localStorage.setItem(POS, JSON.stringify({ x: bar._pos.x / container.clientWidth, y: bar._pos.y })); } catch (_) {}
    };
    grip.addEventListener("pointermove", move); grip.addEventListener("pointerup", up);
  });
  // لا تصل لمسات الشريط إلى الصفحة تحته
  ["pointerdown", "pointermove", "pointerup", "wheel", "dblclick"].forEach((t) => bar.addEventListener(t, (e) => e.stopPropagation()));

  /* ---------- اللوحات ---------- */
  const swatches = (list, cur, attr) => list.map((c) => c === "none"
    ? `<button class="sw none${cur === "none" ? " on" : ""}" data-${attr}="none" title="بدون">⦸</button>`
    : `<button class="sw${String(cur).toLowerCase() === c ? " on" : ""}" data-${attr}="${c}" style="background:${c}"></button>`).join("");

  function renderPanel() {
    $$(".tb-row [data-tb]", bar).forEach((b) => b.classList.toggle("on", b.dataset.tb === open));
    if (!open) { panel.hidden = true; return; }
    panel.hidden = false;
    let html = "";
    if (open === "font") html = `<div class="tb-title">نوع الخط</div><div class="tb-fonts">${FONTS.map(([f, l]) =>
      `<button class="${st.font === f ? "on" : ""}" data-font="${esc(f)}" style="font-family:'${f}',Cairo"><span>${esc(l)}</span><small>${esc(f)}</small></button>`).join("")}</div>`;
    const isText = kind === "text" || kind === "icon", isPen = kind === "pen";
    const maxSize = isText ? 144 : isPen ? 60 : 400, sizes = isText ? SIZES : isPen ? [1, 2, 3, 5, 8, 12, 20] : [40, 60, 80, 100, 140, 200];
    if (open === "size") html = `<div class="tb-title">${isText ? "حجم الخط" : isPen ? "سُمك القلم" : "الحجم"}</div>
      <div class="tb-line"><button class="tb-step" data-step="-2">−</button><input type="range" min="${isPen ? 1 : 6}" max="${maxSize}" step="1" value="${Math.round(st.size)}" data-tp="size"><button class="tb-step" data-step="2">+</button><output>${Math.round(st.size)}</output></div>
      <div class="tb-chips">${sizes.map((s) => `<button class="${Math.round(st.size) === s ? "on" : ""}" data-size="${s}">${s}</button>`).join("")}</div>`;
    if (open === "color") html = `<div class="tb-title">${isText ? "لون الخط" : isPen ? "لون القلم" : "لون الحبر"}</div><div class="swatches">${kind === "sig" ? `<button class="sw orig${!st.color ? " on" : ""}" data-color="orig" title="اللون الأصلي">◩</button>` : ""}${swatches(COLORS, st.color || "", "color")}
      <label class="sw custom" title="لون مخصص">🎨<input type="color" data-tp="color" value="${st.color || "#000000"}"></label></div>`;
    if (open === "opacity") html = `<div class="tb-title">الشفافية</div>
      <div class="tb-line"><input type="range" min="0.1" max="1" step="0.05" value="${st.opacity ?? 1}" data-tp="opacity"><output>${Math.round((st.opacity ?? 1) * 100)}%</output></div>`;
    if (open === "weight" && kind === "sig") html = `<div class="tb-title">سمك الخط</div><div class="tb-chips big">
      ${[["0", "عادي"], ["1", "سميك"], ["2", "أسمك"], ["3", "سميك جداً"]].map(([v, l]) => `<button class="${String(st.weight || 0) === v ? "on" : ""}" data-set="weight:${v}">${l}</button>`).join("")}</div>`;
    else if (open === "weight") html = `<div class="tb-title">سمك ونمط الخط</div><div class="tb-chips big">
      <button class="${!st.bold ? "on" : ""}" data-set="bold:false">عادي</button>
      <button class="${st.bold ? "on" : ""}" data-set="bold:true" style="font-weight:800"${NO_BOLD.has(st.font) ? " disabled" : ""}>عريض</button>
      <button class="${st.italic ? "on" : ""}" data-toggle="italic" style="font-style:italic">مائل</button>
      <button class="${st.underline ? "on" : ""}" data-toggle="underline" style="text-decoration:underline">تسطير</button></div>
      ${NO_BOLD.has(st.font) ? `<p class="hint-text">هذا الخط عريض بطبيعته</p>` : ""}`;
    if (open === "bg") html = `<div class="tb-title">خلفية الخط</div><div class="swatches">${swatches(BGS, st.bg, "bg")}
      <label class="sw custom" title="لون مخصص">🎨<input type="color" data-tp="bg" value="${st.bg === "none" ? "#ffffff" : st.bg}"></label></div>
      <div class="tb-line"${st.bg === "none" ? " hidden" : ""}><span class="tb-lb">الشفافية</span><input type="range" min="0.15" max="1" step="0.05" value="${st.bgAlpha ?? 0.85}" data-tp="bgAlpha"></div>
      <div class="tb-chips"><button class="${st.frame ? "on" : ""}" data-toggle="frame">▢ إطار حول النص</button></div>`;
    if (open === "align") html = `<div class="tb-title">المحاذاة</div><div class="tb-chips big">
      <button class="${st.align === "right" ? "on" : ""}" data-set="align:right" title="يمين">⇥ يمين</button>
      <button class="${st.align === "center" ? "on" : ""}" data-set="align:center">≡ وسط</button>
      <button class="${st.align === "left" ? "on" : ""}" data-set="align:left">⇤ يسار</button></div>`;
    panel.innerHTML = html;
  }

  function updateIcons() {
    if (!st) return;
    $(".tb-font", bar).style.fontFamily = `'${st.font}', Cairo`;
    $(".tb-size", bar).textContent = Math.round(st.size);
    $(".tb-dot", bar).style.background = st.color || "conic-gradient(#222 0 25%, #888 0 50%, #222 0 75%, #888 0)";
    $(".tb-op", bar).style.opacity = Math.max(0.35, st.opacity ?? 1);
    $(".tb-bgic", bar).style.background = st.bg === "none" ? "transparent" : st.bg;
    $(".tb-bgic", bar).style.outline = st.frame ? `2px solid ${st.color}` : "";
    $(".tb-align", bar).textContent = { right: "⇥", center: "≡", left: "⇤" }[st.align] || "≡";
  }

  // الصفحة تحفظ خطوة التراجع ثم تطبّق التغيير على النص نفسه
  function change(patch, live = false) {
    hooks.onChange(patch, live);
    updateIcons();
  }

  bar.addEventListener("click", (e) => {
    const tb = e.target.closest("[data-tb]")?.dataset.tb;
    if (tb === "min") { bar.classList.toggle("mini"); open = null; renderPanel(); requestAnimationFrame(() => place(bar.offsetLeft, bar.offsetTop)); return; }
    if (tb === "edit") { open = null; renderPanel(); hooks.onEdit(); return; }
    if (tb === "eraser" || tb === "eye" || tb === "done" || tb === "crop") { open = null; renderPanel(); hooks.onTool && hooks.onTool(tb); return; }
    if (tb) {
      if (bar.classList.contains("mini")) bar.classList.remove("mini");
      open = open === tb ? null : tb; renderPanel();
      requestAnimationFrame(() => place(bar.offsetLeft, bar.offsetTop));
      return;
    }
    const t = e.target.closest("button"); if (!t || !st) return;
    const d = t.dataset;
    if (d.font) { change({ font: d.font, bold: NO_BOLD.has(d.font) ? false : st.bold }); renderPanel(); }
    else if (d.size) { change({ size: +d.size }); renderPanel(); }
    else if (d.step) { const lo = kind === "pen" ? 1 : 6, hi = kind === "pen" ? 60 : 400; change({ size: Math.max(lo, Math.min(hi, Math.round(st.size) + Math.sign(+d.step) * (kind === "pen" ? 1 : 2))) }); renderPanel(); }
    else if (d.color) { change({ color: d.color === "orig" ? null : d.color }); renderPanel(); }
    else if (d.bg) { change({ bg: d.bg }); renderPanel(); }
    else if (d.set) { const [k, v] = d.set.split(":"); change({ [k]: v === "true" ? true : v === "false" ? false : /^\d+$/.test(v) ? +v : v }); renderPanel(); }
    else if (d.toggle) { change({ [d.toggle]: !st[d.toggle] }); renderPanel(); }
  });
  bar.addEventListener("input", (e) => {
    e.stopPropagation();
    const k = e.target.dataset.tp; if (!k || !st) return;
    if (k === "size") { const v = +e.target.value; $("output", panel).textContent = v; change({ size: v }, true); }
    if (k === "color") change({ color: e.target.value }, true);
    if (k === "bg") change({ bg: e.target.value }, true);
    if (k === "bgAlpha") change({ bgAlpha: +e.target.value }, true);
    if (k === "opacity") { $("output", panel).textContent = Math.round(+e.target.value * 100) + "%"; change({ opacity: +e.target.value }, true); }
  });
  bar.addEventListener("change", (e) => { e.stopPropagation(); if (e.target.dataset.tp) hooks.onChange({}, false); });

  return {
    el: bar,
    show(style, k = "text") {
      const first = bar.hidden;
      if (k !== kind) { kind = k; bar.dataset.kind = k; open = null; renderPanel(); requestAnimationFrame(() => place(bar.offsetLeft, bar.offsetTop)); }
      st = style; bar.hidden = false; updateIcons();
      if (first) { open = null; renderPanel(); requestAnimationFrame(restore); }
      else if (open === "size") { const o = $("output", panel), i = $('[data-tp="size"]', panel); if (o) o.textContent = Math.round(st.size); if (i) i.value = Math.round(st.size); }
    },
    hide() { if (!bar.hidden) { bar.hidden = true; open = null; panel.hidden = true; } },
    setActive(tool, on) { const b = $(`[data-tb="${tool}"]`, bar); if (b) b.classList.toggle("active", !!on); },
    refresh() { updateIcons(); },
    get visible() { return !bar.hidden; },
  };
}

/** يرسم توقيعاً/صورة بتنسيق: لون الحبر وسماكة الخط (الشفافية تُطبَّق عند الرسم على الصفحة) */
export function renderGraphic(src, st, crop) {
  // القص غير متلف: نرسم الجزء المحدد فقط من الصورة الأصلية
  const cx = crop ? crop.x : 0, cy = crop ? crop.y : 0;
  const w = Math.max(1, Math.round(crop ? crop.w : src.width)), h = Math.max(1, Math.round(crop ? crop.h : src.height));
  const r = Math.round((st.weight || 0) * Math.max(1.5, Math.max(w, h) / 260));
  const c = Imaging.makeCanvas(w + r * 2, h + r * 2), x = c.getContext("2d");
  if (r > 0) {
    // سماكة: نرسم التوقيع عدة مرات بإزاحات صغيرة على شكل دائرة
    const steps = Math.max(8, r * 4);
    for (let i = 0; i < steps; i++) { const a = (i / steps) * Math.PI * 2; x.drawImage(src, cx, cy, w, h, r + Math.cos(a) * r, r + Math.sin(a) * r, w, h); }
  }
  x.drawImage(src, cx, cy, w, h, r, r, w, h);
  if (st.color) { x.globalCompositeOperation = "source-in"; x.fillStyle = st.color; x.fillRect(0, 0, c.width, c.height); }
  return c;
}
