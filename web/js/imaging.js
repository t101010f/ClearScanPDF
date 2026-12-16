// معالجة الصور: كشف الحواف، تصحيح المنظور، الفلاتر — كلها داخل المتصفح بدون إنترنت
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

  function toGray(data, n) {
    const g = new Uint8ClampedArray(n);
    for (let i = 0, j = 0; i < n; i++, j += 4) g[i] = (data[j] * 77 + data[j + 1] * 150 + data[j + 2] * 29) >> 8;
    return g;
  }

  function boxBlur(src, w, h, r) {
    const tmp = new Float32Array(w * h), out = new Float32Array(w * h);
    for (let y = 0; y < h; y++) {
      let acc = 0, row = y * w;
      for (let x = -r; x <= r; x++) acc += src[row + Math.min(w - 1, Math.max(0, x))];
      for (let x = 0; x < w; x++) {
        tmp[row + x] = acc / (2 * r + 1);
        acc += src[row + Math.min(w - 1, x + r + 1)] - src[row + Math.max(0, x - r)];
      }
    }
    for (let x = 0; x < w; x++) {
      let acc = 0;
      for (let y = -r; y <= r; y++) acc += tmp[Math.min(h - 1, Math.max(0, y)) * w + x];
      for (let y = 0; y < h; y++) {
        out[y * w + x] = acc / (2 * r + 1);
        acc += tmp[Math.min(h - 1, y + r + 1) * w + x] - tmp[Math.max(0, y - r) * w + x];
      }
    }
    return out;
  }

  function otsu(g) {
    const hist = new Array(256).fill(0);
    for (let i = 0; i < g.length; i++) hist[g[i] | 0]++;
    let sum = 0; for (let i = 0; i < 256; i++) sum += i * hist[i];
    let sumB = 0, wB = 0, best = 0, thr = 128;
    for (let t = 0; t < 256; t++) {
      wB += hist[t]; if (!wB) continue;
      const wF = g.length - wB; if (!wF) break;
      sumB += t * hist[t];
      const mB = sumB / wB, mF = (sum - sumB) / wF;
      const v = wB * wF * (mB - mF) * (mB - mF);
      if (v > best) { best = v; thr = t; }
    }
    return thr;
  }

  /** يكشف حواف الورقة تلقائياً. يعيد 4 نقاط [TL, TR, BR, BL] بإحداثيات الصورة */
  function detectQuad(canvas) {
    const W = canvas.width, H = canvas.height;
    const s = 320 / Math.max(W, H);
    const w = Math.round(W * s), h = Math.round(H * s);
    const c = makeCanvas(w, h);
    const ctx = c.getContext("2d", { willReadFrequently: true });
    ctx.drawImage(canvas, 0, 0, w, h);
    const n = w * h;
    const blur = boxBlur(toGray(ctx.getImageData(0, 0, w, h).data, n), w, h, 2);
    const thr = otsu(blur);

    // أكبر منطقة فاتحة متصلة = الورقة غالباً
    const label = new Int32Array(n).fill(-1);
    let bestId = -1, bestSize = 0, id = 0;
    const stack = new Int32Array(n);
    for (let i = 0; i < n; i++) {
      if (label[i] !== -1 || blur[i] <= thr) continue;
      let sp = 0, size = 0; stack[sp++] = i; label[i] = id;
      while (sp) {
        const p = stack[--sp]; size++;
        const x = p % w, y = (p / w) | 0;
        if (x > 0 && label[p - 1] === -1 && blur[p - 1] > thr) { label[p - 1] = id; stack[sp++] = p - 1; }
        if (x < w - 1 && label[p + 1] === -1 && blur[p + 1] > thr) { label[p + 1] = id; stack[sp++] = p + 1; }
        if (y > 0 && label[p - w] === -1 && blur[p - w] > thr) { label[p - w] = id; stack[sp++] = p - w; }
        if (y < h - 1 && label[p + w] === -1 && blur[p + w] > thr) { label[p + w] = id; stack[sp++] = p + w; }
      }
      if (size > bestSize) { bestSize = size; bestId = id; }
      id++;
    }
    const ratio = bestSize / n;
    if (bestId < 0 || ratio < 0.12 || ratio > 0.97) return null;

    let tl, tr, br, bl, mTl = Infinity, mBr = -Infinity, mTr = -Infinity, mBl = Infinity;
    for (let i = 0; i < n; i++) {
      if (label[i] !== bestId) continue;
      const x = i % w, y = (i / w) | 0;
      if (x + y < mTl) { mTl = x + y; tl = [x, y]; }
      if (x + y > mBr) { mBr = x + y; br = [x, y]; }
      if (x - y > mTr) { mTr = x - y; tr = [x, y]; }
      if (x - y < mBl) { mBl = x - y; bl = [x, y]; }
    }
    const quad = [tl, tr, br, bl].map(([x, y]) => ({ x: (x + 0.5) / s, y: (y + 0.5) / s }));
    if (polygonArea(quad) < 0.1 * W * H) return null;
    return quad;
  }

  function defaultQuad(canvas, inset = 0.06) {
    const W = canvas.width, H = canvas.height, dx = W * inset, dy = H * inset;
    return [{ x: dx, y: dy }, { x: W - dx, y: dy }, { x: W - dx, y: H - dy }, { x: dx, y: H - dy }];
  }
  function fullQuad(canvas) { return defaultQuad(canvas, 0); }

  function polygonArea(q) {
    let a = 0;
    for (let i = 0; i < q.length; i++) { const p = q[i], r = q[(i + 1) % q.length]; a += p.x * r.y - r.x * p.y; }
    return Math.abs(a) / 2;
  }

  /** مصفوفة تحويل (homography) تنقل 4 نقاط مصدر إلى 4 نقاط هدف */
  function homography(src, dst) {
    const A = [], b = [];
    for (let i = 0; i < 4; i++) {
      const { x, y } = src[i], { x: u, y: v } = dst[i];
      A.push([x, y, 1, 0, 0, 0, -u * x, -u * y]); b.push(u);
      A.push([0, 0, 0, x, y, 1, -v * x, -v * y]); b.push(v);
    }
    // حل نظام المعادلات بطريقة غاوس
    for (let c = 0; c < 8; c++) {
      let piv = c;
      for (let r = c + 1; r < 8; r++) if (Math.abs(A[r][c]) > Math.abs(A[piv][c])) piv = r;
      [A[c], A[piv]] = [A[piv], A[c]]; [b[c], b[piv]] = [b[piv], b[c]];
      for (let r = 0; r < 8; r++) {
        if (r === c) continue;
        const f = A[r][c] / A[c][c];
        for (let k = c; k < 8; k++) A[r][k] -= f * A[c][k];
        b[r] -= f * b[c];
      }
    }
    return b.map((v, i) => v / A[i][i]).concat(1);
  }

  const dist = (a, b) => Math.hypot(a.x - b.x, a.y - b.y);

  /** يقص الورقة ويصحح منظورها لتصبح مستطيلاً مستقيماً */
  function warp(canvas, quad) {
    const [tl, tr, br, bl] = quad;
    let ow = Math.max(dist(tl, tr), dist(bl, br));
    let oh = Math.max(dist(tl, bl), dist(tr, br));
    const s = Math.min(1, MAX_SIDE / Math.max(ow, oh));
    ow = Math.round(ow * s); oh = Math.round(oh * s);

    const W = canvas.width, H = canvas.height;
    const src = canvas.getContext("2d", { willReadFrequently: true }).getImageData(0, 0, W, H).data;
    const out = makeCanvas(ow, oh);
    const octx = out.getContext("2d");
    const img = octx.createImageData(ow, oh);
    const d = img.data;
    const m = homography([{ x: 0, y: 0 }, { x: ow, y: 0 }, { x: ow, y: oh }, { x: 0, y: oh }], quad);

    let o = 0;
    for (let y = 0; y < oh; y++) {
      const yy = y + 0.5;
      for (let x = 0; x < ow; x++, o += 4) {
        const xx = x + 0.5;
        const z = m[6] * xx + m[7] * yy + m[8];
        let sx = (m[0] * xx + m[1] * yy + m[2]) / z - 0.5;
        let sy = (m[3] * xx + m[4] * yy + m[5]) / z - 0.5;
        if (sx < 0) sx = 0; else if (sx > W - 1.001) sx = W - 1.001;
        if (sy < 0) sy = 0; else if (sy > H - 1.001) sy = H - 1.001;
        const x0 = sx | 0, y0 = sy | 0, fx = sx - x0, fy = sy - y0;
        const i00 = (y0 * W + x0) * 4, i10 = i00 + 4, i01 = i00 + W * 4, i11 = i01 + 4;
        const w00 = (1 - fx) * (1 - fy), w10 = fx * (1 - fy), w01 = (1 - fx) * fy, w11 = fx * fy;
        d[o] = src[i00] * w00 + src[i10] * w10 + src[i01] * w01 + src[i11] * w11;
        d[o + 1] = src[i00 + 1] * w00 + src[i10 + 1] * w10 + src[i01 + 1] * w01 + src[i11 + 1] * w11;
        d[o + 2] = src[i00 + 2] * w00 + src[i10 + 2] * w10 + src[i01 + 2] * w01 + src[i11 + 2] * w11;
        d[o + 3] = 255;
      }
    }
    octx.putImageData(img, 0, 0);
    return out;
  }

  /** خلفية الورقة التقديرية (لإزالة الظلال وتبييض الورق) */
  function estimateBackground(gray, w, h) {
    const s = 96 / Math.max(w, h);
    const sw = Math.max(4, Math.round(w * s)), sh = Math.max(4, Math.round(h * s));
    const small = new Float32Array(sw * sh);
    // تصغير بأخذ أعلى قيمة (لون الورق) في كل خلية لتجاهل الحبر
    for (let y = 0; y < sh; y++) for (let x = 0; x < sw; x++) {
      const x0 = Math.floor(x * w / sw), x1 = Math.floor((x + 1) * w / sw);
      const y0 = Math.floor(y * h / sh), y1 = Math.floor((y + 1) * h / sh);
      let mx = 0;
      for (let yy = y0; yy < y1; yy += 2) for (let xx = x0; xx < x1; xx += 2) { const v = gray[yy * w + xx]; if (v > mx) mx = v; }
      small[y * sw + x] = mx;
    }
    const bl = boxBlur(small, sw, sh, 2);
    const bg = new Float32Array(w * h);
    for (let y = 0; y < h; y++) {
      const fy = Math.min(sh - 1.001, Math.max(0, (y + 0.5) * sh / h - 0.5)), y0 = fy | 0, ty = fy - y0;
      for (let x = 0; x < w; x++) {
        const fx = Math.min(sw - 1.001, Math.max(0, (x + 0.5) * sw / w - 0.5)), x0 = fx | 0, tx = fx - x0;
        const a = bl[y0 * sw + x0], b = bl[y0 * sw + x0 + 1], c = bl[(y0 + 1) * sw + x0], e = bl[(y0 + 1) * sw + x0 + 1];
        bg[y * w + x] = (a * (1 - tx) + b * tx) * (1 - ty) + (c * (1 - tx) + e * tx) * ty;
      }
    }
    return bg;
  }

  /** فلاتر مطابقة للتطبيق: الأصلي / صورة / وثيقة / واضح + ملوّن أو رمادي + السطوع والتباين */
  function applyFilter(canvas, mode, colored = true, brightness = 0, contrast = 1) {
    const w = canvas.width, h = canvas.height;
    const out = makeCanvas(w, h);
    const octx = out.getContext("2d", { willReadFrequently: true });
    octx.drawImage(canvas, 0, 0);
    if (mode === "ORIGINAL" && colored && brightness === 0 && contrast === 1) return out;
    const img = octx.getImageData(0, 0, w, h), d = img.data, n = w * h;

    if (mode === "LIGHTEN") {
      // مستويات تلقائية من أغمق وأفتح 2% من البكسلات
      const hist = new Uint32Array(256), step = Math.max(1, Math.floor(Math.sqrt(n / 10000)));
      let cnt = 0;
      for (let y = 0; y < h; y += step) for (let x = 0; x < w; x += step) {
        const j = (y * w + x) * 4; hist[((d[j] + d[j + 1] + d[j + 2]) / 3) | 0]++; cnt++;
      }
      const lim = cnt * 0.02;
      let acc = 0, black = 0; while (acc < lim && black < 255) acc += hist[black++];
      acc = 0; let white = 255; while (acc < lim && white > 0) acc += hist[white--];
      const range = white - black, lut = new Uint8ClampedArray(256);
      for (let x = 0; x < 256; x++) lut[x] = range <= 0 ? x : x <= black ? 0 : x >= white ? 255 : Math.round((x - black) / range * 255);
      for (let j = 0; j < d.length; j += 4) { d[j] = lut[d[j]]; d[j + 1] = lut[d[j + 1]]; d[j + 2] = lut[d[j + 2]]; }
    } else if (mode === "DOCUMENT" || mode === "DOCUMENT_STRONG") {
      const strong = mode === "DOCUMENT_STRONG";
      const gray = toGray(d, n);
      const bg = estimateBackground(gray, w, h);
      const k1 = strong ? 1.7 : 1.3;
      for (let i = 0, j = 0; i < n; i++, j += 4) {
        const k = 255 / Math.max(40, bg[i]);
        for (let c = 0; c < 3; c++) {
          let v = d[j + c] * k;            // إزالة الظل وتبييض الورق
          v = (v - 255) * k1 + 255;        // تقوية الحبر
          d[j + c] = v;
        }
      }
      // توازن الألوان: لون الورق أبيض تماماً
      const hs = [new Uint32Array(256), new Uint32Array(256), new Uint32Array(256)];
      for (let j = 0; j < d.length; j += 16) { hs[0][d[j]]++; hs[1][d[j + 1]]++; hs[2][d[j + 2]]++; }
      const total = Math.ceil(n / 4);
      const luts = hs.map((hc) => {
        let acc = 0, p = 255;
        for (let i = 255; i >= 0; i--) { acc += hc[i]; if (acc > total * 0.3) { p = i; break; } }
        const k = 255 / Math.max(120, p), t = new Uint8ClampedArray(256);
        for (let i = 0; i < 256; i++) t[i] = i * k;
        return t;
      });
      for (let j = 0; j < d.length; j += 4) { d[j] = luts[0][d[j]]; d[j + 1] = luts[1][d[j + 1]]; d[j + 2] = luts[2][d[j + 2]]; }
      if (strong) {
        // منحنى S لتوضيح أكثر
        const sc = new Uint8ClampedArray(256);
        for (let i = 0; i < 256; i++) sc[i] = (1 - Math.cos(Math.pow(i / 255, 0.7) * Math.PI)) * 0.5 * 255;
        for (let j = 0; j < d.length; j += 4) { d[j] = sc[d[j]]; d[j + 1] = sc[d[j + 1]]; d[j + 2] = sc[d[j + 2]]; }
      }
    }
    if (!colored) {
      for (let j = 0; j < d.length; j += 4) { const g = (d[j] * 77 + d[j + 1] * 150 + d[j + 2] * 29) >> 8; d[j] = d[j + 1] = d[j + 2] = g; }
    }
    if (brightness !== 0 || contrast !== 1) {
      const lut = new Uint8ClampedArray(256);
      for (let i = 0; i < 256; i++) lut[i] = (i - 128) * contrast + 128 + brightness * 2.55;
      for (let j = 0; j < d.length; j += 4) { d[j] = lut[d[j]]; d[j + 1] = lut[d[j + 1]]; d[j + 2] = lut[d[j + 2]]; }
    }
    octx.putImageData(img, 0, 0);
    return out;
  }

  /** يجعل الخلفية الفاتحة شفافة (لتوقيع ممسوح من صورة) ويقص الأطراف الفارغة */
  function extractSignature(canvas) {
    const w = canvas.width, h = canvas.height;
    const ctx = canvas.getContext("2d", { willReadFrequently: true });
    const img = ctx.getImageData(0, 0, w, h), d = img.data, n = w * h;
    const gray = toGray(d, n);
    const bg = estimateBackground(gray, w, h);
    let minX = w, minY = h, maxX = -1, maxY = -1;
    for (let i = 0, j = 0; i < n; i++, j += 4) {
      const r = gray[i] / Math.max(40, bg[i]);
      const a = r > 0.82 ? 0 : r < 0.55 ? 255 : Math.round((0.82 - r) / 0.27 * 255);
      d[j + 3] = a;
      if (a > 40) { const x = i % w, y = (i / w) | 0; if (x < minX) minX = x; if (x > maxX) maxX = x; if (y < minY) minY = y; if (y > maxY) maxY = y; }
    }
    ctx.putImageData(img, 0, 0);
    if (maxX < 0) return canvas;
    const pad = 8;
    minX = Math.max(0, minX - pad); minY = Math.max(0, minY - pad); maxX = Math.min(w - 1, maxX + pad); maxY = Math.min(h - 1, maxY + pad);
    const out = makeCanvas(maxX - minX + 1, maxY - minY + 1);
    out.getContext("2d").drawImage(canvas, minX, minY, out.width, out.height, 0, 0, out.width, out.height);
    return out;
  }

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

  return { setMaxSide, loadFile, detectQuad, defaultQuad, fullQuad, warp, applyFilter, extractSignature, rotate, toBlob, blobToCanvas, scaleToMax, thumbnail, makeCanvas };
})();
