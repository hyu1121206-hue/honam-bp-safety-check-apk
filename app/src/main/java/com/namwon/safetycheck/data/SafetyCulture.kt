package com.namwon.safetycheck.data

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * v1.2.35: 오늘의 안전문화 · 회차 요약 · 근무구분(CSV) 공용 순수 규칙 (단위 테스트 가능)
 *
 * - 주간근무자 작성 시간 07:00 ~ 10:00 · 야간근무자 작성 시간 19:00 ~ 21:00 (지나면 지각 제출)
 * - 이달 정기점검: 1·4·7·10월 소화기 · 15일~말일 블랙박스 · 1~2일 사다리
 * - 오늘의 안전 한 줄 슬로건: 날짜(KST) 기준 하루 하나 고정
 * - 접힘 차량 카드 회차 표시: "01:00 ✓ · 06:00 ✕" / "3/3 ✓" / "2/3 (06:00 미)" / "22:00 예정"
 * - CSV 근무구분: 스케줄 shift 값 우선, 없으면 발송 시각 KST 07:00~18:59 = 주간 · 19:00~06:59 = 야간
 */
object SafetyCulture {
    const val PLEDGE_WINDOW_DAY = "07:00 ~ 10:00"
    const val PLEDGE_WINDOW_NIGHT = "19:00 ~ 21:00"
    // v1.2.36: 대원 안전의식 문구 (대원 홈 오늘의 안전문화 + 오늘안전다짐 안내 공통)
    const val AWARENESS_TEXT = "오늘의 안전확인은 꼼꼼히! 규칙적으로 수시로 안전앱을 확인하고 안전의식을 기억해 주세요."
    // v1.2.36: 정기점검 확정 기준 안내 문구 (정기점검 각 탭·오늘의 안전문화·팝업 공통)
    val INSPECTION_RULE_TEXT = mapOf(
        "ladder" to "월 1회",
        "blackbox" to "월 1회 · 해당 월로 업데이트 후 업로드",
        "extinguisher" to "분기 점검 (1·4·7·10월) · 내용연한 + 게이지 녹색 확인",
    )

    val SLOGANS = listOf(
        "서두르지 않고, 출발 전 한 번 더 확인하기",
        "안전벨트는 출발 전, 확인은 도착 전",
        "오늘의 작은 확인이 내일의 큰 사고를 막습니다",
        "보이지 않으면 서행, 확실할 때만 출발",
        "한 번 더 살피는 습관이 안전을 만듭니다",
        "피곤하면 쉬고, 급하면 더 천천히",
        "빗길·빙판길은 평소보다 두 배 더 조심",
        "뒤차와의 거리, 오늘의 안전거리",
        "현장에서의 3초 확인, 집으로 가는 안전한 길",
        "무리한 출발보다 늦은 출발이 안전합니다",
    )

    private val KST: ZoneId = ZoneId.of("Asia/Seoul")

    data class InspectionItem(val key: String, val label: String, val text: String)
    data class RoundMark(val text: String, val tone: String) // tone: ok | miss | sched | summary-ok | summary-miss

    fun kst(nowMs: Long): Triple<Int, Int, Int> {
        val d = Instant.ofEpochMilli(nowMs).atZone(KST)
        return Triple(d.year, d.monthValue, d.dayOfMonth)
    }

    fun monthlyInspectionItems(nowMs: Long): List<InspectionItem> {
        val (_, m, d) = kst(nowMs)
        val out = mutableListOf<InspectionItem>()
        if (m in listOf(1, 4, 7, 10)) out += InspectionItem("extinguisher", "소화기", "분기 점검 (1·4·7·10월) · 내용연한+게이지 녹색")
        if (d >= 15) out += InspectionItem("blackbox", "블랙박스", "월 1회 · 해당 월로 업데이트 후 업로드")
        if (d <= 2) out += InspectionItem("ladder", "사다리", "월 1회")
        if (out.isEmpty()) out += InspectionItem("ladder", "사다리", "월 1회 · 이번 달 상시 제출")
        return out
    }

    fun monthlyInspectionLabel(nowMs: Long): String =
        monthlyInspectionItems(nowMs).joinToString(" / ") { "${it.label} 점검 · ${it.text}" }

    fun sloganFor(nowMs: Long): String {
        val d = Instant.ofEpochMilli(nowMs).atZone(KST).toLocalDate()
        val dayOfYear = d.dayOfYear - 1
        val idx = ((dayOfYear % SLOGANS.size) + SLOGANS.size) % SLOGANS.size
        return SLOGANS[idx]
    }

    /** 시각 문자열(HH:mm) → 분 (형식이 아니면 null) */
    private fun minutesOf(time: String?): Int? {
        val m = Regex("^(\\d{1,2}):(\\d{2})$").find((time ?: "").trim()) ?: return null
        return m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
    }

    /** 근무구분(주간/야간) — 스케줄 shift 우선, 없으면 발송 시각(없으면 제출 시각) 기준 KST */
    fun dutyShiftLabel(shift: String? = null, time: String? = null, submittedAtMs: Long? = null): String {
        when ((shift ?: "").trim().lowercase()) {
            "day", "주간", "daytime" -> return "주간"
            "night", "야간", "nighttime" -> return "야간"
        }
        var mins = minutesOf(time)
        if (mins == null && submittedAtMs != null && submittedAtMs > 0) {
            val k = Instant.ofEpochMilli(submittedAtMs).atOffset(ZoneOffset.ofHours(9))
            mins = k.hour * 60 + k.minute
        }
        if (mins == null) return ""
        return if (mins >= 7 * 60 && mins < 19 * 60) "주간" else "야간"
    }

    /**
     * 접힘 차량 카드 회차 표시 — 발송 회차 1~2개: "01:00 ✓ · 06:00 ✕"
     * 3개 이상: 전부 완료 "3/3 ✓" · 미제출 있으면 "2/3 (06:00 미)" (최대 2개 + 외 N건) · 예약 예정 "22:00 예정"
     */
    fun collapsedRoundMarks(rounds: List<SafetyRound>): List<RoundMark> {
        val sent = rounds.filter { it.schedule?.status == "sent" }
        val scheduled = rounds.filter { it.schedule != null && !it.isSubmitted && it.schedule.status == "scheduled" }
        val out = mutableListOf<RoundMark>()
        val missing = sent.filter { !it.isSubmitted }
        if (sent.size in 1..2) {
            sent.forEach { r -> out += RoundMark("${r.time} ${if (r.isSubmitted) "✓" else "✕"}", if (r.isSubmitted) "ok" else "miss") }
        } else if (sent.size >= 3) {
            if (missing.isEmpty()) out += RoundMark("${sent.size}/${sent.size} ✓", "summary-ok")
            else {
                val times = missing.map { it.time }.filter { it.isNotBlank() }
                val shown = times.take(2).joinToString(", ")
                val extra = if (times.size > 2) " 외 ${times.size - 2}건" else ""
                out += RoundMark("${sent.size - missing.size}/${sent.size} ($shown 미$extra)", "summary-miss")
            }
        }
        scheduled.sortedBy { it.time }.forEach { r -> out += RoundMark("${r.time} 예정", "sched") }
        return out
    }

    /** 접힘 카드 색깔 점 — 초록 완료 · 빨강 미제출 · 회색 알림 없음 · 주황 예정/지각 */
    fun dotToneOf(badgeText: String): String {
        val t = badgeText
        return when {
            t.contains("미제출") || t.contains("놓침") -> "red"
            t.contains("완료") && !t.contains("/") -> "green"
            t.contains("완료") && t.contains("/") -> "orange"
            t.contains("알림 없음") || t.contains("발송 전") || t.contains("미발송") -> "gray"
            else -> "orange"
        }
    }
}
