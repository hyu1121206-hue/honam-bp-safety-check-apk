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
     * 앱 복귀 시 저장 카운트 재동기화:
     *  · 떠 있는 알림이 0건 → 0 (사용자가 알림을 모두 눌러/지워서 확인한 상태)
     *  · 저장 카운트가 0인데 활성 알림이 있으면(백그라운드 자동 표시 알림 등) 활성 개수로 보정
     *  · 그 외에는 저장 카운트 유지
     */
    fun reconcileStored(current: Int, activeNotifications: Int): Int {
        val active = normalize(activeNotifications)
        if (active <= 0) return 0
        val cur = normalize(current)
        return if (cur <= 0) active else cur
    }

    /** 차량(BP) 미확인 알림 개수 = 미확인 긴급 메시지 + 발송된 미제출 회차 + (오늘안전다짐 미제출 시 +1) */
    fun vehicleUnreadCount(urgentPending: Int, unsubmittedRounds: Int, pledgeMissing: Boolean): Int =
        normalize(normalize(urgentPending) + normalize(unsubmittedRounds) + if (pledgeMissing) 1 else 0)
}
