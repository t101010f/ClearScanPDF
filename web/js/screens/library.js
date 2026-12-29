// مستنداتي: القائمة الجانبية، البحث، التحديد، المجلدات، الترتيب، الاستيراد
import { isEn, setLang } from "../i18n.js";
import { $, $$, h, esc, push, back, toast, busy, menu, dialog, drawer, promptDlg, confirmDlg, fmtDate, fmtSize, pickFiles } from "../ui.js";
import { settings, setSetting, OPTIONS, longEdge } from "../settings.js";
import { listDocs, sortDocs, listFolders, matches, createFolder, renameFolder, deleteFolder, mergeDocs, blankPageDoc, trashCount, createDoc, addPages, touch } from "../store.js";
import { startCapture } from "./capture.js";
import { openViewer } from "./viewer.js";
import { openSend, SEND_ICON } from "./exportscreen.js";
import { openTrash, openSettings, openBackup, openHelp, supportDialog } from "./misc.js";
import { previewPdf, renameDocDlg, moveDlg, trashDocsAction } from "../actions.js";
import { pdfToCanvases } from "../export.js";
import { Imaging } from "../imaging.js";

const VERSION = "2.2.0";

export function openLibrary(folder = null) {
  const inFolder = !!folder;
  let query = null, selection = null, docs = [], folders = [];
  const urls = [];

  const el = h(`<section class="library">
    <header class="topbar lib-bar"></header>
    <main class="lib-main"><div class="lib-list"></div><p class="empty-note" hidden></p></main>
    <footer class="bottombar capture-bar">
      <button class="cap-btn" data-a="camera" aria-label="التقاط بالكاميرا">📷</button>
      <button class="cap-btn" data-a="gallery" aria-label="اختيار من المعرض">🖼️</button>
    </footer>
  </section>`);

  async function load() {
    const all = await listDocs({ folderId: inFolder ? folder.id : null });
    const allIncludingFolders = inFolder ? all : (query ? await listDocs() : all);
    docs = sortDocs(allIncludingFolders.filter((d) => matches(d, query)));
    folders = inFolder ? [] : (await listFolders()).filter((f) => !query || f.name.toLowerCase().includes(query.toLowerCase()));
    renderBar(); renderList();
  }

  function renderBar() {
    const bar = $(".lib-bar", el);
    bar.classList.toggle("selecting", !!selection);
    if (selection) {
      bar.innerHTML = `<button class="icon-btn" data-a="endsel" aria-label="إلغاء التحديد">✕</button><h1>${selection.size} محدد</h1><span class="spacer"></span>
        <button class="icon-btn" data-a="selall" aria-label="تحديد الكل">☑️</button>
        <button class="icon-btn" data-a="selsend" aria-label="إرسال" title="إرسال" ${selection.size ? "" : "disabled"}>${SEND_ICON}</button>
        <button class="icon-btn" data-a="selmerge" aria-label="دمج" ${selection.size >= 2 ? "" : "disabled"}>🔗</button>
        <button class="icon-btn" data-a="selmove" aria-label="نقل إلى مجلد" ${selection.size ? "" : "disabled"}>📂</button>
        <button class="icon-btn" data-a="seltrash" aria-label="نقل إلى المهملات" ${selection.size ? "" : "disabled"}>🗑️</button>`;
    } else if (query !== null) {
      bar.innerHTML = `<button class="icon-btn" data-a="closesearch" aria-label="إغلاق البحث">→</button><input class="search-input" type="search" placeholder="بحث في العناوين والنصوص">`;
      const i = $("input", bar); i.value = query; setTimeout(() => i.focus(), 30);
      i.oninput = () => { query = i.value; load(); };
    } else {
      const title = inFolder ? folder.name : "مستنداتي";
      bar.innerHTML = `${inFolder ? `<button class="icon-btn" data-a="back" aria-label="رجوع">→</button>` : `<button class="icon-btn" data-a="drawer" aria-label="الإعدادات" title="الإعدادات"><svg viewBox="0 0 24 24" width="26" height="26" fill="currentColor" aria-hidden="true"><path d="M19.14 12.94c.04-.3.06-.61.06-.94 0-.32-.02-.64-.07-.94l2.03-1.58a.49.49 0 0 0 .12-.61l-1.92-3.32a.49.49 0 0 0-.59-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54a.48.48 0 0 0-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.24-1.13.57-1.62.94l-2.39-.96a.48.48 0 0 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.05.3-.09.63-.09.94s.02.64.07.94l-2.03 1.58a.49.49 0 0 0-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32c.12-.22.07-.47-.12-.61l-2.01-1.58zM12 15.6c-1.98 0-3.6-1.62-3.6-3.6s1.62-3.6 3.6-3.6 3.6 1.62 3.6 3.6-1.62 3.6-3.6 3.6z"/></svg></button>`}
        <h1><span${inFolder ? " data-notr" : ""}>${esc(title)}</span> (${docs.length})</h1>
        ${inFolder ? "" : `<button class="icon-btn lang-btn" data-a="lang" aria-label="${isEn() ? "العربية" : "English"}" title="${isEn() ? "العربية" : "English"}"><svg viewBox="0 0 24 24" width="25" height="25" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="9.2"/><path d="M2.8 12h18.4M12 2.8c2.6 2.5 3.9 5.6 3.9 9.2s-1.3 6.7-3.9 9.2c-2.6-2.5-3.9-5.6-3.9-9.2s1.3-6.7 3.9-9.2z"/></svg><span class="lang-tag" data-notr>${isEn() ? "ع" : "EN"}</span></button>`}
        <button class="icon-btn" data-a="search" aria-label="بحث" title="بحث"><svg viewBox="0 0 24 24" width="26" height="26" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" aria-hidden="true"><circle cx="10.5" cy="10.5" r="6.5"/><path d="M15.5 15.5L21 21"/></svg></button>
        <button class="icon-btn" data-a="overflow" aria-label="خيارات" title="خيارات"><svg viewBox="0 0 24 24" width="26" height="26" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M7 4V2.5h10.5v13"/><path d="M14.5 20.5H5.5V4h11v10"/><path d="M10 7.5h4.5M8 10h6.5M8 12.5h6.5M8 15h4"/><circle cx="17.5" cy="18" r="3.8"/><path d="M17.5 16.2v3.6M15.7 18h3.6"/></svg></button>`;
    }
  }

  function renderList() {
    urls.forEach(URL.revokeObjectURL); urls.length = 0;
    const list = $(".lib-list", el);
    const grid = settings().gridView;
    list.className = "lib-list " + (grid ? "grid-view" : "list-view");
    list.innerHTML = "";
    for (const f of folders) {
      list.appendChild(h(`<div class="folder-row" data-folder="${f.id}">
        <div class="folder-ic">📁</div><div class="meta"><div class="t" data-notr>${esc(f.name)}</div><div class="s">${f.docCount} مستند</div></div>
        <button class="more" data-fmenu="${f.id}" aria-label="خيارات">⋮</button></div>`));
    }
    for (const d of docs) {
      let thumb = `<div class="ph">📄</div>`;
      if (d.cover) { const u = URL.createObjectURL(d.cover.thumb); urls.push(u); thumb = `<img src="${u}" alt="">`; }
      const sel = selection ? `<span class="check${selection.has(d.id) ? " on" : ""}">${selection.has(d.id) ? "✓" : ""}</span>` : `<button class="more" data-dmenu="${d.id}" aria-label="خيارات">⋮</button>`;
      list.appendChild(h(grid
        ? `<div class="doc-tile${selection?.has(d.id) ? " selected" : ""}" data-doc="${d.id}"><div class="tile-img">${thumb}${selection ? sel : ""}</div>
            <div class="t" data-notr>${esc(d.title)}</div><div class="s">${d.pageCount} · ${fmtSize(d.size)}</div>${selection ? "" : sel}</div>`
        : `<div class="doc-row${selection?.has(d.id) ? " selected" : ""}" data-doc="${d.id}"><div class="row-img">${thumb}</div>
            <div class="meta"><div class="t" data-notr>${esc(d.title)}</div><div class="s">${fmtSize(d.size)} <span class="pc">${d.pageCount}</span></div><div class="s">${fmtDate(d.updated)}</div></div>${sel}</div>`));
    }
    const empty = $(".empty-note", el);
    empty.hidden = docs.length + folders.length > 0;
    empty.textContent = query ? "لا توجد نتائج" : inFolder ? "المجلد فارغ — اضغط زر الكاميرا أو المعرض لإضافة مستند" : "اضغط زر الكاميرا أو المعرض لتحويل صورك إلى ملف PDF";
    $(".capture-bar", el).hidden = !!selection;
  }

  function docMenu(d) {
    menu([
      { icon: "📕", label: "معاينة PDF", action: () => previewPdf(d.id) },
      "-",
      { icon: SEND_ICON, label: "إرسال (مشاركة، حفظ، طباعة)", action: () => openSend([d.id]) },
      "-",
      { icon: "✏️", label: "إعادة تسمية", action: async () => { if (await renameDocDlg(d.id)) load(); } },
      { icon: "📂", label: "نقل", action: async () => { if (await moveDlg([d.id], inFolder ? folder.id : null)) load(); } },
      "-",
      { icon: "🗑️", label: "حذف", danger: true, action: async () => { await trashDocsAction([d.id]); load(); } },
    ], d.title);
  }

  function folderMenu(f) {
    menu([
      { icon: "✏️", label: "إعادة تسمية", action: async () => { const v = await promptDlg("إعادة تسمية المجلد", f.name); if (v && v.trim()) { await renameFolder(f.id, v.trim()); load(); } } },
      { icon: "🗑️", label: "حذف المجلد", danger: true, action: async () => {
        if (await confirmDlg(`حذف المجلد "${f.name}"؟`, "ستنتقل مستنداته إلى القائمة الرئيسية ولن تُحذف.")) { await deleteFolder(f.id); load(); }
      } },
    ], f.name);
  }

  function overflow() {
    menu([
      { icon: "☑️", label: "حدد", action: () => { selection = new Set(); load(); } },
      settings().gridView ? { icon: "☰", label: "عرض كقائمة", action: () => { setSetting("gridView", false); renderList(); } }
        : { icon: "▦", label: "عرض كشبكة", action: () => { setSetting("gridView", true); renderList(); } },
      { icon: "⇅", label: "ترتيب", action: sortDialog },
      "-",
      { icon: "📕", label: "استيراد PDF", action: importPdf },
      { icon: "🖼️", label: "استيراد الصور", action: () => capture("gallery") },
      "-",
      inFolder ? null : { icon: "📁", label: "مجلد جديد", action: async () => { const v = await promptDlg("مجلد جديد", ""); if (v && v.trim()) { await createFolder(v.trim()); load(); } } },
      { icon: "📄", label: "إدراج صفحة فارغة", action: async () => { await blankPageDoc(inFolder ? folder.id : null); toast("تم إنشاء مستند بصفحة فارغة"); load(); } },
    ]);
  }

  async function sortDialog() {
    let f = settings().sortField, asc = settings().sortAscending;
    const ok = await dialog({
      title: "ترتيب",
      body: `<div class="radio-list">${Object.entries(OPTIONS.sortField).map(([k, l]) => `<button class="radio-row${k === f ? " on" : ""}" data-k="${k}"><span class="radio"></span><span>${l}</span></button>`).join("")}</div>
        <label class="switch-row">تصاعدي <input type="checkbox" class="switch" ${asc ? "checked" : ""}></label>`,
      buttons: [{ label: "إلغاء", value: false }, { label: "تطبيق", value: true, primary: true }],
      onMount: (b) => {
        $$("[data-k]", b).forEach((r) => (r.onclick = () => { f = r.dataset.k; $$("[data-k]", b).forEach((x) => x.classList.toggle("on", x === r)); }));
        $("input", b).onchange = (e) => (asc = e.target.checked);
      },
    });
    if (ok) { setSetting("sortField", f); setSetting("sortAscending", asc); load(); }
  }

  async function importPdf() {
    const files = await pickFiles({ accept: "application/pdf,.pdf" });
    if (!files.length) return;
    busy(true, "جارٍ استيراد PDF…");
    try {
      const canvases = await pdfToCanvases(files[0], longEdge(), (n, t) => busy(true, `جارٍ استيراد PDF… صفحة ${n} من ${t}`));
      const doc = await createDoc({ title: files[0].name.replace(/\.pdf$/i, ""), folderId: inFolder ? folder.id : null });
      const items = [];
      for (const c of canvases) items.push({ original: await Imaging.toBlob(c, 0.9), quad: Imaging.fullQuad(c), mode: "ORIGINAL", colored: true, rot: 0, result: c });
      await addPages(doc, items);
      // نحتفظ بملف PDF الأصلي كما هو دون أي تعديل
      doc.sourcePdf = new Blob([await files[0].arrayBuffer()], { type: "application/pdf" });
      await touch(doc);
      toast(`تم استيراد ${canvases.length} صفحة`);
      load();
    } catch (e) { console.error(e); toast("تعذّر استيراد ملف PDF"); }
    finally { busy(false); }
  }

  function capture(source) {
    startCapture({ source, folderId: inFolder ? folder.id : null, onDone: (doc) => openViewer(doc.id) });
  }

  async function openDrawer() {
    const n = await trashCount();
    const content = h(`<div>
      <div class="drawer-head"><div class="wordmark">T Scanner</div><div class="s">الإصدار ${VERSION} — نسخة الويب</div></div>
      <button class="drawer-row" data-d="settings"><span>الإعدادات</span><span>⚙️</span></button>
      <div class="menu-sep"></div>
      <button class="drawer-row" data-d="backup"><span>النسخ الاحتياطي/ الاستعادة</span><span>🔄</span></button>
      <button class="drawer-row" data-d="trash"><span>المهملات <b>(${n})</b></span><span>🗑️</span></button>
      <div class="menu-sep"></div>
      <button class="drawer-row" data-d="help"><span>تعليمات</span><span>❔</span></button>
      <button class="drawer-row" data-d="support"><span>دعم البرنامج</span><span>🎧</span></button>
    </div>`);
    const o = drawer(content);
    content.addEventListener("click", (e) => {
      const d = e.target.closest("[data-d]")?.dataset.d; if (!d) return;
      o.close();
      setTimeout(() => ({ settings: openSettings, backup: openBackup, trash: openTrash, help: openHelp, support: supportDialog })[d](), 20);
    });
  }

  el.addEventListener("click", async (e) => {
    const dm = e.target.closest("[data-dmenu]")?.dataset.dmenu;
    if (dm) { docMenu(docs.find((d) => d.id === dm)); return; }
    const fm = e.target.closest("[data-fmenu]")?.dataset.fmenu;
    if (fm) { folderMenu(folders.find((f) => f.id === fm)); return; }
    const fo = e.target.closest("[data-folder]")?.dataset.folder;
    if (fo && !selection) { openLibrary(folders.find((f) => f.id === fo)); return; }
    const d = e.target.closest("[data-doc]")?.dataset.doc;
    if (d && !e.target.closest("button")) {
      if (selection) { selection.has(d) ? selection.delete(d) : selection.add(d); renderBar(); renderList(); }
      else openViewer(d);
      return;
    }
    const a = e.target.closest("[data-a]")?.dataset.a;
    const ids = selection ? [...selection] : [];
    switch (a) {
      case "back": back(); break;
      case "drawer": openDrawer(); break;
      case "lang": setLang(isEn() ? "ar" : "en"); break;
      case "search": query = ""; renderBar(); break;
      case "closesearch": query = null; load(); break;
      case "backup": openBackup(); break;
      case "overflow": overflow(); break;
      case "camera": capture("camera"); break;
      case "gallery": capture("gallery"); break;
      case "endsel": selection = null; load(); break;
      case "selall": selection = selection.size === docs.length ? new Set() : new Set(docs.map((x) => x.id)); renderBar(); renderList(); break;
      case "selsend": selection = null; openSend(ids); break;
      case "selmerge": busy(true, "جارٍ الدمج…"); await mergeDocs(ids); busy(false); toast("تم دمج المستندات في مستند جديد"); selection = null; load(); break;
      case "selmove": if (await moveDlg(ids, inFolder ? folder.id : null)) { selection = null; load(); } break;
      case "seltrash": await trashDocsAction(ids); selection = null; load(); break;
    }
  });

  // ضغط مطوّل على مستند يفتح قائمته (كما في التطبيق)
  let lp = null;
  el.addEventListener("pointerdown", (e) => {
    const row = e.target.closest("[data-doc]"); if (!row || selection || e.target.closest("button")) return;
    lp = setTimeout(() => { lp = "fired"; docMenu(docs.find((x) => x.id === row.dataset.doc)); }, 550);
  });
  const clearLp = () => { if (lp && lp !== "fired") clearTimeout(lp); };
  el.addEventListener("pointerup", clearLp); el.addEventListener("pointermove", (e) => { if (e.movementX ** 2 + e.movementY ** 2 > 16) clearLp(); }); el.addEventListener("pointercancel", clearLp);
  el.addEventListener("click", (e) => { if (lp === "fired") { lp = null; e.stopImmediatePropagation(); } }, true);

  push({
    el, onShow: load,
    onBack: () => {
      if (selection) { selection = null; load(); return false; }
      if (query !== null) { query = null; load(); return false; }
      return true;
    },
  });
}
