package com.namwon.safetycheck.data

/**
 * v1.2.4: 계절 × 주간/야간 자동 입력 템플릿 (1칸 = 1핵심 항목 · 실시간 기온·날씨는 제외).
 *
 * 웹앱 `docs/app/js/config.js` 의 `seasonalSafetyTemplate()` 과 같은 문구를 사용합니다.
 *  5칸(MAX_SAFETY_MESSAGES) 고정 · 머리말 없이 짧고 또렷한 1~2줄 항목만 채웁니다.
 *   1) 교차로 운전수칙 · 도로교통법규 · 제한속도 준수
 *   2) 관제 출동 보고 후 출발 (야간: + 01시 이후 심야 지연출발 즉시 사유 보고)
 *   3) 운행 중 휴대전화·무전기 조작 금지 (정차 후 사용)
 *   4) 계절별 핵심 주의 1줄 (야간: + 산간·외곽 야생동물 출현 주의)
 *   5) 사다리 아웃트리거 완전 전개 · 안전모 착용 필수 · 당사 지정 사다리만 사용
 *  - 계절별(선택한 날짜의 월 기준): 겨울(12~2월) · 봄(3~5월) · 여름(6~8월) · 가을(9~11월)
 */
data class SeasonalSafetyTemplate(
    val key: String,          // 예: "winter_night"
    val seasonKey: String,    // winter | spring | summer | autumn
    val seasonLabel: String,  // 겨울 | 봄 | 여름 | 가을
    val period: String,       // day | night
    val periodLabel: String,  // 주간 | 야간
    val title: String,        // 예: "겨울 야간"
    val header: String,       // 예: "【겨울 야간 근무 안전 당부】"
    val messages: List<String>,
)

private val SEASON_LABELS = mapOf(
    "winter" to "겨울",
    "spring" to "봄",
    "summer" to "여름",
    "autumn" to "가을",
)

private data class SeasonLines(val day: String, val night: String)

private val SEASON_LINES = mapOf(
    "winter" to SeasonLines(
        day = "결빙·블랙아이스 구간 감속, 제설 미완료 구간 진입 금지",
        night = "결빙·블랙아이스 구간 감속, 제설 미완료 구간 진입 금지",
    ),
    "spring" to SeasonLines(
        day = "안개·황사 대비 시야 확보, 춘곤증 졸음운전·해빙기 낙석 주의",
        night = "안개·춘곤증 졸음운전·해빙기 낙석 주의",
    ),
    "summer" to SeasonLines(
        day = "폭염 시 수분 섭취·휴식, 장마 침수 구간 우회·감전 주의",
        night = "폭염 시 수분 섭취·휴식, 장마 침수 구간 우회·감전 주의",
    ),
    "autumn" to SeasonLines(
        day = "일교차 안개·낙엽 미끄럼 주의, 조기 일몰 전조등 점등",
        night = "일교차 안개·낙엽 미끄럼 주의, 조기 일몰 전조등 점등",
    ),
)

private const val SEASONAL_ITEM_INTERSECTION =
    "교차로 운전수칙 · 도로교통법규 · 제한속도 준수 — 일시정지·보행자 확인, 감속 운행"
private const val SEASONAL_ITEM_DISPATCH_DAY =
    "관제 출동 보고 후 출발 — 신호 지령 시 출동 보고 누락 금지"
private const val SEASONAL_ITEM_DISPATCH_NIGHT =
    "관제 출동 보고 후 출발 — 01시 이후 심야 지연출발은 즉시 사유 보고"
private const val SEASONAL_ITEM_PHONE =
    "운행 중 휴대전화·무전기 조작 금지 (반드시 정차 후 사용)"
private const val SEASONAL_ITEM_WILDLIFE =
    "산간·외곽 야생동물 출현 주의 — 급핸들 조작 금지"
private const val SEASONAL_ITEM_LADDER =
    "사다리 아웃트리거 완전 전개·안전모 착용 필수 (당사 지정 사다리만 사용)"

/** 날짜(YYYY-MM-DD)의 월 기준 계절 키 */
fun safetySeasonKey(dateStr: String): String {
    val month = dateStr.drop(5).take(2).toIntOrNull() ?: return "winter"
    return when (month) {
        12, 1, 2 -> "winter"
        in 3..5 -> "spring"
        in 6..8 -> "summer"
        else -> "autumn"
    }
}

/** 발송 시각 기준 주간(07:00~18:59) / 야간(19:00~06:59) 키 — 시각 미선택이면 주간 */
fun safetyDayNightKey(time: String): String {
    val mins = TimeUtils.parseMinutes(time) ?: return "day"
    return if (mins in 420..1139) "day" else "night"
}

fun seasonalSafetyTemplate(dateStr: String, time: String): SeasonalSafetyTemplate {
    val seasonKey = safetySeasonKey(dateStr)
    val seasonLabel = SEASON_LABELS[seasonKey] ?: "겨울"
    val lines = SEASON_LINES[seasonKey] ?: SEASON_LINES.getValue("winter")
    val period = safetyDayNightKey(time)
    val isNight = period == "night"
    val periodLabel = if (isNight) "야간" else "주간"
    val header = if (isNight) "【$seasonLabel 야간 근무 안전 당부】" else "【$seasonLabel 주간 안전 키워드】"
    val seasonLine = if (isNight) listOf(lines.night, SEASONAL_ITEM_WILDLIFE).joinToString("\n")
        else lines.day
    val messages = listOf(
        SEASONAL_ITEM_INTERSECTION,
        if (isNight) SEASONAL_ITEM_DISPATCH_NIGHT else SEASONAL_ITEM_DISPATCH_DAY,
        SEASONAL_ITEM_PHONE,
        seasonLine,
        SEASONAL_ITEM_LADDER,
    )
    return SeasonalSafetyTemplate(
        key = "${seasonKey}_$period",
        seasonKey = seasonKey,
        seasonLabel = seasonLabel,
        period = period,
        periodLabel = periodLabel,
        title = "$seasonLabel $periodLabel",
        header = header,
        messages = messages.map { it.take(MAX_SAFETY_MESSAGE_LENGTH) },
    )
}
