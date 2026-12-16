#!/usr/bin/env python3
"""يولّد web/sw.js بقائمة كل ملفات الموقع ليعمل بالكامل بدون إنترنت. يُشغَّل تلقائياً عند النشر."""
import hashlib, json, os, pathlib

WEB = pathlib.Path(__file__).resolve().parent.parent / "web"
SKIP = {"sw.js", "README.md", ".nojekyll"}

files, h = [], hashlib.sha1()
for p in sorted(WEB.rglob("*")):
    rel = p.relative_to(WEB).as_posix()
    if p.is_file() and rel not in SKIP:
        files.append(rel)
        h.update(rel.encode()); h.update(p.read_bytes())
ver = h.hexdigest()[:10]

sw = """/* يحفظ كل ملفات الموقع في المتصفح ليعمل بالكامل بدون إنترنت (مولَّد تلقائياً بواسطة scripts/gen_sw.py) */
const CACHE = "tscanner-%s";
const FILES = ["./", %s];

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
  // ملفات الموقع: من المخزن أولاً (سريع وبدون إنترنت)، مع تحديثها في الخلفية
  e.respondWith(caches.open(CACHE).then(async (c) => {
    const hit = await c.match(req, { ignoreSearch: true });
    const net = fetch(req).then((res) => { if (res.ok) c.put(req, res.clone()); return res; }).catch(() => null);
    return hit || (await net) || (await c.match("index.html"));
  }));
});
""" % (ver, ", ".join(json.dumps(f) for f in files))
(WEB / "sw.js").write_text(sw, encoding="utf-8")
print(f"sw.js: {len(files)} files, version {ver}")
