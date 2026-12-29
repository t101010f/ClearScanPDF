// متحسس النص (Tesseract) — يعمل على الجهاز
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

