// أوامر المستند المشتركة بين القائمة الرئيسية وعارض المستند
import { busy, toast, promptDlg, dialog, $, $$, esc, safeName, downloadBlob } from "./ui.js";
import { getDoc, getPages, renameDoc, moveDocs, trashDocs, listFolders, createFolder } from "./store.js";
import { docPdf, printPages, emailFile, pageJpegs } from "./export.js";

export async function withPdf(docId, fn) {
  busy(true, "جارٍ إنشاء PDF…");
  try {
    const doc = await getDoc(docId);
    const pages = await getPages(docId);
    if (!pages.length) { toast("المستند لا يحتوي صفحات"); return; }
    const blob = await docPdf(doc, pages);
    busy(false);
    await fn(new File([blob], safeName(doc.title) + ".pdf", { type: "application/pdf" }), doc, pages);
  } catch (e) { console.error(e); toast("تعذر إنشاء ملف PDF"); }
  finally { busy(false); }
}

export const previewPdf = (id) => withPdf(id, (file) => {
  const url = URL.createObjectURL(file);
  const w = window.open(url, "_blank");
  if (!w) downloadBlob(file, file.name);
  setTimeout(() => URL.revokeObjectURL(url), 120000);
});

export const emailDoc = (id) => withPdf(id, (file, doc) => emailFile(file, doc.title));

export async function printDoc(id) {
  const doc = await getDoc(id), pages = await getPages(id);
  if (!pages.length) return toast("المستند لا يحتوي صفحات");
  await printPages(pages, doc.title);
}

export async function saveToGallery(id) {
  const doc = await getDoc(id), pages = await getPages(id);
  const files = await pageJpegs(doc, pages);
  files.forEach((f, i) => setTimeout(() => downloadBlob(f, f.name), i * 400));
  toast(`تم حفظ ${files.length} صورة في التنزيلات`);
}

export async function renameDocDlg(id) {
  const doc = await getDoc(id);
  const v = await promptDlg("إعادة تسمية", doc.title);
  if (v && v.trim()) { await renameDoc(id, v.trim()); return v.trim(); }
  return null;
}

/** نافذة "نقل إلى مجلد". يعيد true إذا تم النقل */
export async function moveDlg(ids, currentFolderId = null) {
  const folders = await listFolders();
  const choice = await dialog({
    title: "نقل إلى مجلد",
    body: `<div class="radio-list">
      ${currentFolderId ? `<button class="radio-row" data-f="">🏠 <span>مستنداتي (خارج المجلدات)</span></button>` : ""}
      ${folders.filter((f) => f.id !== currentFolderId).map((f) => `<button class="radio-row" data-f="${f.id}">📁 <span data-notr>${esc(f.name)}</span></button>`).join("")}
      ${folders.length ? "" : `<p class="hint-text">لا توجد مجلدات بعد</p>`}
    </div>`,
    buttons: [{ label: "إلغاء", value: undefined }, { label: "مجلد جديد", value: "__new" }],
    onMount: (b, done) => $$("[data-f]", b).forEach((r) => (r.onclick = () => done(r.dataset.f || null))),
  });
  if (choice === undefined) return false;
  let target = choice;
  if (choice === "__new") {
    const name = await promptDlg("مجلد جديد", "");
    if (!name || !name.trim()) return false;
    target = (await createFolder(name.trim())).id;
  }
  await moveDocs(ids, target);
  toast("تم النقل");
  return true;
}

export async function trashDocsAction(ids) {
  await trashDocs(ids);
  toast(ids.length > 1 ? `نُقل ${ids.length} مستند إلى المهملات` : "نُقل المستند إلى المهملات");
}
