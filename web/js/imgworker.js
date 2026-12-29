// عامل الخلفية: يعالج الصور بعيداً عن الواجهة حتى لا تتجمد الشاشة
import { warpSize, warpPixels, filterPixels, signaturePixels } from "./pixels.js";

function pixelsOf(bmp) {
  const c = new OffscreenCanvas(bmp.width, bmp.height);
  const ctx = c.getContext("2d", { willReadFrequently: true });
  ctx.drawImage(bmp, 0, 0);
  bmp.close();
  return ctx.getImageData(0, 0, c.width, c.height);
}

function toBitmap(data, w, h) {
  const c = new OffscreenCanvas(w, h);
  c.getContext("2d").putImageData(new ImageData(data, w, h), 0, 0);
  return c.transferToImageBitmap();
}

const ops = {
  warp(bmp, { quad, maxSide }) {
    const img = pixelsOf(bmp);
    const [ow, oh] = warpSize(quad, maxSide);
    return toBitmap(warpPixels(img.data, img.width, img.height, quad, ow, oh), ow, oh);
  },
  filter(bmp, { mode, colored, brightness, contrast }) {
    const img = pixelsOf(bmp);
    filterPixels(img.data, img.width, img.height, mode, colored, brightness, contrast);
    return toBitmap(img.data, img.width, img.height);
  },
  signature(bmp) {
    const img = pixelsOf(bmp);
    const box = signaturePixels(img.data, img.width, img.height);
    const full = new OffscreenCanvas(img.width, img.height);
    full.getContext("2d").putImageData(img, 0, 0);
    if (!box) return full.transferToImageBitmap();
    const out = new OffscreenCanvas(box.w, box.h);
    out.getContext("2d").drawImage(full, box.x, box.y, box.w, box.h, 0, 0, box.w, box.h);
    return out.transferToImageBitmap();
  },
};

self.onmessage = (e) => {
  const { id, op, bmp, args } = e.data;
  try {
    const out = ops[op](bmp, args || {});
    self.postMessage({ id, bmp: out }, [out]);
  } catch (err) {
    self.postMessage({ id, error: String(err && err.message || err) });
  }
};
