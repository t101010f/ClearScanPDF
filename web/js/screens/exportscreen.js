// شاشة "حفظ إلى الذاكرة" و"مشاركة": نوع الملف، الاسم، الحجم، كلمة المرور، مجلد التخزين
import { $, $$, h, esc, push, back, toast, busy, fmtSize, safeName, downloadBlob } from "../ui.js";
import { settings, setSetting, OPTIONS } from "../settings.js";
import { getDoc, getPages } from "../store.js";
import { DB } from "../db.js";
import { docPdf, pageJpegs, shareFiles, shareText, Folder } from "../export.js";
import { recognize } from "../ocr.js";

export async function openExport(docIds, mode) {
  const docs = [];
  for (const id of docIds) { const d = await getDoc(id); d.pages = await getPages(id); docs.push(d); }
  const single = docs.length === 1;
  const types = mode === "save" ? ["PDF", "JPG", "TXT"] : ["PDF", "JPG", "TXT", "TEXT"];
  let type = types.includes(settings().exportFileType) ? settings().exportFileType : "PDF";
  const rawBytes = docs.reduce((a, d) => a + d.pages.reduce((b, p) => b + (p.image?.size || 0), 0), 0);
  await Folder.load();

  const el = h(`<section>
    <header class="topbar"><button class="icon-btn" data-a="back" aria-label="رجوع">→</button><h1>${mode === "save" ? "حفظ إلى الذاكرة" : "مشاركة"}</h1><span class="spacer"></span></header>
    <main class="form-page">
      <div class="form-row"><label>نوع الملف:</label><div class="seg" data-g="type">${types.map((t) => `<button data-v="${t}">${OPTIONS.exportFileType[t]}</button>`).join("")}</div></div>
      <div class="form-row name-row"><label>اسم الملف:</label><input class="field-input" data-f="name" value="${esc(single ? docs[0].title : "")}" ${single ? "" : `placeholder="اسم كل مستند" disabled`}></div>
      <div class="form-row size-row"><label>حجم الملف:</label><div class="radio-list" data-g="size"></div></div>
      <div class="form-row pw-row"><label class="chk"><input type="checkbox" data-f="pwOn"> كلمة المرور:</label>
        <div class="pw-box" hidden><input class="field-input" type="password" data-f="pw" autocomplete="new-password"><label class="chk small"><input type="checkbox" data-f="pwShow"> عرض كلمة المرور</label></div></div>
      ${mode === "save" ? `
      <div class="form-row"><label>مجلد التخزين:</label>
        <div class="folderbox"><b class="folder-name"></b>${Folder.supported ? `<button class="btn ghost small" data-a="pick">📁 اختيار</button>` : ""}</div>
        ${Folder.supported ? "" : `<p class="hint-text">متصفحك لا يسمح باختيار مجلد، لذلك تُحفظ الملفات في مجلد التنزيلات.</p>`}
        <label class="chk"><input type="checkbox" data-f="overwrite" ${settings().overwriteExisting ? "checked" : ""}> الكتابة فوق ملف موجود</label></div>` : ""}
    </main>
    <footer class="bottombar"><button class="btn primary big wide" data-a="go">${mode === "save" ? "💾 حفظ إلى الذاكرة" : "↗️ مشاركة"}</button></footer>
  </section>`);

  function renderSizes() {
    const box = $('[data-g="size"]', el);
    box.innerHTML = Object.entries(OPTIONS.exportFileSize).map(([k, [label, , pct]]) =>
      `<button class="radio-row${settings().exportFileSize === k ? " on" : ""}" data-size="${k}"><span class="radio"></span><span>${label} (${k === "LARGE" ? "" : "~"}${fmtSize(rawBytes * pct / 100)})</span></button>`).join("");
  }
  function render() {
    $$('[data-g="type"] button', el).forEach((b) => b.classList.toggle("on", b.dataset.v === type));
    $(".size-row", el).hidden = !(type === "PDF" || type === "JPG");
    $(".pw-row", el).hidden = type !== "PDF";
    $(".name-row", el).hidden = type === "TEXT";
    if ($(".folder-name", el)) $(".folder-name", el).textContent = Folder.name ? "📁 " + Folder.name : "مجلد التنزيلات";
    renderSizes();
  }
  el.addEventListener("click", async (e) => {
    const t = e.target.closest('[data-g="type"] button'); if (t) { type = t.dataset.v; setSetting("exportFileType", type); render(); return; }
    const s = e.target.closest("[data-size]"); if (s) { setSetting("exportFileSize", s.dataset.size); renderSizes(); return; }
    const a = e.target.closest("[data-a]")?.dataset.a;
    if (a === "back") back();
    else if (a === "pick") { try { await Folder.pick(); render(); } catch (err) { if (err.name !== "AbortError") toast("لم يسمح المتصفح باختيار هذا المجلد"); } }
    else if (a === "go") run();
  });
  el.addEventListener("change", (e) => {
    const f = e.target.dataset.f;
    if (f === "pwOn") $(".pw-box", el).hidden = !e.target.checked;
    if (f === "pwShow") $('[data-f="pw"]', el).type = e.target.checked ? "text" : "password";
    if (f === "overwrite") setSetting("overwriteExisting", e.target.checked);
  });

  async function ensureText(doc) {
    const parts = [];
    for (let i = 0; i < doc.pages.length; i++) {
      const p = doc.pages[i];
      if (p.ocrText == null) {
        busy(true, `جارٍ التعرف على النص… صفحة ${i + 1} من ${doc.pages.length}`);
        p.ocrText = await recognize(p.image);
        await DB.put("pages", p);
      }
      parts.push(p.ocrText);
    }
    return parts.join("\n\n");
  }

  async function run() {
    const quality = OPTIONS.exportFileSize[settings().exportFileSize][1];
    const pwOn = $('[data-f="pwOn"]', el).checked, pw = $('[data-f="pw"]', el).value;
    if (type === "PDF" && pwOn && !pw) { toast("اكتب كلمة المرور"); return; }
    const nameFor = (d) => safeName(single ? ($('[data-f="name"]', el).value.trim() || d.title) : d.title);
    const useFolder = mode === "save" && (await Folder.ready());
    try {
      if (type === "TEXT") {
        let text = "";
        for (const d of docs) text += (docs.length > 1 ? d.title + "\n" : "") + (await ensureText(d)) + "\n\n";
        busy(false);
        await shareText(text.trim(), single ? docs[0].title : "");
        return;
      }
      const files = [];
      for (const d of docs) {
        if (!d.pages.length) continue;
        if (type === "PDF") {
          busy(true, "جارٍ إنشاء PDF…");
          const blob = await docPdf(d, d.pages, { allowOriginal: settings().exportFileSize === "LARGE", quality: Math.min(quality * 0.95, (d.pdfQuality || 100) / 100 * 0.95), password: pwOn ? pw : "" });
          files.push(new File([blob], nameFor(d) + ".pdf", { type: "application/pdf" }));
        } else if (type === "JPG") {
          busy(true, "جارٍ تجهيز الصور…");
          const imgs = await pageJpegs({ ...d, title: nameFor(d) }, d.pages, quality);
          files.push(...imgs);
        } else if (type === "TXT") {
          const text = await ensureText(d);
          files.push(new File([text], nameFor(d) + ".txt", { type: "text/plain" }));
        }
      }
      busy(false);
      if (!files.length) { toast("لا توجد صفحات"); return; }
      if (mode === "share") { await shareFiles(files, { title: single ? docs[0].title : "" }); back(); return; }
      if (useFolder) {
        for (const f of files) await Folder.write(f.name, f, settings().overwriteExisting);
        toast(`تم الحفظ في ${Folder.name} ✓`, 3000);
      } else {
        files.forEach((f, i) => setTimeout(() => downloadBlob(f, f.name), i * 400));
        toast(files.length > 1 ? `تم تنزيل ${files.length} ملفات ✓` : "تم تنزيل الملف ✓");
      }
      back();
    } catch (err) { console.error(err); toast("تعذر إتمام العملية"); }
    finally { busy(false); }
  }

  push({ el, onShow: render });
}
