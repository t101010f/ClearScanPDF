// إنشاء PDF وصور JPG ونص، واستيراد PDF، والطباعة، والحفظ في مجلد، والمشاركة
import { Imaging } from "./imaging.js";
import { settings, OPTIONS } from "./settings.js";
import { downloadBlob, safeName, toast } from "./ui.js";

/* ---------- PDF ---------- */
export async function buildPdf(pages, { quality = 0.92, scale = 1, password = "", pageSize, orientation, onProgress } = {}) {
  const { jsPDF } = window.jspdf;
  const s = settings();
  const sizeKey = pageSize || s.pdfPageSize;
  const [, baseW, baseH] = OPTIONS.pdfPageSize[sizeKey];
  const dpi = OPTIONS.pdfResolution[s.pdfResolution][1];
  let doc = null;
  for (let i = 0; i < pages.length; i++) {
    onProgress && onProgress(i, pages.length);
    let c = await Imaging.blobToCanvas(pages[i].image);
    const landscapeImg = c.width > c.height;
    let pw, ph;
    if (sizeKey === "FIT_CONTENT") {
      const k = 842 / Math.max(c.width, c.height); pw = c.width * k; ph = c.height * k;
    } else {
      pw = baseW; ph = baseH;
      const ori = orientation || s.pdfOrientation;       // اتجاه المستند نفسه، وإلا الإعداد العام
      const wantLandscape = ori === "LANDSCAPE" || (ori === "AUTO" && landscapeImg);
      if (wantLandscape) [pw, ph] = [ph, pw];
    }
    // الدقة: لا داعي لبكسلات أكثر من حجم الصفحة × dpi
    const maxPx = Math.round(Math.max(pw, ph) / 72 * dpi * scale);
    c = Imaging.scaleToMax(c, maxPx);
    const bytes = new Uint8Array(await (await Imaging.toBlob(c, quality)).arrayBuffer());
    const orient = pw > ph ? "l" : "p";
    if (!doc) {
      const opts = { orientation: orient, unit: "pt", format: [pw, ph], compress: true };
      if (password) opts.encryption = { userPassword: password, ownerPassword: password, userPermissions: ["print", "copy"] };
      doc = new jsPDF(opts);
    } else doc.addPage([pw, ph], orient);
    let x = 0, y = 0, w = pw, h = ph;
    if (s.pdfContentMode !== "STRETCH") {
      const k = s.pdfContentMode === "FILL" ? Math.max(pw / c.width, ph / c.height) : Math.min(pw / c.width, ph / c.height);
      w = c.width * k; h = c.height * k; x = (pw - w) / 2; y = (ph - h) / 2;
    }
    doc.addImage(bytes, "JPEG", x, y, w, h, undefined, "NONE");
  }
  if (!doc) throw new Error("no pages");
  return doc.output("blob");
}

/** ملف PDF لمستند بإعداداته الخاصة (حجم الصفحة والجودة) */
export async function docPdf(doc, pages, extra = {}) {
  // ملف PDF مستورد ولم يُعدَّل: يُعاد الملف الأصلي نفسه بايتاً ببايت
  if (doc.sourcePdf && !doc.renderPdf && !extra.password && extra.allowOriginal !== false) return doc.sourcePdf;
  return buildPdf(pages, { quality: Math.min(0.95, (doc.pdfQuality || 100) / 100 * 0.95), pageSize: doc.pdfPageSize, orientation: doc.pdfOrientation, ...extra });
}

/* ---------- JPG ---------- */
export async function pageJpegs(doc, pages, quality = 0.92, scale = 1) {
  const out = [];
  for (let i = 0; i < pages.length; i++) {
    let blob = pages[i].image;
    if (quality < 0.92 || scale < 1) {
      let c = await Imaging.blobToCanvas(pages[i].image);
      if (scale < 1) c = Imaging.scaleToMax(c, Math.max(64, Math.round(Math.max(c.width, c.height) * scale)));
      blob = await Imaging.toBlob(c, quality);
    }
    out.push(new File([blob], galleryName(doc, i, pages.length), { type: "image/jpeg" }));
  }
  return out;
}

export function galleryName(doc, i, total) {
  const d = new Date(), z = (v) => String(v).padStart(2, "0");
  const stamp = `${d.getFullYear()}${z(d.getMonth() + 1)}${z(d.getDate())}_${z(d.getHours())}${z(d.getMinutes())}${z(d.getSeconds())}`;
  switch (settings().galleryFileName) {
    case "DATE_TIME": return `${stamp}${total > 1 ? "_" + (i + 1) : ""}.jpg`;
    case "PREFIX_DATE": return `TScanner_${stamp}${total > 1 ? "_" + (i + 1) : ""}.jpg`;
    default: return `${safeName(doc.title)}${total > 1 ? " " + (i + 1) : ""}.jpg`;
  }
}

/* ---------- استيراد PDF ---------- */
let pdfjsReady = null;
function loadPdfJs() {
  if (!pdfjsReady) pdfjsReady = new Promise((res, rej) => {
    const s = document.createElement("script");
    s.src = "vendor/pdfjs/pdf.min.js";
    s.onload = () => { window.pdfjsLib.GlobalWorkerOptions.workerSrc = "vendor/pdfjs/pdf.worker.min.js"; res(window.pdfjsLib); };
    s.onerror = rej;
    document.head.appendChild(s);
  });
  return pdfjsReady;
}

/** يحوّل صفحات ملف PDF إلى صور Canvas */
export async function pdfToCanvases(file, maxSide, onProgress) {
  const lib = await loadPdfJs();
  const pdf = await lib.getDocument({ data: new Uint8Array(await file.arrayBuffer()) }).promise;
  const out = [];
  for (let n = 1; n <= pdf.numPages; n++) {
    onProgress && onProgress(n, pdf.numPages);
    const page = await pdf.getPage(n);
    const vp1 = page.getViewport({ scale: 1 });
    const scale = Math.min(4, maxSide / Math.max(vp1.width, vp1.height));
    const vp = page.getViewport({ scale });
    const c = Imaging.makeCanvas(vp.width, vp.height);
    const ctx = c.getContext("2d"); ctx.fillStyle = "#fff"; ctx.fillRect(0, 0, c.width, c.height);
    await page.render({ canvasContext: ctx, viewport: vp }).promise;
    out.push(c);
  }
  return out;
}

/* ---------- الطباعة ---------- */
export async function printPages(pages, title) {
  const urls = pages.map((p) => URL.createObjectURL(p.image));
  const frame = document.createElement("iframe");
  frame.style.cssText = "position:fixed;width:0;height:0;border:0;left:-10px;";
  document.body.appendChild(frame);
  const d = frame.contentDocument;
  d.open();
  d.write(`<!doctype html><html><head><title>${title.replace(/</g, "")}</title><style>
    @page{margin:0} body{margin:0} img{display:block;width:100%;height:100vh;object-fit:contain;page-break-after:always}
    img:last-child{page-break-after:auto}</style></head><body>${urls.map((u) => `<img src="${u}">`).join("")}</body></html>`);
  d.close();
  await Promise.all(Array.from(d.images).map((im) => im.complete ? 0 : new Promise((r) => { im.onload = im.onerror = r; })));
  frame.contentWindow.focus();
  frame.contentWindow.print();
  setTimeout(() => { frame.remove(); urls.forEach(URL.revokeObjectURL); }, 60000);
}

/* ---------- المشاركة ---------- */
export function canShareFiles(files) {
  try { return !!(navigator.canShare && navigator.canShare({ files })); } catch (_) { return false; }
}

export async function shareFiles(files, { title = "", text = "" } = {}) {
  if (canShareFiles(files)) {
    try { await navigator.share({ files, title, text }); return true; }
    catch (e) { if (e.name === "AbortError") return true; }
  }
  files.forEach((f, i) => setTimeout(() => downloadBlob(f, f.name), i * 400));
  toast(files.length > 1 ? `تم تنزيل ${files.length} ملفات` : "تم تنزيل الملف");
  return false;
}

export async function shareText(text, title = "") {
  if (navigator.share) { try { await navigator.share({ text, title }); return; } catch (e) { if (e.name === "AbortError") return; } }
  await navigator.clipboard.writeText(text).catch(() => {});
  toast("تم نسخ النص");
}

/** إرسال بالبريد: المشاركة مع اختيار تطبيق البريد، أو فتح البريد مع تنزيل الملف */
export async function emailFile(file, docTitle) {
  const s = settings();
  const subject = s.emailSubject || docTitle;
  if (canShareFiles([file])) {
    try { await navigator.share({ files: [file], title: subject, text: subject }); return; } catch (e) { if (e.name === "AbortError") return; }
  }
  downloadBlob(file, file.name);
  location.href = `mailto:${encodeURIComponent(s.emailTo)}?subject=${encodeURIComponent(subject)}&body=${encodeURIComponent("الملف المرفق: " + file.name)}`;
}

/* ---------- مجلد الحفظ على الجهاز ---------- */
export const Folder = (() => {
  const supported = "showDirectoryPicker" in window;
  let handle = null;
  const kv = () => new Promise((res, rej) => {
    const r = indexedDB.open("tscanner-kv", 1);
    r.onupgradeneeded = () => r.result.createObjectStore("kv");
    r.onsuccess = () => res(r.result); r.onerror = () => rej(r.error);
  });
  async function get(k) { const db = await kv(); return new Promise((res) => { const q = db.transaction("kv").objectStore("kv").get(k); q.onsuccess = () => res(q.result); q.onerror = () => res(null); }); }
  async function set(k, v) { const db = await kv(); return new Promise((res) => { const t = db.transaction("kv", "readwrite"); v == null ? t.objectStore("kv").delete(k) : t.objectStore("kv").put(v, k); t.oncomplete = res; t.onerror = res; }); }
  return {
    supported,
    get name() { return handle ? handle.name : null; },
    async load() { if (supported) handle = (await get("dir")) || null; },
    async pick() { handle = await window.showDirectoryPicker({ id: "tscanner", mode: "readwrite", startIn: "documents" }); await set("dir", handle); },
    async ready() {
      if (!handle) return false;
      try {
        if ((await handle.queryPermission({ mode: "readwrite" })) === "granted") return true;
        return (await handle.requestPermission({ mode: "readwrite" })) === "granted";
      } catch (_) { return false; }
    },
    async write(name, blob, overwrite) {
      let finalName = name;
      if (!overwrite) {
        const dot = name.lastIndexOf("."), base = dot > 0 ? name.slice(0, dot) : name, ext = dot > 0 ? name.slice(dot) : "";
        for (let i = 1; i < 1000; i++) {
          try { await handle.getFileHandle(finalName); finalName = `${base} (${i})${ext}`; } catch (_) { break; }
        }
      }
      const fh = await handle.getFileHandle(finalName, { create: true });
      const w = await fh.createWritable(); await w.write(blob); await w.close();
      return finalName;
    },
  };
})();

/* ---------- الوصول إلى حجم مستهدف ---------- */
/** مستوى الضغط t من 0 (أصغر) إلى 1 (أفضل جودة) */
export const level = (t) => ({ quality: 0.15 + 0.77 * t, scale: 0.3 + 0.7 * t });

/** يبحث عن أعلى جودة لا يتجاوز ناتجها targetBytes. make(t) تُعيد Blob أو مصفوفة ملفات */
export async function fitSize(make, targetBytes, onStep) {
  const size = (x) => (Array.isArray(x) ? x.reduce((a, f) => a + f.size, 0) : x.size);
  let best = await make(1);
  if (size(best) <= targetBytes) return best;
  let lo = 0, hi = 1, smallest = null;
  for (let i = 0; i < 6; i++) {
    onStep?.(i + 1);
    const mid = i === 0 ? 0 : (lo + hi) / 2;
    const out = await make(mid);
    if (i === 0) { smallest = out; if (size(out) > targetBytes) return out; best = out; lo = 0; continue; }
    if (size(out) <= targetBytes) { best = out; lo = mid; } else hi = mid;
  }
  return best || smallest;
}
