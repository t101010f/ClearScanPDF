// قاعدة البيانات المحلية داخل المتصفح (IndexedDB): مجلدات، مستندات، صفحات، تواقيع
const DB_NAME = "tscanner-web";
const STORES = ["folders", "docs", "pages", "signatures"];
let dbp = null;

function open() {
  if (!dbp) dbp = new Promise((res, rej) => {
    const r = indexedDB.open(DB_NAME, 1);
    r.onupgradeneeded = () => {
      const db = r.result;
      db.createObjectStore("folders", { keyPath: "id" });
      db.createObjectStore("docs", { keyPath: "id" });
      const p = db.createObjectStore("pages", { keyPath: "id" });
      p.createIndex("docId", "docId");
      db.createObjectStore("signatures", { keyPath: "id" });
    };
    r.onsuccess = () => res(r.result);
    r.onerror = () => rej(r.error);
  });
  return dbp;
}

async function tx(stores, mode, fn) {
  const db = await open();
  return new Promise((res, rej) => {
    const t = db.transaction(stores, mode);
    let out;
    Promise.resolve(fn(t, (v) => (out = v))).catch(rej);
    t.oncomplete = () => res(out);
    t.onerror = () => rej(t.error);
    t.onabort = () => rej(t.error);
  });
}

const req = (r) => new Promise((res, rej) => { r.onsuccess = () => res(r.result); r.onerror = () => rej(r.error); });

export const uid = () => Date.now().toString(36) + Math.random().toString(36).slice(2, 8);

export const DB = {
  all: (store) => tx(store, "readonly", async (t, set) => set(await req(t.objectStore(store).getAll()))),
  get: (store, id) => tx(store, "readonly", async (t, set) => set(await req(t.objectStore(store).get(id)))),
  put: (store, v) => tx(store, "readwrite", (t) => { t.objectStore(store).put(v); }),
  putMany: (store, list) => tx(store, "readwrite", (t) => { const s = t.objectStore(store); list.forEach((v) => s.put(v)); }),
  del: (store, id) => tx(store, "readwrite", (t) => { t.objectStore(store).delete(id); }),
  pagesOf: (docId) => tx("pages", "readonly", async (t, set) => {
    const list = await req(t.objectStore("pages").index("docId").getAll(docId));
    set(list.sort((a, b) => a.order - b.order));
  }),
  /** حذف مستند وصفحاته نهائياً */
  purgeDoc: (docId) => tx(["docs", "pages"], "readwrite", async (t) => {
    t.objectStore("docs").delete(docId);
    const keys = await req(t.objectStore("pages").index("docId").getAllKeys(docId));
    keys.forEach((k) => t.objectStore("pages").delete(k));
  }),
  clearAll: () => tx(STORES, "readwrite", (t) => { STORES.forEach((s) => t.objectStore(s).clear()); }),
  STORES,
};
