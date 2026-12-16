// T Scanner — نسخة الويب: نقطة البداية
import { applyTheme } from "./theme.js";
import { purgeOldTrash } from "./store.js";
import { Folder } from "./export.js";
import { openLibrary } from "./screens/library.js";
import { toast } from "./ui.js";

applyTheme();
Folder.load().catch(() => {});
purgeOldTrash().catch(() => {});
openLibrary();

if ("serviceWorker" in navigator && location.protocol !== "file:") {
  navigator.serviceWorker.register("sw.js").catch((e) => console.warn("SW", e));
}
if (navigator.storage && navigator.storage.persist) navigator.storage.persist().catch(() => {});

const badge = () => document.documentElement.classList.toggle("offline", !navigator.onLine);
addEventListener("online", () => { badge(); });
addEventListener("offline", () => { badge(); toast("أنت الآن بدون إنترنت — الموقع يعمل بشكل طبيعي"); });
badge();
