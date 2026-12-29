// شاشة التوقيع والقلم: رسم، ممحاة، ألوان، شفافية، تواقيع محفوظة، تراجع وإعادة
import { isEn } from "../i18n.js";
import { $, $$, h, esc, push, back, toast, busy, menu, dialog, confirmDlg, pickFiles } from "../ui.js";
import { Imaging } from "../imaging.js";
import { listSignatures, saveSignature, deleteSignature } from "../store.js";
import { uid } from "../db.js";
import { openCrop } from "./capture.js";
import { zoomable } from "../zoom.js";
import { createTextBar, renderText, renderGraphic, defaultTextStyle, rememberTextStyle, TEXT_PX as TPX, PAGE_PT } from "./textbar.js";

const COLORS = ["#000000", "#1a3fbf", "#d32f2f", "#2e7d32", "#ffffff", "#ff9800", "#9c27b0", "#ffeb3b"];

export async function openAnnotate(page, onSave) {
  busy(true);
  const base = await Imaging.blobToCanvas(page.image);
  busy(false);
  const W = base.width, H = base.height;
  const penLayer = Imaging.makeCanvas(W, H), pctx = penLayer.getContext("2d");
  let strokes = [], placed = [];
  const undo = [], redo = [];
  let mode = "none", selected = -1, eyedrop = false;
  // سُمك القلم بوحدات نسبية لعرض الصفحة (3 = عرض/200)
  const pen = { color: "#1a3fbf", size: 3, opacity: 1 };
  const penPx = () => Math.max(1, pen.size * W / 600);
  const bitmaps = new Map();

  const el = h(`<section class="dark annot">
    <header class="topbar"><button class="icon-btn" data-a="back" aria-label="رجوع">→</button><h1>توقيع وإضافات</h1><div class="zhost"></div>
      <button class="icon-btn" data-a="undo" aria-label="تراجع">↶</button><button class="icon-btn" data-a="redo" aria-label="إعادة">↷</button>
      <button class="btn primary small" data-a="save">حفظ</button></header>
    <div class="stage an-stage"><canvas class="an-canvas"></canvas>
</div>
    <div class="an-bar item-bar" hidden>
      <p class="hint-text">اسحب العنصر لمكانه • الدائرة الزرقاء للحجم • المربعات لتوسيع ضلع • البرتقالية للتدوير</p>
      <div class="an-tools">
        <button data-a="edititem" class="an-edit"><span>✏️</span>تعديل النص</button>
        <button data-a="dupitem"><span>⧉</span>نسخ</button>
        <button data-a="delsig" class="danger-text"><span>🗑️</span>حذف</button>
        <button data-a="deselect"><span>✓</span>تم</button>
      </div>
    </div>
    <div class="an-bar default-bar">
      <div class="an-tools">
        <button data-a="addsig"><span>✍️</span>توقيع</button>
        <button data-a="addtext"><span>📝</span>نص</button>
        <button data-a="addicon"><span>⭐</span>أيقونة / ختم</button>
        <button data-a="addimage"><span>🖼️</span>صورة</button>
        <button data-a="brush"><span>🖊️</span>قلم</button>
      </div>
      <div class="an-row"><span class="an-label">تواقيعي</span><div class="sig-thumbs"></div></div>
      <p class="hint-text sig-hint">اسحب العنصر لمكانه والدائرة الزرقاء لتغيير حجمه. انقر مرتين على النص لتعديله.</p>
    </div>
    <div class="an-bar crop-hint" hidden>
      <p class="hint-text">اسحب المقابض لتحديد الجزء المطلوب، أو اسحب داخل التحديد لتحريكه</p>
      <div class="an-row crop-btns"><button class="btn ghost small" data-a="cropreset">إعادة ضبط</button><span class="spacer"></span>
        <button class="btn ghost small" data-a="cropcancel">إلغاء</button><button class="btn primary small" data-a="cropok">✓ تطبيق القص</button></div>
    </div>
    <div class="an-bar pen-hint" hidden>
      <div class="an-row"><span class="hint-text pen-msg">ارسم على الصفحة بإصبعك — الأدوات في الشريط العائم</span><span class="spacer"></span><button class="btn primary small" data-a="pendone">✓ إنهاء</button></div>
    </div>
  </section>`);
  const cv = $(".an-canvas", el), ctx = cv.getContext("2d");
  let view = { s: 1 };

  // هامش حول الصفحة (يُستخدم في وضع القص ليظهر ما يخرج من الصورة عن حدود الصفحة)
  let OX = 0, OY = 0;
  function layout() {
    const st = $(".an-stage", el), pad = 12;
    if (st.clientWidth <= pad * 2 || st.clientHeight <= pad * 2) return;   // الشاشة مخفية الآن
    const CW = W + OX * 2, CH = H + OY * 2;
    const s = Math.min((st.clientWidth - pad * 2) / CW, (st.clientHeight - pad * 2) / CH);
    const dpr = Math.min(2, window.devicePixelRatio || 1);
    view = { s, dpr };
    cv.style.width = CW * s + "px"; cv.style.height = CH * s + "px";
    cv.width = Math.round(CW * s * dpr); cv.height = Math.round(CH * s * dpr);
    draw();
  }
  function setMargin(ox, oy) {
    if (Math.abs(ox - OX) < 1 && Math.abs(oy - OY) < 1) return;
    OX = ox; OY = oy;
    if (typeof zoom !== "undefined") zoom.reset();
    layout();
  }

  function drawStroke(c, st) {
    if (st.points.length < 1) return;
    c.save();
    c.globalCompositeOperation = st.type === "erase" ? "destination-out" : "source-over";
    c.globalAlpha = st.type === "erase" ? 1 : st.opacity;
    c.strokeStyle = st.color || "#000"; c.lineWidth = st.size; c.lineCap = "round"; c.lineJoin = "round";
    c.beginPath(); c.moveTo(st.points[0].x, st.points[0].y);
    if (st.points.length === 1) c.lineTo(st.points[0].x + 0.1, st.points[0].y);
    for (let i = 1; i < st.points.length; i++) c.lineTo(st.points[i].x, st.points[i].y);
    c.stroke(); c.restore();
  }
  function rebuildPen() { pctx.clearRect(0, 0, W, H); strokes.forEach((s) => drawStroke(pctx, s)); }

  function draw() {
    const { s, dpr } = view;
    ctx.setTransform(s * dpr, 0, 0, s * dpr, OX * s * dpr, OY * s * dpr);
    ctx.clearRect(-OX, -OY, W + OX * 2, H + OY * 2);
    if (OX || OY) { ctx.fillStyle = "#2a2a2a"; ctx.fillRect(-OX, -OY, W + OX * 2, H + OY * 2); }
    ctx.drawImage(base, 0, 0); ctx.drawImage(penLayer, 0, 0);
    placed.forEach((p, i) => {
      if (cropEdit && cropEdit.it === p) return;      // يُرسم في وضع القص أدناه
      drawItem(ctx, p);
      if (i === selected) {
        const c = center(p);
        ctx.save(); ctx.translate(c.x, c.y); ctx.rotate(p.rot || 0);
        ctx.setLineDash([12 / s, 8 / s]); ctx.lineWidth = 2 / s; ctx.strokeStyle = "#2196F3"; ctx.strokeRect(-p.w / 2, -p.h / 2, p.w, p.h);
        ctx.restore();
        // مقبض التكبير (الزاوية) — دائرة زرقاء
        const r = hr(p), rh = resizeHandle(p);
        if (showSides(p)) {
          ctx.save(); ctx.fillStyle = "#fff"; ctx.strokeStyle = "#2196F3"; ctx.lineWidth = 2 / s;
          for (const [, hd] of sideHandles(p)) {
            ctx.save(); ctx.translate(hd.x, hd.y); ctx.rotate(p.rot || 0);
            const a = r * 0.75; ctx.fillRect(-a, -a, a * 2, a * 2); ctx.strokeRect(-a, -a, a * 2, a * 2);
            ctx.restore();
          }
          ctx.restore();
        }
        ctx.beginPath(); ctx.arc(rh.x, rh.y, r, 0, Math.PI * 2); ctx.fillStyle = "#2196F3"; ctx.fill();
        ctx.lineWidth = 1.5 / s; ctx.strokeStyle = "#fff"; ctx.stroke();
        // مقبض التدوير (منتصف الضلع العلوي) — دائرة برتقالية بسهم دائري وخط يصلها بالعنصر
        const th = rotateHandle(p), top = toPage(p, p.x + p.w / 2, p.y);
        ctx.beginPath(); ctx.moveTo(top.x, top.y); ctx.lineTo(th.x, th.y); ctx.lineWidth = 2 / s; ctx.strokeStyle = "#ff9800"; ctx.stroke();
        ctx.beginPath(); ctx.arc(th.x, th.y, r, 0, Math.PI * 2); ctx.fillStyle = "#ff9800"; ctx.fill();
        ctx.lineWidth = 1.5 / s; ctx.strokeStyle = "#fff"; ctx.stroke();
        ctx.beginPath(); ctx.arc(th.x, th.y, r * 0.5, -Math.PI * 0.9, Math.PI * 0.55); ctx.lineWidth = Math.max(1.2, r * view.s * 0.17) / s; ctx.stroke();
        if (act && act.kind === "rotate") {
          const deg = Math.round(((((p.rot || 0) * 180) / Math.PI) % 360 + 360) % 360);
          ctx.font = `700 ${15 / s}px Cairo, sans-serif`; ctx.textAlign = "center"; ctx.textBaseline = "bottom";
          const label = `${deg > 180 ? deg - 360 : deg}°`;
          ctx.lineWidth = 4 / s; ctx.strokeStyle = "#000"; ctx.strokeText(label, th.x, th.y - 18 / s);
          ctx.fillStyle = "#fff"; ctx.fillText(label, th.x, th.y - 18 / s);
        }
      }
    });
    // أدوات العنصر المحدد في اللوحة السفلية (لا شيء يغطي الصفحة)
    if (cropEdit) drawCrop(s);
    $(".crop-hint", el).hidden = !cropEdit;
    const itemMode = selected >= 0 && mode === "none" && !cropEdit;
    $(".item-bar", el).hidden = !itemMode;
    $(".default-bar", el).hidden = itemMode || mode !== "none" || !!cropEdit;
    if (itemMode) $(".an-edit", el).hidden = placed[selected].kind !== "text";
    if (itemMode && placed[selected].style) tbar.show(placed[selected].style, placed[selected].kind === "text" ? (placed[selected].style.icon ? "icon" : "text") : placed[selected].kind === "image" ? "image" : "sig"); else tbar.hide();
  }

  const snapshot = () => ({ strokes: strokes.slice(), placed: placed.map((p) => ({ ...p, style: p.style ? { ...p.style } : undefined, crop: p.crop ? { ...p.crop } : undefined, cropN: p.cropN ? { ...p.cropN } : undefined })) });
  function commit() { undo.push(snapshot()); if (undo.length > 60) undo.shift(); redo.length = 0; }
  function restore(st) { if (cropEdit) { cropEdit = null; setMargin(0, 0); } strokes = st.strokes; placed = st.placed; selected = -1; rebuildPen(); draw(); }

  // الإحداثيات من حجم العنصر الفعلي على الشاشة (يعمل مع التكبير)
  const pt = (e) => { const r = cv.getBoundingClientRect(), k = (W + OX * 2) / r.width; return { x: (e.clientX - r.left) * k - OX, y: (e.clientY - r.top) * k - OY }; };
  const screenK = () => cv.getBoundingClientRect().width / (W + OX * 2);
  /* ---------- هندسة العناصر المدوّرة ---------- */
  const center = (q) => ({ x: q.x + q.w / 2, y: q.y + q.h / 2 });
  /** يحوّل نقطة من الصفحة إلى إحداثيات العنصر قبل التدوير */
  function toLocal(q, p) {
    const c = center(q), a = -(q.rot || 0), dx = p.x - c.x, dy = p.y - c.y;
    return { x: c.x + dx * Math.cos(a) - dy * Math.sin(a), y: c.y + dx * Math.sin(a) + dy * Math.cos(a) };
  }
  /** نقطة داخل العنصر (بإحداثياته) ← مكانها الفعلي على الصفحة بعد التدوير */
  function toPage(q, lx, ly) {
    const c = center(q), a = q.rot || 0, dx = lx - c.x, dy = ly - c.y;
    return { x: c.x + dx * Math.cos(a) - dy * Math.sin(a), y: c.y + dx * Math.sin(a) + dy * Math.cos(a) };
  }
  // حجم المقبض يتناسب مع حجم العنصر على الشاشة (بين 6 و13 نقطة) — بوحدات الصفحة
  const hr = (q) => Math.max(6, Math.min(13, Math.min(q.w, q.h) * view.s * 0.22)) / view.s;
  // المقابض خارج حدود العنصر حتى لا تغطي محتواه
  const resizeHandle = (q) => { const o = hr(q) * 0.8; return toPage(q, q.x + q.w + o, q.y + q.h + o); };       // الزاوية: تكبير وتصغير
  const rotateHandle = (q) => {                                                                                   // منتصف الضلع العلوي: تدوير
    const stem = Math.max(10, Math.min(26, Math.min(q.w, q.h) * view.s * 0.5)) / view.s;
    return toPage(q, q.x + q.w / 2, q.y - stem - hr(q));
  };
  const inside = (q, p) => { const l = toLocal(q, p); return l.x >= q.x && l.x <= q.x + q.w && l.y >= q.y && l.y <= q.y + q.h; };
  // مقابض الأضلاع (توسيع/تضييق من جهة واحدة) — تظهر عندما يكون العنصر كبيراً بما يكفي على الشاشة
  const showSides = (q) => Math.min(q.w, q.h) * view.s > 34;
  function sideHandles(q) {
    const o = hr(q) * 0.7;
    return [
      ["right", toPage(q, q.x + q.w + o, q.y + q.h / 2)], ["left", toPage(q, q.x - o, q.y + q.h / 2)],
      ["bottom", toPage(q, q.x + q.w / 2, q.y + q.h + o)], ["top", toPage(q, q.x + q.w / 2, q.y - o)],
    ];
  }
  // منطقة اللمس أكبر قليلاً من المقبض المرسوم (لا تقل عن 18 نقطة على الشاشة)
  const near = (a, b, q) => Math.hypot(a.x - b.x, a.y - b.y) < Math.max(hr(q) * screenK() + 6, 18) / screenK();
  // فوق جسم العنصر نفسه: لا يُمسك المقبض إلا عند لمسه مباشرة، حتى يبقى تحريك العناصر الصغيرة سهلاً
  const grab = (p, hd, q) => near(p, hd, q) && (!inside(q, p) || Math.hypot(p.x - hd.x, p.y - hd.y) < hr(q));

  function hitSig(e) {
    const p = pt(e);
    if (selected >= 0) { const q = placed[selected]; if (grab(p, resizeHandle(q), q) || grab(p, rotateHandle(q), q) || (showSides(q) && sideHandles(q).some(([, hd]) => grab(p, hd, q)))) return selected; }
    for (let i = placed.length - 1; i >= 0; i--) if (inside(placed[i], p)) return i;
    return -1;
  }
  /** يحدّث رقم الحجم في الشريط ونسبة التمدد الأفقي بعد تغيير أبعاد العنصر */
  function syncSize(q) {
    const bmp = bitmaps.get(q.key); if (!bmp) return;
    q.ax = (q.w / q.h) / (bmp.width / bmp.height);
    if (!q.style) return;
    q.style.size = q.kind === "text" ? (q.h / bmp.height) * TPX / H * PAGE_PT : q.h / H * PAGE_PT;
  }
  /* ---------- قص الصورة الحر (غير متلف) ---------- */
  let cropEdit = null;
  const rotAbout = (c, r, x, y) => ({ x: c.x + (x - c.x) * Math.cos(r) - (y - c.y) * Math.sin(r), y: c.y + (x - c.x) * Math.sin(r) + (y - c.y) * Math.cos(r) });
  function startCrop() {
    if (selected < 0) return;
    const it = placed[selected], bmp = bitmaps.get(it.key);
    const isText = it.kind === "text";
    const src = isText ? bitmaps.get(it.fullKey || it.key) : bitmaps.get(it.src);
    if (!src || !bmp) return;
    const n = it.cropN;
    const crop0 = isText ? (n ? { x: n.x * src.width, y: n.y * src.height, w: n.w * src.width, h: n.h * src.height } : { x: 0, y: 0, w: src.width, h: src.height })
      : it.crop || { x: 0, y: 0, w: src.width, h: src.height };
    const padX = (bmp.width - crop0.w) / 2, padY = (bmp.height - crop0.h) / 2;   // سماكة التوقيع تضيف هامشاً
    const kx = it.w / bmp.width, ky = it.h / bmp.height;
    if (isText && !it.fullKey) it.fullKey = it.key;
    cropEdit = { it, src, isText, kx, ky, c: center(it), rot: it.rot || 0,
      fx: it.x + padX * kx - crop0.x * kx, fy: it.y + padY * ky - crop0.y * ky, rect: { ...crop0 } };
    // إذا خرجت الصورة الكاملة عن الصفحة نصغّر العرض حتى تظهر كلها بمقابضها
    const { fx, fy, c, rot } = cropEdit, fw = src.width * kx, fh = src.height * ky;
    const pts = [[fx, fy], [fx + fw, fy], [fx, fy + fh], [fx + fw, fy + fh]].map(([x, y]) => rotAbout(c, rot, x, y));
    const minX = Math.min(...pts.map((q) => q.x)), maxX = Math.max(...pts.map((q) => q.x));
    const minY = Math.min(...pts.map((q) => q.y)), maxY = Math.max(...pts.map((q) => q.y));
    const extra = 0.04 * Math.max(W, H);
    const ox = Math.min(W * 2, Math.max(0, -minX, maxX - W)), oy = Math.min(H * 2, Math.max(0, -minY, maxY - H));
    setMargin(ox ? ox + extra : 0, oy ? oy + extra : 0);
    draw();
  }
  function cropRectLocal() { const { fx, fy, kx, ky, rect: r } = cropEdit; return { x: fx + r.x * kx, y: fy + r.y * ky, w: r.w * kx, h: r.h * ky }; }
  function cropHandles() {
    const R = cropRectLocal(), { c, rot } = cropEdit, xs = [R.x, R.x + R.w / 2, R.x + R.w], ys = [R.y, R.y + R.h / 2, R.y + R.h];
    const names = { "00": "tl", "10": "t", "20": "tr", "01": "l", "21": "r", "02": "bl", "12": "b", "22": "br" };
    return Object.entries(names).map(([k, n]) => [n, rotAbout(c, rot, xs[+k[0]], ys[+k[1]])]);
  }
  function drawCrop(s) {
    const { it, src, kx, ky, fx, fy, c, rot, rect: r } = cropEdit, op = it.style?.opacity ?? 1;
    const R = cropRectLocal();
    ctx.save(); ctx.translate(c.x, c.y); ctx.rotate(rot); ctx.translate(-c.x, -c.y);
    ctx.globalAlpha = 0.3 * op; ctx.drawImage(src, fx, fy, src.width * kx, src.height * ky);           // الصورة كاملة باهتة
    ctx.globalAlpha = op; ctx.drawImage(src, r.x, r.y, r.w, r.h, R.x, R.y, R.w, R.h);                // الجزء المحدد واضح
    ctx.globalAlpha = 1;
    ctx.strokeStyle = "rgba(0,0,0,.35)"; ctx.lineWidth = 1 / s;
    for (let i = 1; i < 3; i++) { ctx.beginPath(); ctx.moveTo(R.x + R.w * i / 3, R.y); ctx.lineTo(R.x + R.w * i / 3, R.y + R.h); ctx.moveTo(R.x, R.y + R.h * i / 3); ctx.lineTo(R.x + R.w, R.y + R.h * i / 3); ctx.stroke(); }
    ctx.strokeStyle = "#fff"; ctx.lineWidth = 2.5 / s; ctx.strokeRect(R.x, R.y, R.w, R.h);
    ctx.strokeStyle = "#2196F3"; ctx.lineWidth = 1.2 / s; ctx.strokeRect(R.x, R.y, R.w, R.h);
    // مقابض على شكل زوايا وأشرطة
    const L = Math.min(18 / s, R.w / 3, R.h / 3), T = 4.5 / s;
    ctx.fillStyle = "#2196F3";
    const corner = (x, y, dx, dy) => { ctx.fillRect(dx > 0 ? x : x - L, dy > 0 ? y - T / 2 : y - T / 2, L, T); ctx.fillRect(dx > 0 ? x - T / 2 : x - T / 2, dy > 0 ? y : y - L, T, L); };
    corner(R.x, R.y, 1, 1); corner(R.x + R.w, R.y, -1, 1); corner(R.x, R.y + R.h, 1, -1); corner(R.x + R.w, R.y + R.h, -1, -1);
    ctx.fillRect(R.x + R.w / 2 - L / 2, R.y - T / 2, L, T); ctx.fillRect(R.x + R.w / 2 - L / 2, R.y + R.h - T / 2, L, T);
    ctx.fillRect(R.x - T / 2, R.y + R.h / 2 - L / 2, T, L); ctx.fillRect(R.x + R.w - T / 2, R.y + R.h / 2 - L / 2, T, L);
    ctx.restore();
  }
  function cropDown(p) {
    const tol = 24 / screenK();
    let best = null, bd = tol;
    for (const [n, hp] of cropHandles()) { const d = Math.hypot(p.x - hp.x, p.y - hp.y); if (d < bd) { bd = d; best = n; } }
    const l = rotAbout(cropEdit.c, -cropEdit.rot, p.x, p.y), R = cropRectLocal();
    if (best) act = { kind: "crop", h: best };
    else if (l.x >= R.x && l.x <= R.x + R.w && l.y >= R.y && l.y <= R.y + R.h) act = { kind: "cropmove", l0: l, r0: { ...cropEdit.rect } };
  }
  function cropMove(p) {
    const { src, kx, ky, fx, fy } = cropEdit, r = cropEdit.rect;
    const l = rotAbout(cropEdit.c, -cropEdit.rot, p.x, p.y);
    const sx = Math.max(0, Math.min(src.width, (l.x - fx) / kx)), sy = Math.max(0, Math.min(src.height, (l.y - fy) / ky));
    const min = Math.max(8, Math.min(src.width, src.height) * 0.03);
    if (act.kind === "cropmove") {
      const dx = (l.x - act.l0.x) / kx, dy = (l.y - act.l0.y) / ky;
      r.x = Math.max(0, Math.min(src.width - r.w, act.r0.x + dx)); r.y = Math.max(0, Math.min(src.height - r.h, act.r0.y + dy));
    } else {
      const h = act.h; let x0 = r.x, y0 = r.y, x1 = r.x + r.w, y1 = r.y + r.h;
      if (h.includes("l")) x0 = Math.min(sx, x1 - min);
      if (h.includes("r")) x1 = Math.max(sx, x0 + min);
      if (h.includes("t")) y0 = Math.min(sy, y1 - min);
      if (h.includes("b")) y1 = Math.max(sy, y0 + min);
      Object.assign(r, { x: x0, y: y0, w: x1 - x0, h: y1 - y0 });
    }
    draw();
  }
  function endCrop() { cropEdit = null; setMargin(0, 0); draw(); }
  /** هل اللمسة على مقبض أو داخل التحديد؟ (غير ذلك = تحريك العرض) */
  function cropHit(e) {
    if (!cropEdit) return false;
    const p = pt(e), tol = 24 / screenK();
    if (cropHandles().some(([, hp]) => Math.hypot(p.x - hp.x, p.y - hp.y) < tol)) return true;
    const l = rotAbout(cropEdit.c, -cropEdit.rot, p.x, p.y), R = cropRectLocal();
    return l.x >= R.x && l.x <= R.x + R.w && l.y >= R.y && l.y <= R.y + R.h;
  }
  function applyCrop() {
    const ce = cropEdit; cropEdit = null; setMargin(0, 0);
    commit();
    const it = placed[selected] || ce.it;            // بعد commit العنصر نفسه ما زال في المصفوفة
    const target = placed.find((q) => q === ce.it) || it;
    let bmp;
    if (ce.isText) {
      const s = ce.src, r = ce.rect;
      target.cropN = { x: r.x / s.width, y: r.y / s.height, w: r.w / s.width, h: r.h / s.height };
      bmp = cropByFraction(s, target.cropN);
    } else {
      target.crop = { ...ce.rect };
      bmp = renderGraphic(ce.src, target.style, target.crop);
    }
    const key = uid(); bitmaps.set(key, bmp);
    const R = { x: ce.fx + ce.rect.x * ce.kx, y: ce.fy + ce.rect.y * ce.ky, w: ce.rect.w * ce.kx, h: ce.rect.h * ce.ky };
    const cp = rotAbout(ce.c, ce.rot, R.x + R.w / 2, R.y + R.h / 2);   // المركز الجديد على الصفحة
    target.key = key; target.w = bmp.width * ce.kx; target.h = bmp.height * ce.ky;
    target.x = cp.x - target.w / 2; target.y = cp.y - target.h / 2;
    syncSize(target); draw();
  }
  function cropByFraction(src, n) {
    const x = Math.round(n.x * src.width), y = Math.round(n.y * src.height);
    const w = Math.max(1, Math.round(n.w * src.width)), h = Math.max(1, Math.round(n.h * src.height));
    const c = Imaging.makeCanvas(w, h); c.getContext("2d").drawImage(src, x, y, w, h, 0, 0, w, h);
    return c;
  }
  /** رسم عنصر مع تدويره حول مركزه */
  function drawItem(c2d, p) {
    const img = bitmaps.get(p.key); if (!img) return;
    const c = center(p);
    c2d.save(); c2d.globalAlpha = p.style?.opacity ?? 1;
    c2d.translate(c.x, c.y); c2d.rotate(p.rot || 0);
    c2d.drawImage(img, -p.w / 2, -p.h / 2, p.w, p.h);
    c2d.restore();
  }
  /** إلغاء ما بدأه الإصبع الأول عند القرص بإصبعين */
  function cancelAct() {
    if (!act) return;
    if (undo.length) restore(undo.pop());
    act = null;
  }

  let act = null, lastTap = 0;
  cv.addEventListener("pointerdown", (e) => {
    const p = pt(e);
    cv.setPointerCapture(e.pointerId);
    if (cropEdit) { cropDown(p); return; }
    if (eyedrop) {
      const tmp = Imaging.makeCanvas(1, 1).getContext("2d"); tmp.drawImage(base, p.x, p.y, 1, 1, 0, 0, 1, 1);
      const d = tmp.getImageData(0, 0, 1, 1).data;
      pen.color = "#" + [d[0], d[1], d[2]].map((v) => v.toString(16).padStart(2, "0")).join("");
      eyedrop = false; if (mode === "eraser") mode = "pen"; markSwatch(); toast("تم التقاط اللون"); return;
    }
    if (mode === "pen" || mode === "eraser") {
      commit();
      const st = mode === "pen" ? { type: "pen", color: pen.color, size: penPx(), opacity: pen.opacity, points: [p] } : { type: "erase", size: penPx() * 3, points: [p] };
      strokes = [...strokes, st]; act = { kind: "draw", st }; drawStroke(pctx, st); draw(); return;
    }
    // توقيع: تغيير الحجم أو التحريك أو التحديد
    if (selected >= 0) {
      const q = placed[selected];
      if (grab(p, rotateHandle(q), q)) { const c = center(q); commit(); act = { kind: "rotate", q, a0: Math.atan2(p.y - c.y, p.x - c.x), rot0: q.rot || 0 }; draw(); return; }
      if (grab(p, resizeHandle(q), q)) { const c = center(q); commit(); act = { kind: "resize", q, d0: Math.hypot(p.x - c.x, p.y - c.y) || 1, w0: q.w, h0: q.h }; return; }
      if (showSides(q)) for (const [side, hd] of sideHandles(q)) if (grab(p, hd, q)) {
        // الضلع المقابل يبقى ثابتاً
        const opp = { right: [q.x, q.y + q.h / 2], left: [q.x + q.w, q.y + q.h / 2], bottom: [q.x + q.w / 2, q.y], top: [q.x + q.w / 2, q.y + q.h] }[side];
        commit(); act = { kind: "side", q, side, anchor: toPage(q, opp[0], opp[1]) }; return;
      }
    }
    for (let i = placed.length - 1; i >= 0; i--) {
      const q = placed[i];
      if (inside(q, p)) {
        const now = Date.now();
        if (selected === i && q.kind === "text" && now - (lastTap || 0) < 350) { lastTap = 0; editTextOf(i); return; }
        lastTap = now;
        selected = i; commit(); act = { kind: "move", q, dx: p.x - q.x, dy: p.y - q.y }; draw(); return;
      }
    }
    selected = -1; draw();
  });
  cv.addEventListener("pointermove", (e) => {
    if (!act) return;
    const p = pt(e);
    if (act.kind === "crop" || act.kind === "cropmove") { cropMove(p); return; }
    if (act.kind === "draw") {
      const pts = act.st.points, last = pts[pts.length - 1];
      pts.push(p);
      pctx.save(); pctx.globalCompositeOperation = act.st.type === "erase" ? "destination-out" : "source-over"; pctx.globalAlpha = act.st.type === "erase" ? 1 : act.st.opacity;
      pctx.strokeStyle = act.st.color || "#000"; pctx.lineWidth = act.st.size; pctx.lineCap = "round";
      pctx.beginPath(); pctx.moveTo(last.x, last.y); pctx.lineTo(p.x, p.y); pctx.stroke(); pctx.restore();
      if (act.st.opacity < 1) rebuildPen();
      draw();
    } else if (act.kind === "move") { act.q.x = p.x - act.dx; act.q.y = p.y - act.dy; draw(); }
    else if (act.kind === "rotate") {
      // العنصر يدور مع حركة الإصبع حول مركزه: السحب يميناً يدوّر يميناً، ويساراً يدوّر يساراً
      const c = center(act.q);
      let r = act.rot0 + (Math.atan2(p.y - c.y, p.x - c.x) - act.a0);
      const snap = Math.round(r / (Math.PI / 2)) * (Math.PI / 2);
      if (Math.abs(r - snap) < Math.PI / 60) r = snap;                  // التصاق عند 0° و90° و180°
      act.q.rot = r; draw();
    }
    else if (act.kind === "side") {
      const q = act.q, r = q.rot || 0, ux = { x: Math.cos(r), y: Math.sin(r) }, uy = { x: -Math.sin(r), y: Math.cos(r) };
      const A = act.anchor, dx = p.x - A.x, dy = p.y - A.y, min = 16 / view.s;
      let c;
      if (act.side === "right" || act.side === "left") {
        const sign = act.side === "right" ? 1 : -1, nw = Math.max(min, sign * (dx * ux.x + dy * ux.y));
        c = { x: A.x + sign * ux.x * nw / 2, y: A.y + sign * ux.y * nw / 2 }; q.w = nw;
      } else {
        const sign = act.side === "bottom" ? 1 : -1, nh = Math.max(min, sign * (dx * uy.x + dy * uy.y));
        c = { x: A.x + sign * uy.x * nh / 2, y: A.y + sign * uy.y * nh / 2 }; q.h = nh;
      }
      q.x = c.x - q.w / 2; q.y = c.y - q.h / 2;
      syncSize(q); draw();
    }
    else if (act.kind === "resize") {
      // التكبير والتصغير حول مركز العنصر (يعمل مع التدوير)
      const c = center(act.q), k = Math.max(0.05, Math.hypot(p.x - c.x, p.y - c.y) / act.d0);
      const w = Math.max(30, act.w0 * k), hh = w * act.h0 / act.w0;
      act.q.x = c.x - w / 2; act.q.y = c.y - hh / 2; act.q.w = w; act.q.h = hh;
      syncSize(act.q);
      draw();
    }
  });
  const up = () => { const wasRot = act && act.kind === "rotate"; act = null; if (wasRot) draw(); };
  cv.addEventListener("pointerup", up); cv.addEventListener("pointercancel", up);

  /* ---------- التواقيع المحفوظة ---------- */
  async function loadSigs() {
    const list = await listSignatures();
    const box = $(".sig-thumbs", el); box.innerHTML = "";
    for (const s of list) {
      if (!bitmaps.has(s.id)) bitmaps.set(s.id, await createImageBitmap(s.image));
      const u = URL.createObjectURL(s.image);
      const b = h(`<button class="sig-thumb" data-sig="${s.id}"><img src="${u}" alt="توقيع"></button>`);
      let t = null, long = false;
      b.addEventListener("pointerdown", () => { long = false; t = setTimeout(async () => {
        long = true;
        if (await confirmDlg("حذف التوقيع", "حذف هذا التوقيع المحفوظ؟")) { await deleteSignature(s.id); loadSigs(); }
      }, 550); });
      b.addEventListener("pointerup", () => clearTimeout(t)); b.addEventListener("pointerleave", () => clearTimeout(t));
      b.addEventListener("click", () => { if (!long) place(s); });
      box.appendChild(b);
    }
    $(".sig-hint", el).hidden = list.length > 0 && false;
  }
  function place(s) {
    commit();
    const w = W * 0.35, hh = w * (s.h / s.w);
    placed = [...placed, { key: s.id, src: s.id, kind: "sig", x: (W - w) / 2, y: (H - hh) / 2, w, h: hh,
      style: { size: hh / H * PAGE_PT, color: null, weight: 0, opacity: 1 } }];
    selected = placed.length - 1; draw();
    toast("اسحب العنصر لمكانه، واسحب الدائرة لتغيير الحجم");
  }

  /** يضع صورة (نص/أيقونة/صورة) في منتصف الصفحة. width: العرض المطلوب بكسلات الصفحة */
  function placeBitmap(bmp, kind, width, extra = {}) {
    commit();
    const key = uid();
    bitmaps.set(key, bmp);
    const w = Math.min(W * 0.92, width), hh = w * (bmp.height / bmp.width);
    placed = [...placed, { key, kind, x: (W - w) / 2, y: (H - hh) / 2, w, h: hh, ...extra }];
    selected = placed.length - 1; draw();
    toast("اسحب العنصر لمكانه، واسحب الدائرة لتغيير الحجم");
  }
  // حجم خط افتراضي مناسب للصفحة
  const lineH = () => Math.max(24, H / 32);

  /** نافذة كتابة الجملة فقط؛ التنسيق من الشريط العائم */
  async function askText(init = "") {
    const r = await dialog({
      title: init ? "تعديل النص" : "إضافة نص",
      body: `<textarea class="field-input note-area" dir="auto" placeholder="اكتب أي جملة أو كلمة…" style="min-height:110px">${esc(init)}</textarea>
        <p class="hint-text">بعد الإضافة استخدم شريط التنسيق العائم لتغيير نوع الخط وحجمه ولونه وسمكه وخلفيته.</p>`,
      buttons: [{ label: "إلغاء", value: null }, { label: init ? "حفظ" : "إضافة", primary: true, action: (b) => $("textarea", b).value.trim() || false }],
      onMount: (b) => setTimeout(() => $("textarea", b).focus(), 60),
    });
    return r || null;
  }
  // حجم الخط بالنقاط نسبةً لارتفاع الصفحة
  const textScale = (st) => (st.size / PAGE_PT * H) / TPX;

  async function addText() {
    const text = await askText();
    if (!text) return;
    const st = { ...defaultTextStyle(), text };
    const bmp = await renderText(st);
    placeBitmap(bmp, "text", bmp.width * textScale(st), { style: st });
  }
  /** يعيد رسم النص بعد تغيير تنسيقه مع إبقاء مركزه في مكانه */
  async function restyle(it) {
    const my = (it._seq = (it._seq || 0) + 1);
    const isText = it.kind === "text";
    let bmp;
    if (isText) {
      const full = await renderText(it.style);
      it.fullKey = uid(); bitmaps.set(it.fullKey, full);
      bmp = it.cropN ? cropByFraction(full, it.cropN) : full;      // القص يبقى بعد تغيير التنسيق
    } else bmp = renderGraphic(bitmaps.get(it.src), it.style, it.crop);
    if (my !== it._seq) return;
    const key = uid(); bitmaps.set(key, bmp);
    const cx = it.x + it.w / 2, cy = it.y + it.h / 2;
    let w, hh;
    if (isText) { hh = bmp.height * textScale(it.style); w = bmp.width * textScale(it.style); }
    else { hh = it.style.size / PAGE_PT * H; w = hh * bmp.width / bmp.height; }
    w *= it.ax || 1;                                                    // يحافظ على التمدد من مقابض الأضلاع
    Object.assign(it, { key, w, h: hh, x: cx - w / 2, y: cy - hh / 2 });
    draw();
  }
  async function editTextOf(i) {
    const it = placed[i]; if (!it || it.kind !== "text") return;
    const v = await askText(it.style.text);
    if (!v) return;
    commit();
    const cur = placed[i]; cur.style.text = v; selected = i;
    await restyle(cur);
  }
  let liveOn = false;
  function onTextStyle(patch, live) {
    if (selected < 0 || !placed[selected].style) return;
    if (!Object.keys(patch).length) { liveOn = false; return; }      // انتهى سحب شريط
    if (!live || !liveOn) { commit(); liveOn = live; }
    const it = placed[selected];
    Object.assign(it.style, patch);
    if (it.kind === "text" && !it.style.icon) rememberTextStyle(it.style);
    // الشفافية لا تحتاج إعادة رسم
    if (Object.keys(patch).length === 1 && "opacity" in patch) { draw(); return; }
    restyle(it);
  }

  async function addIcon() {
    let color = "#d32f2f";
    const r = await dialog({
      title: "أيقونة أو ختم",
      body: `<div class="swatches">${COLORS.filter((c) => c !== "#ffffff" && c !== "#ffeb3b").map((c) => `<button class="sw${c === color ? " on" : ""}" data-ic="${c}" style="background:${c}"></button>`).join("")}</div>
        <p class="hint-text">أيقونات (بلون مختار)</p>
        <div class="icon-grid">${SYMBOLS.map((g) => `<button data-sym="${g}">${g}</button>`).join("")}</div>
        <p class="hint-text">رموز ملوّنة</p>
        <div class="icon-grid">${EMOJIS.map((g) => `<button data-emo="${g}">${g}</button>`).join("")}</div>
        <p class="hint-text">أختام</p>
        <div class="stamp-grid">${(isEn() ? STAMPS_EN : STAMPS).map((t) => `<button data-stamp="${esc(t)}">${esc(t)}</button>`).join("")}</div>`,
      buttons: [{ label: "إلغاء", value: null }],
      onMount: (b, done) => {
        const paint = () => $$("[data-sym], .stamp-grid button", b).forEach((x) => { x.style.color = color; x.style.borderColor = x.dataset.stamp ? color : ""; });
        $$("[data-ic]", b).forEach((x) => (x.onclick = () => { color = x.dataset.ic; $$("[data-ic]", b).forEach((y) => y.classList.toggle("on", y === x)); paint(); }));
        $$("[data-sym]", b).forEach((x) => (x.onclick = () => done({ type: "sym", v: x.dataset.sym, color })));
        $$("[data-emo]", b).forEach((x) => (x.onclick = () => done({ type: "emo", v: x.dataset.emo })));
        $$("[data-stamp]", b).forEach((x) => (x.onclick = () => done({ type: "stamp", v: x.dataset.stamp, color })));
        paint();
      },
    });
    if (!r) return;
    // الأيقونات والأختام عناصر نصية: يتحكم بها شريط التنسيق بالكامل، ويمكن تعديل كلمات الختم
    const st = r.type === "stamp"
      ? { ...defaultTextStyle(), text: r.v, font: "Cairo", size: 36, color: r.color, bold: true, italic: false, underline: false, bg: "none", frame: "double", align: "center", opacity: 0.9, icon: true }
      : { ...defaultTextStyle(), text: r.v, font: "Cairo", size: 60, color: r.type === "sym" ? r.color : "#000000", bold: false, italic: false, underline: false, bg: "none", frame: false, align: "center", opacity: 1, icon: true };
    const bmp = await renderText(st);
    placeBitmap(bmp, "text", bmp.width * textScale(st), { style: st });
  }

  async function addImage() {
    const files = await pickFiles({ accept: "image/*" });
    if (!files.length) return;
    busy(true);
    try {
      const c = Imaging.scaleToMax(await Imaging.loadFile(files[0]), 1600);
      busy(false);
      const key0 = uid(); bitmaps.set(key0, c);
      const w0 = W * 0.4, h0 = w0 * c.height / c.width;
      placeBitmap(c, "image", w0, { src: key0, style: { size: h0 / H * PAGE_PT, color: null, weight: 0, opacity: 1 } });
    } catch (e) { console.error(e); toast("تعذّر فتح الصورة"); }
    finally { busy(false); }
  }

  async function addSignature() {
    menu([
      { icon: "✍️", label: "ارسم التوقيع", action: () => drawSignature(async (c) => { const s = await saveSignature(c); await loadSigs(); place(s); }) },
      { icon: "🖼️", label: "امسح توقيعك ضوئيًا (من المعرض)", action: () => scanSignature(false) },
      { icon: "📷", label: "امسح توقيعك ضوئيًا (بالكاميرا)", action: () => scanSignature(true) },
    ], "إضافة توقيع");
  }
  async function scanSignature(camera) {
    const files = await pickFiles({ accept: "image/*", capture: camera ? "environment" : null });
    if (!files.length) return;
    busy(true); const canvas = await Imaging.loadFile(files[0]); busy(false);
    const item = { canvas, quad: Imaging.detectQuad(canvas) || Imaging.defaultQuad(canvas, 0.2) };
    openCrop(item, {
      title: "امسح توقيعك ضوئيًا", hint: "حدد التوقيع فقط ثم اضغط ✓",
      onConfirm: async () => {
        back();
        busy(true);
        const sig = await Imaging.extractSignatureAsync(Imaging.scaleToMax(await Imaging.warpAsync(item.canvas, item.quad), 1400));
        const s = await saveSignature(sig); busy(false);
        await loadSigs(); place(s);
      },
    });
  }

  function markSwatch() {
    penBar.setActive("eraser", mode === "eraser"); penBar.setActive("eye", eyedrop); penBar.refresh();
    $(".pen-msg", el).textContent = eyedrop ? "اضغط على الصورة لالتقاط اللون" : mode === "eraser" ? "الممحاة: امسح خطوط القلم بإصبعك" : "ارسم على الصفحة بإصبعك — الأدوات في الشريط العائم";
  }
  function setMode(m) {
    mode = m; selected = -1;
    $(".pen-hint", el).hidden = m === "none";
    if (m === "none") { penBar.hide(); eyedrop = false; } else penBar.show(pen, "pen");
    markSwatch(); draw();
  }

  el.addEventListener("click", async (e) => {
    const a = e.target.closest("[data-a]")?.dataset.a;
    if (a === "back") back();
    else if (a === "undo" && undo.length) { redo.push(snapshot()); restore(undo.pop()); }
    else if (a === "redo" && redo.length) { undo.push(snapshot()); restore(redo.pop()); }
    else if (a === "addsig") addSignature();
    else if (a === "addtext") addText();
    else if (a === "addicon") addIcon();
    else if (a === "addimage") addImage();
    else if (a === "edititem" && selected >= 0 && placed[selected].kind === "text") editTextOf(selected);
    else if (a === "deselect") { selected = -1; draw(); }
    else if (a === "dupitem" && selected >= 0) {
      commit(); const q = placed[selected];
      placed = [...placed, { ...q, x: Math.min(W - q.w, q.x + W * 0.04), y: Math.min(H - q.h, q.y + W * 0.04) }];
      selected = placed.length - 1; draw();
    }
    else if (a === "brush") setMode("pen");
    else if (a === "cropok" && cropEdit) applyCrop();
    else if (a === "cropcancel") endCrop();
    else if (a === "cropreset" && cropEdit) { cropEdit.rect = { x: 0, y: 0, w: cropEdit.src.width, h: cropEdit.src.height }; draw(); }
    else if (a === "eraser") setMode(mode === "eraser" ? "pen" : "eraser");
    else if (a === "pendone") setMode("none");
    else if (a === "eye") { eyedrop = true; markSwatch(); }
    else if (a === "delsig" && selected >= 0) { commit(); placed = placed.filter((_, i) => i !== selected); selected = -1; draw(); }
    else if (a === "save") {
      if (cropEdit) applyCrop();
      busy(true, "جارٍ الحفظ…");
      const out = Imaging.makeCanvas(W, H), o = out.getContext("2d");
      o.drawImage(base, 0, 0); o.drawImage(penLayer, 0, 0);
      placed.forEach((p) => drawItem(o, p));
      dirtyGuard = false;
      await onSave(out);
      busy(false); back();
    }
  });
  el.addEventListener("input", (e) => {
    const k = e.target.dataset.p;
    if (k === "size") pen.size = +e.target.value;
    if (k === "opacity") pen.opacity = +e.target.value;
    if (k === "custom") { pen.color = e.target.value; mode = "pen"; markSwatch(); }
  });

  let dirtyGuard = true;
  const tbar = createTextBar($(".an-stage", el), { onChange: onTextStyle, onEdit: () => editTextOf(selected), onTool: (t) => { if (t === "crop") startCrop(); } });
  // شريط القلم العائم: نفس تصميم شريط النص
  const penBar = createTextBar($(".an-stage", el), {
    onChange: (patch) => { Object.assign(pen, patch); if (("color" in patch) && mode === "eraser") mode = "pen"; markSwatch(); },
    onEdit: () => {},
    onTool: (t) => {
      if (t === "eraser") setMode(mode === "eraser" ? "pen" : "eraser");
      else if (t === "eye") { eyedrop = !eyedrop; markSwatch(); }
      else if (t === "done") setMode("none");
    },
  }, { posKey: "tscanner-penbar-pos" });
  const zoom = zoomable($(".an-stage", el), cv, {
    panOne: (e) => (cropEdit ? !cropHit(e) : mode === "none" && hitSig(e) < 0), dbl: false, host: $(".zhost", el),
    onGestureStart: cancelAct, onChange: () => requestAnimationFrame(draw),
  });
  const onResize = () => { zoom.reset(); layout(); };
  // عند تبدّل الأشرطة السفلية يتغير ارتفاع منطقة الصفحة: نعيد ضبط القياس
  new ResizeObserver(() => requestAnimationFrame(layout)).observe($(".an-stage", el));
  window.addEventListener("resize", onResize);
  push({
    el, unsaved: () => dirtyGuard && undo.length > 0, onShow: () => { requestAnimationFrame(layout); loadSigs(); },
    onBack: () => {
      if (!dirtyGuard || !undo.length) return true;
      confirmDlg("تجاهل التعديلات؟", "لن تُحفظ التواقيع والرسوم.", "تجاهل").then((ok) => { if (ok) { dirtyGuard = false; back(); } });
      return false;
    },
    onClose: () => window.removeEventListener("resize", onResize),
  });
}

/** لوحة رسم التوقيع */
function drawSignature(onDone) {
  const el = h(`<section>
    <header class="topbar"><button class="icon-btn" data-a="back" aria-label="رجوع">→</button><h1>ارسم التوقيع</h1>
      <button class="btn ghost small" data-a="clear">مسح</button><button class="btn primary small" data-a="save">حفظ</button></header>
    <div class="stage sigpad-stage"><canvas class="sigpad"></canvas><span class="sigpad-hint">وقّع هنا</span></div>
    <p class="hint-text pad">سيُحفظ التوقيع لاستخدامه لاحقاً في مستندات أخرى</p>
  </section>`);
  const cv = $(".sigpad", el), ctx = cv.getContext("2d");
  let drawing = false, any = false, last = null;
  function layout() {
    const st = $(".sigpad-stage", el);
    const dpr = window.devicePixelRatio || 1;
    cv.style.width = st.clientWidth - 24 + "px"; cv.style.height = Math.min(st.clientHeight - 24, (st.clientWidth - 24) * 0.6) + "px";
    cv.width = (st.clientWidth - 24) * dpr; cv.height = parseFloat(cv.style.height) * dpr;
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0); ctx.lineCap = "round"; ctx.lineJoin = "round"; ctx.strokeStyle = "#111"; ctx.lineWidth = 3.2;
  }
  const pt = (e) => { const r = cv.getBoundingClientRect(); return { x: e.clientX - r.left, y: e.clientY - r.top }; };
  cv.addEventListener("pointerdown", (e) => { drawing = true; any = true; last = pt(e); cv.setPointerCapture(e.pointerId); $(".sigpad-hint", el).hidden = true; ctx.beginPath(); ctx.arc(last.x, last.y, 1.4, 0, 7); ctx.fillStyle = "#111"; ctx.fill(); });
  cv.addEventListener("pointermove", (e) => { if (!drawing) return; const p = pt(e); ctx.beginPath(); ctx.moveTo(last.x, last.y); ctx.lineTo(p.x, p.y); ctx.stroke(); last = p; });
  cv.addEventListener("pointerup", () => (drawing = false));
  el.addEventListener("click", (e) => {
    const a = e.target.closest("[data-a]")?.dataset.a;
    if (a === "back") back();
    else if (a === "clear") { ctx.clearRect(0, 0, cv.width, cv.height); any = false; $(".sigpad-hint", el).hidden = false; }
    else if (a === "save") {
      if (!any) { toast("ارسم توقيعك أولاً"); return; }
      // قص الفراغات حول التوقيع
      const d = ctx.getImageData(0, 0, cv.width, cv.height).data;
      let minX = cv.width, minY = cv.height, maxX = 0, maxY = 0;
      for (let y = 0; y < cv.height; y++) for (let x = 0; x < cv.width; x++) if (d[(y * cv.width + x) * 4 + 3] > 10) { if (x < minX) minX = x; if (x > maxX) maxX = x; if (y < minY) minY = y; if (y > maxY) maxY = y; }
      const pad = 10; minX = Math.max(0, minX - pad); minY = Math.max(0, minY - pad); maxX = Math.min(cv.width - 1, maxX + pad); maxY = Math.min(cv.height - 1, maxY + pad);
      const out = Imaging.makeCanvas(maxX - minX + 1, maxY - minY + 1);
      out.getContext("2d").drawImage(cv, minX, minY, out.width, out.height, 0, 0, out.width, out.height);
      back(); onDone(out);
    }
  });
  push({ el, onShow: () => requestAnimationFrame(layout) });
}

/* ---------- رسم النصوص والأيقونات والأختام كصور ---------- */
const TEXT_PX = 96;
const SYMBOLS = ["✓", "✔", "✗", "✘", "★", "☆", "●", "○", "■", "□", "☑", "☒", "➜", "←", "↑", "↓", "↔", "⚠", "♥", "✚", "✱", "①", "②", "③"];
const EMOJIS = ["✅", "❌", "⭐", "📌", "❗", "❓", "👍", "👎", "✋", "🔴", "🟢", "🔵", "📎", "📅", "☎️", "✉️"];
const STAMPS_EN = ["APPROVED", "REJECTED", "URGENT", "CONFIDENTIAL", "RECEIVED", "PAID", "CERTIFIED COPY", "FOR REVIEW", "REVIEWED", "COPY", "DRAFT", "VOID"];
const STAMPS = ["تمت الموافقة", "مرفوض", "عاجل", "سري", "تم الاستلام", "مدفوع", "نسخة طبق الأصل", "للاطلاع", "مراجعة", "APPROVED", "PAID", "COPY"];
const hasArabic = (t) => /[\u0600-\u06FF]/.test(t);

function makeGlyphBitmap(g, color) {
  const size = 220, c = Imaging.makeCanvas(size, size), x = c.getContext("2d");
  x.font = `${size * 0.8}px "Segoe UI Symbol", "Apple Color Emoji", "Noto Color Emoji", "Segoe UI Emoji", Cairo, sans-serif`;
  x.textAlign = "center"; x.textBaseline = "middle"; x.fillStyle = color || "#000";
  x.fillText(g, size / 2, size / 2 + size * 0.04);
  return trim(c);
}

function makeStampBitmap(text, color) {
  const m = document.createElement("canvas").getContext("2d");
  const font = `800 ${TEXT_PX}px Cairo, sans-serif`; m.font = font;
  const tw = m.measureText(text).width, pad = 46, w = Math.ceil(tw + pad * 2), hh = Math.ceil(TEXT_PX * 1.7);
  const c = Imaging.makeCanvas(w, hh), x = c.getContext("2d");
  x.globalAlpha = 0.88; x.strokeStyle = color; x.fillStyle = color;
  x.lineWidth = 9; roundRect(x, 6, 6, w - 12, hh - 12, 22); x.stroke();
  x.lineWidth = 3; roundRect(x, 20, 20, w - 40, hh - 40, 14); x.stroke();
  x.font = font; x.textAlign = "center"; x.textBaseline = "middle"; x.direction = hasArabic(text) ? "rtl" : "ltr";
  x.fillText(text, w / 2, hh / 2 + TEXT_PX * 0.06);
  return c;
}

function roundRect(x, l, t, w, h, r) {
  x.beginPath(); x.moveTo(l + r, t); x.arcTo(l + w, t, l + w, t + h, r); x.arcTo(l + w, t + h, l, t + h, r);
  x.arcTo(l, t + h, l, t, r); x.arcTo(l, t, l + w, t, r); x.closePath();
}

function trim(c) {
  const d = c.getContext("2d").getImageData(0, 0, c.width, c.height).data;
  let a = c.width, b = c.height, e = -1, f = -1;
  for (let y = 0; y < c.height; y++) for (let x = 0; x < c.width; x++) if (d[(y * c.width + x) * 4 + 3] > 8) { if (x < a) a = x; if (x > e) e = x; if (y < b) b = y; if (y > f) f = y; }
  if (e < 0) return c;
  const o = Imaging.makeCanvas(e - a + 9, f - b + 9);
  o.getContext("2d").drawImage(c, a - 4, b - 4, o.width, o.height, 0, 0, o.width, o.height);
  return o;
}
