package com.namwon.safetycheck.data

/**
 * v1.2.36: Firestore 무료 일일 읽기(50,000건) 방어 — 메모리 조회 캐시 (추가 읽기 0원)
 *
 * - 날짜·탭 왕복 시 이미 불러온 동일 날짜/월 조회 결과를 기본 3분(TTL) 동안 메모리에서 재사용합니다.
 * - 명시적 [↻ 새로고침]·작성/수정/삭제(쓰기) 시 즉시 무효화(clear)합니다.
 * - 서버·디스크 저장 없음(프로세스 메모리 HashMap 전용) — 개인정보·비밀값 저장 안 함.
 */
object QueryCache {
    const val DEFAULT_TTL_MS: Long = 3 * 60 * 1000L // 3분 (3~5분 범위)

    private data class Entry(val value: Any?, val expiresAt: Long)

    private val store = HashMap<String, Entry>()

    @Volatile
    var nowProvider: () -> Long = { System.currentTimeMillis() }

    fun <T> get(key: String): T? {
        val e = store[key] ?: return null
        if (nowProvider() >= e.expiresAt) { store.remove(key); return null }
        @Suppress("UNCHECKED_CAST")
        return e.value as T
    }

    fun put(key: String, value: Any?, ttlMs: Long = DEFAULT_TTL_MS) {
        store[key] = Entry(value, nowProvider() + maxOf(0L, ttlMs))
    }

    /** 캐시 조회 → 없으면 loader 실행 후 저장. loader 예외는 캐시하지 않고 그대로 전파 */
    suspend fun <T> getOrLoad(key: String, ttlMs: Long = DEFAULT_TTL_MS, loader: suspend () -> T): T {
        val hit = store[key]
        val now = nowProvider()
        if (hit != null) {
            if (now < hit.expiresAt) {
                @Suppress("UNCHECKED_CAST")
                return hit.value as T
            }
            store.remove(key)
        }
        val value = loader()
        store[key] = Entry(value, nowProvider() + maxOf(0L, ttlMs))
        return value
    }

    /** prefix 가 비어 있으면 전체 삭제 · 아니면 해당 접두사 키만 삭제 */
    fun invalidate(prefix: String = ""): Int {
        if (prefix.isEmpty()) { val n = store.size; store.clear(); return n }
        var n = 0
        val it = store.keys.iterator()
        while (it.hasNext()) { if (it.next().startsWith(prefix)) { it.remove(); n++ } }
        return n
    }

    /** 전체 캐시 비우기 (쓰기·명시적 새로고침) */
    fun clear(): Int { val n = store.size; store.clear(); return n }

    fun size(nowMs: Long? = null): Int {
        if (nowMs == null) return store.size
        val it = store.entries.iterator()
        while (it.hasNext()) { if (nowMs >= it.next().value.expiresAt) it.remove() }
        return store.size
    }

    fun keys(): List<String> = store.keys.toList()

    fun resetForTest() { store.clear(); nowProvider = { System.currentTimeMillis() } }
}
