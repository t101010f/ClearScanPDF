// شاشة «إرسال» الموحدة: نوع الملف، الاسم، الحجم، كلمة المرور، مكان الحفظ — ثم مشاركة أو حفظ أو طباعة
import { $, $$, h, esc, push, back, toast, busy, fmtSize, safeName, downloadBlob } from "../ui.js";
import { settings, setSetting, OPTIONS } from "../settings.js";
import { getDoc, getPages } from "../store.js";
import { docPdf, pageJpegs, shareFiles, printPages, Folder, fitSize, level } from "../export.js";

export const SEND_ICON = `<svg viewBox="0 0 24 24" width="24" height="24" fill="currentColor" aria-hidden="true"><path d="M18 16.08c-.76 0-1.44.3-1.96.77L8.91 12.7c.05-.23.09-.46.09-.7s-.04-.47-.09-.7l7.05-4.11c.54.5 1.25.81 2.04.81 1.66 0 3-1.34 3-3s-1.34-3-3-3-3 1.34-3 3c0 .24.04.47.09.7L8.04 9.81C7.5 9.31 6.79 9 6 9c-1.66 0-3 1.34-3 3s1.34 3 3 3c.79 0 1.5-.31 2.04-.81l7.12 4.16c-.05.21-.08.43-.08.65 0 1.61 1.31 2.92 2.92 2.92s2.92-1.31 2.92-2.92-1.31-2.92-2.92-2.92z"/></svg>`;

export async function openSend(docIds) {
  const docs = [];
  for (const id of docIds) { const d = await getDoc(id); d.pages = await getPages(id); docs.push(d); }
  const single = docs.length === 1;
  let type = settings().exportFileType === "JPG" ? "JPG" : "PDF";
  let place = settings().exportLocation === "GALLERY" ? "GALLERY" : "FOLDER";
  if (place === "GALLERY") type = "JPG";
  const rawBytes = docs.reduce((a, d) => a + d.pages.reduce((b, p) => b + (p.image?.size || 0), 0), 0);
  await Folder.load();

  const el = h(`<section>
    <header class="topbar"><button class="icon-btn" data-a="back" aria-label="رجوع">→</button><h1>إرسال</h1><span class="spacer"></span></header>
    <main class="form-page">
      <div class="form-row"><label>نوع الملف:</label><div class="seg" data-g="type"><button data-v="PDF">.pdf</button><button data-v="JPG">.jpg</button></div></div>
      <div class="form-row"><label>اسم الملف:</label><input class="field-input" data-f="name" value="${esc(single ? docs[0].title : "")}" ${single ? "" : `placeholder="اسم كل مستند" disabled`}></div>
      <div class="form-row"><label>حجم الملف:</label>
        <div class="size-box"><div class="size-val"><b data-sv></b><small class="muted-s" data-sorig></small></div>
          <input type="range" class="size-range" data-f="kb" min="0" max="3000" step="10">
          <div class="size-scale"><span>0</span><span>1500</span><span>3000 KB</span></div></div></div>
      <div class="form-row pw-row"><label class="chk"><input type="checkbox" data-f="pwOn"> كلمة المرور:</label>
        <div class="pw-box" hidden><input class="field-input" type="password" data-f="pw" autocomplete="new-password"><label class="chk small"><input type="checkbox" data-f="pwShow"> عرض كلمة المرور</label></div></div>
      <div class="form-row"><label>مكان الحفظ:</label>
        <div class="radio-list" data-g="place">
          <button class="radio-row" data-place="GALLERY"><span class="radio"></span><span>🖼️ المعرض <small class="muted-s">(صور JPG)</small></span></button>
          <button class="radio-row" data-place="FOLDER"><span class="radio"></span><span>📁 مجلد في الذاكرة</span></button>
        </div>
        <div class="folderbox" data-folder><b class="folder-name"></b>${Folder.supported ? `<button class="btn ghost small" data-a="pick">📁 اختيار</button>` : ""}</div>
        <p class="hint-text place-note"></p>
        <label class="chk"><input type="checkbox" data-f="overwrite" ${settings().overwriteExisting ? "checked" : ""}> الكتابة فوق ملف موجود</label></div>
    </main>
    <footer class="send-bar">
      <button class="btn primary" data-a="share">${SEND_ICON}<span>مشاركة</span></button>
      <button class="btn primary" data-a="save">💾<span>حفظ</span></button>
      <button class="btn primary" data-a="print">🖨️<span>طباعة</span></button>
    </footer>
  </section>`);

  const KB_MAX = 3000;
  const kbNow = () => +$('[data-f="kb"]', el).value;
  function renderSizes() {
    const kb = kbNow();
    $("[data-sv]", el).textContent = kb === 0 ? "أصغر حجم ممكن" : kb >= KB_MAX ? "بدون حد (الجودة الكاملة)" : `حتى ${kb} KB${single ? "" : " لكل ملف"}`;
    $("[data-sorig]", el).textContent = `الحجم الأصلي ~${fmtSize(rawBytes)}`;
    const pct = (kb / KB_MAX) * 100;
    $('[data-f="kb"]', el).style.setProperty("--p", pct + "%");
  }
  function render() {
    $$('[data-g="type"] button', el).forEach((b) => b.classList.toggle("on", b.dataset.v === type));
    $$("[data-place]", el).forEach((b) => b.classList.toggle("on", b.dataset.place === place));
    $(".pw-row", el).hidden = type !== "PDF";
    $("[data-folder]", el).hidden = place !== "FOLDER";
    $(".folder-name", el).textContent = Folder.name ? "📁 " + Folder.name : "مجلد التنزيلات";
    $(".place-note", el).textContent = place === "GALLERY"
      ? "تُحفظ الصفحات صوراً، وتظهر في المعرض من مجلد التنزيلات."
      : Folder.supported ? "" : "متصفحك لا يسمح باختيار مجلد، لذلك تُحفظ الملفات في مجلد التنزيلات.";
    renderSizes();
  }
  el.addEventListener("click", async (e) => {
    const t = e.target.closest('[data-g="type"] button');
    if (t) { type = t.dataset.v; if (type === "PDF" && place === "GALLERY") place = "FOLDER"; setSetting("exportFileType", type); setSetting("exportLocation", place); render(); return; }
    const pl = e.target.closest("[data-place]");
    if (pl) { place = pl.dataset.place; if (place === "GALLERY") type = "JPG"; setSetting("exportLocation", place); setSetting("exportFileType", type); render(); return; }
    const a = e.target.closest("[data-a]")?.dataset.a;
    if (a === "back") back();
    else if (a === "pick") { try { await Folder.pick(); render(); } catch (err) { if (err.name !== "AbortError") toast("لم يسمح المتصفح باختيار هذا المجلد"); } }
    else if (a === "share") run("share");
    else if (a === "save") run("save");
    else if (a === "print") print();
  });
  el.addEventListener("input", (e) => { if (e.target.dataset.f === "kb") renderSizes(); });
  $('[data-f="kb"]', el).value = settings().exportTargetKB ?? KB_MAX;
  el.addEventListener("change", (e) => {
    const f = e.target.dataset.f;
    if (f === "pwOn") $(".pw-box", el).hidden = !e.target.checked;
    if (f === "pwShow") $('[data-f="pw"]', el).type = e.target.checked ? "text" : "password";
    if (f === "overwrite") setSetting("overwriteExisting", e.target.checked);
    if (f === "kb") setSetting("exportTargetKB", kbNow());
  });

  const nameFor = (d) => safeName(single ? ($('[data-f="name"]', el).value.trim() || d.title) : d.title);

  async function buildFiles() {
    const kb = kbNow(), unlimited = kb >= KB_MAX, target = Math.max(1, kb) * 1024;
    const pwOn = type === "PDF" && $('[data-f="pwOn"]', el).checked, pw = $('[data-f="pw"]', el).value;
    if (pwOn && !pw) { toast("اكتب كلمة المرور"); return null; }
    const files = [];
    for (const d of docs) {
      if (!d.pages.length) continue;
      if (type === "PDF") {
        busy(true, "جارٍ إنشاء PDF…");
        const base = Math.min(0.95, (d.pdfQuality || 100) / 100 * 0.95);
        const make = (t) => { const L = level(t); return docPdf(d, d.pages, { allowOriginal: t === 1 && !pwOn, quality: Math.min(base, L.quality), scale: L.scale, password: pwOn ? pw : "" }); };
        const blob = unlimited ? await make(1) : await fitSize(make, target, (n) => busy(true, `جارٍ ضبط الحجم… (${n}/6)`));
        files.push(new File([blob], nameFor(d) + ".pdf", { type: "application/pdf" }));
      } else {
        busy(true, "جارٍ تجهيز الصور…");
        const make = (t) => { const L = level(t); return pageJpegs({ ...d, title: nameFor(d) }, d.pages, t === 1 ? 0.92 : L.quality, t === 1 ? 1 : L.scale); };
        files.push(...(unlimited ? await make(1) : await fitSize(make, target, (n) => busy(true, `جارٍ ضبط الحجم… (${n}/6)`))));
      }
    }
    busy(false);
    if (!files.length) { toast("لا توجد صفحات"); return null; }
    return files;
  }

  async function run(mode) {
    // إذن المجلد يُطلب مباشرة بعد الضغط، قبل أي عمل طويل
    const useFolder = mode === "save" && place === "FOLDER" && (await Folder.ready());
    try {
      const files = await buildFiles();
      if (!files) return;
      if (mode === "share") {
        const s = settings();
        await shareFiles(files, { title: s.emailSubject || (single ? docs[0].title : ""), text: s.emailSubject || "" });
        return;
      }
      if (useFolder) {
        for (const f of files) await Folder.write(f.name, f, settings().overwriteExisting);
        toast(`تم الحفظ في ${Folder.name} ✓`, 3000);
      } else {
        files.forEach((f, i) => setTimeout(() => downloadBlob(f, f.name), i * 400));
        toast(place === "GALLERY" ? `تم حفظ ${files.length} صورة ✓` : files.length > 1 ? `تم حفظ ${files.length} ملفات ✓` : "تم حفظ الملف ✓");
      }
    } catch (err) { console.error(err); toast("تعذر إتمام العملية"); }
    finally { busy(false); }
  }

  async function print() {
    const all = docs.flatMap((d) => d.pages);
    if (!all.length) return toast("لا توجد صفحات");
    await printPages(all, single ? docs[0].title : "T Scanner");
  }

  push({ el, onShow: render });
}
