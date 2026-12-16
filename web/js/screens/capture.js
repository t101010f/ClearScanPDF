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
  const warped = Imaging.warp(canvas, orderQuad(item.quad));
  item.result = Imaging.rotate(Imaging.applyFilter(warped, item.mode, item.colored, item.brightness, item.contrast), item.rot);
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
    <header class="topbar"><button class="icon-btn" data-a="back" aria-label="رجوع">→</button><h1>${esc(opts.title || "ضبط الحدود")}</h1><span class="spacer"></span></header>
    <div class="stage crop-stage"><canvas class="crop-canvas"></canvas><canvas class="loupe" width="150" height="150" hidden></canvas></div>
    <p class="hint">${esc(opts.hint || "اسحب الدوائر إلى زوايا الورقة")}</p>
    <div class="toolrow">
      <button class="tool" data-a="auto"><span>✨</span>التحديد التلقائي</button>
      <button class="tool" data-a="full"><span>⛶</span>تحديد الصورة كاملة</button>
      <button class="tool" data-a="rotl"><span>↺</span>تدوير لليسار</button>
      <button class="tool" data-a="rotr"><span>↻</span>تدوير لليمين</button>
    </div>
    <footer class="bottombar"><button class="btn primary big wide" data-a="ok">✓ تأكيد</button></footer>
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
  }
  // الإحداثيات من حجم العنصر الفعلي على الشاشة (يعمل مع التكبير)
  const pt = (e) => { const r = cv.getBoundingClientRect(), k = item.canvas.width / r.width; return { x: (e.clientX - r.left) * k, y: (e.clientY - r.top) * k }; };
  const screenK = () => cv.getBoundingClientRect().width / item.canvas.width;
  const hit = (e) => { const p = pt(e); let best = -1, bd = 34 / screenK(); item.quad.forEach((q, i) => { const d = Math.hypot(q.x - p.x, q.y - p.y); if (d < bd) { bd = d; best = i; } }); return best; };
  function showLoupe(p, cx) {
    const size = loupe.width, reg = size / 3;
    lctx.fillStyle = "#000"; lctx.fillRect(0, 0, size, size);
    lctx.drawImage(item.canvas, p.x - reg / 2, p.y - reg / 2, reg, reg, 0, 0, size, size);
    lctx.strokeStyle = "#fff"; lctx.lineWidth = 2; lctx.beginPath();
    lctx.moveTo(size / 2, size / 2 - 18); lctx.lineTo(size / 2, size / 2 + 18); lctx.moveTo(size / 2 - 18, size / 2); lctx.lineTo(size / 2 + 18, size / 2); lctx.stroke();
    const st = $(".crop-stage", el).getBoundingClientRect(), left = cx > st.left + st.width / 2;
    loupe.style.left = left ? "12px" : "auto"; loupe.style.right = left ? "auto" : "12px"; loupe.hidden = false;
  }
  cv.addEventListener("pointerdown", (e) => {
    const best = hit(e);
    if (best < 0) return;
    drag = best; cv.setPointerCapture(e.pointerId); draw(); showLoupe(item.quad[best], e.clientX); e.preventDefault();
  });
  cv.addEventListener("pointermove", (e) => {
    if (drag < 0) return;
    const p = pt(e), c = item.canvas;
    p.x = Math.max(0, Math.min(c.width, p.x)); p.y = Math.max(0, Math.min(c.height, p.y));
    item.quad[drag] = p; draw(); showLoupe(p, e.clientX);
  });
  const end = () => { if (drag < 0) return; drag = -1; loupe.hidden = true; draw(); };
  cv.addEventListener("pointerup", end); cv.addEventListener("pointercancel", end);
  const zoom = zoomable($(".crop-stage", el), cv, { panOne: (e) => hit(e) < 0, onGestureStart: end, dbl: true });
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
      <button class="pill" data-a="color"></button></header>
    <div class="stage"><img class="preview" alt="معاينة"><div class="busy-local" hidden><div class="spinner"></div></div></div>
    <div class="toolrow">
      <button class="tool" data-a="crop"><span>✂️</span>قص</button>
      <button class="tool" data-a="rotl"><span>↺</span>تدوير لليسار</button>
      <button class="tool" data-a="rotr"><span>↻</span>تدوير لليمين</button>
      <button class="tool" data-a="reset"><span>🧽</span>مسح التعديلات</button>
      <button class="tool" data-a="adjust"><span>☀️</span>السطوع والتباين</button>
    </div>
    <div class="chips">${MODES.map(([k, l]) => `<button class="chip" data-mode="${k}">${l}</button>`).join("")}</div>
    <footer class="bottombar"><button class="btn primary big wide" data-a="ok">✓ تأكيد</button></footer>
  </section>`);
  let warped = Imaging.scaleToMax(Imaging.warp(item.canvas, item.quad), 2000);
  let url = null, seq = 0;
  const zoom = zoomable($(".stage", el), $(".preview", el));
  async function render() {
    const my = ++seq;
    $(".busy-local", el).hidden = false;
    $$(".chip", el).forEach((c) => c.classList.toggle("on", c.dataset.mode === item.mode));
    $('[data-a="color"]', el).textContent = item.colored ? "🎨 ملوّن" : "⚫ رمادي";
    await tick(20);
    if (my !== seq) return;
    const out = Imaging.rotate(Imaging.applyFilter(warped, item.mode, item.colored, item.brightness, item.contrast), item.rot);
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
    else if (a === "reset") { item.mode = "ORIGINAL"; item.colored = true; item.brightness = 0; item.contrast = 1; render(); }
    else if (a === "adjust") adjustDialog(item, render);
    else if (a === "crop") {
      openCrop(item, { onConfirm: () => { warped = Imaging.scaleToMax(Imaging.warp(item.canvas, item.quad), 2000); zoom.reset(); back(); } });
    }
    else if (a === "ok") opts.onConfirm();
  });
  replace({ el, capture: true, unsaved: () => true, onShow: render });
}

function adjustDialog(item, render) {
  const b0 = item.brightness, c0 = item.contrast;
  dialog({
    title: "السطوع والتباين",
    body: `<label class="slider-row">السطوع <output>${Math.round(item.brightness)}</output><input type="range" min="-100" max="100" step="1" value="${item.brightness}" data-k="brightness"></label>
           <label class="slider-row">التباين <output>${Math.round(item.contrast * 100)}%</output><input type="range" min="0.5" max="2" step="0.01" value="${item.contrast}" data-k="contrast"></label>`,
    buttons: [{ label: "إعادة ضبط", action: (b) => { item.brightness = 0; item.contrast = 1; $$("input", b).forEach((i) => (i.value = i.dataset.k === "brightness" ? 0 : 1)); upd(b); render(); return false; } }, { label: "تم", value: true, primary: true }],
    onMount: (b) => $$("input", b).forEach((i) => (i.oninput = () => { item[i.dataset.k] = parseFloat(i.value); upd(b); render(); })),
  });
  function upd(b) { const o = $$("output", b); o[0].textContent = Math.round(item.brightness); o[1].textContent = Math.round(item.contrast * 100) + "%"; }
  void b0; void c0;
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
