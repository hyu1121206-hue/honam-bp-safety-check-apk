package com.namwon.safetycheck.service

import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationManagerCompat
import com.namwon.safetycheck.data.BadgeRules

/**
 * v1.2.34: 홈 화면 아이콘 미확인 알림 배지(Android 알림 배지/도트) 도우미
 *
 * - 알림 채널은 NotificationHelper 의 `.setShowBadge(true)` 로 배지 허용
 * - 알림을 띄울 때마다 미확인 카운트를 +1 → NotificationCompat.Builder.setNumber(count) 로 숫자 배지 적용
 * - 앱 안에서 미확인 개수가 0이 될 때(긴급 메시지 확인 · 오늘안전다짐 제출 완료 · 로그아웃)
 *   clearAll() → NotificationManager.cancelAll() + 카운트 0 → 런처 도트/숫자 배지 자동 해제
 * - 추가 서버 호출 없이 단말 자체 알림 상태로만 관리합니다(0원 · Firestore 읽기 0).
 */
object BadgeHelper {
    private const val PREFS = "safety_badge_prefs"
    private const val KEY_UNREAD = "unread_count"
    private const val KEY_IDS = "posted_notify_ids"

    private fun ids(context: Context): Set<Int> =
        runCatching { prefs(context).getStringSet(KEY_IDS, emptySet())?.mapNotNull { it.toIntOrNull() }?.toSet() ?: emptySet() }
            .getOrDefault(emptySet())

    private fun saveIds(context: Context, ids: Set<Int>) {
        runCatching { prefs(context).edit().putStringSet(KEY_IDS, ids.map { it.toString() }.toSet()).apply() }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun getUnread(context: Context): Int =
        runCatching { BadgeRules.normalize(prefs(context).getInt(KEY_UNREAD, 0)) }.getOrDefault(0)

    /** 알림 1건 발행 직전 호출 — 같은 알림 ID 교체면 누적하지 않고, 새 알림이면 +1 (setNumber 에 넣을 값) */
    fun incrementUnread(context: Context): Int {
        val next = BadgeRules.nextUnread(getUnread(context))
        runCatching { prefs(context).edit().putInt(KEY_UNREAD, next).apply() }
        return next
    }

    /** v1.2.35: 알림 ID를 추적해 교체(replace)에는 +1 하지 않는다 */
    fun countForNotify(context: Context, notifyId: Int): Int {
        val cur = ids(context)
        val replaced = cur.contains(notifyId)
        val next = BadgeRules.nextUnreadForPost(getUnread(context), replaced)
        runCatching { prefs(context).edit().putInt(KEY_UNREAD, next).apply() }
        saveIds(context, cur + notifyId)
        return next
    }

    /** 앱 안에서 미확인 개수가 0이 될 때 — 모든 알림 취소 + 카운트 0 (런처 배지 해제) */
    fun clearAll(context: Context) {
        runCatching { prefs(context).edit().putInt(KEY_UNREAD, 0).putStringSet(KEY_IDS, emptySet()).apply() }
        runCatching { NotificationManagerCompat.from(context.applicationContext).cancelAll() }
    }

    /** v1.2.35: 현재 떠 있는 알림 수와 카운트를 정확히 동기화(앱 복귀 시) — 0이면 카운트 0 + cancelAll() */
    fun reconcile(context: Context): Int {
        val activeIds = runCatching {
            val nm = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.activeNotifications?.map { it.id }?.toSet() ?: emptySet()
        }.getOrDefault(emptySet())
        val cur = getUnread(context)
        val fixed = BadgeRules.reconcileStored(cur, activeIds.size)
        if (fixed != cur || activeIds != ids(context)) {
            runCatching { prefs(context).edit().putInt(KEY_UNREAD, fixed).putStringSet(KEY_IDS, activeIds.map { it.toString() }.toSet()).apply() }
        }
        if (fixed == 0) {
            runCatching { NotificationManagerCompat.from(context.applicationContext).cancelAll() }
        }
        return fixed
    }
}
