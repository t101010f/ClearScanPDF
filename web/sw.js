/* يحفظ كل ملفات الموقع في المتصفح ليعمل بالكامل بدون إنترنت (مولَّد تلقائياً بواسطة scripts/gen_sw.py) */
const CACHE = "tscanner-952907a4ff";
const FILES = ["./", "cairo.ttf", "fonts/OFL-LICENSE.txt", "fonts/amiri-arabic-400-normal.woff2", "fonts/amiri-arabic-700-normal.woff2", "fonts/amiri-latin-400-normal.woff2", "fonts/amiri-latin-700-normal.woff2", "fonts/aref-ruqaa-arabic-400-normal.woff2", "fonts/aref-ruqaa-arabic-700-normal.woff2", "fonts/aref-ruqaa-latin-400-normal.woff2", "fonts/aref-ruqaa-latin-700-normal.woff2", "fonts/fonts.css", "fonts/lalezar-arabic-400-normal.woff2", "fonts/lalezar-latin-400-normal.woff2", "fonts/markazi-text-arabic-400-normal.woff2", "fonts/markazi-text-arabic-700-normal.woff2", "fonts/markazi-text-latin-400-normal.woff2", "fonts/markazi-text-latin-700-normal.woff2", "fonts/reem-kufi-arabic-400-normal.woff2", "fonts/reem-kufi-arabic-700-normal.woff2", "fonts/reem-kufi-latin-400-normal.woff2", "fonts/reem-kufi-latin-700-normal.woff2", "fonts/tajawal-arabic-400-normal.woff2", "fonts/tajawal-arabic-700-normal.woff2", "fonts/tajawal-latin-400-normal.woff2", "fonts/tajawal-latin-700-normal.woff2", "icons/icon-192.png", "icons/icon-512.png", "index.html", "js/actions.js", "js/app.js", "js/db.js", "js/export.js", "js/i18n-en.js", "js/i18n.js", "js/imaging.js", "js/imgworker.js", "js/ocr.js", "js/pixels.js", "js/screens/annotate.js", "js/screens/capture.js", "js/screens/exportscreen.js", "js/screens/library.js", "js/screens/misc.js", "js/screens/reorder.js", "js/screens/textbar.js", "js/screens/viewer.js", "js/settings.js", "js/store.js", "js/theme.js", "js/ui.js", "js/zoom.js", "manifest.webmanifest", "style.css", "tessdata/ara.traineddata", "tessdata/eng.traineddata", "vendor/jspdf.umd.min.js", "vendor/pdfjs/pdf.min.js", "vendor/pdfjs/pdf.worker.min.js", "vendor/tesseract/tesseract-core-lstm.wasm.js", "vendor/tesseract/tesseract-core-simd-lstm.wasm.js", "vendor/tesseract/tesseract.min.js", "vendor/tesseract/worker.min.js"];

self.addEventListener("install", (e) => {
  e.waitUntil(caches.open(CACHE).then((c) => c.addAll(FILES)).then(() => self.skipWaiting()));
});

self.addEventListener("activate", (e) => {
  e.waitUntil(
    caches.keys().then((keys) => Promise.all(keys.filter((k) => k.startsWith("tscanner-") && k !== CACHE && k !== "tscanner-cdn").map((k) => caches.delete(k))))
      .then(() => self.clients.claim())
  );
});

self.addEventListener("fetch", (e) => {
  const req = e.request;
  if (req.method !== "GET") return;
  const url = new URL(req.url);
  // مكتبة الترجمة من CDN: تُحفظ بعد أول تنزيل لتعمل بدون إنترنت
  if (url.hostname === "cdn.jsdelivr.net") {
    e.respondWith(caches.open("tscanner-cdn").then(async (c) => {
      const hit = await c.match(req);
      if (hit) return hit;
      const res = await fetch(req);
      if (res.ok) c.put(req, res.clone());
      return res;
    }));
    return;
  }
  if (url.origin !== location.origin) return;
  // ملفات الموقع: من الإنترنت أولاً لأخذ آخر تحديث، ومن المخزن عند انقطاع الإنترنت أو بطء الشبكة
  e.respondWith(caches.open(CACHE).then(async (c) => {
    const net = fetch(req, { cache: "no-cache" }).then((res) => { if (res.ok) c.put(req, res.clone()); return res; });
    const timeout = new Promise((r) => setTimeout(r, 4000));
    try {
      const res = await Promise.race([net, timeout]);
      if (res) return res;
    } catch (_) {}
    const hit = await c.match(req, { ignoreSearch: true });
    if (hit) return hit;
    try { return await net; } catch (_) { return (await c.match("index.html")) || Response.error(); }
  }));
});
