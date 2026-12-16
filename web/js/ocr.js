// متحسس النص (Tesseract) والترجمة من الإنجليزية إلى العربية — تعمل على الجهاز
import { settings, OPTIONS } from "./settings.js";
import { Imaging } from "./imaging.js";

let tessLoaded = null;
const workers = new Map();

function loadTesseract() {
  if (!tessLoaded) tessLoaded = new Promise((res, rej) => {
    const s = document.createElement("script");
    s.src = "vendor/tesseract/tesseract.min.js";
    s.onload = () => res(window.Tesseract); s.onerror = rej;
    document.head.appendChild(s);
  });
  return tessLoaded;
}

async function worker(langs) {
  if (!workers.has(langs)) {
    workers.set(langs, (async () => {
      const T = await loadTesseract();
      const base = new URL(".", location.href).href;
      return T.createWorker(langs, 1, {
        workerPath: base + "vendor/tesseract/worker.min.js",
        corePath: base + "vendor/tesseract/",
        langPath: base + "tessdata",
        gzip: false,
        workerBlobURL: false,
        cacheMethod: "none",
      });
    })());
  }
  return workers.get(langs);
}

/** يستخرج النص من صورة صفحة */
export async function recognize(blob, langs = OPTIONS.ocrLanguage[settings().ocrLanguage][1]) {
  const w = await worker(langs);
  const c = Imaging.scaleToMax(await Imaging.blobToCanvas(blob), 2600);
  const { data } = await w.recognize(c);
  return (data.text || "").trim();
}

/** فقرات النص الإنجليزي مع أماكنها (للترجمة فوق الصورة) */
async function paragraphs(canvas) {
  const w = await worker("eng");
  const { data } = await w.recognize(canvas, {}, { blocks: true, text: true });
  const out = [];
  for (const b of data.blocks || []) for (const p of b.paragraphs || []) {
    const text = p.lines.map((l) => l.text.trim()).join(" ").replace(/\s+/g, " ").trim();
    if ((text.match(/[A-Za-z]/g) || []).length >= 2) out.push({ text, bbox: p.bbox, lines: p.lines.length });
  }
  return out;
}

/* ---------- محرك الترجمة ---------- */
// 1) مترجم المتصفح المدمج (Chrome) إن وُجد  2) نموذج opus-mt يُنزَّل مرة واحدة ويعمل بدون إنترنت بعدها
const TF_URL = "https://cdn.jsdelivr.net/npm/@huggingface/transformers@3.0.2";
const TF_MODEL = "Xenova/opus-mt-en-ar";
let translatorP = null;

export async function modelState() {
  if ("Translator" in self) {
    try {
      const a = await self.Translator.availability({ sourceLanguage: "en", targetLanguage: "ar" });
      if (a === "available") return { state: "READY", engine: "browser" };
      if (a === "downloadable" || a === "downloading") return { state: "MISSING", engine: "browser" };
    } catch (_) {}
  }
  try {
    if (!("caches" in self)) return { state: "MISSING", engine: "model" };
    const c = await caches.open("transformers-cache");
    const keys = await c.keys();
    return { state: keys.some((k) => k.url.includes("opus-mt-en-ar")) ? "READY" : "MISSING", engine: "model" };
  } catch (_) { return { state: "MISSING", engine: "model" }; }
}

/** يجهز المترجم (وينزّل النموذج إن لزم). onProgress(0..1) */
export async function ensureTranslator(onProgress) {
  if (translatorP) return translatorP;
  translatorP = (async () => {
    if ("Translator" in self) {
      try {
        const a = await self.Translator.availability({ sourceLanguage: "en", targetLanguage: "ar" });
        if (a !== "unavailable") {
          const t = await self.Translator.create({
            sourceLanguage: "en", targetLanguage: "ar",
            monitor(m) { m.addEventListener("downloadprogress", (e) => onProgress && onProgress(e.loaded)); },
          });
          return (text) => t.translate(text);
        }
      } catch (_) {}
    }
    const tf = await import(TF_URL);
    tf.env.allowLocalModels = false;
    const files = {};
    const pipe = await tf.pipeline("translation", TF_MODEL, {
      dtype: "q8",
      progress_callback: (p) => {
        if (p.status === "progress" && p.total) {
          files[p.file] = [p.loaded, p.total];
          const v = Object.values(files); const l = v.reduce((a, x) => a + x[0], 0), t = v.reduce((a, x) => a + x[1], 0);
          onProgress && onProgress(t ? l / t : 0);
        }
      },
    });
    return async (text) => (await pipe(text, { max_new_tokens: 400 }))[0].translation_text;
  })();
  try { return await translatorP; } catch (e) { translatorP = null; throw e; }
}

export async function deleteModel() {
  translatorP = null;
  if ("caches" in self) await caches.delete("transformers-cache");
}

/** يترجم صفحة: يكتب العربية فوق أماكن النص الإنجليزي. يعيد null إن لم يجد نصاً إنجليزياً */
export async function translatePage(blob, translate) {
  const canvas = await Imaging.blobToCanvas(blob);
  const work = Imaging.scaleToMax(canvas, 2600);
  const k = canvas.width / work.width;
  const paras = await paragraphs(work);
  if (!paras.length) return null;
  const ctx = canvas.getContext("2d");
  await document.fonts.load("20px Cairo").catch(() => {});
  for (const p of paras) {
    let ar;
    try { ar = (await translate(p.text)).trim(); } catch (_) { continue; }
    if (!ar) continue;
    const x0 = p.bbox.x0 * k, y0 = p.bbox.y0 * k, x1 = p.bbox.x1 * k, y1 = p.bbox.y1 * k;
    const bw = x1 - x0, bh = y1 - y0;
    // لون الخلفية من حواف المربع
    const pad = 4 * k;
    const bg = sampleBorder(ctx, x0 - pad, y0 - pad, bw + 2 * pad, bh + 2 * pad, canvas);
    ctx.fillStyle = `rgb(${bg.join(",")})`;
    ctx.fillRect(x0 - pad, y0 - pad, bw + 2 * pad, bh + 2 * pad);
    const lum = bg[0] * 0.3 + bg[1] * 0.59 + bg[2] * 0.11;
    ctx.fillStyle = lum > 128 ? "#111" : "#fff";
    drawFitted(ctx, ar, x0, y0, bw, bh, (bh / Math.max(1, p.lines)) * 0.8);
  }
  return canvas;
}

function sampleBorder(ctx, x, y, w, h, canvas) {
  x = Math.max(0, Math.floor(x)); y = Math.max(0, Math.floor(y));
  w = Math.max(2, Math.min(canvas.width - x, Math.floor(w))); h = Math.max(2, Math.min(canvas.height - y, Math.floor(h)));
  const d = ctx.getImageData(x, y, w, h).data, rs = [], gs = [], bs = [];
  const add = (i) => { rs.push(d[i]); gs.push(d[i + 1]); bs.push(d[i + 2]); };
  for (let i = 0; i < w; i += 2) { add(i * 4); add(((h - 1) * w + i) * 4); }
  for (let j = 0; j < h; j += 2) { add(j * w * 4); add((j * w + w - 1) * 4); }
  const med = (a) => a.sort((p, q) => p - q)[a.length >> 1];
  return [med(rs), med(gs), med(bs)];
}

function drawFitted(ctx, text, x, y, w, h, startSize) {
  ctx.direction = "rtl"; ctx.textAlign = "right"; ctx.textBaseline = "top";
  let size = Math.max(10, Math.min(startSize, h));
  let lines = [];
  for (; size >= 8; size *= 0.92) {
    ctx.font = `${size}px Cairo, sans-serif`;
    lines = wrap(ctx, text, w);
    if (lines.length * size * 1.35 <= h * 1.05) break;
  }
  lines.forEach((ln, i) => ctx.fillText(ln, x + w, y + i * size * 1.35));
}

function wrap(ctx, text, maxW) {
  const words = text.split(/\s+/), lines = [];
  let cur = "";
  for (const wd of words) {
    const t = cur ? cur + " " + wd : wd;
    if (ctx.measureText(t).width > maxW && cur) { lines.push(cur); cur = wd; } else cur = t;
  }
  if (cur) lines.push(cur);
  return lines;
}
