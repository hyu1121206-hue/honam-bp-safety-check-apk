// v1.2.36: Firestore 무료 일일 읽기(50,000건) 방어 — 메모리 조회 캐시 (추가 읽기 0원)
//  · 날짜·탭 왕복 시 이미 불러온 동일 날짜/월 조회 결과를 기본 3분(TTL) 동안 메모리에서 재사용합니다.
//  · 명시적 [↻ 새로고침]·작성/수정/삭제(쓰기) 시 즉시 무효화(clear)합니다.
//  · 서버·저장소 저장 없음(브라우저 메모리 Map 전용) — 개인정보·비밀값 저장 안 함.
export const DEFAULT_QUERY_CACHE_TTL_MS = 3 * 60 * 1000; // 3분 (3~5분 범위)

const store = new Map(); // key -> { value, expiresAt, savedAt }
let nowProvider = () => Date.now();

function currentNow(explicit) {
  if (explicit != null) return Number(explicit);
  try { return Number(nowProvider()) || 0; } catch { return Date.now(); }
}

/** 캐시에서 값 조회 — 없거나 만료(expiresAt <= now)면 undefined */
export function cacheGet(key, now) {
  if (!key) return undefined;
  const hit = store.get(key);
  if (!hit) return undefined;
  if (currentNow(now) >= hit.expiresAt) { store.delete(key); return undefined; }
  return hit.value;
}

/** 캐시 저장 — ttlMs 기본 3분 */
export function cacheSet(key, value, { ttlMs = DEFAULT_QUERY_CACHE_TTL_MS, now } = {}) {
  if (!key) return value;
  const t = currentNow(now);
  store.set(key, { value, savedAt: t, expiresAt: t + Math.max(0, Number(ttlMs) || 0) });
  return value;
}

/** 캐시 조회 → 없으면 loader 실행 후 저장. loader 실패(throw)는 캐시하지 않고 그대로 전파 */
export async function cachedQuery(key, loader, { ttlMs = DEFAULT_QUERY_CACHE_TTL_MS, now } = {}) {
  const hit = cacheGet(key, now);
  if (hit !== undefined) return hit;
  const value = await loader();
  cacheSet(key, value, { ttlMs, now });
  return value;
}

/** prefix 가 비어 있으면 전체 삭제 · 아니면 해당 접두사 키만 삭제 */
export function cacheInvalidate(prefix = "") {
  if (!prefix) { const n = store.size; store.clear(); return n; }
  let n = 0;
  for (const k of Array.from(store.keys())) {
    if (String(k).startsWith(prefix)) { store.delete(k); n += 1; }
  }
  return n;
}

/** 전체 캐시 비우기 (쓰기·명시적 새로고침) */
export function cacheClear() { const n = store.size; store.clear(); return n; }

export function cacheSize(now) {
  if (now == null) return store.size;
  for (const [k, v] of Array.from(store.entries())) if (currentNow(now) >= v.expiresAt) store.delete(k);
  return store.size;
}

export function cacheKeys() { return Array.from(store.keys()); }
export function cacheTtlDefaultMs() { return DEFAULT_QUERY_CACHE_TTL_MS; }

/** 테스트용 — 현재 시각 공급자 주입 */
export function __setCacheNowForTest(fn) { nowProvider = typeof fn === "function" ? fn : () => Date.now(); }
export function __resetCacheForTest() { store.clear(); nowProvider = () => Date.now(); }
