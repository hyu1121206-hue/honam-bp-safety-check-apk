package com.namwon.safetycheck.data

/**
 * v1.2.3: 계절 × 주간/야간 자동 입력 템플릿 (실시간 기온·날씨는 제외).
 *
 * 웹앱 `docs/app/js/config.js` 의 `seasonalSafetyTemplate()` 과 같은 문구를 사용합니다.
 *  - 상시 고정 필수 수칙(계절·주야 무관): 교차로 운전수칙 · 도로교통법규 · 도로 제한속도 · 졸음운전 지침 ·
 *    통신기기 조작 금지 · 현장 작업 안전
 *  - 야간(19:00~06:59) 전용 추가: 심야 지연출발 지침(01시 이후) · 산간·외곽 야생동물 출현 대비
 *  - 계절별(선택한 날짜의 월 기준): 겨울(12~2월) · 봄(3~5월) · 여름(6~8월) · 가을(9~11월)
 *  - 문구는 최대 5칸(MAX_SAFETY_MESSAGES) 안에 모두 들어가도록 묶습니다. 소팀장이 그대로 보내거나 원하는 칸만 수정할 수 있습니다.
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

private val SEASON_LINES = mapOf(
    "winter" to "기온 하강 도로 결빙·블랙아이스·교량/그늘진 도로 서행, 눈·비·제설 미완료 구간 무리한 진입 금지, 승하차 시 미끄럼·발밑 확인.",
    "spring" to "아침 짙은 안개·황사/미세먼지 시야 확보, 춘곤증 졸음운전 주의, 해빙기 낙석·배수로·현장 주변 확인.",
    "summer" to "폭염·열사병 예방 충분한 수분 섭취·휴식, 장마/국지성 호우 침수 구간 우회 및 감전 주의, 타이어 과열/펑크 점검.",
    "autumn" to "일교차 짙은 안개·낙엽 미끄럼 주의, 조기 일몰 전방 주시 및 전조등 점등, 산간 외곽 야생동물 출현 주의.",
)

private val SEASONAL_FIXED_COMMON = listOf(
    "교차로 운전수칙 준수 — 일시정지 · 우회전 보행자 확인 · 신호 준수",
    "도로교통법규 철저 준수",
    "도로 제한속도 준수 — 감속 운행 · 급가속/급제동 금지",
)

private val SEASONAL_FIXED_DUTIES = listOf(
    "졸음운전 지침 — 신호 지령 시 반드시 관제에 출동 보고 후 출동할 것. 출동 보고 누락 절대 금지.",
    "통신기기 조작 금지 — 운행 중 휴대전화 및 통신기기 조작 금지 (안전한 장소 정차 후 진행).",
    "현장 작업 안전 — 사다리 작업 시 아웃트리거 완전 전개·고정 및 안전모 착용 필수. 당사 지정 사다리 외 절대 사용 금지.",
)

private const val SEASONAL_NIGHT_LATE_START =
    "심야 지연출발 지침 — 01시 이후 심야 지연출발은 휴게시간 사용 외 소명 불가. 이유 불문 즉시 출발하지 않을 경우 관제에 사유를 예외 없이 즉시 보고."
private const val SEASONAL_NIGHT_WILDLIFE =
    "산간·외곽도로 야생동물 갑작스러운 출현 대비, 급격한 핸들 조작 삼가."
private const val SEASONAL_FIXED_TAIL = "당일 기상·도로 상태 확인 후 운행"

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
    val seasonLine = SEASON_LINES[seasonKey] ?: SEASON_LINES.getValue("winter")
    val period = safetyDayNightKey(time)
    val isNight = period == "night"
    val periodLabel = if (isNight) "야간" else "주간"
    val header = if (isNight) "【$seasonLabel 야간 근무 안전 당부】" else "【$seasonLabel 주간 안전 키워드】"
    val messages = if (isNight) {
        listOf(
            (listOf(header) + SEASONAL_FIXED_COMMON).joinToString("\n"),
            SEASONAL_FIXED_DUTIES.joinToString("\n"),
            SEASONAL_NIGHT_LATE_START,
            listOf(seasonLine, SEASONAL_NIGHT_WILDLIFE).joinToString("\n"),
            SEASONAL_FIXED_TAIL,
        )
    } else {
        listOf(
            (listOf(header) + SEASONAL_FIXED_COMMON).joinToString("\n"),
            listOf(SEASONAL_FIXED_DUTIES[0], SEASONAL_FIXED_DUTIES[1]).joinToString("\n"),
            SEASONAL_FIXED_DUTIES[2],
            seasonLine,
            SEASONAL_FIXED_TAIL,
        )
    }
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
