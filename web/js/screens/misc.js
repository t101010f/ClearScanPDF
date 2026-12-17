// المهملات، الإعدادات، النسخ الاحتياطي/الاستعادة، التعليمات، دعم البرنامج
import { $, $$, h, esc, push, back, toast, busy, dialog, confirmDlg, promptDlg, choiceDlg, fmtDate, fmtSize, plural, pickFiles, downloadBlob } from "../ui.js";
import { settings, setSetting, OPTIONS, ACCENTS } from "../settings.js";
import { listDocs, restoreDoc, purgeDoc, makeBackup, restoreBackup, stats } from "../store.js";
import { Folder } from "../export.js";
import { modelState, ensureTranslator, deleteModel } from "../ocr.js";
import { applyTheme } from "../theme.js";

/* ================= المهملات ================= */
export function openTrash() {
  const urls = [];
  const el = h(`<section>
    <header class="topbar"><button class="icon-btn" data-a="back" aria-label="رجوع">→</button><h1 class="tr-title">المهملات</h1>
      <button class="btn ghost small danger-text" data-a="empty">إفراغ المهملات</button></header>
    <main class="lib-main"><div class="lib-list list-view"></div><p class="empty-note" hidden>لا توجد عناصر في المهملات</p></main>
  </section>`);
  let docs = [];
  async function load() {
    docs = (await listDocs({ deleted: true })).sort((a, b) => b.deletedAt - a.deletedAt);
    $(".tr-title", el).textContent = `المهملات (${docs.length})`;
    $('[data-a="empty"]', el).hidden = !docs.length;
    urls.forEach(URL.revokeObjectURL); urls.length = 0;
    const list = $(".lib-list", el); list.innerHTML = "";
    for (const d of docs) {
      let thumb = `<div class="ph">📄</div>`;
      if (d.cover) { const u = URL.createObjectURL(d.cover.thumb); urls.push(u); thumb = `<img src="${u}" alt="">`; }
      const left = settings().trashAutoDelete ? ` · يُحذف بعد ${Math.max(0, 30 - Math.floor((Date.now() - d.deletedAt) / 86400000))} يوم` : "";
      list.appendChild(h(`<div class="doc-row"><div class="row-img">${thumb}</div>
        <div class="meta"><div class="t">${esc(d.title)}</div><div class="s">${plural(d.pageCount)} · ${fmtSize(d.size)}</div><div class="s">${fmtDate(d.deletedAt)}${left}</div></div>
        <div class="row-actions"><button class="btn ghost small" data-restore="${d.id}">استعادة</button><button class="btn ghost small danger-text" data-purge="${d.id}">حذف نهائي</button></div></div>`));
    }
    $(".empty-note", el).hidden = docs.length > 0;
  }
  el.addEventListener("click", async (e) => {
    const r = e.target.closest("[data-restore]")?.dataset.restore;
    if (r) { await restoreDoc(r); toast("تمت استعادة المستند"); load(); return; }
    const p = e.target.closest("[data-purge]")?.dataset.purge;
    if (p) { if (await confirmDlg("حذف نهائي؟", "لا يمكن استرجاع المستند بعد حذفه نهائياً.")) { await purgeDoc(p); load(); } return; }
    const a = e.target.closest("[data-a]")?.dataset.a;
    if (a === "back") back();
    if (a === "empty" && (await dialog({ title: "إفراغ المهملات؟", body: `<p>سيتم حذف ${docs.length} مستند نهائياً ولا يمكن استرجاعها.</p>`, buttons: [{ label: "إلغاء", value: false }, { label: "حذف الكل", value: true, danger: true }] }))) {
      busy(true); for (const d of docs) await purgeDoc(d.id); busy(false); load();
    }
  });
  push({ el, onShow: load, onClose: () => urls.forEach(URL.revokeObjectURL) });
}

/* ================= الإعدادات ================= */
export function openSettings() {
  const el = h(`<section><header class="topbar"><button class="icon-btn" data-a="back" aria-label="رجوع">→</button><h1>الإعدادات</h1><span class="spacer"></span></header><main class="settings-list"></main></section>`);
  const main = $(".settings-list", el);
  const lbl = (opt, k) => { const v = OPTIONS[opt][k]; return Array.isArray(v) ? v[0] : v; };

  function row(title, value, onClick, enabled = true) {
    const b = h(`<button class="set-row"${enabled ? "" : " disabled"}><span class="st">${esc(title)}</span><span class="sv">${esc(value)}</span></button>`);
    b.onclick = onClick; return b;
  }
  function sw(title, key, enabled = true, onChange) {
    const b = h(`<label class="set-row sw-row${enabled ? "" : " disabled"}"><span class="st">${esc(title)}</span><input type="checkbox" class="switch" ${settings()[key] ? "checked" : ""} ${enabled ? "" : "disabled"}></label>`);
    $("input", b).onchange = (e) => { setSetting(key, e.target.checked); onChange && onChange(e.target.checked); render(); };
    return b;
  }
  function choice(title, key, opt, fmt = (k) => lbl(opt, k)) {
    const keys = Object.keys(OPTIONS[opt]);
    return row(title, fmt(settings()[key]), async () => {
      const i = await choiceDlg(title, keys.map(fmt), keys.indexOf(settings()[key]));
      if (i !== null && i !== undefined) { setSetting(key, keys[i]); render(); }
    });
  }
  function text(title, key, hint, empty, placeholder) {
    return row(title, settings()[key] || empty, async () => {
      const v = await promptDlg(title, settings()[key], hint, { placeholder });
      if (v !== null && v !== undefined) { setSetting(key, v.trim()); render(); }
    });
  }
  const cat = (t) => h(`<div class="set-cat">${esc(t)}</div>`);

  async function render() {
    const s = settings();
    main.innerHTML = "";
    main.append(
      cat("التصميم"),
      choice("اختيار مظهر", "themeMode", "themeMode"),
      (() => { const b = h(`<button class="set-row"><span class="st">لون التمييز</span><span class="dot" style="background:${s.accentColor}"></span></button>`); b.onclick = accentDlg; return b; })(),

      cat("تصوير"),
      sw("استخدام كاميرا مخصصة (دعم المسح المجمع)", "useInAppCamera"),
      (() => { const r = choice("محرك الكاميرا", "cameraEngine", "cameraEngine"); if (!s.useInAppCamera) r.disabled = true; return r; })(),
      sw("صوت المصراع", "shutterSound", s.useInAppCamera && s.cameraEngine === "CAMERA_APP"),
      choice("منتقي الصور للمسح الضوئي", "imagePicker", "imagePicker"),
      choice("دقة الصورة", "imageQuality", "imageQuality", (k) => `${OPTIONS.imageQuality[k][0]} (${OPTIONS.imageQuality[k][1]} بكسل)`),
      sw("حفظ الصور الممسوحة ضوئيا في معرض الصور تلقائياً", "autoSaveToGallery"),
      (() => { const r = choice("تنسيق اسم الملف للحفظ التلقائي", "galleryFileName", "galleryFileName"); if (!s.autoSaveToGallery) r.disabled = true; return r; })(),

      cat("PDF"),
      text("اسم المستند الافتراضي", "documentNameTemplate", "{n} رقم المستند · {date} التاريخ · {time} الوقت", "مستند {n}"),
      choice("حجم الصفحة", "pdfPageSize", "pdfPageSize"),
      choice("الدقة", "pdfResolution", "pdfResolution"),
      choice("اتجاه الصفحة", "pdfOrientation", "pdfOrientation"),
      choice("مقياس الصورة", "pdfContentMode", "pdfContentMode"),
      sw("الاحتفاظ بالملف الأصلي عند التعديل", "keepOriginalOnEdit"),
      h(`<p class="set-note">${settings().keepOriginalOnEdit ? "عند تعديل أي مستند (توقيع، نص، قص، حذف أو إضافة صفحات، ترتيب) يُحفظ التعديل في ملف جديد ويبقى الأصل كما هو." : "التعديلات تُحفظ على المستند نفسه مباشرة."}</p>`),

      cat("البريد الافتراضي"),
      text("إلى", "emailTo", "", "غير محدد", "name@example.com"),
      text("الموضوع", "emailSubject", "اتركه فارغاً لاستخدام اسم المستند", "اسم المستند"),

      cat("متحسس النص"),
      choice("اللغة", "ocrLanguage", "ocrLanguage"),

      cat("الترجمة"),
      await translationRow(),
      h(`<p class="set-note">يلزم الإنترنت للتنزيل فقط. الترجمة نفسها تعمل على الجهاز ولا تُرسل مستنداتك إلى أي جهة.</p>`),

      cat("مكان الحفظ"),
      await folderRow(),

      cat("المهملات"),
      sw("حذف المهملات تلقائياً بعد 30 يوماً", "trashAutoDelete"),

      h(`<p class="set-note">لا توجد إعلانات، لا تحليلات خارجية، ولا نسخة احترافية مدفوعة — كل الميزات متاحة بالكامل. كل البيانات محفوظة على جهازك فقط.</p>`),
    );
  }

  async function accentDlg() {
    await dialog({
      title: "لون التمييز",
      body: `<div class="accent-grid">${ACCENTS.map((c) => `<button class="accent${c === settings().accentColor ? " on" : ""}" data-c="${c}" style="background:${c}"></button>`).join("")}</div>`,
      buttons: [{ label: "إغلاق", value: true }],
      onMount: (b, done) => $$("[data-c]", b).forEach((x) => (x.onclick = () => { setSetting("accentColor", x.dataset.c); applyTheme(); render(); done(true); })),
    });
  }

  async function translationRow() {
    const box = h(`<div class="set-row tr-row"><div><span class="st">دعم اللغة العربية للترجمة</span><span class="sv">جارٍ الفحص…</span><div class="progress" hidden><div></div></div></div><button class="btn ghost small" hidden></button></div>`);
    const sv = $(".sv", box), btn = $("button", box);
    const st = await modelState();
    if (st.state === "READY") { sv.textContent = st.engine === "browser" ? "مدمج في المتصفح — يعمل بدون إنترنت" : "منزَّل — يعمل بدون إنترنت"; if (st.engine !== "browser") { btn.hidden = false; btn.textContent = "حذف"; } }
    else { sv.textContent = st.engine === "browser" ? "غير منزَّل (من مترجم المتصفح)" : "غير منزَّل (نحو 75 ميجابايت)"; btn.hidden = false; btn.textContent = "تنزيل"; }
    btn.onclick = async () => {
      if (btn.textContent === "حذف") {
        if (await confirmDlg("حذف دعم الترجمة؟", "سيُحذف نموذج الترجمة العربية من الجهاز لتوفير المساحة، ويمكنك تنزيله مرة أخرى لاحقاً.")) { await deleteModel(); render(); }
        return;
      }
      btn.hidden = true; sv.textContent = "جارٍ التنزيل…"; $(".progress", box).hidden = false;
      try {
        await ensureTranslator((v) => { $(".progress div", box).style.width = Math.round(v * 100) + "%"; sv.textContent = `جارٍ التنزيل… ${Math.round(v * 100)}%`; });
        toast("تم تنزيل دعم الترجمة"); render();
      } catch (e) {
        console.error(e); sv.textContent = navigator.onLine ? "تعذّر التنزيل" : "لا يوجد اتصال بالإنترنت"; btn.hidden = false; btn.textContent = "إعادة المحاولة";
      }
    };
    return box;
  }

  async function folderRow() {
    await Folder.load();
    const b = h(`<button class="set-row"><span class="st">مجلد التخزين على الجهاز</span><span class="sv">${Folder.name ? "📁 " + esc(Folder.name) : "مجلد التنزيلات"}${Folder.supported ? "" : " — متصفحك لا يسمح باختيار مجلد"}</span></button>`);
    if (!Folder.supported) b.disabled = true;
    b.onclick = async () => { try { await Folder.pick(); toast("سيتم حفظ الملفات في هذا المجلد"); render(); } catch (e) { if (e.name !== "AbortError") toast("لم يسمح المتصفح باختيار هذا المجلد"); } };
    return b;
  }

  el.addEventListener("click", (e) => { if (e.target.closest('[data-a="back"]')) back(); });
  push({ el, onShow: render, onClose: applyTheme });
}

/* ================= النسخ الاحتياطي / الاستعادة ================= */
export function openBackup() {
  const el = h(`<section>
    <header class="topbar"><button class="icon-btn" data-a="back" aria-label="رجوع">→</button><h1>النسخ الاحتياطي / الاستعادة</h1><span class="spacer"></span></header>
    <main class="form-page">
      <p class="lead">نسخ احتياطي محلي بالكامل — لا يوجد خادم سحابي خارجي. يتم حفظ المستندات والمجلدات والتواقيع والإعدادات في ملف واحد تختار مكانه بنفسك.</p>
      <div class="stats"></div>
      <button class="btn primary big wide" data-a="make">⬇️ إنشاء نسخة احتياطية الآن</button>
      <button class="btn ghost big wide" data-a="restore">⬆️ استعادة من نسخة احتياطية</button>
      <p class="hint-text">البيانات محفوظة داخل هذا المتصفح. انقل ملف النسخة الاحتياطية لأي جهاز آخر واستعده هناك.</p>
    </main></section>`);
  async function render() {
    const s = await stats();
    $(".stats", el).innerHTML = `<div><b>${s.docs}</b><span>مستند</span></div><div><b>${s.pages}</b><span>صفحة</span></div><div><b>${s.signatures}</b><span>توقيع</span></div><div><b>${fmtSize(s.bytes)}</b><span>الحجم</span></div>`;
  }
  el.addEventListener("click", async (e) => {
    const a = e.target.closest("[data-a]")?.dataset.a;
    if (a === "back") back();
    else if (a === "make") {
      const useFolder = await Folder.ready();
      busy(true, "جارٍ إنشاء النسخة…");
      try {
        const blob = await makeBackup();
        const d = new Date(), z = (v) => String(v).padStart(2, "0");
        const name = `TScanner_backup_${d.getFullYear()}${z(d.getMonth() + 1)}${z(d.getDate())}_${z(d.getHours())}${z(d.getMinutes())}.json`;
        if (useFolder) { await Folder.write(name, blob, true); toast(`تم الحفظ في ${Folder.name} ✓`, 3000); }
        else { downloadBlob(blob, name); toast("تم إنشاء النسخة الاحتياطية ✓"); }
      } catch (err) { console.error(err); toast("تعذّر إنشاء النسخة"); }
      finally { busy(false); }
    } else if (a === "restore") {
      const files = await pickFiles({ accept: ".json,application/json" });
      if (!files.length) return;
      if (!(await confirmDlg("استعادة نسخة احتياطية؟", "سيتم استبدال جميع المستندات والتواقيع الحالية بما في النسخة، ولا يمكن التراجع.", "استعادة"))) return;
      busy(true, "جارٍ الاستعادة…");
      try {
        const n = await restoreBackup(files[0]);
        busy(false);
        await dialog({ title: "اكتملت الاستعادة", body: `<p>تمت استعادة ${n} مستند.</p>`, buttons: [{ label: "حسناً", value: true, primary: true }] });
        location.reload();
      } catch (err) { console.error(err); busy(false); toast("الملف غير صالح أو تالف"); }
    }
  });
  push({ el, onShow: render });
}

/* ================= التعليمات ================= */
const HELP = [
  ["مسح مستند جديد", "اضغط زر الكاميرا في الأسفل، وجّه الكاميرا نحو الورقة، وسيتم اكتشاف الحواف وتصحيح المنظور تلقائياً. في وضع «مجمّع» يمكنك تصوير عدة صفحات متتالية."],
  ["تحويل الصور إلى PDF", "بعد المسح يُنشأ المستند تلقائياً؛ اضغط «إرسال» في شاشة المستند لمشاركة الملف أو حفظه (في المعرض أو مجلد في الذاكرة) أو طباعته."],
  ["استيراد مستند موجود", "من القائمة الرئيسية اختر ⋮ ثم «استيراد PDF» أو «استيراد الصور» لإضافة ملفات من جهازك."],
  ["التوقيع والكتابة", "من شاشة المستند اضغط ✍️ لإضافة توقيع محفوظ أو رسم توقيع جديد، أو استخدم القلم للكتابة على الصفحة."],
  ["متحسس النص والترجمة", "اضغط «متحسس النص» لاستخراج النص العربي والإنجليزي من الصفحة ونسخه، و«ترجمة» لترجمة الصفحات الإنجليزية إلى العربية."],
  ["النسخ الاحتياطي", "من القائمة الجانبية اختر «النسخ الاحتياطي/ الاستعادة» لحفظ جميع مستنداتك في ملف واحد على جهازك."],
  ["استعادة مستند من المهملات", "المستندات المحذوفة تبقى في «المهملات» لمدة 30 يوماً قبل حذفها نهائياً؛ يمكنك استعادتها من هناك."],
  ["العمل بدون إنترنت", "بعد فتح الموقع أول مرة يعمل بالكامل بدون إنترنت. لتثبيته كتطبيق اختر «إضافة إلى الشاشة الرئيسية» من قائمة المتصفح."],
];
export function openHelp() {
  const el = h(`<section><header class="topbar"><button class="icon-btn" data-a="back" aria-label="رجوع">→</button><h1>تعليمات</h1><span class="spacer"></span></header>
    <main class="form-page">${HELP.map(([t, d]) => `<div class="help-item"><h3>${esc(t)}</h3><p>${esc(d)}</p></div>`).join("")}</main></section>`);
  el.addEventListener("click", (e) => { if (e.target.closest('[data-a="back"]')) back(); });
  push({ el });
}

/* ================= دعم البرنامج ================= */
export function supportDialog() {
  dialog({
    title: "دعم البرنامج",
    body: `<div class="center"><p>حقوق البرنامج محفوظة ©</p><p><b>Thamer Al Ameer</b></p><p><a class="accent-link" href="mailto:t101010f@gmail.com">t101010f@gmail.com</a></p></div>`,
    buttons: [{ label: "حسناً", value: true, primary: true }],
  });
}
