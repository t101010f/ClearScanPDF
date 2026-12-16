// عارض المستند: الصفحات، القوائم، الملاحظة، متحسس النص، الترجمة
import { $, $$, h, esc, push, back, toast, busy, menu, dialog, confirmDlg, sheet, plural, fmtSize } from "../ui.js";
import { getDoc, getPages, deletePage, touch, trashDocs, updatePageImage, createDoc, pageRecord, addPages, forkDoc, contentChanged } from "../store.js";
import { DB } from "../db.js";
import { OPTIONS, settings } from "../settings.js";
import { startCapture, editSavedPage } from "./capture.js";
import { openReorder } from "./reorder.js";
import { openAnnotate } from "./annotate.js";
import { openExport } from "./exportscreen.js";
import { renameDocDlg, emailDoc, printDoc, saveToGallery } from "../actions.js";
import { recognize, ensureTranslator, translatePage, modelState } from "../ocr.js";
import { Imaging } from "../imaging.js";
import { zoomable } from "../zoom.js";

export async function openViewer(docId, startIndex = 0) {
  let doc = await getDoc(docId);
  let pages = [];
  let idx = startIndex;
  const urls = [];

  const el = h(`<section class="viewer">
    <header class="topbar">
      <button class="icon-btn" data-a="back" aria-label="رجوع">→</button>
      <h1 class="v-title"></h1>
      <button class="icon-btn" data-a="edit" aria-label="قص وتعديل الصفحة" title="قص وتعديل الصفحة"><svg viewBox="0 0 24 24" width="26" height="26" fill="currentColor" aria-hidden="true"><path d="M17 15h2V7c0-1.1-.9-2-2-2H9v2h8v8zM7 17V1H5v4H1v2h4v10c0 1.1.9 2 2 2h10v4h2v-4h4v-2H7z"/></svg></button>
      <button class="icon-btn" data-a="sign" aria-label="إضافة توقيع">✍️</button>
      <button class="icon-btn" data-a="opts" aria-label="خيارات">⋮</button>
    </header>
    <div class="pager"><div class="track"></div></div>
    <div class="v-nav">
      <button class="icon-btn" data-a="prev" aria-label="الصفحة السابقة">›</button>
      <span class="v-indicator"></span>
      <button class="icon-btn" data-a="next" aria-label="الصفحة التالية">‹</button>
      <span class="v-sep"></span>
      <button class="icon-btn" data-a="zout" aria-label="تصغير">−</button>
      <span class="v-zoom">100%</span>
      <button class="icon-btn" data-a="zin" aria-label="تكبير">+</button>
      <button class="icon-btn" data-a="zfit" aria-label="ملاءمة الشاشة">⤢</button>
    </div>
    <footer class="actionbar">
      <button data-a="note"><span>📝</span>ملاحظة</button>
      <button data-a="ocr"><span>🔤</span>متحسس النص</button>
      <button data-a="translate"><span>🌐</span>ترجمة</button>
      <button data-a="share"><span>↗️</span>مشاركة</button>
      <button data-a="more"><span>⋯</span>المزيد</button>
    </footer>
  </section>`);
  const pager = $(".pager", el), track = $(".track", el);
  let zooms = [];

  async function load(keepIdx = true) {
    doc = await getDoc(docId);
    pages = await getPages(docId);
    urls.forEach(URL.revokeObjectURL); urls.length = 0;
    track.innerHTML = ""; zooms = [];
    $(".v-title", el).textContent = doc.title;
    if (!pages.length) track.appendChild(h(`<p class="empty-note">لا توجد صفحات في هذا المستند</p>`));
    pages.forEach((p, i) => {
      const u = URL.createObjectURL(p.image); urls.push(u);
      // كل صفحة تُعرض كورقة PDF بمقاسها واتجاهها، والصورة داخلها كما ستخرج في الملف
      const pg = h(`<div class="pg" data-i="${i}"><div class="paper"><img src="${u}" alt="صفحة ${i + 1}" draggable="false"></div></div>`);
      track.appendChild(pg);
      zooms.push(zoomable(pg, $(".paper", pg), { controls: false, isCurrent: () => i === idx, onChange: (z) => { if (i === idx) zoomLabel(z); } }));
    });
    idx = keepIdx ? Math.min(idx, Math.max(0, pages.length - 1)) : 0;
    requestAnimationFrame(sizePapers);
    go(idx, false);
  }
  function zoomLabel(z) { $(".v-zoom", el).textContent = Math.round(z * 100) + "%"; }
  /** الانتقال لصفحة (الصفحة التالية على اليسار كما في الكتب العربية) */
  function go(i, animate = true) {
    if (!pages.length) { indicator(); return; }
    i = Math.max(0, Math.min(pages.length - 1, i));
    if (i !== idx && zooms[idx]) zooms[idx].reset();
    idx = i;
    track.style.transition = animate ? "transform .25s ease-out" : "none";
    track.style.transform = `translateX(${idx * 100}%)`;
    indicator(); zoomLabel(zooms[idx] ? zooms[idx].scale : 1);
  }
  function indicator() {
    $(".v-indicator", el).textContent = pages.length ? `الصفحة ${idx + 1} من ${pages.length}` : "";
    $('[data-a="prev"]', el).disabled = idx <= 0;
    $('[data-a="next"]', el).disabled = idx >= pages.length - 1;
  }
  // سحب بإصبع واحد لتقليب الصفحات (عندما لا تكون الصفحة مكبّرة)
  let sw = null;
  const fingers = new Set();
  pager.addEventListener("pointerdown", (e) => {
    fingers.add(e.pointerId);
    if (fingers.size > 1 || (zooms[idx] && zooms[idx].scale > 1)) { sw = null; track.style.transform = `translateX(${idx * 100}%)`; return; }
    sw = { id: e.pointerId, x0: e.clientX, y0: e.clientY, dx: 0, active: false };
  }, true);
  pager.addEventListener("pointermove", (e) => {
    if (!sw || e.pointerId !== sw.id || fingers.size > 1) return;
    sw.dx = e.clientX - sw.x0;
    if (!sw.active && Math.abs(sw.dx) > 8 && Math.abs(sw.dx) > Math.abs(e.clientY - sw.y0)) sw.active = true;
    if (sw.active) {
      let dx = sw.dx;
      if ((idx === 0 && dx < 0) || (idx === pages.length - 1 && dx > 0)) dx /= 3; // مقاومة عند الأطراف
      track.style.transition = "none";
      track.style.transform = `translateX(calc(${idx * 100}% + ${dx}px))`;
    }
  });
  const endSwipe = (e) => {
    fingers.delete(e.pointerId);
    if (!sw || e.pointerId !== sw.id) return;
    const w = pager.clientWidth;
    if (sw.active && Math.abs(sw.dx) > Math.min(80, w * 0.18)) go(idx + (sw.dx > 0 ? 1 : -1));
    else go(idx);
    sw = null;
  };
  pager.addEventListener("pointerup", endSwipe);
  pager.addEventListener("pointercancel", endSwipe);
  // أسهم لوحة المفاتيح على الكمبيوتر
  const onKey = (e) => {
    if (!el.classList.contains("active") || /INPUT|TEXTAREA/.test(document.activeElement?.tagName) || document.querySelector(".dlg-wrap, .sheet")) return;
    if (e.key === "ArrowLeft") go(idx + 1); else if (e.key === "ArrowRight") go(idx - 1);
  };
  addEventListener("keydown", onKey);
  /** مقاس الورقة لكل صفحة حسب إعداد صفحة PDF للمستند (أو الإعداد العام) */
  function paperSize(p) {
    const st = settings(), key = doc.pdfPageSize || st.pdfPageSize || "A4", ori = doc.pdfOrientation || st.pdfOrientation || "AUTO";
    if (key === "FIT_CONTENT") return [p.w, p.h];
    let [, pw, ph] = OPTIONS.pdfPageSize[key];
    if (ori === "LANDSCAPE" || (ori === "AUTO" && p.w > p.h)) [pw, ph] = [ph, pw];
    return [pw, ph];
  }
  function sizePapers() {
    const fit = { FIT: "contain", FILL: "cover", STRETCH: "fill" }[settings().pdfContentMode] || "contain";
    Array.from(track.querySelectorAll(".pg")).forEach((pg, i) => {
      const p = pages[i]; if (!p) return;
      const [pw, ph] = paperSize(p), aw = pg.clientWidth - 24, ah = pg.clientHeight - 24;
      if (aw <= 0 || ah <= 0) return;
      const k = Math.min(aw / pw, ah / ph), paper = $(".paper", pg);
      paper.style.width = pw * k + "px"; paper.style.height = ph * k + "px";
      $("img", paper).style.objectFit = fit;
    });
  }
  addEventListener("resize", () => { sizePapers(); go(idx, false); });

  const page = () => pages[idx];

  /* ---------- الاحتفاظ بالأصل: أول تعديل في هذه الجلسة يُنشئ ملفاً جديداً، والتعديلات التالية تُضاف إليه ---------- */
  let forkedId = null;
  async function target() {
    if (!settings().keepOriginalOnEdit || forkedId === docId) return { doc, map: null };
    const r = await forkDoc(doc);
    forkedId = r.doc.id; docId = r.doc.id; doc = r.doc;
    return { doc: r.doc, map: r.map, forked: true };
  }
  const mapPage = (t, p) => (t.map ? t.map.get(p.id) : p);
  function savedMsg(t, msg) {
    if (t && t.forked) setTimeout(() => dialog({
      title: "تم الحفظ في ملف جديد",
      body: `<p>حُفظ التعديل في ملف جديد باسم:<br><b>${esc(t.doc.title)}</b></p><p class="hint-text">الملف الأصلي بقي كما هو دون أي تغيير. التعديلات التالية في هذه الشاشة تُضاف إلى الملف الجديد نفسه.</p>`,
      buttons: [{ label: "حسناً", value: true, primary: true }],
    }), 400);
    else toast(msg);
  }

  async function optionsMenu() {
    menu([
      { icon: "📷", label: "إضافة صفحة من الكاميرا", action: () => addPagesFrom("camera") },
      { icon: "🖼️", label: "إضافة صفحة من المعرض", action: () => addPagesFrom("gallery") },
      { icon: "🔢", label: "ترتيب الصفحات", action: () => pages.length && openReorder(doc, (t) => { savedMsg(t, "تم حفظ الترتيب"); load(); }, target) },
      "-",
      { icon: "✍️", label: "إضافة توقيع", action: sign, disabled: !pages.length },
      { icon: "✂️", label: "تعديل الصفحة", action: editPage, disabled: !pages.length },
      { icon: "🗑️", label: "حذف هذه الصفحة", action: delPage, disabled: !pages.length, danger: true },
      "-",
      { icon: "✏️", label: "إعادة تسمية", action: async () => { if (await renameDocDlg(doc.id)) load(); } },
      { icon: "📄", label: "إعداد صفحة PDF (المقاس، الاتجاه، الجودة)", action: pdfSettings },
      { icon: "🗑️", label: "نقل المستند إلى المهملات", danger: true, action: async () => {
        if (await confirmDlg("حذف المستند", "سينتقل المستند إلى المهملات ويمكن استعادته خلال 30 يوماً.")) { await trashDocs([doc.id]); toast("نُقل المستند إلى المهملات"); back(); }
      } },
    ], doc.title);
  }

  function addPagesFrom(source) {
    let t = null;
    startCapture({ source, doc, prepareDoc: async () => { t = await target(); return t.doc; }, onDone: () => { savedMsg(t, "تمت إضافة الصفحات"); load(); } });
  }

  function editPage() {
    const p = page(); if (!p) return;
    editSavedPage(p, async (item) => {
      busy(true);
      const t = await target(), tp = mapPage(t, p);
      Object.assign(tp, { original: item.original, quad: item.quad, mode: item.mode, colored: item.colored, brightness: item.brightness, contrast: item.contrast, rot: item.rot });
      await updatePageImage(tp, item.result);
      await contentChanged(t.doc);
      busy(false); savedMsg(t, "تم تحديث الصفحة");
      load();
    });
  }

  function sign() {
    const p = page(); if (!p) return;
    openAnnotate(p, async (canvas) => {
      const t = await target();
      await updatePageImage(mapPage(t, p), canvas); await contentChanged(t.doc); savedMsg(t, "تم الحفظ"); load();
    });
  }

  async function delPage() {
    const p = page(); if (!p) return;
    if (pages.length === 1) {
      if (await confirmDlg("حذف المستند", "هذه آخر صفحة. حذفها ينقل المستند كله إلى المهملات.")) { await trashDocs([doc.id]); back(); }
      return;
    }
    const keep = settings().keepOriginalOnEdit && forkedId !== docId;
    if (!(await confirmDlg("حذف هذه الصفحة", keep ? `ستُحذف الصفحة ${idx + 1} في ملف جديد، ويبقى الملف الأصلي كاملاً.` : `الصفحة ${idx + 1} ستُحذف نهائياً.`))) return;
    const t = await target();
    await deletePage(t.doc, mapPage(t, p).id);
    savedMsg(t, "تم حذف الصفحة"); load();
  }

  /** إعداد صفحة PDF للمستند: المقاس، الاتجاه، الجودة — مع معاينة حية وحجم تقريبي */
  async function pdfSettings() {
    let size = doc.pdfPageSize || "A4", q = doc.pdfQuality || 100, ori = doc.pdfOrientation || settings().pdfOrientation || "AUTO";
    const ORI = [["AUTO", "تلقائي"], ["PORTRAIT", "▯ عمودي"], ["LANDSCAPE", "▭ أفقي"]];
    const p0 = pages[idx] || pages[0];
    const thumb = p0 ? URL.createObjectURL(p0.thumb) : "";
    const imgLandscape = p0 ? p0.w > p0.h : false;
    const rawBytes = pages.reduce((a, p) => a + (p.image?.size || 0), 0);
    const r = await dialog({
      title: "إعداد صفحة PDF",
      body: `<div class="ps">
        <div class="ps-preview"><div class="ps-page"><img alt="" src="${thumb}"></div><div class="ps-cap"></div></div>
        <div class="ps-label">المقاس</div>
        <div class="ps-sizes">${Object.entries(OPTIONS.pdfPageSize).map(([k, v]) => `<button data-k="${k}" class="${k === size ? "on" : ""}">${v[0]}</button>`).join("")}</div>
        <div class="ps-label">الاتجاه</div>
        <div class="seg ori-seg">${ORI.map(([k, l]) => `<button data-o="${k}" class="${k === ori ? "on" : ""}">${l}</button>`).join("")}</div>
        <div class="ps-label">الجودة <b class="ps-q"></b> <span class="ps-est"></span></div>
        <input type="range" class="ps-range" min="10" max="100" step="5" value="${q}">
      </div>`,
      buttons: [{ label: "إلغاء", value: false }, { label: "حفظ", value: true, primary: true }],
      onMount: (b) => {
        const upd = () => {
          const [label, pw0, ph0] = OPTIONS.pdfPageSize[size];
          let pw = pw0, ph = ph0;
          if (size === "FIT_CONTENT") { pw = p0 ? p0.w : 595; ph = p0 ? p0.h : 842; }
          else if (ori === "LANDSCAPE" || (ori === "AUTO" && imgLandscape)) [pw, ph] = [ph, pw];
          const box = $(".ps-page", b), maxW = 150, maxH = 150, k = Math.min(maxW / pw, maxH / ph);
          box.style.width = pw * k + "px"; box.style.height = ph * k + "px";
          const oriTxt = size === "FIT_CONTENT" ? "بشكل الصورة" : pw > ph ? "أفقي" : "عمودي";
          $(".ps-cap", b).textContent = `${label} • ${oriTxt}${ori === "AUTO" && size !== "FIT_CONTENT" ? " (تلقائي حسب الصورة)" : ""}`;
          $(".ps-q", b).textContent = q + "%";
          const f = 0.08 + 0.92 * Math.pow(q / 100, 3);
          $(".ps-est", b).textContent = rawBytes ? `— الحجم التقريبي ${fmtSize(rawBytes * f)}` : "";
          $$("[data-k]", b).forEach((x) => x.classList.toggle("on", x.dataset.k === size));
          $$("[data-o]", b).forEach((x) => x.classList.toggle("on", x.dataset.o === ori));
          $(".ori-seg", b).classList.toggle("muted-seg", size === "FIT_CONTENT");
        };
        $$("[data-k]", b).forEach((x) => (x.onclick = () => { size = x.dataset.k; upd(); }));
        $$("[data-o]", b).forEach((x) => (x.onclick = () => { ori = x.dataset.o; upd(); }));
        $(".ps-range", b).oninput = (e) => { q = +e.target.value; upd(); };
        upd();
      },
    });
    if (thumb) URL.revokeObjectURL(thumb);
    if (r) { doc.pdfPageSize = size; doc.pdfQuality = q; doc.pdfOrientation = ori; doc.renderPdf = true; await touch(doc); toast("تم حفظ إعداد الصفحة"); sizePapers(); zooms.forEach((z) => z.reset()); }
  }

  async function note() {
    const r = await dialog({
      title: "ملاحظة",
      body: `<textarea class="field-input note-area" placeholder="اكتب ملاحظة لهذا المستند">${esc(doc.note || "")}</textarea>`,
      buttons: [{ label: "إلغاء", value: null }, { label: "حفظ", primary: true, action: (b) => $("textarea", b).value }],
    });
    if (r !== null && r !== undefined) { doc.note = r; await touch(doc); toast("تم حفظ الملاحظة"); }
  }

  async function ocr() {
    const p = page(); if (!p) return;
    const box = h(`<div class="ocr-box"><p class="hint-text">جارٍ التعرف على النص…</p></div>`);
    sheet(box, `النص المستخرج — صفحة ${idx + 1}`);
    try {
      if (p.ocrText == null) { p.ocrText = await recognize(p.image); await DB.put("pages", p); }
      box.innerHTML = "";
      if (!p.ocrText) { box.appendChild(h(`<p class="hint-text">لم يُعثر على نص في هذه الصفحة</p>`)); return; }
      const ta = h(`<textarea class="field-input ocr-text" dir="auto"></textarea>`); ta.value = p.ocrText;
      const btns = h(`<div class="row-btns"><button class="btn primary">📋 نسخ</button><button class="btn ghost">↗️ مشاركة</button><button class="btn ghost">💾 حفظ التعديل</button></div>`);
      const [copy, share, saveB] = $$("button", btns);
      copy.onclick = async () => { await navigator.clipboard.writeText(ta.value).catch(() => {}); toast("تم النسخ"); };
      share.onclick = () => navigator.share ? navigator.share({ text: ta.value }).catch(() => {}) : copy.onclick();
      saveB.onclick = async () => { p.ocrText = ta.value; await DB.put("pages", p); toast("تم الحفظ"); };
      box.append(ta, btns);
    } catch (e) { console.error(e); box.innerHTML = `<p class="hint-text">تعذّر التعرف على النص</p>`; }
  }

  async function translate() {
    if (!pages.length) return;
    let which = null;
    await menu([
      { icon: "📄", label: "ترجمة هذه الصفحة", action: () => (which = "page") },
      { icon: "📚", label: "ترجمة المستند كله", action: () => (which = "all") },
    ], "ترجمة (من الإنجليزية إلى العربية)");
    await new Promise((r) => setTimeout(r, 30));
    if (!which) return;
    const st = await modelState();
    if (st.state !== "READY") {
      const ok = await confirmDlg("تنزيل دعم الترجمة", "نموذج الترجمة العربية غير منزَّل على هذا الجهاز (يلزم اتصال بالإنترنت لمرة واحدة، ثم تعمل الترجمة بدون إنترنت). تنزيله الآن ثم الترجمة؟", "تنزيل وترجمة", false);
      if (!ok) return;
    }
    const list = which === "page" ? [page()] : pages;
    let stop = false;
    const prog = h(`<div><p class="t-status">جارٍ التحضير…</p><div class="progress"><div></div></div><p class="hint-text">ابقَ في هذه الشاشة حتى تنتهي الترجمة</p></div>`);
    const dlgP = dialog({ title: "جارٍ الترجمة", body: prog, buttons: [{ label: "إيقاف", value: true }] }).then(() => (stop = true));
    const setP = (t, v) => { $(".t-status", prog).textContent = t; $(".progress div", prog).style.width = Math.round(v * 100) + "%"; };
    try {
      setP("جارٍ تنزيل نموذج الترجمة…", 0);
      const tr = await ensureTranslator((v) => setP(`جارٍ تنزيل نموذج الترجمة… ${Math.round(v * 100)}%`, v));
      const out = []; let translated = 0, skipped = 0;
      for (let i = 0; i < list.length && !stop; i++) {
        setP(`الصفحة ${i + 1} من ${list.length}`, i / list.length);
        const c = await translatePage(list[i].image, tr);
        if (c) translated++; else skipped++;
        out.push(c || (await Imaging.blobToCanvas(list[i].image)));
      }
      if (stop) return;
      document.querySelector(".dlg-wrap")?.click();
      const nd = await createDoc({ title: doc.title + " (مترجم)", folderId: doc.folderId });
      const items = [];
      for (const c of out) items.push({ original: await Imaging.toBlob(c, 0.9), quad: Imaging.fullQuad(c), mode: "ORIGINAL", colored: true, rot: 0, result: c });
      await addPages(nd, items);
      const go = await dialog({
        title: "تمت الترجمة",
        body: `<p>تم إنشاء مستند مترجم فيه ${out.length} صفحة.${skipped ? `<br>ملاحظة: ${skipped} صفحة لم يُعثر فيها على نص إنجليزي ونُسخت كما هي.` : ""}</p>`,
        buttons: [{ label: "إغلاق", value: false }, { label: "فتح المستند المترجم", value: true, primary: true }],
      });
      if (go) openViewer(nd.id);
      void translated;
    } catch (e) {
      console.error(e);
      document.querySelector(".dlg-wrap")?.click();
      toast(navigator.onLine ? "تعذّرت الترجمة" : "يلزم الإنترنت لتنزيل نموذج الترجمة أول مرة", 3500);
    }
    void dlgP;
  }

  el.addEventListener("click", (e) => {
    const a = e.target.closest("[data-a]")?.dataset.a;
    switch (a) {
      case "back": back(); break;
      case "prev": go(idx - 1); break;
      case "next": go(idx + 1); break;
      case "zin": zooms[idx] && zooms[idx].zoomIn(); break;
      case "zout": zooms[idx] && zooms[idx].zoomOut(); break;
      case "zfit": zooms[idx] && zooms[idx].reset(true); break;
      case "edit": editPage(); break;
      case "sign": sign(); break;
      case "opts": optionsMenu(); break;
      case "note": note(); break;
      case "ocr": ocr(); break;
      case "translate": translate(); break;
      case "share": pages.length && openExport([doc.id], "share"); break;
      case "more": menu([
        { icon: "✉️", label: "إرسال بالبريد", action: () => emailDoc(doc.id) },
        { icon: "🖨️", label: "طباعة", action: () => printDoc(doc.id) },
        "-",
        { icon: "🖼️", label: "حفظ إلى المعرض", action: () => saveToGallery(doc.id) },
        { icon: "💾", label: "حفظ إلى الذاكرة", action: () => openExport([doc.id], "save") },
      ]); break;
    }
  });

  push({ el, onShow: () => load(), onClose: () => { urls.forEach(URL.revokeObjectURL); removeEventListener("keydown", onKey); } });
}

void pageRecord; void plural;
