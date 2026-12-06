const SHARE_DB = 'themuiz-base64-share';
const SHARE_STORE = 'payloads';

function openShareDb() {
  return new Promise((resolve, reject) => {
    const request = indexedDB.open(SHARE_DB, 1);
    request.onupgradeneeded = () => request.result.createObjectStore(SHARE_STORE);
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  });
}

async function savePayload(payload) {
  const db = await openShareDb();
  await new Promise((resolve, reject) => {
    const tx = db.transaction(SHARE_STORE, 'readwrite');
    tx.objectStore(SHARE_STORE).put(payload, 'latest');
    tx.oncomplete = resolve;
    tx.onerror = () => reject(tx.error);
    tx.onabort = () => reject(tx.error);
  });
  db.close();
}

self.addEventListener('install', (event) => {
  event.waitUntil(self.skipWaiting());
});

self.addEventListener('activate', (event) => {
  event.waitUntil(self.clients.claim());
});

self.addEventListener('fetch', (event) => {
  const request = event.request;
  const url = new URL(request.url);
  if (request.method !== 'POST' || !url.pathname.endsWith('/share-target')) return;

  event.respondWith((async () => {
    try {
      const form = await request.formData();
      const files = form.getAll('files').filter((entry) => entry instanceof File && entry.size > 0);
      const payload = {
        title: String(form.get('title') || ''),
        text: String(form.get('text') || ''),
        url: String(form.get('url') || ''),
        files
      };
      await savePayload(payload);
      return Response.redirect(new URL('./', url).toString(), 303);
    } catch (error) {
      console.error('Share target request failed', error);
      return Response.redirect(new URL('./?shareError=1', url).toString(), 303);
    }
  })());
});
