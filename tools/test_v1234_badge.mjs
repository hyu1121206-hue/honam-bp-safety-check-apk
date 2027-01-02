#!/usr/bin/env node
// v1.2.34 홈 화면 아이콘 미확인 알림 배지 단위 테스트
//  · docs/app/js/badge.js — 정규화 · setAppBadge/clearAppBadge 호출 · 미지원 환경 무오류 · 로그아웃 해제 · 카운터/복귀 재동기화
//  · docs/app/sw.js — 푸시 수신 +1 → setAppBadge · badgeCount 우선 · notificationclick 카운트 유지 · activate 배지 저장소 보존
// 실행: node tools/test_v1234_badge.mjs
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const BADGE_SRC = fs.readFileSync(path.join(ROOT, "docs/app/js/badge.js"), "utf8");
const SW_SRC = fs.readFileSync(path.join(ROOT, "docs/app/sw.js"), "utf8");

const TMP = fs.mkdtempSync(path.join(os.tmpdir(), "honam-v1234-"));
fs.writeFileSync(path.join(TMP, "package.json"), JSON.stringify({ type: "module" }));
fs.copyFileSync(path.join(ROOT, "docs/app/js/badge.js"), path.join(TMP, "badge.js"));
const B = await import(pathToFileURL(path.join(TMP, "badge.js")).href);

let pass = 0, fail = 0;
function ok(name, cond, extra = "") {
  if (cond) { pass++; console.log(`[PASS] ${name}`); }
  else { fail++; console.log(`[FAIL] ${name} ${extra}`); }
}
const tick = () => new Promise((r) => setTimeout(r, 0));

/* ---------------- 공용 목 (Cache Storage) ---------------- */
function makeMockCaches() {
  const stores = new Map();
  const api = {
    _stores: stores,
    async open(name) {
      if (!stores.has(name)) stores.set(name, new Map());
      const m = stores.get(name);
      return {
        async match(key) { const v = m.get(String(key)); return v ? { text: async () => v } : undefined; },
        async put(key, res) { m.set(String(key), await res.text()); },
        async addAll() {},
      };
    },
    async keys() { return Array.from(stores.keys()); },
    async delete(name) { return stores.delete(name); },
  };
  return api;
}
function makeNav() {
  const calls = { set: [], clear: 0 };
  return {
    calls,
    navigator: {
      async setAppBadge(n) { calls.set.push(n); },
      async clearAppBadge() { calls.clear += 1; },
    },
  };
}

/* ================= 1) normalizeBadgeCount ================= */
ok("normalize: 음수 → 0", B.normalizeBadgeCount(-5) === 0);
ok("normalize: NaN/null/undefined → 0", B.normalizeBadgeCount(NaN) === 0 && B.normalizeBadgeCount(null) === 0 && B.normalizeBadgeCount(undefined) === 0);
ok("normalize: 소수 → 내림 정수", B.normalizeBadgeCount(3.9) === 3);
ok("normalize: 999 상한", B.normalizeBadgeCount(5000) === 999);
ok("normalize: '4' 문자열 허용", B.normalizeBadgeCount("4") === 4);

/* ================= 2) applyAppBadge — 지원 환경 ================= */
{
  const nav = makeNav();
  const env = { navigator: nav.navigator, caches: makeMockCaches(), Response };
  ok("badgeSupported: 지원 환경 true", B.badgeSupported(env) === true);
  const r1 = await B.applyAppBadge(3, env);
  ok("setAppBadge(3) 호출", r1 === "set" && nav.calls.set.length === 1 && nav.calls.set[0] === 3, JSON.stringify(nav.calls));
  const r2 = await B.applyAppBadge(0, env);
  ok("0 → clearAppBadge 호출", r2 === "clear" && nav.calls.clear === 1, JSON.stringify(nav.calls));
  const r3 = await B.applyAppBadge(-2, env);
  ok("음수 → clearAppBadge 호출", r3 === "clear" && nav.calls.clear === 2);
  const r4 = await B.applyAppBadge(1500, env);
  ok("상한 999 로 setAppBadge", r4 === "set" && nav.calls.set[1] === 999);
}

/* ================= 3) 미지원 환경 — 조용히 no-op · 콘솔 에러 금지 ================= */
{
  const originals = { error: console.error, warn: console.warn, log: console.log };
  let consoleNoise = 0;
  console.error = () => { consoleNoise++; };
  console.warn = () => { consoleNoise++; };

  const noApi = { navigator: {}, caches: makeMockCaches(), Response };
  ok("badgeSupported: 미지원 false", B.badgeSupported(noApi) === false);
  let threw = false, res = "";
  try { res = await B.applyAppBadge(5, noApi); } catch { threw = true; }
  ok("미지원 환경 applyAppBadge → 'unsupported' · throw 없음", threw === false && res === "unsupported", `${res}`);
  let threw2 = false, res2 = "";
  try { res2 = await B.syncAppBadge(2, noApi); } catch { threw2 = true; }
  ok("미지원 환경 syncAppBadge throw 없음 · 저장 카운트는 기록", threw2 === false && res2 === 2 && (await B.readBadgeStoreCount(noApi)) === 2);

  // navigator 자체가 없는 환경(앱 런타임 아님)
  let threw3 = false, res3 = "";
  try { res3 = await B.applyAppBadge(1, {}); } catch { threw3 = true; }
  ok("빈 env 에서도 throw 없음", threw3 === false && res3 === "unsupported");

  // setAppBadge 가 reject 해도 throw/콘솔 에러 없음
  const rejectEnv = {
    navigator: { async setAppBadge() { throw new Error("NotAllowedError"); }, async clearAppBadge() { throw new Error("x"); } },
    caches: makeMockCaches(), Response,
  };
  let threw4 = false, res4 = "";
  try { res4 = await B.applyAppBadge(4, rejectEnv); } catch { threw4 = true; }
  ok("setAppBadge reject → 'error' 반환 · throw 없음", threw4 === false && res4 === "error");
  const res5 = await B.applyAppBadge(0, rejectEnv);
  ok("clearAppBadge reject → 'error' 반환 · throw 없음", res5 === "error");

  ok("미지원/실패 경로에서 console.error·warn 0건", consoleNoise === 0, `noise=${consoleNoise}`);
  Object.assign(console, originals);
}

/* ================= 4) syncAppBadge — Cache Storage(sw 공유) + 배지 동시 반영 ================= */
{
  const nav = makeNav();
  const env = { navigator: nav.navigator, caches: makeMockCaches(), Response };
  const n1 = await B.syncAppBadge(4, env);
  ok("syncAppBadge(4) → 반환 4 · setAppBadge(4)", n1 === 4 && nav.calls.set[0] === 4);
  ok("Cache Storage 저장 카운트 4 (sw.js 와 공유)", (await B.readBadgeStoreCount(env)) === 4);
  await B.syncAppBadge(0, env);
  ok("syncAppBadge(0) → clearAppBadge · 저장 카운트 0", nav.calls.clear === 1 && (await B.readBadgeStoreCount(env)) === 0);
}

/* ================= 5) 카운터 등록 · refreshAppBadge · 로그아웃 해제 ================= */
{
  B.__resetBadgeRuntimeForTest();
  const nav = makeNav();
  const env = { navigator: nav.navigator, caches: makeMockCaches(), Response };
  // 전역 refreshAppBadge 는 env 생략 시 globalThis 를 쓰므로, 기본 인자를 가로채기 위해 globalThis.navigator/caches 를 잠시 모킹
  const g = globalThis;
  const origNav = Object.getOwnPropertyDescriptor(g, "navigator");
  const origCaches = Object.getOwnPropertyDescriptor(g, "caches");
  Object.defineProperty(g, "navigator", { value: nav.navigator, configurable: true, writable: true });
  Object.defineProperty(g, "caches", { value: env.caches, configurable: true, writable: true });
  try {
    const counter = () => 3;
    B.setBadgeCounter(counter);
    const r = await B.refreshAppBadge();
    ok("refreshAppBadge: 카운터 3 → setAppBadge(3) · 저장 3", r === 3 && nav.calls.set[0] === 3 && (await B.readBadgeStoreCount()) === 3);

    // 다른 함수로 clearBadgeCounter 시도 → 유지
    B.clearBadgeCounter(() => 0);
    ok("clearBadgeCounter: 다른 함수면 유지", B.getActiveBadgeCounter() === counter);
    B.clearBadgeCounter(counter);
    ok("clearBadgeCounter: 같은 함수면 해제", B.getActiveBadgeCounter() === null);

    // 로그아웃 해제
    B.setBadgeCounter(() => 5);
    const r2 = await B.clearAppBadgeNow();
    ok("clearAppBadgeNow: 저장 0 · clearAppBadge · 카운터 해제", r2 === 0 && (await B.readBadgeStoreCount()) === 0 && nav.calls.clear >= 1 && B.getActiveBadgeCounter() === null);
    const r3 = await B.refreshAppBadge();
    ok("로그아웃 뒤 refreshAppBadge → 0 유지", r3 === 0);
  } finally {
    if (origNav) Object.defineProperty(g, "navigator", origNav); else delete g.navigator;
    if (origCaches) Object.defineProperty(g, "caches", origCaches); else delete g.caches;
  }
}

/* ================= 6) bindBadgeLifecycle — visibilitychange · pageshow · focus ================= */
{
  B.__resetBadgeRuntimeForTest();
  const nav = makeNav();
  const docListeners = {}, winListeners = {};
  const env = {
    navigator: nav.navigator, caches: makeMockCaches(), Response,
    document: { visibilityState: "hidden", addEventListener: (t, fn) => { (docListeners[t] = docListeners[t] || []).push(fn); } },
    addEventListener: (t, fn) => { (winListeners[t] = winListeners[t] || []).push(fn); },
  };
  ok("bindBadgeLifecycle 등록 성공", B.bindBadgeLifecycle(env) === true);
  B.setBadgeCounter(() => 2);
  // 숨김 상태 visibilitychange → 재동기화 안 함
  for (const fn of docListeners.visibilitychange || []) fn();
  await tick();
  ok("visibilitychange(hidden) → setAppBadge 호출 없음", nav.calls.set.length === 0);
  env.document.visibilityState = "visible";
  for (const fn of docListeners.visibilitychange || []) fn();
  await tick();
  ok("visibilitychange(visible) → setAppBadge(2)", nav.calls.set.length === 1 && nav.calls.set[0] === 2);
  for (const fn of winListeners.pageshow || []) fn();
  await tick();
  ok("pageshow → setAppBadge(2) 재호출", nav.calls.set.length === 2 && nav.calls.set[1] === 2);
  for (const fn of winListeners.focus || []) fn();
  await tick();
  ok("focus → setAppBadge(2) 재호출", nav.calls.set.length === 3);
}

/* ================= 7) 배지 개수 산정 (차량 · 관리자) ================= */
{
  ok("차량: 긴급 1 + 미제출 1 + 다짐 미제출 1 = 3", B.computeVehicleBadgeCount({ urgentPending: 1, unsubmittedRounds: 1, pledgeMissing: true }) === 3);
  ok("차량: 전부 0 → 0", B.computeVehicleBadgeCount({ urgentPending: 0, unsubmittedRounds: 0, pledgeMissing: false }) === 0);
  ok("차량: 다짐만 미제출 = 1", B.computeVehicleBadgeCount({ pledgeMissing: true }) === 1);
  ok("차량: 인자 없음 → 0", B.computeVehicleBadgeCount() === 0);
  ok("차량: 긴급 2 + 미제출 3 = 5", B.computeVehicleBadgeCount({ urgentPending: 2, unsubmittedRounds: 3 }) === 5);

  ok("관리자: 미제출 2 + 다짐 1 + 새 중대재해 1 = 4", B.computeManagerBadgeCount({ unsubmittedRounds: 2, missingPledges: 1, newDisasterAlerts: 1 }) === 4);
  ok("관리자: 인자 없음 → 0", B.computeManagerBadgeCount() === 0);
  ok("관리자: 999 상한", B.computeManagerBadgeCount({ unsubmittedRounds: 2000 }) === 999);

  B.__resetBadgeRuntimeForTest();
  ok("관리자 parts 초기 0", B.getManagerBadgeCount() === 0);
  B.setManagerBadgeParts({ unsubmittedRounds: 2, missingPledges: 1 });
  ok("관리자 parts 합계 3", B.getManagerBadgeCount() === 3);
  B.setManagerBadgeParts({ newDisasterAlerts: 2 });
  ok("관리자 parts 부분 갱신(기존 키 유지) 5", B.getManagerBadgeCount() === 5 && B.getManagerBadgeParts().unsubmittedRounds === 2);
  B.setManagerBadgeParts({ newDisasterAlerts: 0 });
  ok("관리자 새 알림 0 → 3", B.getManagerBadgeCount() === 3);
  B.resetManagerBadgeParts();
  ok("관리자 parts 초기화 0", B.getManagerBadgeCount() === 0);
}

/* ================= 8) 중대재해 lastSeen (localStorage) ================= */
{
  const mem = new Map();
  const storage = {
    getItem: (k) => (mem.has(k) ? mem.get(k) : null),
    setItem: (k, v) => { mem.set(k, String(v)); },
  };
  const alerts = [
    { id: "a1", date: "2027-01-01", title: "추락 사고" },
    { date: "2027-01-02", title: "끼임 사고" },
  ];
  ok("disasterAlertKey: id 우선", B.disasterAlertKey(alerts[0]) === "a1");
  ok("disasterAlertKey: id 없으면 date|title", B.disasterAlertKey(alerts[1]) === "2027-01-02|끼임 사고");
  ok("countNewDisasterAlerts: seen 1건 → 신규 1건", B.countNewDisasterAlerts(alerts, ["a1"]) === 1);
  ok("loadDisasterSeenKeys: 저장 이력 없음 → null", B.loadDisasterSeenKeys(storage) === null);
  ok("markDisasterAlertsViewed 첫 실행 → 0 · 전체 seen 저장", B.markDisasterAlertsViewed(alerts, storage) === 0 && B.loadDisasterSeenKeys(storage).length === 2);
  ok("markDisasterAlertsViewed 재방문 → 0", B.markDisasterAlertsViewed(alerts, storage) === 0);
  const alerts2 = alerts.concat([{ id: "a3", date: "2027-01-02", title: "감전" }]);
  ok("새 알림 1건 추가 → mark 1 · seen 3건", B.markDisasterAlertsViewed(alerts2, storage) === 1 && B.loadDisasterSeenKeys(storage).length === 3);
  ok("이후 재방문 → 0", B.markDisasterAlertsViewed(alerts2, storage) === 0);
  // storage 접근 불가여도 throw 없이 동작
  const badStorage = { getItem() { throw new Error("blocked"); }, setItem() { throw new Error("blocked"); } };
  let threw = false, c = -1;
  try { c = B.markDisasterAlertsViewed(alerts, badStorage); } catch { threw = true; }
  ok("storage 차단 환경에서도 throw 없음", threw === false && c === 0);
}

/* ================= 9) sw.js — 소스 구조 ================= */
ok("sw.js CACHE = honam-safety-on-pwa-v1235-1", /const CACHE = 'honam-safety-on-pwa-v1235-1';/.test(SW_SRC));
ok("sw.js SHELL 에 ./js/badge.js 포함", /\.\/js\/badge\.js/.test(SW_SRC));
ok("sw.js activate: BADGE_STORE 보존", /k !== CACHE && k !== BADGE_STORE/.test(SW_SRC));
ok("sw.js push: nextBadgeCount → writeBadgeCount → applyBadge", /const next = await nextBadgeCount\(payload\);\s*await writeBadgeCount\(next\);\s*await applyBadge\(next\);/.test(SW_SRC));
ok("sw.js push: payload.badgeCount 우선 처리", /typeof payload\.badgeCount === 'number'/.test(SW_SRC) && /payload\.data\.badgeCount/.test(SW_SRC));
ok("sw.js: badge.js 와 같은 BADGE_STORE/BADGE_KEY 사용", SW_SRC.includes("'honam-badge-store-v1'") && SW_SRC.includes("'https://honam-badge.local/count'") && BADGE_SRC.includes('"honam-badge-store-v1"') && BADGE_SRC.includes('"https://honam-badge.local/count"'));
ok("sw.js notificationclick: 배지 카운트 유지 주석(재동기화는 앱에서)", /알림을 눌러 앱을 열 때는 배지 카운트를 그대로 두고/.test(SW_SRC));

/* ================= 10) sw.js 실제 핸들러 실행 (샌드박스) ================= */
function loadSW({ withBadgeApi = true } = {}) {
  const handlers = {};
  const notifications = [];
  const opened = [];
  const badgeCalls = [];
  const clearCalls = [];
  const caches = makeMockCaches();
  const registration = {
    scope: "https://honam-safety-on.web.app/app/",
    async showNotification(title, opts) { notifications.push({ title, opts }); },
    async setAppBadge(n) { badgeCalls.push(n); },
    async clearAppBadge() { clearCalls.push(1); },
  };
  if (!withBadgeApi) { delete registration.setAppBadge; delete registration.clearAppBadge; }
  const self = {
    registration,
    clients: { async claim() {}, async matchAll() { return []; }, async openWindow(u) { opened.push(u); } },
    addEventListener(type, fn) { handlers[type] = fn; },
  };
  const fn = new Function("self", "caches", "Response", "Request", "URL", "fetch", "clients", "MessageChannel", `${SW_SRC}\n;return { handlers: null };`);
  fn(self, caches, Response, URL, fetch, self.clients, MessageChannel);
  async function firePush(payload) {
    let p = null;
    const event = { data: { json: () => payload, text: () => JSON.stringify(payload) }, waitUntil(pr) { p = pr; } };
    handlers.push(event);
    await p;
  }
  async function fireClick(data) {
    let p = null;
    const event = { notification: { close() {}, data }, waitUntil(pr) { p = pr; } };
    handlers.notificationclick(event);
    await p;
  }
  async function fireActivate() {
    let p = null;
    handlers.activate({ waitUntil(pr) { p = pr; } });
    await p;
  }
  return { handlers, notifications, opened, badgeCalls, clearCalls, caches, firePush, fireClick, fireActivate };
}

{
  const sw = loadSW();
  ok("sw 핸들러 등록: push/notificationclick/activate", typeof sw.handlers.push === "function" && typeof sw.handlers.notificationclick === "function" && typeof sw.handlers.activate === "function");

  await sw.firePush({ title: "호남안전ON", body: "오늘도 안전! 안전 메시지 확인하세요.", data: { type: "daily_check", date: "2027-01-02", time: "04:00", repeatRound: 1 } });
  ok("푸시 1차: showNotification 호출", sw.notifications.length === 1);
  ok("푸시 1차: 카운트 0→1 · setAppBadge(1)", sw.badgeCalls.length === 1 && sw.badgeCalls[0] === 1, JSON.stringify(sw.badgeCalls));
  ok("푸시 1차: Cache Storage 카운트 1", (await B.readBadgeStoreCount({ caches: sw.caches })) === 1);

  await sw.firePush({ title: "호남안전ON", body: "[재알림 1차] 오늘도 안전! 안전 메시지 확인하세요.", data: { type: "daily_check", date: "2027-01-02", time: "04:00", repeatRound: 2 } });
  ok("푸시 2차: 카운트 1→2 · setAppBadge(2)", sw.badgeCalls.length === 2 && sw.badgeCalls[1] === 2, JSON.stringify(sw.badgeCalls));
  ok("푸시 2차: Cache Storage 카운트 2", (await B.readBadgeStoreCount({ caches: sw.caches })) === 2);

  // 알림 클릭 → 카운트 유지(clear 호출 없음 · setAppBadge 추가 호출 없음)
  await sw.fireClick({ url: "https://honam-safety-on.web.app/app/?mode=vehicle&go=check", date: "2027-01-02", time: "04:00" });
  ok("notificationclick: 앱 열기(openWindow) 호출", sw.opened.length === 1 && String(sw.opened[0]).includes("go=check"));
  ok("notificationclick: 배지 카운트 유지(clear 0 · setAppBadge 그대로 2회)", sw.clearCalls.length === 0 && sw.badgeCalls.length === 2);
  ok("notificationclick: Cache Storage 카운트 그대로 2", (await B.readBadgeStoreCount({ caches: sw.caches })) === 2);

  // 명시적 badgeCount 우선
  await sw.firePush({ title: "호남안전ON", body: "긴급", badgeCount: 7, data: { type: "urgent_message", msgId: "m1", round: 1 } });
  ok("푸시(badgeCount=7): 저장 카운트 7 · setAppBadge(7)", (await B.readBadgeStoreCount({ caches: sw.caches })) === 7 && sw.badgeCalls[sw.badgeCalls.length - 1] === 7, JSON.stringify(sw.badgeCalls));
  await sw.firePush({ title: "호남안전ON", body: "긴급2", data: { type: "urgent_message", msgId: "m2", round: 1, badgeCount: 3 } });
  ok("푸시(data.badgeCount=3): 저장 카운트 3 · setAppBadge(3)", (await B.readBadgeStoreCount({ caches: sw.caches })) === 3 && sw.badgeCalls[sw.badgeCalls.length - 1] === 3, JSON.stringify(sw.badgeCalls));
  await sw.firePush({ title: "호남안전ON", body: "일반", data: { type: "daily_check" } });
  ok("badgeCount 없는 다음 푸시: 3→4", (await B.readBadgeStoreCount({ caches: sw.caches })) === 4 && sw.badgeCalls[sw.badgeCalls.length - 1] === 4);

  // activate: 이전 캐시 삭제, CACHE·BADGE_STORE 보존
  await sw.caches.open("honam-safety-on-pwa-v1200-1");
  await sw.caches.open("honam-safety-on-pwa-v1235-1");
  await sw.caches.open("honam-badge-store-v1");
  await sw.fireActivate();
  const keys = await sw.caches.keys();
  ok("activate: 옛 캐시 삭제 · 새 CACHE 와 BADGE_STORE 보존", !keys.includes("honam-safety-on-pwa-v1200-1") && keys.includes("honam-safety-on-pwa-v1235-1") && keys.includes("honam-badge-store-v1"), JSON.stringify(keys));
  ok("activate 후 배지 저장소 카운트 유지 4", (await B.readBadgeStoreCount({ caches: sw.caches })) === 4);
}

// 미지원 등록(구형 브라우저): setAppBadge 없음 → 알림은 정상 표시, throw 없음
{
  const sw = loadSW({ withBadgeApi: false });
  let threw = false;
  try { await sw.firePush({ title: "호남안전ON", body: "오늘도 안전! 안전 메시지 확인하세요.", data: { type: "daily_check" } }); } catch { threw = true; }
  ok("미지원 SW: 푸시 처리 throw 없음 · 알림 표시", threw === false && sw.notifications.length === 1);
  ok("미지원 SW: 저장 카운트는 +1(1)", (await B.readBadgeStoreCount({ caches: sw.caches })) === 1);
  ok("미지원 SW: setAppBadge 호출 없음", sw.badgeCalls.length === 0);
}

console.log(`\n${pass}/${pass + fail} PASS`);
process.exit(fail ? 1 : 0);
