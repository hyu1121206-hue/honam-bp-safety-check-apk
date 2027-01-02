package com.namwon.safetycheck.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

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

    /** 차량(BP) 미확인 알림 개수 = 미확인 긴급 메시지 + 교대 기준 미제출 회차 + (오늘안전다짐 미제출 시 +1) + 정기점검 미제출 */
    fun vehicleUnreadCount(urgentPending: Int, unsubmittedRounds: Int, pledgeMissing: Boolean, missingInspections: Int = 0): Int =
        normalize(normalize(urgentPending) + normalize(unsubmittedRounds) + normalize(missingInspections) + if (pledgeMissing) 1 else 0)

    /* ======================= v1.2.36: 교대 시간 기준 배지 · 정기점검 미제출 배지 ======================= */
    private val KST: ZoneId = ZoneId.of("Asia/Seoul")
    private val TIME_RE = Regex("^(\\d{1,2}):(\\d{2})$")
    private val DATE_RE = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$")

    data class ShiftWindow(val shift: String, val startMs: Long, val endMs: Long)

    private fun atKstMs(date: LocalDate, hour: Int): Long =
        date.atTime(hour, 0).atZone(KST).toInstant().toEpochMilli()

    /** 회차 예정 시각(날짜+HH:mm)의 교대 구간 — 주간 07:00~19:00 · 야간 19:00~다음 날 07:00 */
    fun shiftWindowFor(dateStr: String, time: String): ShiftWindow? {
        val t = TIME_RE.matchEntire((time ?: "").trim()) ?: return null
        val dm = DATE_RE.matchEntire((dateStr ?: "").trim()) ?: return null
        val d = runCatching { LocalDate.of(dm.groupValues[1].toInt(), dm.groupValues[2].toInt(), dm.groupValues[3].toInt()) }.getOrNull() ?: return null
        val mins = t.groupValues[1].toInt() * 60 + t.groupValues[2].toInt()
        return when {
            mins in 420 until 1140 -> ShiftWindow("day", atKstMs(d, 7), atKstMs(d, 19))
            mins >= 1140 -> ShiftWindow("night", atKstMs(d, 19), atKstMs(d.plusDays(1), 7))
            else -> ShiftWindow("night", atKstMs(d.minusDays(1), 19), atKstMs(d, 7))
        }
    }

    /** 지금이 이 회차의 교대 배지 구간 안인지 (구간이 끝나면 배지 리셋 · 기록엔 미제출로 남음) */
    fun isRoundBadgeActive(nowMs: Long, dateStr: String, time: String): Boolean {
        val w = shiftWindowFor(dateStr, time) ?: return false
        return nowMs >= w.startMs && nowMs < w.endMs
    }

    /** 배지에 포함할 미제출 회차 수 — 발송 완료(또는 오늘 예약) & 미제출 & 교대 구간 안 */
    fun countBadgeUnsubmittedRounds(rounds: List<SafetyRound>, nowMs: Long, todayStr: String): Int {
        var n = 0
        for (r in rounds) {
            val sc = r.schedule ?: continue
            if (r.isSubmitted) continue
            val date = sc.date.ifBlank { todayStr }
            val sentish = sc.status == "sent" || r.isSent || (date == todayStr && sc.status == "scheduled")
            if (!sentish) continue
            if (isRoundBadgeActive(nowMs, date, r.time)) n += 1
        }
        return n
    }

    fun kstDate(nowMs: Long): LocalDate = Instant.ofEpochMilli(nowMs).atZone(KST).toLocalDate()

    /** 지금 배지에 잡히는 정기점검 종류 — 소화기(1·4·7·10월 1~10일) · 블랙박스(매월 15일~말일) */
    fun dueInspectionBadgeKinds(nowMs: Long): List<String> {
        val d = kstDate(nowMs)
        val out = mutableListOf<String>()
        if (d.monthValue in listOf(1, 4, 7, 10) && d.dayOfMonth in 1..10) out += "extinguisher"
        if (d.dayOfMonth >= 15) out += "blackbox"
        return out
    }

    fun hasInspectionForBadge(inspections: List<MonthlyInspection>, type: String, nowMs: Long): Boolean {
        val d = kstDate(nowMs)
        val month = "%04d-%02d".format(d.year, d.monthValue)
        val quarter = "%04d-Q%d".format(d.year, (d.monthValue - 1) / 3 + 1)
        return inspections.any { it.type == type && (if (type == "extinguisher") it.quarter == quarter else it.month == month) }
    }

    /** 차량 1대 — 미제출 정기점검 배지 +1 (소화기 +1 · 블랙박스 +1 · 업로드 시 즉시 해제) */
    fun countPendingInspectionBadges(inspections: List<MonthlyInspection>, nowMs: Long): Int =
        dueInspectionBadgeKinds(nowMs).count { !hasInspectionForBadge(inspections, it, nowMs) }

    /** 관리자 범위 — 미제출 차량이 1대라도 있는 점검 종류마다 +1 (소화기 +1 · 블랙박스 +1) */
    fun countPendingInspectionBadgesForVehicles(inspections: List<MonthlyInspection>, vehicles: List<Vehicle>, nowMs: Long): Int {
        val byV = inspections.groupBy { it.vehicleId }
        var n = 0
        for (k in dueInspectionBadgeKinds(nowMs)) {
            if (vehicles.any { v -> !hasInspectionForBadge(byV[v.id] ?: emptyList(), k, nowMs) }) n += 1
        }
        return n
    }
}
