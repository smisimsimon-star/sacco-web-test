// Keeps the large program files on the phone so later openings are quick. No account or money data is stored.
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('fetch', e => {
  const u = new URL(e.request.url);
  if (e.request.method !== 'GET' || u.origin !== location.origin) return;
  e.respondWith(caches.open('sacco-app-v1').then(async c => {
    const kept = await c.match(e.request);
    if (kept && u.pathname.endsWith('.wasm')) return kept;
    try { const r = await fetch(e.request); if (r.ok) c.put(e.request, r.clone()); return r; }
    catch (err) { if (kept) return kept; throw err; }
  }));
});
