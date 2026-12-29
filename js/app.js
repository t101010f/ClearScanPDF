// T Scanner — نسخة الويب: نقطة البداية
import { initI18n } from "./i18n.js";
import { applyTheme } from "./theme.js";
import { purgeOldTrash } from "./store.js";
import { Folder } from "./export.js";
import { openLibrary } from "./screens/library.js";
import { toast } from "./ui.js";

initI18n();
applyTheme();
Folder.load().catch(() => {});
purgeOldTrash().catch(() => {});
openLibrary();

if ("serviceWorker" in navigator && location.protocol !== "file:") {
  // عند نزول تحديث جديد: يُعاد تحميل الصفحة تلقائياً لتظهر الميزات الجديدة
  const hadController = !!navigator.serviceWorker.controller;
  let reloaded = false;
  navigator.serviceWorker.addEventListener("controllerchange", () => {
    if (!hadController || reloaded) return;
    reloaded = true; location.reload();
  });
  navigator.serviceWorker.register("sw.js", { updateViaCache: "none" }).then((reg) => {
    reg.update().catch(() => {});
    document.addEventListener("visibilitychange", () => { if (document.visibilityState === "visible") reg.update().catch(() => {}); });
  }).catch((e) => console.warn("SW", e));
}
if (navigator.storage && navigator.storage.persist) navigator.storage.persist().catch(() => {});

const badge = () => document.documentElement.classList.toggle("offline", !navigator.onLine);
addEventListener("online", () => { badge(); });
addEventListener("offline", () => { badge(); toast("أنت الآن بدون إنترنت — الموقع يعمل بشكل طبيعي"); });
badge();

// تنظيف: حذف نموذج الترجمة القديم إن كان منزَّلاً (أُزيلت الميزة)
if ("caches" in self) caches.delete("transformers-cache").catch(() => {});
