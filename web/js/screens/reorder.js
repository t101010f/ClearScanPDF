// ترتيب الصفحات: تحديد متعدد ونقل للبداية/النهاية/رقم، تقديم وتأخير، حذف، سحب وإفلات
import { $, $$, h, push, back, toast, confirmDlg, promptDlg, busy } from "../ui.js";
import { getPages, reorderPages } from "../store.js";
import { DB } from "../db.js";

export async function openReorder(doc, onSaved, prepare) {
  const original = await getPages(doc.id);
  let pages = [...original];
  const deleted = [];
  let sel = new Set();
  let dirty = false;
  const urls = new Map(original.map((p) => [p.id, URL.createObjectURL(p.thumb)]));

  const el = h(`<section>
    <header class="topbar"><button class="icon-btn" data-a="back" aria-label="رجوع">→</button><h1 class="ro-title"></h1>
      <button class="icon-btn" data-a="all" aria-label="تحديد الكل">☑️</button>
      <button class="btn primary small" data-a="save">حفظ الترتيب</button></header>
    <p class="hint-text pad">اضغط على الصفحات لتحديدها (يمكن تحديد أكثر من صفحة)، ثم حرّكها بالأزرار أو بالضغط المطوّل والسحب</p>
    <main class="ro-grid"></main>
    <div class="toolrow ro-tools">
      <button class="tool" data-a="start"><span>⏮</span>إلى البداية</button>
      <button class="tool" data-a="fwd"><span>▶︎</span>تقديم</button>
      <button class="tool" data-a="bwd"><span>◀︎</span>تأخير</button>
      <button class="tool" data-a="end"><span>⏭</span>إلى النهاية</button>
      <button class="tool" data-a="to"><span>#</span>نقل إلى رقم</button>
      <button class="tool danger" data-a="del"><span>🗑️</span>حذف المحدد</button>
    </div>
  </section>`);
  const grid = $(".ro-grid", el);

  function render() {
    $(".ro-title", el).textContent = sel.size ? `${sel.size} محددة من ${pages.length}` : `ترتيب الصفحات (${pages.length})`;
    grid.innerHTML = "";
    pages.forEach((p, i) => grid.appendChild(h(`<div class="ro-item${sel.has(p.id) ? " on" : ""}" data-id="${p.id}"><img src="${urls.get(p.id)}" alt="" draggable="false"><span class="num">${i + 1}</span>${sel.has(p.id) ? `<span class="tick">✓</span>` : ""}</div>`)));
    $$(".ro-tools .tool", el).forEach((b) => (b.disabled = !sel.size));
  }

  function moveSelected(fn) {
    const chosen = pages.filter((p) => sel.has(p.id));
    const rest = pages.filter((p) => !sel.has(p.id));
    pages = fn(chosen, rest); dirty = true; render();
  }
  function step(dir) {
    const arr = [...pages];
    const idxs = arr.map((p, i) => (sel.has(p.id) ? i : -1)).filter((i) => i >= 0);
    if (dir < 0) { for (const i of idxs) if (i > 0 && !sel.has(arr[i - 1].id)) [arr[i - 1], arr[i]] = [arr[i], arr[i - 1]]; }
    else { for (const i of idxs.reverse()) if (i < arr.length - 1 && !sel.has(arr[i + 1].id)) [arr[i + 1], arr[i]] = [arr[i], arr[i + 1]]; }
    pages = arr; dirty = true; render();
  }

  // ضغط مطوّل ثم سحب لتغيير المكان
  let pressT = null, dragging = null;
  grid.addEventListener("pointerdown", (e) => {
    const it = e.target.closest(".ro-item"); if (!it) return;
    const startX = e.clientX, startY = e.clientY;
    pressT = setTimeout(() => {
      dragging = { id: it.dataset.id, el: it }; it.classList.add("dragging");
      grid.setPointerCapture(e.pointerId);
      navigator.vibrate && navigator.vibrate(30);
    }, 380);
    const cancel = (ev) => { if (Math.hypot(ev.clientX - startX, ev.clientY - startY) > 10 && !dragging) { clearTimeout(pressT); grid.removeEventListener("pointermove", cancel); } };
    grid.addEventListener("pointermove", cancel);
  });
  grid.addEventListener("pointermove", (e) => {
    if (!dragging) return;
    e.preventDefault();
    const over = document.elementFromPoint(e.clientX, e.clientY)?.closest(".ro-item");
    if (over && over.dataset.id !== dragging.id) {
      const from = pages.findIndex((p) => p.id === dragging.id), to = pages.findIndex((p) => p.id === over.dataset.id);
      const [p] = pages.splice(from, 1); pages.splice(to, 0, p); dirty = true;
      render(); dragging.el = grid.querySelector(`[data-id="${dragging.id}"]`); dragging.el.classList.add("dragging");
    }
  });
  const endDrag = () => { clearTimeout(pressT); if (dragging) { dragging = null; render(); grid.dataset.justDragged = "1"; setTimeout(() => delete grid.dataset.justDragged, 50); } };
  grid.addEventListener("pointerup", endDrag); grid.addEventListener("pointercancel", endDrag);

  el.addEventListener("click", async (e) => {
    const it = e.target.closest(".ro-item");
    if (it && !grid.dataset.justDragged) { const id = it.dataset.id; sel.has(id) ? sel.delete(id) : sel.add(id); render(); return; }
    const a = e.target.closest("[data-a]")?.dataset.a;
    if (a === "back") back();
    else if (a === "all") { sel = sel.size === pages.length ? new Set() : new Set(pages.map((p) => p.id)); render(); }
    else if (a === "start") moveSelected((c, r) => [...c, ...r]);
    else if (a === "end") moveSelected((c, r) => [...r, ...c]);
    else if (a === "fwd") step(-1);
    else if (a === "bwd") step(1);
    else if (a === "to") {
      const v = await promptDlg(`نقل ${sel.size} صفحة إلى رقم`, "", `رقم الصفحة (1 – ${pages.length})`, { type: "number" });
      const n = parseInt(v, 10);
      if (!n || n < 1 || n > pages.length) { if (v !== null) toast("رقم غير صحيح"); return; }
      moveSelected((c, r) => { const at = Math.min(n - 1, r.length); return [...r.slice(0, at), ...c, ...r.slice(at)]; });
    } else if (a === "del") {
      if (sel.size >= pages.length) { toast("لا يمكن حذف كل الصفحات"); return; }
      if (!(await confirmDlg("حذف المحدد", `سيتم حذف ${sel.size} صفحة عند حفظ الترتيب.`))) return;
      deleted.push(...pages.filter((p) => sel.has(p.id))); pages = pages.filter((p) => !sel.has(p.id)); sel = new Set(); dirty = true; render();
    } else if (a === "save") {
      busy(true);
      // عند الاحتفاظ بالأصل: يُطبَّق الترتيب على نسخة جديدة
      const t = prepare ? await prepare() : { doc, map: null };
      const pick = (p) => (t.map ? t.map.get(p.id) : p);
      for (const p of deleted) await DB.del("pages", pick(p).id);
      await reorderPages(t.doc, pages.map(pick));
      busy(false); dirty = false;
      if (!t.forked) toast("تم حفظ الترتيب");
      back(); onSaved && onSaved(t);
    }
  });

  push({
    el, unsaved: () => dirty, onShow: render,
    onBack: () => {
      if (!dirty) return true;
      confirmDlg("تجاهل التغييرات؟", "لن يُحفظ الترتيب الجديد.", "تجاهل").then((ok) => { if (ok) { dirty = false; back(); } });
      return false;
    },
    onClose: () => urls.forEach(URL.revokeObjectURL),
  });
}
