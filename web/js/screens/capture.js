// التصوير: الكاميرا، ضبط الحدود، الفلاتر، مراجعة الصفحات
import { $, $$, h, esc, push, back, replace, popTo, current, toast, busy, tick, pickFiles, dialog, confirmDlg } from "../ui.js";
import { Imaging } from "../imaging.js";
import { settings, setSetting, usesInAppCamera, longEdge } from "../settings.js";
import { createDoc, addPages, getPages } from "../store.js";
import { pageJpegs } from "../export.js";
import { downloadBlob } from "../ui.js";
import { zoomable } from "../zoom.js";

const MODES = [["ORIGINAL", "الأصلي"], ["LIGHTEN", "صورة"], ["DOCUMENT", "وثيقة"], ["DOCUMENT_STRONG", "واضح"]];

/**
 * يبدأ جلسة مسح.
 * opts: { source: "camera"|"gallery", doc?: مستند موجود لإضافة صفحات, folderId?, onDone(doc) }
 */
export async function startCapture(opts) {
  Imaging.setMaxSide(longEdge());
  const session = { items: [], opts, reviewEl: null };
  if (opts.source === "camera") {
    if (usesInAppCamera() && navigator.mediaDevices?.getUserMedia) openCamera(session);
    else await systemCamera(session);
  } else await fromGallery(session);
}

/* ---------- مصادر الصور ---------- */
async function systemCamera(session) {
  const files = await pickFiles({ accept: "image/*", capture: "environment" });
  if (files.length) await ingest(session, files, false);
}

async function fromGallery(session) {
  const accept = settings().imagePicker === "FILE_MANAGER" ? "image/*,.jpg,.jpeg,.png,.webp,.heic" : "image/*";
  const files = await pickFiles({ accept, multiple: true });
  if (files.length) await ingest(session, files, files.length > 1);
}

/** يحمل الصور: صورة واحدة → ضبط الحدود ثم الفلتر، عدة صور → معالجة تلقائية ثم المراجعة */
async function ingest(session, files, auto) {
  const added = [];
  busy(true, files.length > 1 ? "جارٍ تجهيز الصور…" : "");
  try {
    for (let i = 0; i < files.length; i++) {
      if (files.length > 1) busy(true, `جارٍ تجهيز الصور… ${i + 1}/${files.length}`);
      try {
        const canvas = await Imaging.loadFile(files[i]);
        const item = newItem(canvas);
        item.original = await Imaging.toBlob(canvas, 0.9);
        if (auto) { await renderFinal(item, canvas); item.canvas = null; }
        else item.canvas = canvas;
        added.push(item);
      } catch (e) { console.error(e); toast("تعذّر فتح إحدى الصور"); }
    }
  } finally { busy(false); }
  if (!added.length) return;
  if (auto) { session.items.push(...added); openReview(session); }
  else editItem(session, added[0], true);
}

function newItem(canvas) {
  return {
    canvas, original: null, quad: Imaging.detectQuad(canvas) || Imaging.defaultQuad(canvas),
    mode: settings().lastMode, colored: settings().lastColored, brightness: 0, contrast: 1, rot: 0,
    result: null, thumbURL: null,
  };
}

async function renderFinal(item, canvas) {
  const warped = await Imaging.warpAsync(canvas, orderQuad(item.quad));
  item.result = Imaging.rotate(await Imaging.applyFilterAsync(warped, item.mode, item.colored, item.brightness, item.contrast), item.rot);
  if (item.thumbURL) URL.revokeObjectURL(item.thumbURL);
  item.thumbURL = URL.createObjectURL(await Imaging.toBlob(Imaging.thumbnail(item.result, 400), 0.8));
}

/** تحرير صفحة: ضبط الحدود ← الفلتر ← المراجعة. isNew: صفحة جديدة تُضاف عند التأكيد */
async function editItem(session, item, isNew) {
  if (!item.canvas) { busy(true); item.canvas = await Imaging.loadFile(item.original); busy(false); }
  openCrop(item, {
    onConfirm: () => openFilter(item, {
      onConfirm: async () => {
        busy(true, "جارٍ الحفظ…"); await tick();
        await renderFinal(item, item.canvas);
        item.canvas = null;
        busy(false);
        setSetting("lastMode", item.mode); setSetting("lastColored", item.colored);
        if (isNew) session.items.push(item);
        openReview(session);
      },
    }),
    onCancel: () => { if (isNew && !session.items.length) popTo((s) => !s.capture); },
  });
}

/* ---------- شاشة الكاميرا ---------- */
function openCamera(session) {
  const el = h(`<section class="dark cam">
    <video playsinline muted autoplay></video>
    <div class="cam-top">
      <button class="icon-btn" data-a="back" aria-label="رجوع">→</button>
      <button class="icon-btn" data-a="flash" aria-label="الفلاش" hidden>⚡</button>
    </div>
    <div class="cam-msg" hidden></div>
    <div class="cam-bottom">
      <div class="cam-modes"><button data-m="single" class="on">فردي</button><button data-m="batch">مجمّع</button></div>
      <div class="cam-row">
        <button class="cam-side" data-a="gallery" aria-label="المعرض">🖼️<small>المعرض</small></button>
        <button class="shutter" data-a="shoot" aria-label="التقاط"></button>
        <button class="cam-side batch-done" data-a="done" hidden><span class="batch-thumb"></span><small>تم (<b>0</b>)</small></button>
      </div>
    </div>
  </section>`);
  const video = $("video", el);
  let stream = null, track = null, batch = false, torch = false;
  const shots = [];

  async function start() {
    try {
      stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: { ideal: "environment" }, width: { ideal: 3840 }, height: { ideal: 2160 } }, audio: false });
      video.srcObject = stream;
      track = stream.getVideoTracks()[0];
      const caps = track.getCapabilities ? track.getCapabilities() : {};
      $('[data-a="flash"]', el).hidden = !caps.torch;
    } catch (e) {
      console.error(e);
      const m = $(".cam-msg", el);
      m.hidden = false;
      m.innerHTML = `يلزم إذن الكاميرا للمسح الضوئي<br><button class="btn primary" data-a="system">استخدام كاميرا الهاتف</button>`;
    }
  }
  function stop() { stream && stream.getTracks().forEach((t) => t.stop()); stream = null; }

  async function grab() {
    if (!stream) return null;
    if (settings().shutterSound) beep();
    el.classList.add("flashfx"); setTimeout(() => el.classList.remove("flashfx"), 180);
    let blob = null;
    try { if ("ImageCapture" in window) blob = await new ImageCapture(track).takePhoto(); } catch (_) {}
    if (!blob) {
      const c = Imaging.makeCanvas(video.videoWidth, video.videoHeight);
      c.getContext("2d").drawImage(video, 0, 0);
      blob = await Imaging.toBlob(c, 0.95);
    }
    return blob;
  }

  el.addEventListener("click", async (e) => {
    const a = e.target.closest("[data-a]")?.dataset.a;
    const m = e.target.closest("[data-m]")?.dataset.m;
    if (m) {
      batch = m === "batch";
      $$(".cam-modes button", el).forEach((b) => b.classList.toggle("on", b.dataset.m === m));
      return;
    }
    if (a === "back") back();
    else if (a === "flash") { torch = !torch; try { await track.applyConstraints({ advanced: [{ torch }] }); } catch (_) {} $('[data-a="flash"]', el).classList.toggle("on", torch); }
    else if (a === "system") { stop(); back(); await systemCamera(session); }
    else if (a === "gallery") { stop(); replaceWithGallery(); }
    else if (a === "shoot") {
      const blob = await grab(); if (!blob) return;
      if (batch) {
        shots.push(blob);
        const d = $(".batch-done", el); d.hidden = false; $("b", d).textContent = shots.length;
        $(".batch-thumb", d).style.backgroundImage = `url(${URL.createObjectURL(blob)})`;
      } else {
        stop(); back();
        await ingest(session, [blob], false);
      }
    } else if (a === "done") {
      stop(); back();
      await ingest(session, shots, true);
    }
  });

  async function replaceWithGallery() { back(); await fromGallery(session); }

  push({ el, capture: true, unsaved: () => shots.length > 0, onShow: () => { if (!stream) start(); }, onClose: stop });
}

let audioCtx = null;
function beep() {
  try {
    audioCtx = audioCtx || new (window.AudioContext || window.webkitAudioContext)();
    const o = audioCtx.createOscillator(), g = audioCtx.createGain();
    o.type = "square"; o.frequency.value = 1800;
    g.gain.setValueAtTime(0.15, audioCtx.currentTime); g.gain.exponentialRampToValueAtTime(0.001, audioCtx.currentTime + 0.08);
    o.connect(g).connect(audioCtx.destination); o.start(); o.stop(audioCtx.currentTime + 0.09);
  } catch (_) {}
}

/* ---------- ضبط الحدود ---------- */
function orderQuad(q) {
  const cx = q.reduce((a, p) => a + p.x, 0) / 4, cy = q.reduce((a, p) => a + p.y, 0) / 4;
  const sorted = [...q].sort((a, b) => Math.atan2(a.y - cy, a.x - cx) - Math.atan2(b.y - cy, b.x - cx));
  let start = 0, best = Infinity;
  sorted.forEach((p, i) => { if (p.x + p.y < best) { best = p.x + p.y; start = i; } });
  return [0, 1, 2, 3].map((i) => sorted[(start + i) % 4]);
}

function rotateQuad(quad, w, h, dir) {
  // dir = 1 يمين (مع عقارب الساعة)، -1 يسار
  return quad.map((p) => (dir === 1 ? { x: h - p.y, y: p.x } : { x: p.y, y: w - p.x }));
}

/** شاشة ضبط الحدود. تُستخدم أيضاً لقص التوقيع. opts: {title, hint, onConfirm, onCancel} */
export function openCrop(item, opts) {
  const el = h(`<section class="dark">
    <header class="topbar"><button class="icon-btn" data-a="back" aria-label="رجوع">→</button><h1>${esc(opts.title || "ضبط الحدود")}</h1><div class="zhost"></div></header>
    <div class="stage crop-stage"><canvas class="crop-canvas"></canvas><canvas class="loupe" width="150" height="150" hidden></canvas></div>
    ${opts.hint ? `<p class="hint">${esc(opts.hint)}</p>` : ""}
    <footer class="crop-bar">
      <button data-a="auto" aria-label="التحديد التلقائي" title="التحديد التلقائي"><svg viewBox="0 0 24 24" width="30" height="30" fill="currentColor" aria-hidden="true"><path d="M5 16h3v3h2v-5H5v2zm3-8H5v2h5V5H8v3zm6 11h2v-3h3v-2h-5v5zm2-11V5h-2v5h5V8h-3z"/></svg></button>
      <button data-a="full" aria-label="تحديد الصورة كاملة" title="تحديد الصورة كاملة"><svg viewBox="0 0 24 24" width="30" height="30" fill="currentColor" aria-hidden="true"><path d="M3 5v4h2V5h4V3H5c-1.1 0-2 .9-2 2zm2 10H3v4c0 1.1.9 2 2 2h4v-2H5v-4zm14 4h-4v2h4c1.1 0 2-.9 2-2v-4h-2v4zm0-16h-4v2h4v4h2V5c0-1.1-.9-2-2-2z"/></svg></button>
      <button data-a="rotl" aria-label="تدوير لليسار" title="تدوير لليسار"><svg viewBox="0 0 24 24" width="30" height="30" fill="currentColor" aria-hidden="true"><path d="M7.11 8.53L5.7 7.11C4.8 8.27 4.24 9.61 4.07 11h2.02c.14-.87.49-1.72 1.02-2.47zM6.09 13H4.07c.17 1.39.72 2.73 1.62 3.89l1.41-1.42c-.52-.75-.87-1.59-1.01-2.47zm1.01 5.32c1.16.9 2.51 1.44 3.9 1.61V17.9c-.87-.15-1.71-.49-2.46-1.03L7.1 18.32zM13 4.07V1L8.45 5.55 13 10V6.09c2.84.48 5 2.94 5 5.91s-2.16 5.43-5 5.91v2.02c3.95-.49 7-3.85 7-7.93s-3.05-7.44-7-7.93z"/></svg></button>
      <button data-a="rotr" aria-label="تدوير لليمين" title="تدوير لليمين"><svg viewBox="0 0 24 24" width="30" height="30" fill="currentColor" aria-hidden="true"><path d="M15.55 5.55L11 1v3.07C7.06 4.56 4 7.92 4 12s3.05 7.44 7 7.93v-2.02c-2.84-.48-5-2.94-5-5.91s2.16-5.43 5-5.91V10l4.55-4.45zM19.93 11c-.17-1.39-.72-2.73-1.62-3.89l-1.42 1.42c.54.75.88 1.6 1.02 2.47h2.02zM13 17.9v2.02c1.39-.17 2.74-.71 3.9-1.61l-1.44-1.44c-.75.54-1.59.89-2.46 1.03zm3.89-2.42l1.42 1.41c.9-1.16 1.45-2.5 1.62-3.89h-2.02c-.14.87-.48 1.72-1.02 2.48z"/></svg></button>
      <span class="spacer"></span>
      <button data-a="ok" class="crop-ok" aria-label="تأكيد" title="تأكيد"><svg viewBox="0 0 24 24" width="30" height="30" fill="currentColor" aria-hidden="true"><path d="M9 16.17L4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z"/></svg></button>
    </footer>
  </section>`);
  const cv = $(".crop-canvas", el), ctx = cv.getContext("2d");
  const loupe = $(".loupe", el), lctx = loupe.getContext("2d");
  let view = { s: 1, w: 0, h: 0 }, drag = -1, confirmed = false;

  function layout() {
    const st = $(".crop-stage", el), pad = 22, c = item.canvas;
    const s = Math.min((st.clientWidth - pad * 2) / c.width, (st.clientHeight - pad * 2) / c.height);
    const dpr = window.devicePixelRatio || 1;
    view = { s, w: c.width * s, h: c.height * s, dpr };
    cv.style.width = view.w + "px"; cv.style.height = view.h + "px";
    cv.width = Math.round(view.w * dpr); cv.height = Math.round(view.h * dpr);
    if (typeof zoom !== "undefined") zoom.reset();
    draw();
  }
  function draw() {
    const { s, w, h, dpr } = view, q = item.quad;
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.clearRect(0, 0, w, h);
    ctx.drawImage(item.canvas, 0, 0, w, h);
    ctx.beginPath(); ctx.rect(0, 0, w, h);
    ctx.moveTo(q[0].x * s, q[0].y * s); for (let i = 3; i >= 1; i--) ctx.lineTo(q[i].x * s, q[i].y * s); ctx.closePath();
    ctx.fillStyle = "rgba(0,0,0,.5)"; ctx.fill("evenodd");
    ctx.beginPath(); q.forEach((p, i) => (i ? ctx.lineTo(p.x * s, p.y * s) : ctx.moveTo(p.x * s, p.y * s))); ctx.closePath();
    const acc = getComputedStyle(document.documentElement).getPropertyValue("--accent").trim() || "#178F80";
    ctx.lineWidth = 2.5; ctx.strokeStyle = acc; ctx.stroke();
    q.forEach((p, i) => {
      ctx.beginPath(); ctx.arc(p.x * s, p.y * s, i === drag ? 17 : 14, 0, Math.PI * 2);
      ctx.fillStyle = "rgba(255,255,255,.3)"; ctx.fill(); ctx.lineWidth = 3; ctx.strokeStyle = acc; ctx.stroke();
    });
    // مربعات منتصف الأضلاع: تحريك الضلع كاملاً
    for (let i = 0; i < 4; i++) {
      const m = mid(i), r = drag === 4 + i ? 13 : 11;
      ctx.fillStyle = "rgba(255,255,255,.3)"; ctx.fillRect(m.x * s - r, m.y * s - r, r * 2, r * 2);
      ctx.lineWidth = 3; ctx.strokeStyle = acc; ctx.strokeRect(m.x * s - r, m.y * s - r, r * 2, r * 2);
    }
  }
  const mid = (i) => { const a = item.quad[i], b = item.quad[(i + 1) % 4]; return { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 }; };
  // الإحداثيات من حجم العنصر الفعلي على الشاشة (يعمل مع التكبير)
  const pt = (e) => { const r = cv.getBoundingClientRect(), k = item.canvas.width / r.width; return { x: (e.clientX - r.left) * k, y: (e.clientY - r.top) * k }; };
  const screenK = () => cv.getBoundingClientRect().width / item.canvas.width;
  // 0..3 زوايا، 4..7 منتصف الأضلاع
  const hit = (e) => {
    const p = pt(e); let best = -1, bd = 34 / screenK();
    item.quad.forEach((q, i) => { const d = Math.hypot(q.x - p.x, q.y - p.y); if (d < bd) { bd = d; best = i; } });
    for (let i = 0; i < 4; i++) { const m = mid(i), d = Math.hypot(m.x - p.x, m.y - p.y); if (d < bd * 0.9) { bd = d; best = 4 + i; } }
    return best;
  };
  let edgeStart = null;
  /** العدسة: أعلى الصورة في الجهة المعاكسة لمكان السحب، بخطين متقاطعين (مثل التطبيق) */
  function showLoupe(p) {
    const st = $(".crop-stage", el).getBoundingClientRect(), r = cv.getBoundingClientRect();
    const css = Math.round(Math.max(110, Math.min(180, st.width * 0.3)));
    const dpr = window.devicePixelRatio || 1, size = Math.round(css * dpr);
    if (loupe.width !== size) { loupe.width = size; loupe.height = size; }
    loupe.style.width = loupe.style.height = css + "px";
    const k = r.width / item.canvas.width;          // بكسلات الشاشة لكل بكسل في الصورة
    const reg = css / 1.6 / k;                       // تكبير 1.6× عمّا يظهر على الشاشة
    lctx.fillStyle = "#000"; lctx.fillRect(0, 0, size, size);
    lctx.imageSmoothingQuality = "high";
    lctx.drawImage(item.canvas, p.x - reg / 2, p.y - reg / 2, reg, reg, 0, 0, size, size);
    const acc = getComputedStyle(document.documentElement).getPropertyValue("--accent").trim() || "#178F80";
    lctx.strokeStyle = acc; lctx.lineWidth = 2 * dpr; lctx.beginPath();
    lctx.moveTo(size / 2, 0); lctx.lineTo(size / 2, size); lctx.moveTo(0, size / 2); lctx.lineTo(size, size / 2); lctx.stroke();
    // العدسة في أعلى الصورة بالجهة المعاكسة لمكان السحب حتى لا يغطيها الإصبع (مثل التطبيق)
    const px = r.left - st.left + p.x * k;
    const left = Math.max(0, r.left - st.left), right = Math.min(st.width, r.right - st.left);
    const top = Math.max(0, r.top - st.top);
    const onLeftHalf = px < (left + right) / 2;
    let cx = onLeftHalf ? right - css / 2 : left + css / 2;
    let cy = top + css / 2;
    cx = Math.max(css / 2, Math.min(st.width - css / 2, cx));
    cy = Math.max(css / 2, Math.min(st.height - css / 2, cy));
    loupe.style.left = cx - css / 2 + "px"; loupe.style.top = cy - css / 2 + "px"; loupe.style.right = "auto";
    loupe.hidden = false;
  }
  cv.addEventListener("pointerdown", (e) => {
    const best = hit(e);
    if (best < 0) return;
    drag = best; cv.setPointerCapture(e.pointerId);
    edgeStart = best >= 4 ? { p0: pt(e), a: { ...item.quad[best - 4] }, b: { ...item.quad[(best - 3) % 4] } } : null;
    draw(); showLoupe(best >= 4 ? mid(best - 4) : item.quad[best]); e.preventDefault();
  });
  cv.addEventListener("pointermove", (e) => {
    if (drag < 0) return;
    const p = pt(e), c = item.canvas;
    const clampP = (q) => ({ x: Math.max(0, Math.min(c.width, q.x)), y: Math.max(0, Math.min(c.height, q.y)) });
    if (drag >= 4 && edgeStart) {
      // تحريك الضلع عمودياً على اتجاهه
      const { a, b, p0 } = edgeStart, ex = b.x - a.x, ey = b.y - a.y, len = Math.hypot(ex, ey) || 1;
      const nx = -ey / len, ny = ex / len, dist = (p.x - p0.x) * nx + (p.y - p0.y) * ny;
      const i = drag - 4;
      item.quad[i] = clampP({ x: a.x + nx * dist, y: a.y + ny * dist });
      item.quad[(i + 1) % 4] = clampP({ x: b.x + nx * dist, y: b.y + ny * dist });
      draw(); showLoupe(mid(i)); return;
    }
    const q = clampP(p);
    item.quad[drag] = q; draw(); showLoupe(q);
  });
  const end = () => { if (drag < 0) return; drag = -1; loupe.hidden = true; draw(); };
  cv.addEventListener("pointerup", end); cv.addEventListener("pointercancel", end);
  const zoom = zoomable($(".crop-stage", el), cv, { panOne: (e) => hit(e) < 0, onGestureStart: end, dbl: true, host: $(".zhost", el) });
  const onResize = () => layout();
  window.addEventListener("resize", onResize);

  function rotate(dir) {
    const c = item.canvas;
    item.quad = rotateQuad(item.quad, c.width, c.height, dir);
    item.canvas = Imaging.rotate(c, dir === 1 ? 1 : 3);
    item.original = null; // سيُعاد حفظ الأصل بعد التدوير
    layout();
  }

  el.addEventListener("click", async (e) => {
    const a = e.target.closest("[data-a]")?.dataset.a;
    if (a === "back") back();
    else if (a === "auto") { const q = Imaging.detectQuad(item.canvas); if (q) { item.quad = q; draw(); toast("تم تحديد الحواف تلقائياً"); } else toast("لم أستطع تحديد الحواف، حرّكها يدوياً"); }
    else if (a === "full") { item.quad = Imaging.fullQuad(item.canvas); draw(); }
    else if (a === "rotl") rotate(-1);
    else if (a === "rotr") rotate(1);
    else if (a === "ok") {
      item.quad = orderQuad(item.quad);
      if (!item.original) item.original = await Imaging.toBlob(item.canvas, 0.9);
      confirmed = true;
      replace({ el: h("<section></section>") }); // تُستبدل فوراً بالشاشة التالية
      opts.onConfirm();
    }
  });
  push({ el, capture: true, unsaved: () => true, onShow: () => requestAnimationFrame(layout), onClose: () => { window.removeEventListener("resize", onResize); if (!confirmed) opts.onCancel && opts.onCancel(); } });
}

/* ---------- الفلاتر ---------- */
function openFilter(item, opts) {
  // الشاشة الحالية (المؤقتة) تُستبدل بشاشة الفلتر
  const el = h(`<section class="dark">
    <header class="topbar"><button class="icon-btn" data-a="back" aria-label="رجوع">→</button><h1>الفلتر</h1>
      <div class="zhost"></div><button class="btn primary small" data-a="ok">✓ تأكيد</button></header>
    <div class="stage"><img class="preview" alt="معاينة"><div class="busy-local" hidden><div class="spinner"></div></div></div>
    <div class="panel">
      <div class="panel-main">
        <div class="chips">${MODES.map(([k, l]) => `<button class="chip" data-mode="${k}">${l}</button>`).join("")}</div>
        <div class="toolrow compact">
          <button class="tool" data-a="color"><span class="color-ic">🎨</span><b class="color-lb">ملوّن</b></button>
          <button class="tool" data-a="crop"><span>✂️</span>قص</button>
          <button class="tool" data-a="rotl"><span>↺</span>تدوير لليسار</button>
          <button class="tool" data-a="rotr"><span>↻</span>تدوير لليمين</button>
          <button class="tool" data-a="adjust"><span>☀️</span>السطوع والتباين</button>
          <button class="tool" data-a="reset"><span>🧽</span>مسح التعديلات</button>
        </div>
      </div>
      <div class="panel-adjust" hidden>
        <label class="slider-row">☀️ السطوع <input type="range" min="-100" max="100" step="1" data-k="brightness"><output></output></label>
        <label class="slider-row">◐ التباين <input type="range" min="0.5" max="2" step="0.01" data-k="contrast"><output></output></label>
        <div class="row-btns"><button class="btn ghost small" data-a="adjreset">إعادة ضبط</button><button class="btn primary small" data-a="adjdone">تم</button></div>
      </div>
    </div>
  </section>`);
  // الصورة المقصوصة تُحسب في الخلفية مرة واحدة، ثم تُعاد الفلاتر عليها
  let warpedP = null;
  const getWarped = () => (warpedP ||= Imaging.warpAsync(item.canvas, item.quad).then((c) => Imaging.scaleToMax(c, 2000)));
  let url = null, seq = 0;
  const zoom = zoomable($(".stage", el), $(".preview", el), { host: $(".zhost", el) });
  // السطوع والتباين داخل اللوحة السفلية: الصورة تبقى ظاهرة وتتحدث مباشرة
  function syncAdjust() {
    $('[data-k="brightness"]', el).value = item.brightness; $('[data-k="contrast"]', el).value = item.contrast;
    const o = $$(".panel-adjust output", el); o[0].textContent = Math.round(item.brightness); o[1].textContent = Math.round(item.contrast * 100) + "%";
  }
  function showAdjust(on) { $(".panel-main", el).hidden = on; $(".panel-adjust", el).hidden = !on; if (on) syncAdjust(); }
  $$(".panel-adjust input", el).forEach((i) => (i.oninput = () => { item[i.dataset.k] = parseFloat(i.value); syncAdjust(); render(); }));
  async function render() {
    const my = ++seq;
    $(".busy-local", el).hidden = false;
    $$(".chip", el).forEach((c) => c.classList.toggle("on", c.dataset.mode === item.mode));
    $(".color-ic", el).textContent = item.colored ? "🎨" : "⚫";
    $(".color-lb", el).textContent = item.colored ? "ملوّن" : "رمادي";
    await tick(20);
    if (my !== seq) return;
    const warped = await getWarped();
    if (my !== seq) return;
    const out = Imaging.rotate(await Imaging.applyFilterAsync(warped, item.mode, item.colored, item.brightness, item.contrast), item.rot);
    if (my !== seq) return;
    const blob = await Imaging.toBlob(out, 0.85);
    if (my !== seq) return;
    if (url) URL.revokeObjectURL(url);
    url = URL.createObjectURL(blob);
    $(".preview", el).src = url;
    $(".busy-local", el).hidden = true;
  }
  el.addEventListener("click", async (e) => {
    const a = e.target.closest("[data-a]")?.dataset.a;
    const mode = e.target.closest("[data-mode]")?.dataset.mode;
    if (mode) { item.mode = mode; render(); return; }
    if (a === "back") back();
    else if (a === "color") { item.colored = !item.colored; render(); }
    else if (a === "rotl") { item.rot = (item.rot + 3) % 4; zoom.reset(); render(); }
    else if (a === "rotr") { item.rot = (item.rot + 1) % 4; zoom.reset(); render(); }
    else if (a === "reset") { item.mode = "ORIGINAL"; item.colored = true; item.brightness = 0; item.contrast = 1; item.rot = 0; render(); }
    else if (a === "adjust") showAdjust(true);
    else if (a === "adjdone") showAdjust(false);
    else if (a === "adjreset") { item.brightness = 0; item.contrast = 1; syncAdjust(); render(); }
    else if (a === "crop") {
      openCrop(item, { onConfirm: () => { warpedP = null; zoom.reset(); back(); } });
    }
    else if (a === "ok") opts.onConfirm();
  });
  replace({ el, capture: true, unsaved: () => true, onShow: render });
}

/* ---------- مراجعة الصفحات ---------- */
function openReview(session) {
  // أغلق شاشات التحرير المؤقتة وارجع لشاشة المراجعة (أو أنشئها)
  popTo((s) => !s.capture || s.review);
  if (session.reviewEl && current() && current().review) { renderReview(session); return; }
  const el = h(`<section class="dark">
    <header class="topbar"><button class="icon-btn" data-a="back" aria-label="رجوع">→</button><h1 class="rv-title"></h1><span class="spacer"></span></header>
    <main class="rv-grid"></main>
    <div class="toolrow rv-tools" hidden>
      <button class="tool" data-a="fwd"><span>▶︎</span>تقديم</button>
      <button class="tool" data-a="recrop"><span>✂️</span>إعادة القص</button>
      <button class="tool danger" data-a="del"><span>🗑️</span>حذف</button>
      <button class="tool" data-a="bwd"><span>◀︎</span>تأخير</button>
    </div>
    <footer class="bottombar">
      <button class="btn ghost" data-a="cam"><span class="ic">📷</span>التقاط صفحة أخرى</button>
      <button class="btn ghost" data-a="gal"><span class="ic">🖼️</span>إضافة من المعرض</button>
      <button class="btn primary big" data-a="save">حفظ PDF ←</button>
    </footer>
  </section>`);
  session.reviewEl = el; session.sel = session.items.length - 1;
  el.addEventListener("click", async (e) => {
    const a = e.target.closest("[data-a]")?.dataset.a;
    const idx = e.target.closest("[data-i]")?.dataset.i;
    if (idx !== undefined) { session.sel = +idx; renderReview(session); return; }
    const it = session.items[session.sel];
    if (a === "back") back();
    else if (a === "fwd" && session.sel > 0) { swap(session.items, session.sel, session.sel - 1); session.sel--; renderReview(session); }
    else if (a === "bwd" && session.sel < session.items.length - 1) { swap(session.items, session.sel, session.sel + 1); session.sel++; renderReview(session); }
    else if (a === "del" && it) { session.items.splice(session.sel, 1); session.sel = Math.min(session.sel, session.items.length - 1); renderReview(session); }
    else if (a === "recrop" && it) editItem(session, it, false);
    else if (a === "cam") { if (usesInAppCamera() && navigator.mediaDevices?.getUserMedia) openCamera(session); else await systemCamera(session); }
    else if (a === "gal") await fromGallery(session);
    else if (a === "save") save(session);
  });
  push({
    el, capture: true, review: true, unsaved: () => session.items.length > 0 && !session.saved, onShow: () => renderReview(session),
    onBack: () => {
      if (!session.items.length || session.saved) return true;
      confirmDlg("تجاهل الصفحات؟", "لن تُحفظ الصفحات الممسوحة.", "تجاهل").then((ok) => { if (ok) { session.saved = true; back(); } });
      return false;
    },
  });
}

function swap(a, i, j) { [a[i], a[j]] = [a[j], a[i]]; }

function renderReview(session) {
  const el = session.reviewEl;
  $(".rv-title", el).textContent = `الصفحات (${session.items.length})`;
  const grid = $(".rv-grid", el);
  grid.innerHTML = session.items.length ? "" : `<p class="empty-note">أضف صفحة من الكاميرا أو المعرض</p>`;
  session.items.forEach((it, i) => {
    grid.appendChild(h(`<button class="rv-item${i === session.sel ? " on" : ""}" data-i="${i}"><img src="${it.thumbURL}" alt=""><span class="num">${i + 1}</span></button>`));
  });
  $(".rv-tools", el).hidden = !session.items.length;
  $('[data-a="save"]', el).disabled = !session.items.length;
}

async function save(session) {
  busy(true, "جارٍ الحفظ…");
  try {
    const { opts } = session;
    const doc = opts.prepareDoc ? await opts.prepareDoc() : opts.doc || (await createDoc({ folderId: opts.folderId || null }));
    await addPages(doc, session.items);
    if (settings().autoSaveToGallery) {
      const pages = (await getPages(doc.id)).slice(-session.items.length);
      const files = await pageJpegs(doc, pages);
      files.forEach((f, i) => setTimeout(() => downloadBlob(f, f.name), i * 400));
    }
    session.saved = true;
    session.items.forEach((it) => it.thumbURL && URL.revokeObjectURL(it.thumbURL));
    busy(false);
    popTo((s) => !s.capture);
    if (!opts.prepareDoc) toast(opts.doc ? "تمت إضافة الصفحات" : "تم حفظ المستند");
    opts.onDone && opts.onDone(doc);
  } catch (e) {
    console.error(e); busy(false); toast("تعذّر الحفظ");
  }
}

/** يفتح صفحة محفوظة لإعادة القص والفلتر (من عارض المستند) */
export async function editSavedPage(page, onSaved) {
  Imaging.setMaxSide(longEdge());
  busy(true);
  const canvas = await Imaging.loadFile(page.original);
  busy(false);
  const item = { canvas, original: page.original, quad: page.quad.map((q) => ({ ...q })), mode: page.mode || "ORIGINAL",
    colored: page.colored !== false, brightness: page.brightness || 0, contrast: page.contrast || 1, rot: page.rot || 0 };
  openCrop(item, {
    onConfirm: () => openFilter(item, {
      onConfirm: async () => {
        busy(true, "جارٍ الحفظ…"); await tick();
        await renderFinal(item, item.canvas);
        busy(false);
        popTo((s) => !s.capture);
        onSaved(item);
      },
    }),
  });
}
