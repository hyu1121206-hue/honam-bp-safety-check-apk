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

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun getUnread(context: Context): Int =
        runCatching { BadgeRules.normalize(prefs(context).getInt(KEY_UNREAD, 0)) }.getOrDefault(0)

    /** 알림 1건 발행 직전 호출 — 미확인 카운트 +1 후 새 값 반환 (setNumber 에 넣을 값) */
    fun incrementUnread(context: Context): Int {
        val next = BadgeRules.nextUnread(getUnread(context))
        runCatching { prefs(context).edit().putInt(KEY_UNREAD, next).apply() }
        return next
    }

    /** 앱 안에서 미확인 개수가 0이 될 때 — 모든 알림 취소 + 카운트 0 (런처 배지 해제) */
    fun clearAll(context: Context) {
        runCatching { prefs(context).edit().putInt(KEY_UNREAD, 0).apply() }
        runCatching { NotificationManagerCompat.from(context.applicationContext).cancelAll() }
    }

    /** 현재 떠 있는 알림 개수 기준으로 카운트 재동기화(앱 복귀 시) — 알림이 하나도 없으면 0 */
    fun reconcile(context: Context): Int {
        val active = runCatching {
            val nm = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.activeNotifications?.size ?: 0
        }.getOrDefault(0)
        val cur = getUnread(context)
        val fixed = BadgeRules.reconcileStored(cur, active)
        if (fixed != cur) runCatching { prefs(context).edit().putInt(KEY_UNREAD, fixed).apply() }
        return fixed
    }
}
