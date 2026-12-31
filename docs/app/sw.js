/* 호남안전ON PWA 서비스 워커 — 앱 껍데기(HTML/CSS/JS/아이콘)를 캐시해 빠르게 열고 오프라인에서도 화면이 뜨게 합니다.
   Firestore 데이터는 Firebase SDK 가 직접 처리합니다(오프라인 쓰기 대기 미지원). */
const CACHE = 'honam-safety-on-pwa-v106-2';
const SHELL = [
  './',
  './index.html',
  './styles.css',
  './manifest.json',
  './js/config.js',
  './js/util.js',
  './js/core.js',
  './js/messages.js',
  './js/vehicle.js',
  './js/manager.js',
  './js/admin.js',
  './js/app.js',
  '../assets/icon-192.png',
  '../assets/icon-512.png',
  '../assets/apple-touch-icon.png',
  '../assets/adt-logo.png',
  '../assets/adt-logo-white.png',
  '../assets/favicon-32.png',
];

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(CACHE).then((cache) => cache.addAll(SHELL.map((u) => new Request(u, { cache: 'reload' }))))
      .catch(() => {})
      .then(() => self.skipWaiting())
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys().then((keys) => Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k))))
      .then(() => self.clients.claim())
  );
});

self.addEventListener('fetch', (event) => {
  const req = event.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);

  // Firebase/Firestore/인증(firestore.googleapis.com, identitytoolkit, gstatic firebasejs 등) 요청은 건드리지 않습니다.
  if (url.hostname.includes('googleapis.com') || url.hostname.includes('firebaseio.com') || url.hostname.includes('firebaseapp.com')) return;

  // gstatic JS SDK 모듈(같은 출처 아님): 캐시 우선, 없으면 네트워크 후 캐시
  if (url.hostname === 'www.gstatic.com') {
    event.respondWith(
      caches.match(req).then((cached) => cached || fetch(req).then((res) => {
        if (res && res.ok) {
          const copy = res.clone();
          caches.open(CACHE).then((c) => c.put(req, copy)).catch(() => {});
        }
        return res;
      }).catch(() => cached))
    );
    return;
  }

  if (url.origin !== self.location.origin) return;

  // 같은 출처 앱 껍데기: 캐시 우선 + 백그라운드 갱신(network fallback)
  event.respondWith(
    caches.match(req).then((cached) => {
      const network = fetch(req).then((res) => {
        if (res && res.ok) {
          const copy = res.clone();
          caches.open(CACHE).then((c) => c.put(req, copy)).catch(() => {});
        }
        return res;
      }).catch(() => cached || caches.match('./index.html'));
      return cached || network;
    })
  );
});
