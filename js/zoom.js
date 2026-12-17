// التكبير والتصغير: إصبعان على الجوال، عجلة الفأرة وأزرار ولوحة المفاتيح على الكمبيوتر، نقر مزدوج، وسحب للتحريك
const instances = [];

/**
 * stage: العنصر الحاوي (يقص المحتوى)، target: العنصر الذي يُكبَّر (صورة أو Canvas)
 * opts: {
 *   panOne(e): هل يحرّك إصبع واحد الصورة؟ (افتراضياً عند التكبير فقط)
 *   panAtOne: السماح بالتحريك بإصبع واحد حتى بدون تكبير
 *   onGestureStart(): يُستدعى عند بدء القرص بإصبعين (لإلغاء رسم/سحب بدأ بالإصبع الأول)
 *   onChange(scale), controls: إظهار أزرار + − ⤢، dbl: النقر المزدوج، max: أقصى تكبير
 * }
 */
export function zoomable(stage, target, opts = {}) {
  const max = opts.max || 8;
  let s = 1, tx = 0, ty = 0;
  const pts = new Map();
  let g = null; // {type:"pinch"|"pan"|"wait", ...}

  target.style.transformOrigin = "0 0";
  target.style.willChange = "transform";

  const base = () => ({ x: target.offsetLeft, y: target.offsetTop, w: target.offsetWidth, h: target.offsetHeight });
  const local = (cx, cy) => { const r = stage.getBoundingClientRect(); return { x: cx - r.left, y: cy - r.top }; };

  function clamp() {
    const b = base(), W = stage.clientWidth, H = stage.clientHeight;
    const cw = b.w * s, ch = b.h * s;
    if (cw <= W) tx = W / 2 - b.x - cw / 2; else tx = Math.min(-b.x, Math.max(W - b.x - cw, tx));
    if (ch <= H) ty = H / 2 - b.y - ch / 2; else ty = Math.min(-b.y, Math.max(H - b.y - ch, ty));
    if (s <= 1.001) { s = 1; tx = 0; ty = 0; }
  }
  function apply(animate = false) {
    clamp();
    target.style.transition = animate ? "transform .18s ease-out" : "none";
    target.style.transform = s === 1 ? "" : `translate(${tx}px, ${ty}px) scale(${s})`;
    stage.classList.toggle("is-zoomed", s > 1);
    if (pct) pct.textContent = Math.round(s * 100) + "%";
    opts.onChange && opts.onChange(s);
  }
  /** تكبير حول نقطة داخل الحاوية */
  function zoomAt(newS, px, py, animate) {
    newS = Math.max(1, Math.min(max, newS));
    const b = base();
    const lx = (px - b.x - tx) / s, ly = (py - b.y - ty) / s;
    s = newS;
    tx = px - b.x - s * lx; ty = py - b.y - s * ly;
    apply(animate);
  }
  const center = () => ({ x: stage.clientWidth / 2, y: stage.clientHeight / 2 });

  /* ---------- اللمس والفأرة ---------- */
  const stop = (e) => { e.stopPropagation(); if (e.cancelable) e.preventDefault(); };
  function onDown(e) {
    if (e.target.closest && e.target.closest("[data-nozoom]")) return;
    pts.set(e.pointerId, local(e.clientX, e.clientY));
    if (pts.size === 2) {
      const [a, b] = [...pts.values()];
      g = { type: "pinch", d0: Math.hypot(a.x - b.x, a.y - b.y) || 1, s0: s, mid: { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 } };
      const bb = base();
      g.lx = (g.mid.x - bb.x - tx) / s; g.ly = (g.mid.y - bb.y - ty) / s;
      opts.onGestureStart && opts.onGestureStart();
      stop(e);
    } else if (pts.size === 1 && (s > 1 || opts.panAtOne) && (!opts.panOne || opts.panOne(e))) {
      g = { type: "pan-maybe", id: e.pointerId, p0: local(e.clientX, e.clientY), t0: { x: tx, y: ty } };
    } else if (pts.size > 2 || (g && g.type === "wait")) stop(e);
  }
  function onMove(e) {
    if (!pts.has(e.pointerId)) return;
    const p = local(e.clientX, e.clientY);
    pts.set(e.pointerId, p);
    if (!g) return;
    if (g.type === "pinch" && pts.size >= 2) {
      const [a, b] = [...pts.values()];
      const d = Math.hypot(a.x - b.x, a.y - b.y);
      const mid = { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 };
      s = Math.max(1, Math.min(max, g.s0 * d / g.d0));
      const bb = base();
      tx = mid.x - bb.x - s * g.lx; ty = mid.y - bb.y - s * g.ly;
      apply(); stop(e);
    } else if ((g.type === "pan-maybe" || g.type === "pan") && e.pointerId === g.id) {
      const dx = p.x - g.p0.x, dy = p.y - g.p0.y;
      if (g.type === "pan-maybe" && Math.hypot(dx, dy) > 5) { g.type = "pan"; try { stage.setPointerCapture(e.pointerId); } catch (_) {} }
      if (g.type === "pan") { tx = g.t0.x + dx; ty = g.t0.y + dy; apply(); stop(e); }
    } else if (g.type === "wait") stop(e);
  }
  function onUp(e) {
    if (!pts.has(e.pointerId)) return;
    pts.delete(e.pointerId);
    if (!g) return;
    if (g.type === "pinch") { stop(e); g = pts.size ? { type: "wait" } : null; }
    else if (g.type === "pan") { stop(e); g = null; suppressClick = true; setTimeout(() => (suppressClick = false), 60); }
    else if (g.type === "wait") { stop(e); if (!pts.size) g = null; }
    else g = null;
  }
  let suppressClick = false;
  stage.addEventListener("pointerdown", onDown, true);
  stage.addEventListener("pointermove", onMove, true);
  stage.addEventListener("pointerup", onUp, true);
  stage.addEventListener("pointercancel", onUp, true);
  stage.addEventListener("click", (e) => { if (suppressClick) { e.stopPropagation(); e.preventDefault(); } }, true);

  stage.addEventListener("wheel", (e) => {
    if (e.target.closest && e.target.closest("[data-nozoom]")) return;
    e.preventDefault();
    const p = local(e.clientX, e.clientY);
    const k = Math.exp(-(e.deltaMode === 1 ? e.deltaY * 30 : e.deltaY) * 0.0018);
    zoomAt(s * k, p.x, p.y);
  }, { passive: false });

  if (opts.dbl !== false) {
    stage.addEventListener("dblclick", (e) => {
      const p = local(e.clientX, e.clientY);
      if (s > 1.05) { s = 1; apply(true); } else zoomAt(2.5, p.x, p.y, true);
    });
  }

  /* ---------- الأزرار ---------- */
  let pct = null;
  if (opts.controls !== false) {
    const ctl = document.createElement("div");
    ctl.className = "zoom-ctl" + (opts.host ? " in-bar" : "");
    ctl.innerHTML = `<button data-z="out" aria-label="تصغير">−</button><button data-z="fit" class="zpct" aria-label="ملاءمة الشاشة" title="ملاءمة الشاشة">100%</button><button data-z="in" aria-label="تكبير">+</button>`;
    pct = ctl.querySelector(".zpct");
    ctl.addEventListener("pointerdown", (e) => e.stopPropagation(), true);
    ctl.addEventListener("click", (e) => {
      e.stopPropagation();
      const z = e.target.closest("[data-z]")?.dataset.z;
      const c = center();
      if (z === "in") zoomAt(s * 1.4, c.x, c.y, true);
      else if (z === "out") zoomAt(s / 1.4, c.x, c.y, true);
      else if (z === "fit") { s = 1; apply(true); }
    });
    (opts.host || stage).appendChild(ctl);
  }

  const api = {
    get scale() { return s; },
    zoomIn() { const c = center(); zoomAt(s * 1.4, c.x, c.y, true); },
    zoomOut() { const c = center(); zoomAt(s / 1.4, c.x, c.y, true); },
    reset(animate = false) { s = 1; tx = 0; ty = 0; pts.clear(); g = null; apply(animate); },
    isActive: () => !!stage.closest(".screen.active") && stage.offsetParent !== null && (!opts.isCurrent || opts.isCurrent()),
    get busy() { return !!g && g.type !== "pan-maybe"; },
  };
  instances.push(api);
  return api;
}

// لوحة المفاتيح على الكمبيوتر: + و − و 0
addEventListener("keydown", (e) => {
  if (/INPUT|TEXTAREA/.test(document.activeElement?.tagName)) return;
  const inst = [...instances].reverse().find((i) => i.isActive());
  if (!inst) return;
  if (e.key === "+" || e.key === "=") { inst.zoomIn(); e.preventDefault(); }
  else if (e.key === "-" || e.key === "_") { inst.zoomOut(); e.preventDefault(); }
  else if (e.key === "0") { inst.reset(true); e.preventDefault(); }
});
