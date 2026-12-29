// الإعدادات — نفس خيارات تطبيق الأندرويد
import { isEn } from "./i18n.js";
export const OPTIONS = {
  themeMode: { SYSTEM: "حسب النظام", DARK: "داكن", LIGHT: "فاتح" },
  cameraEngine: { CAMERA_APP: "كاميرا التطبيق (داخل الموقع)", SYSTEM_CAMERA: "تطبيق الكاميرا في الهاتف" },
  imagePicker: { PHOTO_PICKER: "منتقي صور النظام", FILE_MANAGER: "مدير الملفات" },
  imageQuality: { LOW: ["منخفضة", 1600], MEDIUM: ["متوسطة", 2400], HIGH: ["عالية", 3508], MAX: ["أقصى دقة", 4096] },
  galleryFileName: { DOCUMENT_NAME: "اسم المستند ورقم الصفحة", DATE_TIME: "التاريخ والوقت", PREFIX_DATE: "TScanner_التاريخ" },
  pdfPageSize: { A4: ["A4", 595, 842], LETTER: ["Letter", 612, 792], LEGAL: ["Legal", 612, 1008], A3: ["A3", 842, 1191], A5: ["A5", 420, 595], FIT_CONTENT: ["حسب حجم الصورة", 0, 0] },
  pdfResolution: { LOW: ["منخفضة (72 dpi)", 72], MEDIUM: ["متوسطة (150 dpi)", 150], HIGH: ["عالية (300 dpi)", 300] },
  pdfOrientation: { AUTO: "تلقائي", PORTRAIT: "عمودي", LANDSCAPE: "أفقي" },
  pdfContentMode: { FIT: "ملاءمة الصفحة", FILL: "ملء الصفحة", STRETCH: "تمديد" },
  ocrLanguage: { ARABIC_ENGLISH: ["العربية + English", "ara+eng"], ARABIC: ["العربية", "ara"], ENGLISH: ["English", "eng"] },
  exportFileType: { PDF: ".pdf", JPG: ".jpg" },
  exportFileSize: { LARGE: ["كبير", 1.0, 100], MEDIUM: ["متوسط", 0.8, 26], SMALL: ["صغير", 0.6, 20], SMALLEST: ["صغير جدا", 0.4, 15] },
  sortField: { MODIFIED: "تاريخ التعديل", CREATED: "تاريخ الإنشاء", NAME: "الاسم", SIZE: "الحجم" },
};

export const ACCENTS = ["#178F80", "#2196F3", "#3F51B5", "#9C27B0", "#E91E63", "#F44336", "#FF9800", "#4CAF50"];

const DEFAULTS = {
  themeMode: "DARK",
  accentColor: ACCENTS[0],
  useInAppCamera: true,
  cameraEngine: "CAMERA_APP",
  shutterSound: true,
  imagePicker: "PHOTO_PICKER",
  imageQuality: "HIGH",
  autoSaveToGallery: false,
  galleryFileName: "DOCUMENT_NAME",
  documentNameTemplate: "مستند {n}",
  pdfPageSize: "A4",
  pdfResolution: "HIGH",
  pdfOrientation: "AUTO",
  pdfContentMode: "FIT",
  emailTo: "",
  emailSubject: "",
  ocrLanguage: "ARABIC_ENGLISH",
  trashAutoDelete: true,
  keepOriginalOnEdit: true,
  gridView: false,
  sortField: "MODIFIED",
  sortAscending: false,
  exportFileType: "PDF",
  exportLocation: "FOLDER",
  exportTargetKB: 3000,
  exportFileSize: "LARGE",
  overwriteExisting: true,
  lastMode: "DOCUMENT",
  lastColored: true,
  docCounter: 0,
};

const KEY = "tscanner-settings";
let cache = null;

export function settings() {
  if (!cache) {
    let saved = {};
    try { saved = JSON.parse(localStorage.getItem(KEY) || "{}"); } catch (_) {}
    cache = { ...DEFAULTS, ...saved };
  }
  return cache;
}

const listeners = new Set();
export function onSettings(fn) { listeners.add(fn); }

export function setSetting(key, value) {
  settings()[key] = value;
  try { localStorage.setItem(KEY, JSON.stringify(cache)); } catch (_) {}
  listeners.forEach((fn) => fn(key, value));
}

export function replaceSettings(obj) {
  cache = { ...DEFAULTS, ...obj };
  try { localStorage.setItem(KEY, JSON.stringify(cache)); } catch (_) {}
  listeners.forEach((fn) => fn("*"));
}

export const usesInAppCamera = () => settings().useInAppCamera && settings().cameraEngine === "CAMERA_APP";
export const longEdge = () => OPTIONS.imageQuality[settings().imageQuality][1];

/** اسم المستند الافتراضي من القالب: {n} رقم، {date} تاريخ، {time} وقت */
export function nextDocumentName() {
  const n = settings().docCounter + 1;
  setSetting("docCounter", n);
  const d = new Date(), z = (v) => String(v).padStart(2, "0");
  const tpl = settings().documentNameTemplate || "مستند {n}";
  return (tpl === "مستند {n}" && isEn() ? "Document {n}" : tpl)
    .replace(/\{n\}/g, n)
    .replace(/\{date\}/g, `${d.getFullYear()}-${z(d.getMonth() + 1)}-${z(d.getDate())}`)
    .replace(/\{time\}/g, `${z(d.getHours())}.${z(d.getMinutes())}`);
}
