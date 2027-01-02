package com.namwon.safetycheck.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * v1.2.33: 오늘안전다짐 공용 규칙 — 웹앱 v1.2.32 `docs/app/js/pledge.js` 와 100% 동일한 순수 함수 모음.
 * (Firebase·Android 의존 없음 → Kotlin 단위 테스트에서 그대로 컴파일·실행)
 *
 *  교대 기준 (KST · Asia/Seoul 고정):
 *   · 주간(day)  07:00 ~ 18:59 → shiftDate = 당일 / 정시 07:00~10:00 · 10:01~18:59 는 지각(late)
 *   · 야간(night) 19:00 ~ 익일 06:59
 *        · 19:00~23:59 → shiftDate = 당일
 *        · 00:00~06:59 → shiftDate = 전날 (같은 야간 회차가 자정을 넘어 이어짐)
 *        · 정시 19:00~21:00 · 21:01~익일 06:59 는 지각(late)
 *  문서 ID: {branchId}_{vehicleId}_{shiftDate}_{shift} (결정적 ID → 차량 진입 시 getDoc 1 read)
 */
object SafetyPledgeRules {
    const val COLLECTION = "safety_pledges"
    const val STATUS_ON_TIME = "on_time"
    const val STATUS_LATE = "late"
    const val STATUS_MISSING = "missing"
    const val SHIFT_DAY = "day"
    const val SHIFT_NIGHT = "night"

    const val MIN_NAME_CHARS = 2
    const val MAX_NAME_CHARS = 20
    const val MIN_TEXT_CHARS = 12
    const val MAX_TEXT_CHARS = 200

    /** 상단 취지 안내 (확정 문구) */
    const val INTRO = "규칙적인 안전다짐은 사고 예방의 첫걸음입니다. 근무 시작 전 직접 작성해 주세요."

    /** 보기용 예시 5개 — 터치해도 자동 입력되지 않습니다(보기 전용 텍스트 · 선택 칩/복붙 버튼 금지). */
    val EXAMPLES: List<String> = listOf(
        "오늘도 서두르지 않고 안전하게 출동하겠습니다.",
        "결빙·빗길 구간 감속 운전, 안전 우선으로 근무하겠습니다.",
        "규정 속도 지키고 안전벨트 착용 후 출발하겠습니다.",
        "야간 졸음·시야 주의하며 무사고 복귀하겠습니다.",
        "현장 작업 전 주변 위험요소부터 먼저 확인하겠습니다.",
    )

    /** 관리자 오늘 현황 상단 간략 안내 박스 문구 */
    const val ADMIN_NOTICE = "📋 오늘안전다짐: 주간 07~10시 · 야간 19~21시 (근무자 이름 + 12자 이상 직접 작성 / 시간 경과 시 지각 제출)"

    val SHIFT_LABELS: Map<String, String> = mapOf(SHIFT_DAY to "주간", SHIFT_NIGHT to "야간")
    val SHIFT_RANGES: Map<String, String> = mapOf(SHIFT_DAY to "07:00~18:59", SHIFT_NIGHT to "19:00~익일 06:59")
    val ON_TIME_RANGES: Map<String, String> = mapOf(SHIFT_DAY to "07:00~10:00", SHIFT_NIGHT to "19:00~21:00")
    val STATUS_LABELS: Map<String, String> = mapOf(STATUS_ON_TIME to "정상", STATUS_LATE to "지각", STATUS_MISSING to "미작성")
    val CSV_HEADERS: List<String> = listOf("날짜", "교대", "지사", "차량", "상태", "근무자명", "작성시각", "다짐문구")
    val SHIFTS: List<String> = listOf(SHIFT_DAY, SHIFT_NIGHT)

    /** UTF-8 BOM — 한글 엑셀에서 CSV 가 깨지지 않도록 파일 맨 앞에 붙입니다. */
    const val UTF8_BOM = "\uFEFF"

    private val KST: ZoneId = ZoneId.of("Asia/Seoul")
    private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val CLOCK_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val DATE_RE = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$")
    private val WS_RE = Regex("\\s+")
    private val NAME_ALLOWED_RE = Regex("[가-힣A-Za-z]")
    private val TEXT_ALLOWED_RE = Regex("[가-힣A-Za-z0-9]")

    /* ---------------- KST(Asia/Seoul) 기준 날짜·시각 ---------------- */
    /** KST 기준 분 단위 시각(0~1439) — 기기 시간대와 무관하게 한국 시간으로 판단 */
    fun kstMinutes(nowMs: Long): Int {
        val z = Instant.ofEpochMilli(nowMs).atZone(KST)
        return z.hour * 60 + z.minute
    }

    /** KST 기준 날짜 문자열 YYYY-MM-DD */
    fun kstDateStr(nowMs: Long = System.currentTimeMillis()): String =
        Instant.ofEpochMilli(nowMs).atZone(KST).toLocalDate().format(DATE_FMT)

    /** KST 기준 시각 HH:MM (작성 시각 표시용 — epoch ms). 0 이하이면 빈 문자열 */
    fun kstClock(ms: Long): String {
        if (ms <= 0L) return ""
        return Instant.ofEpochMilli(ms).atZone(KST).format(CLOCK_FMT)
    }

    /** "YYYY-MM-DD"의 전날 날짜 문자열 (순수 날짜 계산) */
    fun prevDateStr(dateStr: String): String {
        val m = DATE_RE.matchEntire(dateStr.trim()) ?: return ""
        return runCatching {
            LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
                .minusDays(1).format(DATE_FMT)
        }.getOrDefault("")
    }

    /* ---------------- 교대 회차 계산 ----------------
     * 06:59 → 전날 야간(late) · 07:00 → 당일 주간(on_time) · 10:00 → on_time · 10:01 → late
     * 18:59 → 주간(late) · 19:00 → 야간(on_time) · 21:00 → on_time · 21:01 → late · 00:00 → 전날 야간(late) */
    fun roundAt(nowMs: Long): PledgeRound {
        val todayK = kstDateStr(nowMs)
        val min = kstMinutes(nowMs)
        return when {
            min in (7 * 60)..(18 * 60 + 59) ->
                PledgeRound(todayK, SHIFT_DAY, if (min <= 10 * 60) STATUS_ON_TIME else STATUS_LATE, min)
            min >= 19 * 60 ->
                PledgeRound(todayK, SHIFT_NIGHT, if (min <= 21 * 60) STATUS_ON_TIME else STATUS_LATE, min)
            else ->
                PledgeRound(prevDateStr(todayK), SHIFT_NIGHT, STATUS_LATE, min)
        }
    }

    /** 결정적 문서 ID — {branchId}_{vehicleId}_{shiftDate}_{shift} (getDoc 1 read) */
    fun docId(branchId: String, vehicleId: String, shiftDate: String, shift: String): String =
        "${branchId}_${vehicleId}_${shiftDate}_${shift}"

    /** 회차 키(문서 ID) */
    fun roundDocId(branchId: String, vehicleId: String, round: PledgeRound): String =
        docId(branchId, vehicleId, round.shiftDate, round.shift)

    /* ---------------- 입력 검증 ---------------- */
    /** 근무자 이름 정리 — 앞뒤 공백 제거 + 연속 공백 1칸 */
    fun normalizeName(raw: String?): String = (raw ?: "").trim().replace(WS_RE, " ")

    /** 오늘 근무자 이름(1명) — 앞뒤 공백 제거 후 2자 이상 */
    fun validateName(raw: String?): PledgeValidation {
        val value = normalizeName(raw)
        if (value.isEmpty()) return PledgeValidation(false, value, value.length, "오늘 근무자 이름을 입력해 주세요.")
        if (value.length < MIN_NAME_CHARS) return PledgeValidation(false, value, value.length, "근무자 이름을 ${MIN_NAME_CHARS}자 이상 입력해 주세요.")
        if (value.length > MAX_NAME_CHARS) return PledgeValidation(false, value, value.length, "근무자 이름은 ${MAX_NAME_CHARS}자 이하로 입력해 주세요.")
        if (!NAME_ALLOWED_RE.containsMatchIn(value)) return PledgeValidation(false, value, value.length, "근무자 이름을 한글 또는 영문으로 입력해 주세요.")
        return PledgeValidation(true, value, value.length, "")
    }

    /** 공백을 뺀 문구 (직접 타이핑 · 공백 제외 글자 수 계산용) */
    fun compactText(raw: String?): String = (raw ?: "").replace(WS_RE, "")

    /** 공백 제외 글자 수(코드 포인트 기준) */
    fun compactLength(raw: String?): Int {
        val c = compactText(raw)
        return c.codePointCount(0, c.length)
    }

    /** 안전운전 다짐 문구 — 직접 타이핑 · 공백 제외 12자 이상 (공백·특수문자·동일문자 반복만은 차단) */
    fun validateText(raw: String?): PledgeValidation {
        val value = (raw ?: "").trim()
        val compact = compactText(raw)
        val length = compact.codePointCount(0, compact.length)
        if (length < MIN_TEXT_CHARS) {
            return PledgeValidation(false, value, length, "안전운전 다짐을 공백 제외 ${MIN_TEXT_CHARS}자 이상 직접 입력해 주세요. (현재 ${length}자)")
        }
        if (length > MAX_TEXT_CHARS) {
            return PledgeValidation(false, value, length, "다짐 문구는 ${MAX_TEXT_CHARS}자 이하로 입력해 주세요.")
        }
        if (!TEXT_ALLOWED_RE.containsMatchIn(compact)) {
            return PledgeValidation(false, value, length, "특수문자만으로는 제출할 수 없습니다. 한글·영문·숫자를 포함해 직접 작성해 주세요.")
        }
        if (compact.codePoints().distinct().count() < 3L) {
            return PledgeValidation(false, value, length, "같은 문자만 반복해서는 제출할 수 없습니다. 직접 작성해 주세요.")
        }
        return PledgeValidation(true, value, length, "")
    }

    /* ---------------- 목록 → 맵 · 조회 · 요약 ---------------- */
    /** 문서 ID(또는 branch_vehicle_shiftDate_shift 키) */
    fun pledgeKeyOf(p: SafetyPledge): String = "${p.branchId}_${p.vehicleId}_${p.shiftDate}_${p.shift}"

    fun mapPledges(list: List<SafetyPledge>): Map<String, SafetyPledge> = list.associateBy { pledgeKeyOf(it) }

    /** 차량 카드용 — 그 차량의 그 날짜 주간/야간 다짐 */
    fun pledgesForVehicleDay(map: Map<String, SafetyPledge>, branchId: String, vehicleId: String, date: String): PledgeDayPair =
        PledgeDayPair(
            day = map["${branchId}_${vehicleId}_${date}_${SHIFT_DAY}"],
            night = map["${branchId}_${vehicleId}_${date}_${SHIFT_NIGHT}"],
        )

    /** 상태별 요약 숫자 — 정시 / 지각 / 미작성 (활성 차량 × 주간·야간 = 2회차) */
    fun summarizePledges(vehicleKeys: List<Pair<String, String>>, map: Map<String, SafetyPledge>, date: String): PledgeSummary {
        var onTime = 0
        var late = 0
        var missing = 0
        for ((branchId, vehicleId) in vehicleKeys) {
            for (shift in SHIFTS) {
                val p = map["${branchId}_${vehicleId}_${date}_${shift}"]
                when {
                    p == null -> missing++
                    p.status == STATUS_LATE -> late++
                    else -> onTime++
                }
            }
        }
        return PledgeSummary(onTime, late, missing, vehicleKeys.size * 2)
    }

    /* ---------------- CSV (UTF-8 BOM 은 buildPledgeCsvFile 이 추가)
     * 컬럼: 날짜, 교대, 지사, 차량, 상태, 근무자명, 작성시각, 다짐문구  — 미작성 차량도 포함 */
    private fun csvCell(v: Any?): String = "\"" + (v?.toString() ?: "").replace("\"", "\"\"") + "\""
    private fun csvRow(cols: List<Any?>): String = cols.joinToString(",") { csvCell(it) } + "\r\n"

    fun buildPledgeCsv(
        dates: List<String>,
        branches: List<PledgeBranchRef>,
        vehicles: List<PledgeVehicleRef>,
        pledges: List<SafetyPledge>,
    ): String {
        val branchName = branches.associate { it.id to it.displayName.ifBlank { it.id } }
        val map = mapPledges(pledges)
        val active = vehicles.filter { it.active }
            .sortedWith(compareBy({ branchName[it.branchId] ?: it.branchId }, { it.callsign }))
        val sb = StringBuilder()
        sb.append(csvRow(CSV_HEADERS))
        for (date in dates) {
            for (v in active) {
                for (shift in SHIFTS) {
                    val p = map["${v.branchId}_${v.id}_${date}_${shift}"]
                    val statusText = when {
                        p == null -> STATUS_LABELS[STATUS_MISSING] ?: "미작성"
                        p.status == STATUS_LATE -> STATUS_LABELS[STATUS_LATE] ?: "지각"
                        else -> STATUS_LABELS[STATUS_ON_TIME] ?: "정상"
                    }
                    sb.append(
                        csvRow(
                            listOf(
                                date,
                                SHIFT_LABELS[shift] ?: shift,
                                branchName[v.branchId] ?: v.branchId,
                                v.displayName.ifBlank { v.callsign.ifBlank { v.id } },
                                statusText,
                                p?.workerName ?: "",
                                if (p != null) kstClock(p.createdAtMs) else "",
                                p?.text ?: "",
                            )
                        )
                    )
                }
            }
        }
        return sb.toString()
    }

    /** 최종 파일 내용 — 한글 엑셀용 UTF-8 BOM(\uFEFF) 포함 */
    fun buildPledgeCsvFile(
        dates: List<String>,
        branches: List<PledgeBranchRef>,
        vehicles: List<PledgeVehicleRef>,
        pledges: List<SafetyPledge>,
    ): String = UTF8_BOM + buildPledgeCsv(dates, branches, vehicles, pledges)

    fun pledgeCsvFileName(branchScopeName: String?, periodKey: String): String {
        val clean = (branchScopeName ?: "").trim()
        val scope = if (clean.isEmpty()) "" else clean.replace(Regex("[\\\\/:*?\"<>|\\s]"), "_").trim('_') + "_"
        return "호남안전ON_오늘안전다짐_${scope}${periodKey}.csv"
    }
}

/** 현재 교대 회차 (주간/야간 · shiftDate · 정시/지각) */
data class PledgeRound(
    val shiftDate: String,
    val shift: String,
    val status: String,
    val minutes: Int,
) {
    val shiftLabel: String get() = SafetyPledgeRules.SHIFT_LABELS[shift] ?: shift
    val shiftRange: String get() = SafetyPledgeRules.SHIFT_RANGES[shift] ?: ""
    val onTimeRange: String get() = SafetyPledgeRules.ON_TIME_RANGES[shift] ?: ""
    val late: Boolean get() = status == SafetyPledgeRules.STATUS_LATE
    val roundKey: String get() = "${shiftDate}_$shift"
}

/** 검증 결과 (이름·문구 공용) */
data class PledgeValidation(
    val ok: Boolean,
    val value: String,
    val length: Int = 0,
    val message: String = "",
)

/** safety_pledges/{branchId}_{vehicleId}_{shiftDate}_{shift} 문서 */
data class SafetyPledge(
    val id: String,
    val branchId: String,
    val vehicleId: String,
    val callsign: String,
    val shiftDate: String,
    val shift: String,
    val workerName: String,
    val text: String,
    val status: String,
    val createdAtMs: Long,
    val appVersion: String,
) {
    companion object {
        /** Firestore 문서 데이터(Map) → SafetyPledge (웹 parsePledge 와 동일 규칙) */
        fun fromMap(id: String, d: Map<String, Any?>): SafetyPledge? {
            val branchId = str(d["branchId"])
            val vehicleId = str(d["vehicleId"])
            val shiftDate = str(d["shiftDate"])
            val shift = str(d["shift"])
            if (branchId.isEmpty() || vehicleId.isEmpty() || shiftDate.isEmpty()) return null
            if (shift != SafetyPledgeRules.SHIFT_DAY && shift != SafetyPledgeRules.SHIFT_NIGHT) return null
            val status = if (str(d["status"]) == SafetyPledgeRules.STATUS_LATE) SafetyPledgeRules.STATUS_LATE else SafetyPledgeRules.STATUS_ON_TIME
            return SafetyPledge(
                id = id,
                branchId = branchId,
                vehicleId = vehicleId,
                callsign = str(d["callsign"]),
                shiftDate = shiftDate,
                shift = shift,
                workerName = str(d["workerName"]),
                text = str(d["text"]),
                status = status,
                createdAtMs = num(d["createdAtMs"]),
                appVersion = str(d["appVersion"]),
            )
        }

        private fun str(v: Any?): String = when (v) {
            null -> ""
            is String -> v
            else -> v.toString()
        }

        private fun num(v: Any?): Long = when (v) {
            is Number -> v.toLong()
            is String -> v.toLongOrNull() ?: 0L
            else -> 0L
        }
    }
}

/** 차량 카드 접힘 요약용 — 그 날짜 주간/야간 다짐 */
data class PledgeDayPair(val day: SafetyPledge? = null, val night: SafetyPledge? = null)

/** 정시 / 지각 / 미작성 요약 */
data class PledgeSummary(val onTime: Int, val late: Int, val missing: Int, val total: Int)

/** CSV 생성용 지사 참조 (displayName = 소팀명) */
data class PledgeBranchRef(val id: String, val displayName: String)

/** CSV 생성용 차량 참조 (displayName = 호출부호 [지역]) */
data class PledgeVehicleRef(
    val id: String,
    val branchId: String,
    val callsign: String,
    val displayName: String,
    val active: Boolean = true,
)
