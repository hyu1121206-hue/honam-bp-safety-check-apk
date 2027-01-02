// v1.2.34: 홈 화면 아이콘 미확인 알림 배지 (Badging API — 서버비·Firestore 읽기 추가 0원)
//
//  · 지원 환경(iOS 16.4+ 홈 화면 추가 PWA · Chrome/Edge · 삼성 인터넷): navigator.setAppBadge(count) / navigator.clearAppBadge()
//    → 미지원 브라우저에서는 조용히 no-op (콘솔 에러 금지).
//  · 서비스워커(sw.js)가 푸시 수신 시 카운트를 +1 할 수 있도록, 숫자를 Cache Storage(BADGE_STORE)에 같이 저장합니다.
//  · 화면(차량·관리자)은 지금 메모리에 이미 불러온 데이터만으로 정확한 개수를 계산해 syncAppBadge(count) 로 재동기화합니다.
//    (0 이면 clearAppBadge() 로 해제 · Firestore 추가 쿼리 없음)

export const BADGE_STORE = "honam-badge-store-v1";
export const BADGE_KEY = "https://honam-badge.local/count";
export const BADGE_MAX_COUNT = 999;
export const DISASTER_SEEN_KEY = "honam_badge_disaster_seen_v1234";

function defaultEnv() {
  return typeof globalThis !== "undefined" ? globalThis : {};
}

/** 음수·NaN·소수 → 0 이상 정수(최대 999) 로 정리 */
export function normalizeBadgeCount(value) {
  const n = Number(value);
  if (!Number.isFinite(n)) return 0;
  const i = Math.floor(n);
  if (i <= 0) return 0;
  return Math.min(i, BADGE_MAX_COUNT);
}

/** Badging API 지원 여부 (미지원이면 모든 호출이 조용히 no-op) */
export function badgeSupported(env = defaultEnv()) {
  try {
    return !!(env && env.navigator && typeof env.navigator.setAppBadge === "function");
  } catch { return false; }
}

/** 배지 적용 — count<=0 이면 clearAppBadge(), 아니면 setAppBadge(count). 절대 throw 하지 않음 */
export async function applyAppBadge(count, env = defaultEnv()) {
  const n = normalizeBadgeCount(count);
  if (!badgeSupported(env)) return "unsupported";
  try {
    if (n <= 0) {
      if (env.navigator && typeof env.navigator.clearAppBadge === "function") await env.navigator.clearAppBadge();
      return "clear";
    }
    await env.navigator.setAppBadge(n);
    return "set";
  } catch { return "error"; }
}

/* ---------------- Cache Storage 공유 카운트 (sw.js 와 동일 키) ---------------- */
export async function readBadgeStoreCount(env = defaultEnv()) {
  try {
    if (!env || !env.caches || typeof env.caches.open !== "function") return 0;
    const cache = await env.caches.open(BADGE_STORE);
    const res = await cache.match(BADGE_KEY);
    if (!res) return 0;
    const n = parseInt(await res.text(), 10);
    return normalizeBadgeCount(n);
  } catch { return 0; }
}

export async function writeBadgeStoreCount(count, env = defaultEnv()) {
  const n = normalizeBadgeCount(count);
  try {
    if (!env || !env.caches || typeof env.caches.open !== "function") return false;
    const ResponseCtor = env.Response || (typeof Response !== "undefined" ? Response : null);
    if (!ResponseCtor) return false;
    const cache = await env.caches.open(BADGE_STORE);
    await cache.put(BADGE_KEY, new ResponseCtor(String(n), { status: 200, headers: { "Content-Type": "text/plain" } }));
    return true;
  } catch { return false; }
}

/** 정확한 개수로 재동기화 — Cache Storage(sw.js 공유) + 실제 아이콘 배지 동시 반영 */
export async function syncAppBadge(count, env = defaultEnv()) {
  const n = normalizeBadgeCount(count);
  try { await writeBadgeStoreCount(n, env); } catch {}
  try { await applyAppBadge(n, env); } catch {}
  return n;
}

/* ---------------- 현재 화면 카운터 + 앱 복귀 시 재동기화 ---------------- */
let counterProvider = null;

export function setBadgeCounter(fn) {
  counterProvider = typeof fn === "function" ? fn : null;
  return counterProvider;
}
/** 해제 — fn 을 넘기면 그 화면이 등록한 카운터일 때만 해제(다음 화면 카운터 보호) */
export function clearBadgeCounter(fn) {
  if (fn && counterProvider !== fn) return false;
  counterProvider = null;
  return true;
}
export function getActiveBadgeCounter() { return counterProvider; }

/** 현재 화면 카운터 기준으로 배지 재동기화 (visibilitychange / pageshow / 상태 변경 시 호출) */
export async function refreshAppBadge(env = defaultEnv()) {
  let count = 0;
  try { if (counterProvider) count = normalizeBadgeCount(counterProvider()); } catch { count = 0; }
  return syncAppBadge(count, env);
}

/** 로그아웃 등 즉시 해제 — 카운터 해제 + 저장 카운트 0 + clearAppBadge */
export async function clearAppBadgeNow(env = defaultEnv()) {
  counterProvider = null;
  return syncAppBadge(0, env);
}

/** 앱 복귀(visibilitychange/pageshow/focus) 시 현재 메모리 기준 재동기화 */
export function bindBadgeLifecycle(env = defaultEnv()) {
  try {
    const doc = env.document;
    if (doc && typeof doc.addEventListener === "function") {
      doc.addEventListener("visibilitychange", () => { if (doc.visibilityState === "visible") refreshAppBadge(env); });
    }
    if (env && typeof env.addEventListener === "function") {
      env.addEventListener("pageshow", () => refreshAppBadge(env));
      env.addEventListener("focus", () => refreshAppBadge(env));
    }
    return true;
  } catch { return false; }
}

/* ---------------- 배지 개수 산정 (추가 Firestore 읽기 0 — 이미 메모리에 있는 값만) ---------------- */
/** v1.2.36: 교대 시간 기준 — 주간(07:00~18:59) 알림은 19:00까지 · 야간(19:00~06:59) 알림은 07:00까지 배지에 포함 */
function toMs(value) {
  if (value instanceof Date) return value.getTime();
  const n = Number(value);
  return Number.isFinite(n) ? n : Date.now();
}
function kstYmd(ms) {
  const t = new Date(ms + 9 * 3600 * 1000);
  return { y: t.getUTCFullYear(), m: t.getUTCMonth() + 1, d: t.getUTCDate() };
}
const pad2 = (n) => String(n).padStart(2, "0");
function dateStrKst(ms) { const p = kstYmd(ms); return `${p.y}-${pad2(p.m)}-${pad2(p.d)}`; }
function addDaysStr(dateStr, delta) {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(String(dateStr || ""));
  if (!m) return "";
  const t = new Date(Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3]) + delta));
  return `${t.getUTCFullYear()}-${pad2(t.getUTCMonth() + 1)}-${pad2(t.getUTCDate())}`;
}
/**
 * 회차 예정 시각(날짜+HH:mm)의 교대 구간 { shift: "day"|"night", startMs, endMs }
 *  · 주간 07:00~18:59 → 같은 날 07:00 ~ 19:00
 *  · 야간 19:00~06:59 → 19:00~다음 날 07:00 (00:00~06:59는 전날 19:00 시작)
 */
export function shiftWindowFor(dateStr, time) {
  const t = /^(\d{1,2}):(\d{2})$/.exec(String(time || "").trim());
  if (!t || !/^\d{4}-\d{2}-\d{2}$/.test(String(dateStr || ""))) return null;
  const mins = Number(t[1]) * 60 + Number(t[2]);
  const ts = (d, hm) => Date.parse(`${d}T${hm}:00+09:00`);
  if (mins >= 420 && mins < 1140) {
    return { shift: "day", startMs: ts(dateStr, "07:00"), endMs: ts(dateStr, "19:00") };
  }
  if (mins >= 1140) {
    const next = addDaysStr(dateStr, 1);
    return { shift: "night", startMs: ts(dateStr, "19:00"), endMs: ts(next, "07:00") };
  }
  const prev = addDaysStr(dateStr, -1);
  return { shift: "night", startMs: ts(prev, "19:00"), endMs: ts(dateStr, "07:00") };
}
/** 지금이 이 회차의 교대 배지 구간 안인지 (구간이 끝나면 배지에서 리셋 · 기록엔 미제출로 남음) */
export function isRoundBadgeActive(nowMs, dateStr, time) {
  const w = shiftWindowFor(dateStr, time);
  if (!w) return false;
  const n = toMs(nowMs);
  return n >= w.startMs && n < w.endMs;
}
/**
 * 배지에 포함할 미제출 회차 수 — 발송 완료(또는 오늘 예약) & 미제출 & 교대 구간 안
 *  rounds: [{ time, schedule: {status}, isSubmitted, roundDate|date }]
 */
export function countBadgeUnsubmittedRounds(rounds, nowMs, todayStr = "") {
  let n = 0;
  const today = todayStr || dateStrKst(toMs(nowMs));
  for (const r of rounds || []) {
    const sc = r && r.schedule;
    if (!sc || r.isSubmitted) continue;
    const date = r.roundDate || r.date || sc.date || today;
    const sentish = sc.status === "sent" || r.isSent || (date === today && sc.status === "scheduled");
    if (!sentish) continue;
    const time = r.time || sc.time || "";
    if (isRoundBadgeActive(nowMs, date, time)) n += 1;
  }
  return n;
}
/** v1.2.36: 지금 배지에 잡히는 정기점검 종류 — 소화기(1·4·7·10월 1~10일) · 블랙박스(매월 15일~말일) */
export function dueInspectionBadgeKinds(nowMs) {
  const p = kstYmd(toMs(nowMs));
  const out = [];
  if ([1, 4, 7, 10].includes(p.m) && p.d >= 1 && p.d <= 10) out.push("extinguisher");
  if (p.d >= 15) out.push("blackbox");
  return out;
}
/** 이번 기간 점검 기록 존재 여부 (소화기=분기 · 블랙박스=월) */
export function hasInspectionForBadge(inspections, type, nowMs) {
  const p = kstYmd(toMs(nowMs));
  const month = `${p.y}-${pad2(p.m)}`;
  const quarter = `${p.y}-Q${Math.floor((p.m - 1) / 3) + 1}`;
  return (inspections || []).some((i) => i && i.type === type && (type === "extinguisher" ? i.quarter === quarter : i.month === month));
}
/** 차량 1대 — 미제출 정기점검 배지 +1 (소화기 +1 · 블랙박스 +1 · 업로드 시 즉시 해제) */
export function countPendingInspectionBadges(inspections, nowMs) {
  let n = 0;
  for (const k of dueInspectionBadgeKinds(nowMs)) if (!hasInspectionForBadge(inspections, k, nowMs)) n += 1;
  return n;
}
/** 관리자 범위 — 미제출 차량이 1대라도 있는 점검 종류마다 +1 (소화기 +1 · 블랙박스 +1) */
export function countPendingInspectionBadgesForVehicles(inspections, vehicles, nowMs) {
  const list = vehicles || [];
  let n = 0;
  for (const k of dueInspectionBadgeKinds(nowMs)) {
    const byV = new Map();
    for (const i of inspections || []) {
      if (!i || i.type !== k) continue;
      if (!byV.has(i.vehicleId)) byV.set(i.vehicleId, []);
      byV.get(i.vehicleId).push(i);
    }
    if (list.some((v) => !hasInspectionForBadge(byV.get(v.id) || [], k, nowMs))) n += 1;
  }
  return n;
}
/** 차량(BP): 미확인 긴급 메시지 + 교대 기준 미제출 회차 + (현재 교대 오늘안전다짐 미제출이면 +1) + 미제출 정기점검 */
export function computeVehicleBadgeCount({ urgentPending = 0, unsubmittedRounds = 0, pledgeMissing = false, missingInspections = 0 } = {}) {
  const u = Math.max(0, Math.floor(Number(urgentPending) || 0));
  const r = Math.max(0, Math.floor(Number(unsubmittedRounds) || 0));
  const m = Math.max(0, Math.floor(Number(missingInspections) || 0));
  return normalizeBadgeCount(u + r + m + (pledgeMissing ? 1 : 0));
}

/** 관리자(소팀장·본부·마스터): 미제출 회차 + 현재 교대 오늘안전다짐 미작성 + 새 중대재해 알림(로컬 lastSeen 이후) + 미제출 정기점검 */
export function computeManagerBadgeCount({ unsubmittedRounds = 0, missingPledges = 0, newDisasterAlerts = 0, missingInspections = 0 } = {}) {
  const a = Math.max(0, Math.floor(Number(unsubmittedRounds) || 0));
  const b = Math.max(0, Math.floor(Number(missingPledges) || 0));
  const c = Math.max(0, Math.floor(Number(newDisasterAlerts) || 0));
  const d = Math.max(0, Math.floor(Number(missingInspections) || 0));
  return normalizeBadgeCount(a + b + c + d);
}

const managerParts = { unsubmittedRounds: 0, missingPledges: 0, newDisasterAlerts: 0, missingInspections: 0 };

/** 관리자 배지 구성값 갱신(넘긴 키만 반영) → 합계 반환 */
export function setManagerBadgeParts(parts = {}) {
  for (const k of Object.keys(managerParts)) {
    if (parts && Object.prototype.hasOwnProperty.call(parts, k)) {
      managerParts[k] = Math.max(0, Math.floor(Number(parts[k]) || 0));
    }
  }
  return getManagerBadgeCount();
}
export function getManagerBadgeParts() { return Object.assign({}, managerParts); }
export function getManagerBadgeCount() { return computeManagerBadgeCount(managerParts); }
export function resetManagerBadgeParts() {
  managerParts.unsubmittedRounds = 0;
  managerParts.missingPledges = 0;
  managerParts.newDisasterAlerts = 0;
  managerParts.missingInspections = 0;
  return 0;
}

/* ---------------- 중대재해 알림 lastSeen (localStorage) ---------------- */
export function disasterAlertKey(a) {
  if (!a) return "";
  const id = String(a.id || "").trim();
  if (id) return id;
  const date = String(a.date || "").trim();
  const title = String(a.title || "").trim();
  if (!date && !title) return "";
  if (date && title) return `${date}|${title}`;
  return date || title;
}

export function normalizeDisasterSeenKeys(raw) {
  let arr = raw;
  if (typeof raw === "string") {
    try { arr = JSON.parse(raw); } catch { arr = []; }
  }
  if (!Array.isArray(arr)) return [];
  const out = [];
  const seen = new Set();
  for (const k of arr) {
    const s = String(k == null ? "" : k).trim();
    if (!s || seen.has(s)) continue;
    seen.add(s);
    out.push(s);
  }
  return out;
}

/** 저장된 seen 키 목록 — 저장 이력이 없으면 null (첫 실행 구분) */
export function loadDisasterSeenKeys(storage = (typeof localStorage !== "undefined" ? localStorage : null)) {
  try {
    if (!storage || typeof storage.getItem !== "function") return null;
    const raw = storage.getItem(DISASTER_SEEN_KEY);
    if (raw == null) return null;
    return normalizeDisasterSeenKeys(raw);
  } catch { return null; }
}

export function saveDisasterSeenKeys(keys, storage = (typeof localStorage !== "undefined" ? localStorage : null)) {
  try {
    if (!storage || typeof storage.setItem !== "function") return false;
    storage.setItem(DISASTER_SEEN_KEY, JSON.stringify(normalizeDisasterSeenKeys(keys)));
    return true;
  } catch { return false; }
}

/** seen 이후 새 중대재해 알림 건수 */
export function countNewDisasterAlerts(alerts, seenKeys) {
  const seen = new Set(Array.isArray(seenKeys) ? seenKeys : []);
  let n = 0;
  const counted = new Set();
  for (const a of alerts || []) {
    const k = disasterAlertKey(a);
    if (!k || seen.has(k) || counted.has(k)) continue;
    counted.add(k);
    n += 1;
  }
  return n;
}

/** 중대재해 탭을 열어 이미 불러온 피드 기준 — 새 알림 수를 계산하고 전부 seen 으로 저장. 첫 실행은 0 + 전체 seen 초기화 */
export function markDisasterAlertsViewed(alerts, storage = (typeof localStorage !== "undefined" ? localStorage : null)) {
  const list = Array.isArray(alerts) ? alerts : [];
  const prev = loadDisasterSeenKeys(storage);
  const newCount = prev == null ? 0 : countNewDisasterAlerts(list, prev);
  const all = new Set(prev || []);
  for (const a of list) {
    const k = disasterAlertKey(a);
    if (k) all.add(k);
  }
  saveDisasterSeenKeys(Array.from(all), storage);
  return newCount;
}

/* ---------------- 테스트용 내부 상태 초기화 ---------------- */
export function __resetBadgeRuntimeForTest() {
  counterProvider = null;
  resetManagerBadgeParts();
}
