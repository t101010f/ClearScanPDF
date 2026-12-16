/* ClearScan PDF — نسخة الويب */
(() => {
  "use strict";
  const $ = (s) => document.querySelector(s);
  const $$ = (s) => Array.from(document.querySelectorAll(s));

  /* ================= قاعدة البيانات المحلية (IndexedDB) =================
     docs  : { id, name, created, updated }
     pages : { id, docId, order, original, processed, thumb, quad, filter, rot, w, h }
  */
  const DB = (() => {
    let dbp;
    function open() {
      if (!dbp) dbp = new Promise((res, rej) => {
        const r = indexedDB.open("clearscan", 2);
        r.onupgradeneeded = (e) => {
          const db = r.result, t = r.transaction;
          if (!db.objectStoreNames.contains("docs")) db.createObjectStore("docs", { keyPath: "id" });
          const ps = db.objectStoreNames.contains("pages") ? t.objectStore("pages") : db.createObjectStore("pages", { keyPath: "id" });
          if (!ps.indexNames.contains("docId")) ps.createIndex("docId", "docId");
          if (e.oldVersion === 1) {
            // ترحيل الصفحات القديمة إلى مستند واحد
            const id = uid(), now = Date.now();
            t.objectStore("docs").put({ id, name: "مستند سابق", created: now, updated: now });
            ps.openCursor().onsuccess = (ev) => {
              const c = ev.target.result; if (!c) return;
              c.update({ ...c.value, docId: id }); c.continue();
            };
          }
        };
        r.onsuccess = () => res(r.result);
        r.onerror = () => rej(r.error);
      });
      return dbp;
    }
    async function run(stores, mode, fn) {
      const db = await open();
      return new Promise((res, rej) => {
        const t = db.transaction(stores, mode);
        const req = fn(t);
        t.oncomplete = () => res(req && "result" in req ? req.result : undefined);
        t.onerror = () => rej(t.error);
        t.onabort = () => rej(t.error);
      });
    }
    return {
      docs: () => run("docs", "readonly", (t) => t.objectStore("docs").getAll()),
      putDoc: (d) => run("docs", "readwrite", (t) => t.objectStore("docs").put(d)),
      pagesOf: (docId) => run("pages", "readonly", (t) => t.objectStore("pages").index("docId").getAll(docId)),
      allPages: () => run("pages", "readonly", (t) => t.objectStore("pages").getAll()),
      putPage: (p) => run("pages", "readwrite", (t) => t.objectStore("pages").put(p)),
      putPages: (list) => run("pages", "readwrite", (t) => { const s = t.objectStore("pages"); list.forEach((p) => s.put(p)); }),
      delPage: (id) => run("pages", "readwrite", (t) => t.objectStore("pages").delete(id)),
      delDoc: (docId) => run(["docs", "pages"], "readwrite", (t) => {
        t.objectStore("docs").delete(docId);
        const idx = t.objectStore("pages").index("docId");
        idx.openKeyCursor(IDBKeyRange.only(docId)).onsuccess = (e) => {
          const c = e.target.result; if (!c) return;
          t.objectStore("pages").delete(c.primaryKey); c.continue();
        };
      }),
      wipe: () => run(["docs", "pages"], "readwrite", (t) => { t.objectStore("docs").clear(); t.objectStore("pages").clear(); }),
    };
  })();

  function uid() { return Date.now().toString(36) + Math.random().toString(36).slice(2, 8); }

  /* ================= الحالة ================= */
  let docs = [];            // كل المستندات مع معلومات مختصرة
  let currentDoc = null;    // المستند المفتوح
  let pages = [];           // صفحات المستند المفتوح
  const queue = [];
  let work = null;          // الصفحة قيد المعالجة
  let selectedPageId = null, selectedDocId = null;
  let pendingNewDoc = false;
  const urls = new Map();   // روابط الصور المصغرة
  const exportOpts = { size: "a4", quality: 0.8 };

  function toast(msg, ms = 2200) {
    const t = $("#toast");
    t.textContent = msg; t.hidden = false;
    clearTimeout(toast._t); toast._t = setTimeout(() => (t.hidden = true), ms);
  }
  const tick = (ms = 30) => new Promise((r) => setTimeout(r, ms));
  function show(id) {
    $$(".screen").forEach((s) => s.classList.toggle("active", s.id === id));
    if (id === "crop") requestAnimationFrame(layoutCrop);
  }
  function closeSheets() { $$(".sheet").forEach((s) => (s.hidden = true)); }
  function thumbURL(p) {
    if (!urls.has(p.id + p.updated)) urls.set(p.id + p.updated, URL.createObjectURL(p.thumb));
    return urls.get(p.id + p.updated);
  }
  function defaultName() {
    const d = new Date(), z = (n) => String(n).padStart(2, "0");
    return `مستند ${d.getFullYear()}-${z(d.getMonth() + 1)}-${z(d.getDate())} ${z(d.getHours())}.${z(d.getMinutes())}`;
  }
  function plural(n) { return n === 1 ? "صفحة واحدة" : n === 2 ? "صفحتان" : n >= 3 && n <= 10 ? `${n} صفحات` : `${n} صفحة`; }
  function fmtDate(t) { return new Date(t).toLocaleDateString("ar-SA-u-ca-gregory", { year: "numeric", month: "short", day: "numeric" }); }
  function fmtSize(b) { return b > 1048576 ? (b / 1048576).toFixed(1) + " م.ب" : Math.max(1, Math.round(b / 1024)) + " ك.ب"; }

  /* ================= المكتبة ================= */
  async function loadLibrary() {
    const [ds, ps] = [await DB.docs(), await DB.allPages()];
    const byDoc = new Map();
    for (const p of ps) { (byDoc.get(p.docId) || byDoc.set(p.docId, []).get(p.docId)).push(p); }
    docs = ds.map((d) => {
      const list = (byDoc.get(d.id) || []).sort((a, b) => a.order - b.order);
      return { ...d, count: list.length, cover: list[0] || null };
    }).sort((a, b) => b.updated - a.updated);
    renderLibrary();
  }

  function renderLibrary() {
    const q = ($("#search").value || "").trim();
    const list = $("#docList");
    list.innerHTML = "";
    $("#libEmpty").hidden = docs.length > 0;
    $("#searchWrap").hidden = docs.length < 4;
    docs.filter((d) => !q || d.name.includes(q)).forEach((d) => {
      const el = document.createElement("div");
      el.className = "docitem";
      el.innerHTML = `${d.cover ? `<img alt="" src="${thumbURL(d.cover)}">` : `<div class="ph"></div>`}
        <div class="meta"><div class="t"></div><div class="s">${plural(d.count)} · ${fmtDate(d.updated)}</div></div>
        <button class="more" aria-label="خيارات">⋮</button>`;
      el.querySelector(".t").textContent = d.name;
      el.onclick = (e) => {
        if (e.target.closest(".more")) { selectedDocId = d.id; $("#sheetDocTitle").textContent = d.name; $("#sheetDoc").hidden = false; }
        else openDoc(d.id);
      };
      list.appendChild(el);
    });
  }
  $("#search").addEventListener("input", renderLibrary);

  /* ================= المستند ================= */
  async function openDoc(id) {
    currentDoc = (await DB.docs()).find((d) => d.id === id);
    pages = (await DB.pagesOf(id)).sort((a, b) => a.order - b.order);
    $("#docName").value = currentDoc.name;
    renderDoc();
    show("doc");
  }

  function renderDoc() {
    const grid = $("#grid");
    grid.innerHTML = "";
    $("#pageCount").textContent = pages.length ? plural(pages.length) + " — اضغط على الصفحة لخياراتها" : "لا توجد صفحات بعد";
    $("#btnExport").disabled = !pages.length;
    pages.forEach((p, i) => {
      const el = document.createElement("button");
      el.className = "thumb";
      el.innerHTML = `<img alt="صفحة ${i + 1}" src="${thumbURL(p)}"><span class="num">${i + 1}</span>`;
      el.onclick = () => {
        selectedPageId = p.id;
        $("#sheetPageTitle").textContent = `صفحة ${i + 1} من ${pages.length}`;
        $("#sheetPage").hidden = false;
      };
      grid.appendChild(el);
    });
  }

  async function touchDoc() {
    currentDoc.updated = Date.now();
    await DB.putDoc(currentDoc);
  }

  $("#docName").addEventListener("change", async (e) => {
    const v = e.target.value.trim() || defaultName();
    e.target.value = v; currentDoc.name = v; await touchDoc();
  });

  /* ================= إدخال الصور ================= */
  function pick(camera, newDoc) {
    pendingNewDoc = newDoc;
    $(camera ? "#fileCamera" : "#fileGallery").click();
  }
  for (const id of ["#fileCamera", "#fileGallery"]) {
    $(id).addEventListener("change", async (e) => {
      const files = Array.from(e.target.files || []);
      e.target.value = "";
      if (!files.length) return;
      if (pendingNewDoc) {
        const now = Date.now();
        currentDoc = { id: uid(), name: defaultName(), created: now, updated: now };
        await DB.putDoc(currentDoc);
        pages = [];
        $("#docName").value = currentDoc.name;
        pendingNewDoc = false;
      }
      queue.push(...files);
      nextInQueue();
    });
  }

  async function nextInQueue() {
    if (!queue.length) {
      work = null;
      if (currentDoc && !pages.length) { await DB.delDoc(currentDoc.id); currentDoc = null; await loadLibrary(); show("library"); return; }
      renderDoc(); show("doc"); return;
    }
    const file = queue.shift();
    try {
      const canvas = await Imaging.loadFile(file);
      const quad = Imaging.detectQuad(canvas) || Imaging.defaultQuad(canvas);
      work = { canvas, quad, filter: null, rot: 0, editingId: null };
      startCrop();
    } catch (err) {
      console.error(err); toast("تعذّر فتح هذه الصورة"); nextInQueue();
    }
  }

  /* ================= تحديد الحواف ================= */
  const cropCanvas = $("#cropCanvas"), cctx = cropCanvas.getContext("2d");
  const loupe = $("#loupe"), lctx = loupe.getContext("2d");
  let view = { s: 1, w: 0, h: 0, dpr: 1 };
  let dragIdx = -1;

  function startCrop() {
    $("#cropQueue").textContent = queue.length ? `+${queue.length} بالانتظار` : "";
    show("crop");
  }

  function layoutCrop() {
    if (!work) return;
    const stage = $("#cropStage"), pad = 22;
    const c = work.canvas;
    const s = Math.min((stage.clientWidth - pad * 2) / c.width, (stage.clientHeight - pad * 2) / c.height);
    const dpr = window.devicePixelRatio || 1;
    view = { s, w: c.width * s, h: c.height * s, dpr };
    cropCanvas.style.width = view.w + "px";
    cropCanvas.style.height = view.h + "px";
    cropCanvas.width = Math.round(view.w * dpr);
    cropCanvas.height = Math.round(view.h * dpr);
    drawCrop();
  }

  function drawCrop() {
    const { s, w, h, dpr } = view, q = work.quad;
    cctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    cctx.clearRect(0, 0, w, h);
    cctx.drawImage(work.canvas, 0, 0, w, h);
    cctx.beginPath();
    cctx.rect(0, 0, w, h);
    cctx.moveTo(q[0].x * s, q[0].y * s);
    for (let i = 3; i >= 1; i--) cctx.lineTo(q[i].x * s, q[i].y * s);
    cctx.closePath();
    cctx.fillStyle = "rgba(0,0,0,.5)";
    cctx.fill("evenodd");
    cctx.beginPath();
    q.forEach((p, i) => (i ? cctx.lineTo(p.x * s, p.y * s) : cctx.moveTo(p.x * s, p.y * s)));
    cctx.closePath();
    cctx.lineWidth = 2.5; cctx.strokeStyle = "#3ccf7a"; cctx.stroke();
    q.forEach((p, i) => {
      cctx.beginPath();
      cctx.arc(p.x * s, p.y * s, i === dragIdx ? 17 : 14, 0, Math.PI * 2);
      cctx.fillStyle = i === dragIdx ? "rgba(60,207,122,.55)" : "rgba(255,255,255,.28)";
      cctx.fill();
      cctx.lineWidth = 3; cctx.strokeStyle = "#3ccf7a"; cctx.stroke();
    });
  }

  function evtPoint(e) {
    const r = cropCanvas.getBoundingClientRect();
    return { x: (e.clientX - r.left) / view.s, y: (e.clientY - r.top) / view.s };
  }

  function drawLoupe(p, clientX) {
    const size = loupe.width, region = size / 3;
    lctx.fillStyle = "#000"; lctx.fillRect(0, 0, size, size);
    lctx.drawImage(work.canvas, p.x - region / 2, p.y - region / 2, region, region, 0, 0, size, size);
    lctx.strokeStyle = "#3ccf7a"; lctx.lineWidth = 2;
    lctx.beginPath(); lctx.moveTo(size / 2, size / 2 - 18); lctx.lineTo(size / 2, size / 2 + 18);
    lctx.moveTo(size / 2 - 18, size / 2); lctx.lineTo(size / 2 + 18, size / 2); lctx.stroke();
    const st = $("#cropStage").getBoundingClientRect();
    const left = clientX > st.left + st.width / 2;
    loupe.style.left = left ? "12px" : "auto";
    loupe.style.right = left ? "auto" : "12px";
    loupe.hidden = false;
  }

  cropCanvas.addEventListener("pointerdown", (e) => {
    const p = evtPoint(e);
    let best = -1, bestD = 48 / view.s;
    work.quad.forEach((q, i) => { const d = Math.hypot(q.x - p.x, q.y - p.y); if (d < bestD) { bestD = d; best = i; } });
    if (best < 0) return;
    dragIdx = best;
    cropCanvas.setPointerCapture(e.pointerId);
    drawCrop(); drawLoupe(work.quad[best], e.clientX);
    e.preventDefault();
  });
  cropCanvas.addEventListener("pointermove", (e) => {
    if (dragIdx < 0) return;
    const p = evtPoint(e), c = work.canvas;
    p.x = Math.max(0, Math.min(c.width, p.x));
    p.y = Math.max(0, Math.min(c.height, p.y));
    work.quad[dragIdx] = p;
    drawCrop(); drawLoupe(p, e.clientX);
  });
  const endDrag = () => { if (dragIdx < 0) return; dragIdx = -1; loupe.hidden = true; drawCrop(); };
  cropCanvas.addEventListener("pointerup", endDrag);
  cropCanvas.addEventListener("pointercancel", endDrag);
  window.addEventListener("resize", () => { if ($("#crop").classList.contains("active")) layoutCrop(); });

  function orderQuad(q) {
    const cx = q.reduce((a, p) => a + p.x, 0) / 4, cy = q.reduce((a, p) => a + p.y, 0) / 4;
    const sorted = [...q].sort((a, b) => Math.atan2(a.y - cy, a.x - cx) - Math.atan2(b.y - cy, b.x - cx));
    let start = 0, best = Infinity;
    sorted.forEach((p, i) => { if (p.x + p.y < best) { best = p.x + p.y; start = i; } });
    return [0, 1, 2, 3].map((i) => sorted[(start + i) % 4]);
  }

  /* ================= الفلاتر ================= */
  let previewURL = null;
  async function renderFilter() {
    $("#busy").hidden = false;
    $$(".chip").forEach((c) => c.classList.toggle("on", c.dataset.filter === work.filter));
    await tick();
    work.result = Imaging.rotate(Imaging.applyFilter(work.warped, work.filter), work.rot);
    const blob = await Imaging.toBlob(Imaging.thumbnail(work.result, 1400), 0.85);
    if (previewURL) URL.revokeObjectURL(previewURL);
    previewURL = URL.createObjectURL(blob);
    $("#filterPreview").src = previewURL;
    $("#busy").hidden = true;
  }
  $("#chips").addEventListener("click", (e) => {
    const b = e.target.closest(".chip");
    if (!b || !work || b.dataset.filter === work.filter) return;
    work.filter = b.dataset.filter;
    localStorage.setItem("lastFilter", work.filter);
    renderFilter();
  });

  async function savePage() {
    $("#busy").hidden = false;
    await tick(20);
    const processed = await Imaging.toBlob(work.result, 0.92);
    const thumb = await Imaging.toBlob(Imaging.thumbnail(work.result), 0.8);
    const now = Date.now();
    const common = { processed, thumb, quad: work.quad, filter: work.filter, rot: work.rot, w: work.result.width, h: work.result.height, updated: now };
    let rec;
    if (work.editingId) {
      rec = Object.assign(pages.find((p) => p.id === work.editingId), common);
    } else {
      rec = { id: uid(), docId: currentDoc.id, order: pages.length ? pages[pages.length - 1].order + 1 : 0,
        original: await Imaging.toBlob(work.canvas, 0.9), created: now, ...common };
      pages.push(rec);
    }
    await DB.putPage(rec);
    await touchDoc();
    $("#busy").hidden = true;
    toast(work.editingId ? "تم تحديث الصفحة" : `تم حفظ الصفحة ${pages.length}`);
    nextInQueue();
  }

  async function movePage(delta) {
    const i = pages.findIndex((p) => p.id === selectedPageId);
    const j = delta === "first" ? 0 : Math.max(0, Math.min(pages.length - 1, i + delta));
    closeSheets();
    if (i === j) return;
    const [p] = pages.splice(i, 1);
    pages.splice(j, 0, p);
    pages.forEach((pg, k) => (pg.order = k));
    await DB.putPages(pages);
    await touchDoc();
    renderDoc();
  }

  /* ================= تصدير PDF ================= */
  function openExport() {
    if (!pages.length) return;
    let canShare = false;
    try { canShare = !!(navigator.canShare && navigator.canShare({ files: [new File([""], "a.pdf", { type: "application/pdf" })] })); } catch (_) {}
    $("#btnShare").hidden = !canShare;
    $("#sheetExport").hidden = false;
  }
  for (const [sel, key, num] of [["#segSize", "size", false], ["#segQuality", "quality", true]]) {
    $(sel).addEventListener("click", (e) => {
      const b = e.target.closest("button"); if (!b) return;
      e.preventDefault();
      $$(sel + " button").forEach((x) => x.classList.toggle("on", x === b));
      exportOpts[key] = num ? parseFloat(b.dataset.v) : b.dataset.v;
    });
  }

  async function buildPdf(list) {
    const { jsPDF } = window.jspdf;
    const sizes = { a4: [595.28, 841.89], letter: [612, 792] };
    let doc = null;
    for (const p of list) {
      const bmp = await createImageBitmap(p.processed);
      const c = Imaging.makeCanvas(bmp.width, bmp.height);
      c.getContext("2d").drawImage(bmp, 0, 0);
      if (bmp.close) bmp.close();
      const bytes = new Uint8Array(await (await Imaging.toBlob(c, exportOpts.quality)).arrayBuffer());
      let pw, ph;
      if (exportOpts.size === "fit") {
        const k = 842 / Math.max(c.width, c.height); pw = c.width * k; ph = c.height * k;
      } else {
        [pw, ph] = sizes[exportOpts.size];
        if (c.width > c.height) [pw, ph] = [ph, pw];
      }
      const orient = pw > ph ? "l" : "p";
      if (!doc) doc = new jsPDF({ orientation: orient, unit: "pt", format: [pw, ph], compress: true });
      else doc.addPage([pw, ph], orient);
      const s = Math.min(pw / c.width, ph / c.height), iw = c.width * s, ih = c.height * s;
      doc.addImage(bytes, "JPEG", (pw - iw) / 2, (ph - ih) / 2, iw, ih, undefined, "NONE");
    }
    return doc.output("blob");
  }

  function safeName(n) { return (n || defaultName()).replace(/[\\/:*?"<>|#&']/g, "-").trim(); }

  /* ================= مجلد على الجهاز =================
     عند دعم المتصفح (File System Access API) يختار المستخدم مجلداً مرة واحدة،
     فتُحفظ ملفات PDF والنسخ الاحتياطية فيه مباشرة داخل مجلدين فرعيين.
     وإلا تُحفظ في مجلد التنزيلات. */
  const FS = (() => {
    const supported = "showDirectoryPicker" in window;
    let handle = null;
    const kv = () => new Promise((res, rej) => {
      const r = indexedDB.open("clearscan-settings", 1);
      r.onupgradeneeded = () => r.result.createObjectStore("kv");
      r.onsuccess = () => res(r.result); r.onerror = () => rej(r.error);
    });
    async function get(k) { const db = await kv(); return new Promise((res) => { const q = db.transaction("kv").objectStore("kv").get(k); q.onsuccess = () => res(q.result); q.onerror = () => res(null); }); }
    async function set(k, v) { const db = await kv(); return new Promise((res) => { const t = db.transaction("kv", "readwrite"); v == null ? t.objectStore("kv").delete(k) : t.objectStore("kv").put(v, k); t.oncomplete = res; t.onerror = res; }); }
    async function load() { if (supported) handle = (await get("dir")) || null; return handle; }
    async function pick() {
      handle = await window.showDirectoryPicker({ id: "clearscan", mode: "readwrite", startIn: "documents" });
      await set("dir", handle); return handle;
    }
    async function forget() { handle = null; await set("dir", null); }
    /** تُستدعى مباشرة بعد ضغط الزر لطلب الإذن قبل أي عمل طويل */
    async function ready() {
      if (!handle) return false;
      try {
        const opts = { mode: "readwrite" };
        if ((await handle.queryPermission(opts)) === "granted") return true;
        return (await handle.requestPermission(opts)) === "granted";
      } catch (_) { return false; }
    }
    async function write(sub, name, blob) {
      const dir = await handle.getDirectoryHandle(sub, { create: true });
      const fh = await dir.getFileHandle(name, { create: true });
      const w = await fh.createWritable(); await w.write(blob); await w.close();
    }
    return { supported, load, pick, forget, ready, write, get handle() { return handle; } };
  })();

  function renderFolder() {
    $("#folderName").textContent = FS.handle ? "📁 " + FS.handle.name : "مجلد التنزيلات";
    $("#btnPickFolder").hidden = !FS.supported;
    $("#btnPickFolder").textContent = FS.handle ? "تغيير" : "📁 اختيار مجلد";
    $("#folderNote").hidden = FS.supported;
  }

  /** يحفظ الملف في المجلد المختار إن وُجد، وإلا يُنزّله */
  async function saveFile(blob, name, sub, useFolder) {
    if (useFolder) {
      try { await FS.write(sub, name, blob); toast(`تم الحفظ في ${FS.handle.name}/${sub} ✓`, 3000); return; }
      catch (err) { console.warn(err); }
    }
    download(blob, name);
    toast("تم تنزيل الملف ✓");
  }

  function download(blob, name) {
    const a = document.createElement("a");
    a.href = URL.createObjectURL(blob); a.download = name;
    document.body.appendChild(a); a.click(); a.remove();
    setTimeout(() => URL.revokeObjectURL(a.href), 15000);
  }

  async function exportPdf(share) {
    closeSheets();
    const useFolder = !share && (await FS.ready());
    toast("جاري إنشاء PDF…", 60000);
    try {
      const blob = await buildPdf(pages);
      const name = safeName(currentDoc.name) + ".pdf";
      $("#toast").hidden = true;
      if (share) {
        try { await navigator.share({ files: [new File([blob], name, { type: "application/pdf" })], title: name }); return; }
        catch (err) { if (err.name === "AbortError") return; }
      }
      await saveFile(blob, name, "PDF", useFolder);
    } catch (err) { console.error(err); toast("حدث خطأ أثناء إنشاء PDF"); }
  }

  /* ================= النسخ الاحتياطي والاستعادة ================= */
  const blobToDataURL = (b) => new Promise((res, rej) => { const r = new FileReader(); r.onload = () => res(r.result); r.onerror = rej; r.readAsDataURL(b); });
  const dataURLToBlob = async (u) => (await fetch(u)).blob();

  async function backup(docIds) {
    const useFolder = await FS.ready();
    toast("جاري تجهيز النسخة الاحتياطية…", 60000);
    const allDocs = await DB.docs();
    const chosen = docIds ? allDocs.filter((d) => docIds.includes(d.id)) : allDocs;
    const ids = new Set(chosen.map((d) => d.id));
    const ps = (await DB.allPages()).filter((p) => ids.has(p.docId));
    const outPages = [];
    for (const p of ps) {
      outPages.push({ ...p, original: await blobToDataURL(p.original), processed: await blobToDataURL(p.processed), thumb: await blobToDataURL(p.thumb) });
    }
    const data = { app: "ClearScanPDF", format: 1, exported: new Date().toISOString(), docs: chosen, pages: outPages };
    const blob = new Blob([JSON.stringify(data)], { type: "application/json" });
    const d = new Date(), z = (n) => String(n).padStart(2, "0");
    const name = docIds && chosen.length === 1
      ? `${safeName(chosen[0].name)} - نسخة احتياطية.json`
      : `ClearScanPDF نسخة احتياطية ${d.getFullYear()}-${z(d.getMonth() + 1)}-${z(d.getDate())}.json`;
    $("#toast").hidden = true;
    await saveFile(blob, name, "نسخ احتياطية", useFolder);
  }

  async function restore(file) {
    toast("جاري الاستيراد…", 60000);
    try {
      const data = JSON.parse(await file.text());
      if (data.app !== "ClearScanPDF" || !Array.isArray(data.docs)) throw new Error("bad file");
      for (const d of data.docs) await DB.putDoc(d);
      const list = [];
      for (const p of data.pages || []) {
        list.push({ ...p, original: await dataURLToBlob(p.original), processed: await dataURLToBlob(p.processed), thumb: await dataURLToBlob(p.thumb) });
      }
      await DB.putPages(list);
      await loadLibrary();
      toast(`تم استيراد ${data.docs.length} مستند ✓`);
    } catch (err) {
      console.error(err); toast("الملف غير صالح أو تالف");
    }
  }
  $("#fileBackup").addEventListener("change", (e) => { const f = e.target.files[0]; e.target.value = ""; if (f) restore(f); });

  async function openData() {
    const ps = await DB.allPages();
    const bytes = ps.reduce((a, p) => a + (p.original?.size || 0) + (p.processed?.size || 0) + (p.thumb?.size || 0), 0);
    $("#stats").innerHTML = `<div><b>${docs.length}</b><span>مستند</span></div><div><b>${ps.length}</b><span>صفحة</span></div><div><b>${fmtSize(bytes)}</b><span>الحجم</span></div>`;
    renderFolder();
    $("#sheetData").hidden = false;
  }

  /* ================= الأزرار ================= */
  const actions = {
    "new-camera": () => pick(true, true),
    "new-gallery": () => pick(false, true),
    "add-camera": () => pick(true, false),
    "add-gallery": () => pick(false, false),
    "doc-back": async () => { currentDoc = null; await loadLibrary(); show("library"); },
    "doc-menu": () => { selectedDocId = currentDoc.id; $("#sheetDocTitle").textContent = currentDoc.name; $("#sheetDoc").hidden = false; },
    "open-export": openExport,
    "open-data": openData,
    "sheet-close": closeSheets,

    "doc-open": () => { closeSheets(); if (!currentDoc || currentDoc.id !== selectedDocId) openDoc(selectedDocId); },
    "doc-rename": async () => {
      closeSheets();
      const d = (await DB.docs()).find((x) => x.id === selectedDocId);
      const v = prompt("اسم المستند", d.name);
      if (!v || !v.trim()) return;
      d.name = v.trim(); d.updated = Date.now(); await DB.putDoc(d);
      if (currentDoc && currentDoc.id === d.id) { currentDoc = d; $("#docName").value = d.name; }
      await loadLibrary();
    },
    "doc-pdf": async () => {
      closeSheets();
      if (!currentDoc || currentDoc.id !== selectedDocId) await openDoc(selectedDocId);
      openExport();
    },
    "doc-backup": () => { closeSheets(); backup([selectedDocId]); },
    "doc-delete": async () => {
      closeSheets();
      if (!confirm("حذف المستند وكل صفحاته؟")) return;
      await DB.delDoc(selectedDocId);
      if (currentDoc && currentDoc.id === selectedDocId) currentDoc = null;
      await loadLibrary(); show("library"); toast("تم حذف المستند");
    },

    "crop-cancel": () => { queue.length = 0; const ed = work && work.editingId; work = null; if (ed) { show("doc"); } else nextInQueue(); },
    "crop-auto": () => {
      const q = Imaging.detectQuad(work.canvas);
      if (q) { work.quad = q; drawCrop(); toast("تم تحديد الحواف تلقائياً"); }
      else toast("لم أستطع تحديد الحواف، حرّكها يدوياً");
    },
    "crop-full": () => { work.quad = Imaging.fullQuad(work.canvas); drawCrop(); },
    "crop-next": async () => {
      work.quad = orderQuad(work.quad);
      show("filter");
      $("#filterPreview").removeAttribute("src");
      $("#busy").hidden = false;
      await tick();
      work.warped = Imaging.warp(work.canvas, work.quad);
      if (!work.filter) work.filter = localStorage.getItem("lastFilter") || "enhance";
      renderFilter();
    },
    "filter-back": () => show("crop"),
    "rotate": () => { work.rot = (work.rot + 1) % 4; renderFilter(); },
    "filter-save": savePage,

    "pg-edit": async () => {
      closeSheets();
      const p = pages.find((x) => x.id === selectedPageId);
      const canvas = await Imaging.loadFile(p.original);
      work = { canvas, quad: p.quad.map((q) => ({ ...q })), filter: p.filter, rot: p.rot, editingId: p.id };
      startCrop();
    },
    "pg-first": () => movePage("first"),
    "pg-prev": () => movePage(-1),
    "pg-next": () => movePage(1),
    "pg-del": async () => {
      closeSheets();
      if (!confirm("حذف هذه الصفحة؟")) return;
      await DB.delPage(selectedPageId);
      pages = pages.filter((p) => p.id !== selectedPageId);
      await touchDoc();
      renderDoc(); toast("تم حذف الصفحة");
    },

    "exp-download": () => exportPdf(false),
    "exp-share": () => exportPdf(true),

    "backup-all": () => { closeSheets(); if (!docs.length) return toast("لا توجد بيانات للتصدير"); backup(null); },
    "pick-folder": async () => {
      try { await FS.pick(); renderFolder(); toast("سيتم حفظ الملفات في هذا المجلد ✓"); }
      catch (err) { if (err.name !== "AbortError") toast("لم يسمح المتصفح باختيار هذا المجلد"); }
    },
    "restore": () => { closeSheets(); $("#fileBackup").click(); },
    "wipe-all": async () => {
      closeSheets();
      if (!confirm("سيتم حذف كل المستندات نهائياً. هل صدّرت نسخة احتياطية؟ متابعة الحذف؟")) return;
      await DB.wipe(); await loadLibrary(); toast("تم حذف كل البيانات");
    },
  };
  document.addEventListener("click", (e) => {
    const b = e.target.closest("[data-act]");
    if (b && actions[b.dataset.act]) { e.preventDefault(); actions[b.dataset.act](); }
  });
  $$(".sheet").forEach((s) => s.addEventListener("click", (e) => { if (e.target === s) s.hidden = true; }));

  /* ================= بدون إنترنت ================= */
  const updateOnline = () => ($("#offlineBadge").hidden = navigator.onLine);
  window.addEventListener("online", updateOnline);
  window.addEventListener("offline", updateOnline);
  updateOnline();
  if ("serviceWorker" in navigator && location.protocol !== "file:") {
    navigator.serviceWorker.register("sw.js").catch((e) => console.warn("SW", e));
  }
  // اطلب من المتصفح ألا يمسح البيانات تلقائياً
  if (navigator.storage && navigator.storage.persist) navigator.storage.persist().catch(() => {});

  FS.load().catch(() => {});
  loadLibrary().catch((e) => { console.error(e); toast("تعذّر فتح قاعدة البيانات المحلية"); });

  window.__cs = { DB, actions, restore, loadLibrary }; // للاختبار
})();
