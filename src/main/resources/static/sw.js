// 서비스 워커: 인터넷이 끊겼을 때 안내 화면을 보이는 일만 한다. 배경: docs/decisions.md D-069
//
//  - 저장하는 것은 FILES 뿐이다. 화면 · API 응답 · 로그인 · 적은 글은 저장하지 않는다.
//  - 화면은 언제나 서버에서 받는다. 그래서 새로 배포하면 옛 화면이 남지 않는다.
//  - FILES 의 파일을 고치면 VERSION 을 올린다. 브라우저는 이 파일이 달라졌을 때만 다시 받는다.
//  - 없애려면 파일을 지우지 말고, 저장한 것을 비우고 registration.unregister() 를 부르는 내용으로 바꾼다.
"use strict";

const VERSION = 12;
const CACHE = "chajaga-offline-" + VERSION;
const OFFLINE = "/offline.html";
const FILES = [
  OFFLINE,
  "/css/app.css?v=18",
  "/fonts/Pretendard-Regular.subset.woff2",
  "/fonts/Pretendard-Bold.subset.woff2"
];

self.addEventListener("install", function (event) {
  event.waitUntil(caches.open(CACHE)
    .then(function (cache) { return cache.addAll(FILES.map(function (f) { return new Request(f, { cache: "no-cache", credentials: "omit" }); })); })
    .then(function () { return self.skipWaiting(); }));
});

self.addEventListener("activate", function (event) {
  event.waitUntil(caches.keys()
    .then(function (names) { return Promise.all(names.filter(function (n) { return n !== CACHE; }).map(function (n) { return caches.delete(n); })); })
    .then(function () { return self.clients.claim(); }));
});

// 이 사이트가 직접 주는 화면. 로그인 · 신청 사이트로 나가는 주소 · API · 관리 화면은 건드리지 않는다
function isPage(path) {
  return path === "/" || /^\/p\/\d+$/.test(path) || (/^\/[\w-]+\.html$/.test(path) && path !== "/admin.html");
}

self.addEventListener("fetch", function (event) {
  const request = event.request, url = new URL(request.url);
  if (request.method !== "GET" || url.origin !== self.location.origin) return;
  const page = request.mode === "navigate" && isPage(url.pathname);
  if (!page && !FILES.includes(url.pathname + url.search)) return;
  event.respondWith(fetch(request).catch(async function (error) {
    const saved = await caches.match(page ? OFFLINE : request);
    if (saved) return saved;
    throw error;
  }));
});
