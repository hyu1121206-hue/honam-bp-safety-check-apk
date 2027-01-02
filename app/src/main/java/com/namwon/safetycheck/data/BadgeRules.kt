package com.namwon.safetycheck.data

/**
 * v1.2.34: 홈 화면 아이콘 미확인 알림 배지 개수 규칙 (순수 함수 · 단위 테스트 가능)
 *
 * - Android 8+ 런처 정책상 기기·런처에 따라 숫자 또는 점(도트)으로 표시됩니다.
 * - 추가 서버 호출 없이 단말 자체 알림 상태(NotificationCompat.Builder.setNumber)로 관리합니다.
 *   · 알림 발행 시 미확인 카운트 +1 → setNumber(count)
 *   · 앱 안에서 미확인 개수가 0이 될 때(긴급 메시지 확인 · 오늘안전다짐 제출 · 로그아웃) cancelAll + 카운트 0
 *   · 앱 복귀 시 활성 알림 개수로 재동기화(알림이 하나도 없으면 0)
 */
object BadgeRules {
    const val MAX_COUNT = 999

    /** 음수 → 0 · 999 상한 */
    fun normalize(count: Int): Int = if (count <= 0) 0 else minOf(count, MAX_COUNT)

    /** 알림 1건 발행 시 다음 미확인 카운트 */
    fun nextUnread(current: Int): Int = normalize(normalize(current) + 1)

    /**
     * v1.2.35: 앱 복귀 시 저장 카운트 재동기화 — 실제 활성 알림 수와 정확히 동기화한다.
     *  · 떠 있는 알림이 0건 → 0 (사용자가 알림을 모두 눌러/지워서 확인한 상태 → cancelAll)
     *  · 그 외에는 활성 알림 수 그대로 (재알림·교체로 부풀려진 저장 카운트를 실제 개수로 되돌림)
     */
    fun reconcileStored(current: Int, activeNotifications: Int): Int = normalize(activeNotifications)

    /**
     * v1.2.35: 알림 1건을 띄울 때 다음 카운트.
     *  · 같은 알림 ID를 교체(replace)할 때는 누적 +1 하지 않고 저장 카운트를 유지(최소 1)
     *  · 새 알림 ID면 +1
     */
    fun nextUnreadForPost(current: Int, isReplacement: Boolean): Int {
        val cur = normalize(current)
        return if (isReplacement) maxOf(cur, 1) else nextUnread(cur)
    }

    /** 차량(BP) 미확인 알림 개수 = 미확인 긴급 메시지 + 발송된 미제출 회차 + (오늘안전다짐 미제출 시 +1) */
    fun vehicleUnreadCount(urgentPending: Int, unsubmittedRounds: Int, pledgeMissing: Boolean): Int =
        normalize(normalize(urgentPending) + normalize(unsubmittedRounds) + if (pledgeMissing) 1 else 0)
}
