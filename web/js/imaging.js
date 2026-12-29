// معالجة الصور: كشف الحواف، تصحيح المنظور، الفلاتر — داخل المتصفح بدون إنترنت، والثقيل منها في الخلفية
import * as P from "./pixels.js";

export const Imaging = (() => {
  let MAX_SIDE = 3508;
  function setMaxSide(v) { MAX_SIDE = v; }

  function makeCanvas(w, h) {
    const c = document.createElement("canvas");
    c.width = Math.max(1, Math.round(w));
    c.height = Math.max(1, Math.round(h));
    return c;
  }

  /** يحمّل ملف صورة ويعيده Canvas بحجم معقول (مع احترام اتجاه الصورة من الكاميرا) */
  async function loadFile(blob) {
    let src;
    try {
      src = await createImageBitmap(blob, { imageOrientation: "from-image" });
    } catch (_) {
      src = await new Promise((res, rej) => {
        const img = new Image();
        img.onload = () => res(img);
        img.onerror = rej;
        img.src = URL.createObjectURL(blob);
      });
    }
    const w = src.width, h = src.height;
    const s = Math.min(1, MAX_SIDE / Math.max(w, h));
    const c = makeCanvas(w * s, h * s);
    const ctx = c.getContext("2d");
    ctx.imageSmoothingQuality = "high";
    ctx.drawImage(src, 0, 0, c.width, c.height);
    if (src.close) src.close();
    return c;
  }

  /** يكشف حواف الورقة تلقائياً (على نسخة مصغرة، سريع). يعيد 4 نقاط [TL, TR, BR, BL] بإحداثيات الصورة */
  function detectQuad(canvas) {
    const W = canvas.width, H = canvas.height;
    const s = 320 / Math.max(W, H);
    const w = Math.max(1, Math.round(W * s)), h = Math.max(1, Math.round(H * s));
    const c = makeCanvas(w, h);
    const ctx = c.getContext("2d", { willReadFrequently: true });
    ctx.drawImage(canvas, 0, 0, w, h);
    return P.detectQuadPixels(ctx.getImageData(0, 0, w, h).data, w, h, W, H);
  }

  function defaultQuad(canvas, inset = 0.06) {
    const W = canvas.width, H = canvas.height, dx = W * inset, dy = H * inset;
    return [{ x: dx, y: dy }, { x: W - dx, y: dy }, { x: W - dx, y: H - dy }, { x: dx, y: H - dy }];
  }
  function fullQuad(canvas) { return defaultQuad(canvas, 0); }

  /* ---------- النسخ المتزامنة (تعمل في الصفحة نفسها؛ احتياطية) ---------- */
  function warp(canvas, quad) {
    const W = canvas.width, H = canvas.height;
    const src = canvas.getContext("2d", { willReadFrequently: true }).getImageData(0, 0, W, H).data;
    const [ow, oh] = P.warpSize(quad, MAX_SIDE);
    const out = makeCanvas(ow, oh);
    out.getContext("2d").putImageData(new ImageData(P.warpPixels(src, W, H, quad, ow, oh), ow, oh), 0, 0);
    return out;
  }

  function applyFilter(canvas, mode, colored = true, brightness = 0, contrast = 1) {
    const w = canvas.width, h = canvas.height;
    const out = makeCanvas(w, h);
    const octx = out.getContext("2d", { willReadFrequently: true });
    octx.drawImage(canvas, 0, 0);
    if (P.filterIsNoop(mode, colored, brightness, contrast)) return out;
    const img = octx.getImageData(0, 0, w, h);
    P.filterPixels(img.data, w, h, mode, colored, brightness, contrast);
    octx.putImageData(img, 0, 0);
    return out;
  }

  function extractSignature(canvas) {
    const w = canvas.width, h = canvas.height;
    const ctx = canvas.getContext("2d", { willReadFrequently: true });
    const img = ctx.getImageData(0, 0, w, h);
    const box = P.signaturePixels(img.data, w, h);
    ctx.putImageData(img, 0, 0);
    if (!box) return canvas;
    const out = makeCanvas(box.w, box.h);
    out.getContext("2d").drawImage(canvas, box.x, box.y, box.w, box.h, 0, 0, box.w, box.h);
    return out;
  }

  /* ---------- المعالجة في الخلفية (Web Worker) حتى لا تتجمد الواجهة ---------- */
  let worker = null, workerOk = typeof Worker !== "undefined" && typeof OffscreenCanvas !== "undefined" && typeof createImageBitmap !== "undefined";
  let nextId = 1;
  const pending = new Map();
  function getWorker() {
    if (!workerOk) return null;
    if (worker) return worker;
    try {
      worker = new Worker(new URL("./imgworker.js", import.meta.url), { type: "module" });
      worker.onmessage = (e) => {
        const p = pending.get(e.data.id); if (!p) return;
        pending.delete(e.data.id);
        e.data.error ? p.reject(new Error(e.data.error)) : p.resolve(e.data.bmp);
      };
      worker.onerror = (e) => {
        // تعذّر تشغيل العامل (متصفح قديم): نعود للمعالجة داخل الصفحة
        e.preventDefault?.(); workerOk = false; worker = null;
        for (const p of pending.values()) p.reject(new Error("worker failed"));
        pending.clear();
      };
    } catch (_) { workerOk = false; worker = null; }
    return worker;
  }
  async function runInWorker(op, canvas, args) {
    const w = getWorker(); if (!w) throw new Error("no worker");
    const bmp = await createImageBitmap(canvas);
    const out = await new Promise((resolve, reject) => {
      const id = nextId++;
      pending.set(id, { resolve, reject });
      w.postMessage({ id, op, bmp, args }, [bmp]);
    });
    const c = makeCanvas(out.width, out.height);
    c.getContext("2d").drawImage(out, 0, 0);
    out.close();
    return c;
  }
  async function viaWorker(op, canvas, args, fallback) {
    if (workerOk) { try { return await runInWorker(op, canvas, args); } catch (e) { console.warn("worker fallback:", e.message); } }
    await new Promise((r) => setTimeout(r, 0)); // لتظهر رسالة الانتظار قبل المعالجة
    return fallback();
  }

  const warpAsync = (canvas, quad) => viaWorker("warp", canvas, { quad: quad.map((p) => ({ x: p.x, y: p.y })), maxSide: MAX_SIDE }, () => warp(canvas, quad));
  const applyFilterAsync = (canvas, mode, colored = true, brightness = 0, contrast = 1) =>
    P.filterIsNoop(mode, colored, brightness, contrast) ? Promise.resolve(applyFilter(canvas, mode, colored, brightness, contrast))
      : viaWorker("filter", canvas, { mode, colored, brightness, contrast }, () => applyFilter(canvas, mode, colored, brightness, contrast));
  const extractSignatureAsync = (canvas) => viaWorker("signature", canvas, {}, () => extractSignature(canvas));

  function rotate(canvas, quarterTurns) {
    const q = ((quarterTurns % 4) + 4) % 4;
    if (!q) return canvas;
    const swap = q % 2 === 1;
    const out = makeCanvas(swap ? canvas.height : canvas.width, swap ? canvas.width : canvas.height);
    const ctx = out.getContext("2d");
    ctx.translate(out.width / 2, out.height / 2);
    ctx.rotate(q * Math.PI / 2);
    ctx.drawImage(canvas, -canvas.width / 2, -canvas.height / 2);
    return out;
  }

  function toBlob(canvas, quality = 0.9, type = "image/jpeg") {
    return new Promise((res) => canvas.toBlob(res, type, quality));
  }

  /** يرسم صورة محفوظة (Blob) على Canvas */
  async function blobToCanvas(blob) {
    const bmp = await createImageBitmap(blob);
    const c = makeCanvas(bmp.width, bmp.height);
    c.getContext("2d").drawImage(bmp, 0, 0);
    if (bmp.close) bmp.close();
    return c;
  }

  function scaleToMax(canvas, max) {
    const s = Math.min(1, max / Math.max(canvas.width, canvas.height));
    if (s === 1) return canvas;
    const c = makeCanvas(canvas.width * s, canvas.height * s);
    const ctx = c.getContext("2d"); ctx.imageSmoothingQuality = "high";
    ctx.drawImage(canvas, 0, 0, c.width, c.height);
    return c;
  }

  function thumbnail(canvas, max = 360) {
    const s = Math.min(1, max / Math.max(canvas.width, canvas.height));
    const c = makeCanvas(canvas.width * s, canvas.height * s);
    const ctx = c.getContext("2d");
    ctx.imageSmoothingQuality = "high";
    ctx.drawImage(canvas, 0, 0, c.width, c.height);
    return c;
  }

  return { setMaxSide, loadFile, detectQuad, defaultQuad, fullQuad, warp, applyFilter, extractSignature, warpAsync, applyFilterAsync, extractSignatureAsync, rotate, toBlob, blobToCanvas, scaleToMax, thumbnail, makeCanvas };
})();
