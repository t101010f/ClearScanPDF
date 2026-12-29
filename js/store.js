// عمليات البيانات: المستندات والمجلدات والصفحات والمهملات والتواقيع والنسخ الاحتياطي
import { isEn } from "./i18n.js";
import { DB, uid } from "./db.js";
import { Imaging } from "./imaging.js";
import { settings, nextDocumentName, replaceSettings } from "./settings.js";

const DAY = 86400000;

export async function listDocs({ folderId = undefined, deleted = false } = {}) {
  const [docs, pages] = await Promise.all([DB.all("docs"), DB.all("pages")]);
  const byDoc = new Map();
  for (const p of pages) { if (!byDoc.has(p.docId)) byDoc.set(p.docId, []); byDoc.get(p.docId).push(p); }
  return docs
    .filter((d) => !!d.deleted === deleted && (folderId === undefined || (d.folderId || null) === folderId))
    .map((d) => {
      const ps = (byDoc.get(d.id) || []).sort((a, b) => a.order - b.order);
      return { ...d, pageCount: ps.length, size: ps.reduce((a, p) => a + (p.image?.size || 0), 0), cover: ps[0] || null,
        text: ps.map((p) => p.ocrText || "").join(" ") };
    });
}

export function sortDocs(list) {
  const s = settings(), dir = s.sortAscending ? 1 : -1;
  const key = { MODIFIED: (d) => d.updated, CREATED: (d) => d.created, NAME: (d) => d.title, SIZE: (d) => d.size }[s.sortField];
  return list.sort((a, b) => {
    const x = key(a), y = key(b);
    return (typeof x === "string" ? x.localeCompare(y, "ar") : x - y) * dir;
  });
}

export async function listFolders(deleted = false) {
  const [folders, docs] = await Promise.all([DB.all("folders"), DB.all("docs")]);
  return folders.filter((f) => !!f.deleted === deleted).map((f) => ({
    ...f, docCount: docs.filter((d) => d.folderId === f.id && !d.deleted).length,
  })).sort((a, b) => a.name.localeCompare(b.name, "ar"));
}

export const getDoc = (id) => DB.get("docs", id);
export const getPages = (docId) => DB.pagesOf(docId);

export async function touch(doc) { doc.updated = Date.now(); await DB.put("docs", doc); }

export async function createDoc({ title, folderId = null } = {}) {
  const now = Date.now();
  const doc = { id: uid(), title: title || nextDocumentName(), folderId, created: now, updated: now,
    pdfPageSize: settings().pdfPageSize, pdfQuality: 100, deleted: false, deletedAt: null, note: "" };
  await DB.put("docs", doc);
  return doc;
}

/** يحفظ صفحات جديدة (كل صفحة: {original, quad, mode, colored, brightness, contrast, rot, result canvas}) في مستند */
export async function addPages(doc, items) {
  doc.sourcePdf = null;
  const existing = await DB.pagesOf(doc.id);
  let order = existing.length ? existing[existing.length - 1].order + 1 : 0;
  const recs = [];
  for (const it of items) recs.push(await pageRecord(doc.id, order++, it));
  await DB.putMany("pages", recs);
  await touch(doc);
  return recs;
}

export async function pageRecord(docId, order, it, id = uid()) {
  const image = await Imaging.toBlob(it.result, 0.92);
  const thumb = await Imaging.toBlob(Imaging.thumbnail(it.result, 360), 0.8);
  return {
    id, docId, order, original: it.original, quad: it.quad, mode: it.mode, colored: it.colored,
    brightness: it.brightness || 0, contrast: it.contrast || 1, rot: it.rot || 0,
    image, thumb, w: it.result.width, h: it.result.height, ocrText: null, updated: Date.now(),
  };
}

export async function updatePageImage(page, canvas, extra = {}) {
  page.image = await Imaging.toBlob(canvas, 0.92);
  page.thumb = await Imaging.toBlob(Imaging.thumbnail(canvas, 360), 0.8);
  page.w = canvas.width; page.h = canvas.height; page.ocrText = null; page.updated = Date.now();
  Object.assign(page, extra);
  await DB.put("pages", page);
}

export async function reorderPages(doc, pages) {
  doc.sourcePdf = null;
  pages.forEach((p, i) => (p.order = i));
  await DB.putMany("pages", pages);
  await touch(doc);
}

export async function deletePage(doc, pageId) {
  await DB.del("pages", pageId);
  const rest = await DB.pagesOf(doc.id);
  await reorderPages(doc, rest);
  return rest;
}

/** تم تغيير محتوى المستند: لم يعد مطابقاً لملف PDF الأصلي المستورد */
export async function contentChanged(doc) { doc.sourcePdf = null; await touch(doc); }

/** ينشئ نسخة جديدة كاملة من المستند (للتعديل عليها مع بقاء الأصل كما هو). يعيد {doc, map: معرف الصفحة القديم ← الصفحة الجديدة} */
export async function forkDoc(doc) {
  const all = await DB.all("docs");
  const base = doc.title.replace(/ \((?:معدّل|edited)(?: \d+)?\)$/, "");
  const word = isEn() ? "edited" : "معدّل";
  let title = `${base} (${word})`, n = 2;
  while (all.some((d) => d.title === title && !d.deleted)) title = `${base} (${word} ${n++})`;
  const now = Date.now();
  const nd = { ...doc, id: uid(), title, created: now, updated: now, sourcePdf: null, renderPdf: false, originId: doc.id, deleted: false, deletedAt: null };
  await DB.put("docs", nd);
  const map = new Map();
  const recs = (await DB.pagesOf(doc.id)).map((p) => { const c = { ...p, id: uid(), docId: nd.id }; map.set(p.id, c); return c; });
  await DB.putMany("pages", recs);
  return { doc: nd, map };
}

export async function renameDoc(id, title) { const d = await getDoc(id); d.title = title; await touch(d); return d; }

export async function moveDocs(ids, folderId) {
  for (const id of ids) { const d = await getDoc(id); d.folderId = folderId; await DB.put("docs", d); }
}

export async function trashDocs(ids) {
  for (const id of ids) { const d = await getDoc(id); d.deleted = true; d.deletedAt = Date.now(); await DB.put("docs", d); }
}
export async function restoreDoc(id) {
  const d = await getDoc(id); d.deleted = false; d.deletedAt = null;
  if (d.folderId && !(await DB.get("folders", d.folderId))) d.folderId = null;
  await DB.put("docs", d);
}
export const purgeDoc = (id) => DB.purgeDoc(id);

export async function purgeOldTrash() {
  if (!settings().trashAutoDelete) return;
  const docs = await DB.all("docs");
  for (const d of docs) if (d.deleted && d.deletedAt && Date.now() - d.deletedAt > 30 * DAY) await DB.purgeDoc(d.id);
}

export async function trashCount() { return (await DB.all("docs")).filter((d) => d.deleted).length; }

/* ---------- المجلدات ---------- */
export async function createFolder(name) { const f = { id: uid(), name, created: Date.now() }; await DB.put("folders", f); return f; }
export async function renameFolder(id, name) { const f = await DB.get("folders", id); f.name = name; await DB.put("folders", f); }
/** حذف المجلد: مستنداته تنتقل للقائمة الرئيسية ولا تُحذف */
export async function deleteFolder(id) {
  const docs = (await DB.all("docs")).filter((d) => d.folderId === id);
  for (const d of docs) { d.folderId = null; await DB.put("docs", d); }
  await DB.del("folders", id);
}

/* ---------- دمج ونسخ ---------- */
export async function mergeDocs(ids) {
  const first = await getDoc(ids[0]);
  const doc = await createDoc({ title: first.title + (isEn() ? " (merged)" : " (مدمج)"), folderId: first.folderId });
  let order = 0; const recs = [];
  for (const id of ids) for (const p of await DB.pagesOf(id)) recs.push({ ...p, id: uid(), docId: doc.id, order: order++ });
  await DB.putMany("pages", recs);
  return doc;
}

export async function blankPageDoc(folderId = null) {
  const c = Imaging.makeCanvas(2480, 3508);
  const ctx = c.getContext("2d"); ctx.fillStyle = "#fff"; ctx.fillRect(0, 0, c.width, c.height);
  const small = Imaging.scaleToMax(c, 1600);
  const doc = await createDoc({ folderId });
  const original = await Imaging.toBlob(small, 0.9);
  await addPages(doc, [{ original, quad: Imaging.fullQuad(small), mode: "ORIGINAL", colored: true, rot: 0, result: small }]);
  return doc;
}

/* ---------- التواقيع ---------- */
export const listSignatures = async () => (await DB.all("signatures")).sort((a, b) => b.created - a.created);
export async function saveSignature(canvas) {
  const s = { id: uid(), image: await Imaging.toBlob(canvas, 1, "image/png"), w: canvas.width, h: canvas.height, created: Date.now() };
  await DB.put("signatures", s); return s;
}
export const deleteSignature = (id) => DB.del("signatures", id);

/* ---------- البحث ---------- */
export function matches(doc, q) {
  if (!q) return true;
  q = q.toLowerCase();
  return doc.title.toLowerCase().includes(q) || (doc.text || "").toLowerCase().includes(q) || (doc.note || "").toLowerCase().includes(q);
}

/* ---------- النسخ الاحتياطي ---------- */
const blobToDataURL = (b) => new Promise((res, rej) => { const r = new FileReader(); r.onload = () => res(r.result); r.onerror = rej; r.readAsDataURL(b); });
const dataURLToBlob = async (u) => (await fetch(u)).blob();
const BLOB_FIELDS = ["original", "image", "thumb", "sourcePdf"];

export async function makeBackup() {
  const out = { app: "T Scanner Web", format: 2, exported: new Date().toISOString(), settings: settings() };
  for (const s of DB.STORES) {
    const rows = await DB.all(s);
    out[s] = [];
    for (const r of rows) {
      const copy = { ...r };
      for (const f of BLOB_FIELDS) if (copy[f] instanceof Blob) copy[f] = await blobToDataURL(copy[f]);
      out[s].push(copy);
    }
  }
  return new Blob([JSON.stringify(out)], { type: "application/json" });
}

/** استعادة: تستبدل كل البيانات الحالية */
export async function restoreBackup(file) {
  const data = JSON.parse(await file.text());
  if (!data || !Array.isArray(data.docs) || !Array.isArray(data.pages)) throw new Error("bad");
  await DB.clearAll();
  for (const s of DB.STORES) {
    const rows = [];
    for (const r of data[s] || []) {
      const copy = { ...r };
      for (const f of BLOB_FIELDS) if (typeof copy[f] === "string" && copy[f].startsWith("data:")) copy[f] = await dataURLToBlob(copy[f]);
      rows.push(copy);
    }
    if (rows.length) await DB.putMany(s, rows);
  }
  if (data.settings) replaceSettings(data.settings);
  return data.docs.length;
}

export async function stats() {
  const [docs, pages, sigs] = await Promise.all([DB.all("docs"), DB.all("pages"), DB.all("signatures")]);
  const bytes = pages.reduce((a, p) => a + (p.original?.size || 0) + (p.image?.size || 0) + (p.thumb?.size || 0), 0);
  return { docs: docs.filter((d) => !d.deleted).length, pages: pages.length, signatures: sigs.length, bytes };
}
