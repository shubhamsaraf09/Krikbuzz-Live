// Krikbuzz Live service worker. Hand-written, no libraries.
// - App shell and static assets: cache-first in a versioned cache.
// - GET /api/matches/:id/scoreboard and /balls: network-first, cache fallback.
// - Never caches /ws, POST requests or auth calls.

const SHELL_CACHE = 'krikbuzz-shell-v1';
const DATA_CACHE = 'krikbuzz-data-v1';
const APP_SHELL = ['/', '/index.html', '/favicon.svg', '/manifest.webmanifest'];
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

function isStaticAsset(request, url) {
  return (
    url.pathname.startsWith('/assets/') ||
    url.pathname === '/favicon.svg' ||
    url.pathname === '/manifest.webmanifest' ||
    ['style', 'script', 'font', 'image'].includes(request.destination)
  );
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

async function cacheFirstShell(request, fallbackPath) {
  const cache = await caches.open(SHELL_CACHE);
  const cached =
    (await cache.match(request)) ||
    (fallbackPath ? await cache.match(fallbackPath) : undefined);
  if (cached) {
    return cached;
  }
  const response = await fetch(request);
  if (response.ok) {
    await cache.put(request, response.clone());
  }
  return response;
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
  if (request.mode === 'navigate') {
    event.respondWith(
      cacheFirstShell(request, '/index.html').catch(async () => {
        const cache = await caches.open(SHELL_CACHE);
        return (await cache.match('/')) || Response.error();
      }),
    );
    return;
  }
  if (isStaticAsset(request, url)) {
    event.respondWith(cacheFirstShell(request));
  }
});
