// Krikbuzz Live service worker. Hand-written, no libraries.
// - Navigation and /index.html: network-first (3 s timeout), cached index fallback.
// - /assets/* (hashed, immutable): cache-first.
// - favicon, icons and manifest: stale-while-revalidate.
// - GET /api/matches/:id/scoreboard and /balls: network-first, cache fallback.
// - Never caches /ws, POST requests or auth calls.

const SHELL_CACHE = 'krikbuzz-shell-v2';
const DATA_CACHE = 'krikbuzz-data-v2';
const NAV_TIMEOUT_MS = 3000;
const INDEX_PATH = '/index.html';
const ICON_PATHS = [
  '/favicon.svg',
  '/icon-maskable.svg',
  '/icon-192.png',
  '/icon-512.png',
  '/icon-maskable-512.png',
  '/apple-touch-icon.png',
];
const APP_SHELL = ['/', '/index.html', '/manifest.webmanifest', '/favicon.svg'];
const VALID_CACHES = [SHELL_CACHE, DATA_CACHE];
const CACHED_AT_HEADER = 'X-Krikbuzz-Cached-At';

function isScoreboard(pathname) {
  return /^\/api\/matches\/[^/]+\/scoreboard$/.test(pathname);
}

function isBalls(pathname) {
  return /^\/api\/matches\/[^/]+\/balls$/.test(pathname);
}

function isDataPath(pathname) {
  return isScoreboard(pathname) || isBalls(pathname);
}

function isNeverCached(pathname) {
  return (
    pathname === '/ws' ||
    pathname.startsWith('/ws/') ||
    pathname === '/api/auth' ||
    pathname.startsWith('/api/auth/')
  );
}

function isNavigation(request, url) {
  return (
    request.mode === 'navigate' ||
    url.pathname === INDEX_PATH ||
    url.pathname === '/'
  );
}

function isHashedAsset(url) {
  return url.pathname.startsWith('/assets/');
}

function isRevalidatedAsset(url) {
  return ICON_PATHS.includes(url.pathname) || url.pathname === '/manifest.webmanifest';
}

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches
      .open(SHELL_CACHE)
      .then((cache) => cache.addAll(APP_SHELL))
      .then(() => self.skipWaiting()),
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches
      .keys()
      .then((keys) =>
        Promise.all(keys.filter((key) => !VALID_CACHES.includes(key)).map((key) => caches.delete(key))),
      )
      .then(() => self.clients.claim()),
  );
});

async function cachedIndex() {
  const cache = await caches.open(SHELL_CACHE);
  return (await cache.match(INDEX_PATH)) || (await cache.match('/'));
}

// Network-first for navigations: a fresh app shell always points at the current
// hashed assets. A slow network gets a 3 s timeout, then the cached shell.
async function networkFirstIndex(request) {
  const cache = await caches.open(SHELL_CACHE);
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), NAV_TIMEOUT_MS);
  try {
    const response = await fetch(request, { signal: controller.signal });
    if (response.ok) {
      await cache.put(INDEX_PATH, response.clone());
    }
    return response;
  } catch (error) {
    const cached = await cachedIndex();
    if (cached) {
      return cached;
    }
    throw error;
  } finally {
    clearTimeout(timer);
  }
}

async function cacheFirstAsset(request) {
  const cache = await caches.open(SHELL_CACHE);
  const cached = await cache.match(request);
  if (cached) {
    return cached;
  }
  const response = await fetch(request);
  if (response.ok) {
    await cache.put(request, response.clone());
  }
  return response;
}

async function staleWhileRevalidate(event, request) {
  const cache = await caches.open(SHELL_CACHE);
  const cached = await cache.match(request);
  const network = fetch(request).then(async (response) => {
    if (response.ok) {
      await cache.put(request, response.clone());
    }
    return response;
  });
  if (cached) {
    event.waitUntil(network.catch(() => {}));
    return cached;
  }
  return network;
}

function dataCacheKey(request, url) {
  // Keep only the latest balls response per match, independent of ?since=.
  if (isBalls(url.pathname)) {
    return new Request(`${url.origin}${url.pathname}`, { method: 'GET' });
  }
  return request;
}

async function putWithTimestamp(cache, key, response) {
  const headers = new Headers(response.headers);
  headers.set(CACHED_AT_HEADER, String(Date.now()));
  const body = await response.blob();
  await cache.put(
    key,
    new Response(body, {
      status: response.status,
      statusText: response.statusText,
      headers,
    }),
  );
}

async function networkFirstData(request, url) {
  const cache = await caches.open(DATA_CACHE);
  const key = dataCacheKey(request, url);
  try {
    const response = await fetch(request);
    if (response.ok) {
      await putWithTimestamp(cache, key, response.clone());
    }
    return response;
  } catch (error) {
    const cached = await cache.match(key);
    if (cached) {
      return cached;
    }
    throw error;
  }
}

self.addEventListener('fetch', (event) => {
  const { request } = event;
  if (request.method !== 'GET') {
    return;
  }
  const url = new URL(request.url);
  if (url.origin !== self.location.origin) {
    return;
  }
  if (isNeverCached(url.pathname)) {
    return;
  }
  if (isDataPath(url.pathname)) {
    event.respondWith(networkFirstData(request, url));
    return;
  }
  if (isNavigation(request, url)) {
    event.respondWith(networkFirstIndex(request));
    return;
  }
  if (isHashedAsset(url)) {
    event.respondWith(cacheFirstAsset(request));
    return;
  }
  if (isRevalidatedAsset(url)) {
    event.respondWith(staleWhileRevalidate(event, request));
  }
});
