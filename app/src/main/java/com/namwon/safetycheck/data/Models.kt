package com.namwon.safetycheck.data

import com.google.firebase.firestore.DocumentSnapshot

/** 안전 문구는 하루 최대 5개까지 지사팀장이 설정할 수 있습니다. */
const val MAX_SAFETY_MESSAGES = 5

/** 안전 문구 글자 수 여유 한도 (입력칸 표시용) */
const val MAX_SAFETY_MESSAGE_LENGTH = 500

/** 안전 문구 기본 예시 (지사팀장이 언제든 수정/삭제/추가 가능) */
val DEFAULT_SAFETY_MESSAGES: List<String> = listOf(
    "심야 지연출발 금지 · 출발 전 차량 점검 후 안전운행 하세요.",
    "음주·숙취 상태에서는 절대 운행하지 마세요.",
    "차량 외관·타이어·등화·브레이크 이상 여부를 확인하세요.",
    "블랙박스와 안전장비가 정상 작동하는지 확인하세요.",
)

/** 대원이 직접 입력해야 하는 필수 확인 문구 */
const val CONFIRM_TEXT = "확인완료"

/** 날씨·환경 선택 칩 */
val WEATHER_OPTIONS: List<String> = listOf("맑음", "흐림", "비", "폭설", "결빙/빙판", "한파", "안개", "강풍")

/** 이 날씨를 선택하면 현장 사진 첨부가 필수 */
val PHOTO_REQUIRED_WEATHERS: Set<String> = setOf("폭설", "결빙/빙판")

/** 사진 Base64 문자열 최대 길이 (Firestore 문서 1MB 한도 안전 범위, 약 450KB 원본) */
const val MAX_PHOTO_BASE64_CHARS = 600_000

/** 무료 Spark 유지: 사진은 긴 변 800px·JPEG 압축 후 photoBase64 로 저장 (Storage 미사용) */
const val PHOTO_MAX_SIDE_PX = 800

/** 공백을 모두 제거한 뒤 정확히 '확인완료' 인지 검사 */
fun isConfirmTextValid(input: String): Boolean = input.filter { !it.isWhitespace() } == CONFIRM_TEXT

/** 안전 문구 목록 정리: 공백 제거, 빈 항목 제외, 최대 5개, 비어 있으면 기본 문구 사용 */
fun normalizeSafetyMessages(input: List<String>): List<String> =
    input.map { it.trim() }.filter { it.isNotEmpty() }.take(MAX_SAFETY_MESSAGES)
        .ifEmpty { DEFAULT_SAFETY_MESSAGES }

/** 호출부호 비교: 공백 무시, '호' 접미사 유무는 같게 취급 (592 == 592호) */
fun callSignsMatch(a: String, b: String): Boolean {
    val x = a.trim().replace(" ", "")
    val y = b.trim().replace(" ", "")
    if (x.isEmpty() || y.isEmpty()) return false
    return x == y || x + "호" == y || y + "호" == x
}

/** 호출부호 표시 형식: 호출부호가 '호'로 끝나지 않으면 붙여서 보여줌 */
fun formatCallSign(callsign: String): String {
    val c = callsign.trim()
    if (c.isEmpty()) return ""
    return if (c.endsWith("호")) c else c + "호"
}

/**
 * 소팀명을 '{지역}BP소팀' 형태로 통일 (예: 남원지사 -> 남원BP소팀, 남원소팀장 -> 남원BP소팀).
 * 이미 'BP소팀'으로 끝나면 그대로 반환해 중복 부착을 막습니다.
 */
fun toTeamName(rawInput: String): String {
    var s = rawInput.trim()
    if (s.isEmpty()) return "BP소팀"
    if (s.endsWith("BP소팀")) return s
    for (suffix in listOf("BP소팀장", "소팀장", "지사장", "지사", "소팀", "팀")) {
        if (s.endsWith(suffix)) {
            s = s.removeSuffix(suffix).trim()
            break
        }
    }
    if (s.endsWith("BP")) s = s.removeSuffix("BP").trim()
    if (s.isEmpty()) return "BP소팀"
    if (s.endsWith("BP소팀")) return s
    return s + "BP소팀"
}

/** 4단계 역할: 마스터(개발자) > 본부(HQ) > 지사팀장 > 차량 */
enum class Role(val wire: String, val label: String) {
    MASTER("master", "개발자 마스터"),
    HQ("hq", "본부 관리자"),
    BRANCH_MANAGER("branch_manager", "지사팀장"),
    VEHICLE("vehicle", "차량");

    companion object {
        fun fromWire(value: String?): Role? = entries.firstOrNull { it.wire == value }
    }
}

data class Session(
    val uid: String,
    val role: Role,
    val name: String,
    val phone: String,
    val branchId: String? = null,
    val vehicleId: String? = null,
)

sealed interface LoginOutcome {
    data class Success(val session: Session) : LoginOutcome
    /** credentialFailure=false 인 실패(입력값 누락 등)는 연속 실패 자동 잠금 횟수에 넣지 않습니다. */
    data class Failure(
        val message: String,
        val pinRequired: Boolean = false,
        val credentialFailure: Boolean = true,
    ) : LoginOutcome
}

data class HqAdmin(
    val phone: String,
    val name: String,
    val pinHash: String?,
    val fcmToken: String?,
    /** "PENDING" | "APPROVED" | "REJECTED" */
    val approvalStatus: String = "PENDING",
    /** 가입 신청(로그인 시도) 시각. null 이면 아직 신청 전 */
    val requestedAt: Long? = null,
    val requestedPhone: String? = null,
    val phoneMatched: Boolean = false,
    val approvedAt: Long? = null,
) {
    val isApproved: Boolean get() = approvalStatus == "APPROVED"
    val isRejected: Boolean get() = approvalStatus == "REJECTED"
    val isApprovalWaiting: Boolean get() = approvalStatus == "PENDING" && requestedAt != null
    val requestPhoneMatches: Boolean get() = requestedPhone == phone

    companion object {
        fun fromDoc(doc: DocumentSnapshot): HqAdmin? {
            if (!doc.exists()) return null
            val name = doc.getString("name") ?: return null
            return HqAdmin(
                phone = doc.id,
                name = name,
                pinHash = doc.getString("pinHash"),
                fcmToken = doc.getString("fcmToken"),
                // 예전 문서 호환: approvalStatus 필드가 없으면 승인된 것으로 간주
                approvalStatus = doc.getString("approvalStatus") ?: "APPROVED",
                requestedAt = doc.getLong("requestedAt"),
                requestedPhone = doc.getString("requestedPhone"),
                phoneMatched = doc.getBoolean("phoneMatched") ?: false,
                approvedAt = doc.getLong("approvedAt"),
            )
        }
    }
}

data class Branch(
    val id: String,
    val name: String,
    /** 소팀장 직함/명칭 예: "남원소팀장" (마스터가 적은 OO소팀장) */
    val managerTitle: String = "",
    val managerName: String? = null,
    val managerPhone: String? = null,
    val managerActive: Boolean = false,
    val managerPinHash: String? = null,
    val active: Boolean = true,
    /** "NONE" | "PENDING" | "APPROVED" | "REJECTED" */
    val approvalStatus: String = "PENDING",
    /** 소팀장이 앱에서 승인 요청을 보낸 시각 (millis). null 이면 아직 신청 전 */
    val requestedAt: Long? = null,
    /** 소팀장이 신청할 때 입력한 핸드폰번호 */
    val requestedPhone: String? = null,
    /** 신청 번호 == 사전 등록 번호 여부 (신청 시점 기록) */
    val phoneMatched: Boolean = false,
    val approvedAt: Long? = null,
) {
    /** 로그인에 쓰는 소팀장 명칭 */
    val managerDisplayTitle: String get() = managerTitle.ifBlank { managerName ?: "" }

    /** 화면·엑셀·초대문구에 쓰는 소팀명 예: "남원BP소팀" (이미 BP소팀으로 끝나면 그대로) */
    val displayTeamName: String
        get() {
            val raw = name.trim().ifEmpty { managerDisplayTitle }
            return toTeamName(raw)
        }

    val hasManager: Boolean
        get() = managerActive && managerDisplayTitle.isNotBlank() && !managerPhone.isNullOrBlank()

    val isApproved: Boolean get() = approvalStatus == "APPROVED"
    val isRejected: Boolean get() = approvalStatus == "REJECTED"

    /** 소팀장이 앱에서 승인 요청을 보내 마스터의 승인을 기다리는 상태 */
    val isApprovalWaiting: Boolean get() = approvalStatus == "PENDING" && requestedAt != null

    /** 사전 등록 번호와 실제 신청 번호가 같은지 (실시간 재계산) */
    val requestPhoneMatches: Boolean
        get() = !requestedPhone.isNullOrBlank() && requestedPhone == managerPhone

    companion object {
        fun fromDoc(doc: DocumentSnapshot): Branch? {
            if (!doc.exists()) return null
            val name = doc.getString("name") ?: return null
            val title = doc.getString("managerTitle") ?: doc.getString("managerName") ?: ""
            val managerPhone = doc.getString("managerPhone")
            // approvalStatus 필드가 없는 예전 문서는 팀장이 있으면 승인된 것으로 간주(호환)
            val approval = doc.getString("approvalStatus")
                ?: if (!managerPhone.isNullOrBlank()) "APPROVED" else "NONE"
            return Branch(
                id = doc.id,
                name = name,
                managerTitle = title,
                managerName = doc.getString("managerName") ?: title,
                managerPhone = managerPhone,
                managerActive = doc.getBoolean("managerActive") ?: false,
                managerPinHash = doc.getString("managerPinHash"),
                active = doc.getBoolean("active") ?: true,
                approvalStatus = approval,
                requestedAt = doc.getLong("requestedAt"),
                requestedPhone = doc.getString("requestedPhone"),
                phoneMatched = doc.getBoolean("phoneMatched") ?: false,
                approvedAt = doc.getLong("approvedAt"),
            )
        }
    }
}

data class Vehicle(
    val id: String,
    val branchId: String,
    val callsign: String,
    val area: String = "",
    val driverName: String? = null,
    val phone: String = "",
    val pinHash: String? = null,
    val active: Boolean = true,
    /** 앱 회원가입(호출부호+핸드폰번호 매칭 + FCM 연결) 완료 여부 */
    val registered: Boolean = false,
    val registeredAt: Long? = null,
    val fcmToken: String? = null,
    /** 마지막으로 제출한 BP근무자 이름 (참고용 · BP근무자는 매일 달라질 수 있음) */
    val workerName: String = "",
) {
    /** 예: "592호 [무주]" */
    val displayCallSign: String
        get() {
            val base = formatCallSign(callsign)
            return if (area.isNotBlank()) "$base [$area]" else base
        }

    /** 가입 완료 = 회원가입 처리 + FCM 토큰 연결 */
    val joinCompleted: Boolean
        get() = registered && !fcmToken.isNullOrBlank()

    companion object {
        fun fromDoc(doc: DocumentSnapshot): Vehicle? {
            if (!doc.exists()) return null
            val callsign = doc.getString("callsign") ?: return null
            val branchId = doc.getString("branchId") ?: return null
            val phone = doc.getString("phone") ?: return null
            return Vehicle(
                id = doc.id,
                branchId = branchId,
                callsign = callsign,
                area = doc.getString("area") ?: "",
                driverName = doc.getString("driverName"),
                phone = phone,
                pinHash = doc.getString("pinHash"),
                active = doc.getBoolean("active") ?: true,
                registered = doc.getBoolean("registered") ?: false,
                registeredAt = doc.getLong("registeredAt"),
                fcmToken = doc.getString("fcmToken"),
                workerName = doc.getString("workerName") ?: "",
            )
        }
    }
}

data class DailySchedule(
    val id: String,
    val branchId: String,
    val date: String,
    val time: String,
    val mode: String,
    /** 그날 보낼 안전 문구 (1~5개) */
    val safetyMessages: List<String>,
    val status: String,
    val sentAt: Long?,
    /** 미제출 차량 재알림 간격(분), 기본 5분 */
    val repeatIntervalMinutes: Int = 5,
    /** 최대 재알림 횟수(스팸 방지), 기본 6회 */
    val maxRepeatCount: Int = 6,
    /** 지금까지 보낸 재알림 횟수 */
    val repeatCount: Int = 0,
) {
    /** 요약용 첫 문구 */
    val primarySafetyMessage: String
        get() = safetyMessages.firstOrNull() ?: DEFAULT_SAFETY_MESSAGES.first()

    /** 예: "심야 지연출발 금지 · 출발 전 … 외 2건" */
    val messageSummary: String
        get() {
            val first = primarySafetyMessage
            val extra = safetyMessages.size - 1
            return if (extra > 0) "$first 외 ${extra}건" else first
        }

    val isSent: Boolean get() = status == "sent"
    val isMissed: Boolean get() = status == "missed"

    companion object {
        fun fromDoc(doc: DocumentSnapshot): DailySchedule? {
            if (!doc.exists()) return null
            val branchId = doc.getString("branchId") ?: return null
            val date = doc.getString("date") ?: return null
            val time = doc.getString("time") ?: return null

            // 새 형식(safetyMessages 리스트) 우선, 예전 형식(safetyMessage 문자열) 호환
            val rawList = doc.get("safetyMessages") as? List<*>
            val parsed = rawList?.mapNotNull { it as? String }?.map { it.trim() }?.filter { it.isNotEmpty() }
            val messages = when {
                !parsed.isNullOrEmpty() -> parsed.take(MAX_SAFETY_MESSAGES)
                !doc.getString("safetyMessage").isNullOrBlank() -> listOf(doc.getString("safetyMessage")!!)
                else -> DEFAULT_SAFETY_MESSAGES
            }
            return DailySchedule(
                id = doc.id,
                branchId = branchId,
                date = date,
                time = time,
                mode = doc.getString("mode") ?: "manual",
                safetyMessages = messages,
                status = doc.getString("status") ?: "scheduled",
                sentAt = doc.getLong("sentAt"),
                repeatIntervalMinutes = (doc.getLong("repeatIntervalMinutes") ?: 5L).toInt().coerceAtLeast(1),
                maxRepeatCount = (doc.getLong("maxRepeatCount") ?: 6L).toInt().coerceAtLeast(0),
                repeatCount = (doc.getLong("repeatCount") ?: 0L).toInt().coerceAtLeast(0),
            )
        }
    }
}

data class ChecklistItem(
    val id: String,
    val text: String,
    val order: Int,
    val active: Boolean,
) {
    companion object {
        fun fromDoc(doc: DocumentSnapshot): ChecklistItem? {
            if (!doc.exists()) return null
            val text = doc.getString("text") ?: return null
            return ChecklistItem(
                id = doc.id,
                text = text,
                order = (doc.getLong("order") ?: 0L).toInt(),
                active = doc.getBoolean("active") ?: true,
            )
        }
    }
}

data class CheckSubmission(
    val id: String,
    val branchId: String,
    val vehicleId: String,
    val callsign: String,
    val driverName: String?,
    val date: String,
    val checkedItemIds: List<String>,
    val checkedItems: List<String>,
    val memo: String,
    /** 제출 당시 화면에 보여준 안전 문구 스냅샷 */
    val safetyMessages: List<String>,
    /** 체크된 안전 문구 인덱스 목록 */
    val checkedMessageIndices: List<Int>,
    /** 모든 안전 문구 체크 완료 여부 */
    val safetyMessageChecked: Boolean,
    /** 반드시 "확인완료" */
    val confirmText: String,
    val scheduledTime: String?,
    val submittedAt: Long,
    /** 제출 시 선택한 날씨·환경 (예: 맑음, 폭설) */
    val weather: String = "",
    /** 현장 사진 (긴 변 800px·JPEG 압축 Base64, 없으면 null) */
    val photoBase64: String? = null,
    /** 그날 제출한 BP근무자 이름 (매일 달라짐 · 제출할 때마다 직접 입력) */
    val workerName: String = "",
) {
    val hasPhoto: Boolean get() = !photoBase64.isNullOrBlank()

    companion object {
        fun fromDoc(doc: DocumentSnapshot): CheckSubmission? {
            if (!doc.exists()) return null
            val branchId = doc.getString("branchId") ?: return null
            val vehicleId = doc.getString("vehicleId") ?: return null
            val date = doc.getString("date") ?: return null
            val rawMsgs = doc.get("safetyMessages") as? List<*>
            val msgs = rawMsgs?.mapNotNull { it as? String }?.filter { it.isNotBlank() }
                ?: listOfNotNull(doc.getString("safetyMessage")?.takeIf { it.isNotBlank() })
            val rawIdx = doc.get("checkedMessageIndices") as? List<*>
            val indices = rawIdx?.mapNotNull { (it as? Number)?.toInt() } ?: emptyList()
            return CheckSubmission(
                id = doc.id,
                branchId = branchId,
                vehicleId = vehicleId,
                callsign = doc.getString("callsign") ?: "",
                driverName = doc.getString("driverName"),
                date = date,
                checkedItemIds = doc.stringList("checkedItemIds"),
                checkedItems = doc.stringList("checkedItems"),
                memo = doc.getString("memo") ?: "",
                safetyMessages = msgs,
                checkedMessageIndices = indices,
                safetyMessageChecked = doc.getBoolean("safetyMessageChecked") ?: false,
                confirmText = doc.getString("confirmText") ?: "",
                scheduledTime = doc.getString("scheduledTime"),
                submittedAt = doc.getLong("submittedAt") ?: 0L,
                weather = doc.getString("weather") ?: "",
                photoBase64 = doc.getString("photoBase64"),
                workerName = doc.getString("workerName") ?: "",
            )
        }
    }
}

data class PushLog(
    val id: String,
    val date: String,
    val time: String,
    val branchId: String,
    val safetyMessage: String,
    val messageCount: Int,
    val sentAtMs: Long,
    val sentCount: Int,
    val failedCount: Int,
    val targetCount: Int,
    val status: String,
    val note: String,
) {
    companion object {
        fun fromDoc(doc: DocumentSnapshot): PushLog? {
            if (!doc.exists()) return null
            val rawMsgs = doc.get("safetyMessages") as? List<*>
            val count = rawMsgs?.count { it is String && (it as String).isNotBlank() } ?: 1
            return PushLog(
                id = doc.id,
                date = doc.getString("date") ?: "",
                time = doc.getString("time") ?: "",
                branchId = doc.getString("branchId") ?: "",
                safetyMessage = doc.getString("safetyMessage") ?: "",
                messageCount = maxOf(count, 1),
                sentAtMs = doc.getLong("sentAtMs") ?: 0L,
                sentCount = (doc.getLong("sentCount") ?: 0L).toInt(),
                failedCount = (doc.getLong("failedCount") ?: 0L).toInt(),
                targetCount = (doc.getLong("targetCount") ?: 0L).toInt(),
                status = doc.getString("status") ?: "",
                note = doc.getString("note") ?: "",
            )
        }
    }
}

private fun DocumentSnapshot.stringList(field: String): List<String> =
    (get(field) as? List<*>)?.mapNotNull { it as? String } ?: emptyList()

/** 안전 문구 템플릿 (내장 기본 + Firestore safety_templates 사용자 저장) */
data class SafetyTemplate(
    val id: String,
    val title: String,
    val messages: List<String>,
    val builtIn: Boolean = false,
    val order: Int = 0,
) {
    companion object {
        fun fromDoc(doc: DocumentSnapshot): SafetyTemplate? {
            if (!doc.exists()) return null
            val title = doc.getString("title") ?: return null
            val raw = doc.get("messages") as? List<*>
            val msgs = raw?.mapNotNull { it as? String }?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
            if (msgs.isEmpty()) return null
            return SafetyTemplate(
                id = doc.id,
                title = title,
                messages = msgs.take(MAX_SAFETY_MESSAGES),
                builtIn = false,
                order = (doc.getLong("order") ?: 0L).toInt(),
            )
        }
    }
}

/** 내장 안전 문구 템플릿 (날씨·환경별) — 지사팀장이 [템플릿 불러오기]로 한 번에 삽입 */
val BUILT_IN_SAFETY_TEMPLATES: List<SafetyTemplate> = listOf(
    SafetyTemplate(
        id = "builtin_snow",
        title = "폭설",
        messages = listOf(
            "폭설 시 감속운행 · 급제동·급핸들 금지, 안전거리를 평소의 3배 이상 확보하세요.",
            "출발 전 눈·성에 제거와 타이어·체인 상태를 확인하고, 전조등·비상등을 켜고 운행하세요.",
            "폭설 시 위험 구간은 우회하거나 지연 출발을 지사팀장에게 확인받으세요.",
        ),
        builtIn = true,
        order = 1,
    ),
    SafetyTemplate(
        id = "builtin_ice",
        title = "결빙/빙판",
        messages = listOf(
            "빙판길에서는 급제동·급가속·급회전 금지, 엔진브레이크로 서서히 감속하세요.",
            "다리 위·터널 출입구·그늘진 커브는 결빙 위험 구간이니 서행하세요.",
            "출발 전 타이어 마모 상태와 워셔액·부동액을 확인하세요.",
        ),
        builtIn = true,
        order = 2,
    ),
    SafetyTemplate(
        id = "builtin_cold",
        title = "한파",
        messages = listOf(
            "한파 시 출발 전 배터리와 냉각수(부동액) 상태를 확인하세요.",
            "장시간 야외 근무 시 방한용품을 착용하고, 동상 위험이 느껴지면 즉시 휴식하세요.",
            "창문 결로·성에가 생기면 완전히 제거한 뒤 출발하세요.",
        ),
        builtIn = true,
        order = 3,
    ),
    SafetyTemplate(
        id = "builtin_rain",
        title = "비·미끄럼",
        messages = listOf(
            "비 오는 날은 평소보다 20~30% 감속하고 안전거리를 충분히 확보하세요.",
            "빗길 급제동·급핸들 금지, 와이퍼와 전조등 상태를 확인하세요.",
            "웅덩이·터널 출구 등 수막 가능 구간은 서행하고 전조등을 켜세요.",
        ),
        builtIn = true,
        order = 4,
    ),
    SafetyTemplate(
        id = "builtin_night",
        title = "야간·심야운행",
        messages = listOf(
            "심야 지연출발 금지 · 출발 전 차량 점검 후 안전운행 하세요.",
            "야간에는 전조등·비상등을 확인하고, 졸음이 느껴지면 즉시 안전한 곳에 정차하세요.",
            "심야 이동 시 목적지와 경로를 지사팀장에게 공유하세요.",
        ),
        builtIn = true,
        order = 5,
    ),
)

/**
 * 앱 배포·업데이트 정보 (Firestore system_config/app_release).
 *
 * 마스터가 새 APK 를 올리고 이 문서의 버전 숫자·링크만 바꾸면,
 * 모든 폰이 앱을 열 때/켜 둔 동안 실시간으로 "새 버전" 안내를 받습니다.
 */
data class AppReleaseInfo(
    val latestVersionCode: Int = 0,
    val latestVersionName: String = "",
    /** 이 버전 코드 미만의 앱은 닫을 수 없는 필수 업데이트 상태가 됩니다. */
    val minRequiredVersionCode: Int = 1,
    /** https:// 로 시작하는 APK 다운로드 주소만 허용 */
    val apkDownloadUrl: String = "",
    /** APK 파일의 SHA-256 (64자리 16진수, 비어 있으면 미표시) */
    val sha256: String = "",
    val forceUpdate: Boolean = false,
    val releaseNotes: String = "",
    val updatedAt: Long? = null,
) {
    companion object {
        fun fromDoc(doc: DocumentSnapshot): AppReleaseInfo? {
            if (!doc.exists()) return null
            val code = (doc.getLong("latestVersionCode") ?: 0L).toInt()
            if (code <= 0) return null
            return AppReleaseInfo(
                latestVersionCode = code,
                latestVersionName = doc.getString("latestVersionName") ?: "",
                minRequiredVersionCode = (doc.getLong("minRequiredVersionCode") ?: 1L).toInt(),
                apkDownloadUrl = doc.getString("apkDownloadUrl") ?: "",
                sha256 = doc.getString("sha256") ?: "",
                forceUpdate = doc.getBoolean("forceUpdate") ?: false,
                releaseNotes = doc.getString("releaseNotes") ?: "",
                updatedAt = doc.getLong("updatedAt"),
            )
        }
    }
}

/**
 * 보안 자동 차단 기록 (Firestore security_blocks/{uid}).
 * - 로그인 연속 5회 실패 시 해당 기기의 익명 UID 문서가 active=true 로 생성됩니다.
 * - active == true 이고 (permanent 이거나 lockedUntil 이 지나지 않았을 때) 서버 규칙이 모든 업무 데이터 접근을 차단합니다.
 */
data class SecurityBlock(
    val uid: String,
    val blockedAt: Long = 0L,
    val reason: String = "",
    val lockedUntil: Long? = null,
    val permanent: Boolean = false,
    val active: Boolean = true,
    /** master | hq | branch_manager | vehicle | unknown */
    val targetRole: String = "unknown",
    val branchId: String = "",
    val unlockedAt: Long? = null,
    val unlockedByRole: String? = null,
) {
    /** 지금 이 순간 실제로 차단 중인지 (해제되지 않았고, 영구 또는 잠금 시간 남음) */
    val isCurrentlyBlocking: Boolean
        get() = active && (permanent || (lockedUntil != null && lockedUntil > System.currentTimeMillis()))

    /** 기간 만료로 자동 풀린 상태 (master 해제 불필요) */
    val isExpired: Boolean
        get() = active && !permanent && lockedUntil != null && lockedUntil <= System.currentTimeMillis()

    val roleLabel: String
        get() = when (targetRole) {
            "master" -> "마스터"
            "hq" -> "본부 관리자"
            "branch_manager" -> "지사팀장"
            "vehicle" -> "차량"
            else -> "미상(무단 의심)"
        }

    companion object {
        fun fromDoc(doc: DocumentSnapshot): SecurityBlock? {
            if (!doc.exists()) return null
            return SecurityBlock(
                uid = doc.id,
                blockedAt = doc.getLong("blockedAt") ?: 0L,
                reason = doc.getString("reason") ?: "",
                lockedUntil = doc.getTimestamp("lockedUntil")?.toDate()?.time,
                permanent = doc.getBoolean("permanent") ?: false,
                active = doc.getBoolean("active") ?: false,
                targetRole = doc.getString("targetRole") ?: "unknown",
                branchId = doc.getString("branchId") ?: "",
                unlockedAt = doc.getLong("unlockedAt"),
                unlockedByRole = doc.getString("unlockedByRole"),
            )
        }
    }
}

/** 보안 감사 로그 (Firestore security_audit_logs/{logId}) — 마스터만 조회·삭제 */
data class SecurityAuditLog(
    val id: String,
    val createdAt: Long,
    val uid: String,
    val eventType: String,
    val targetRole: String,
    val detail: String,
    val masterRead: Boolean = false,
) {
    val eventLabel: String
        get() = when (eventType) {
            "login_failed" -> "로그인 실패"
            "auto_lock" -> "자동 잠금"
            "blocked_attempt" -> "차단 상태 접근 시도"
            "unauthorized_access" -> "비인가 접근 의심"
            "maintenance_blocked" -> "점검 모드 차단"
            "unlocked_by_admin" -> "관리자 잠금 해제"
            else -> eventType
        }

    companion object {
        fun fromDoc(doc: DocumentSnapshot): SecurityAuditLog? {
            if (!doc.exists()) return null
            return SecurityAuditLog(
                id = doc.id,
                createdAt = doc.getLong("createdAt") ?: 0L,
                uid = doc.getString("uid") ?: "",
                eventType = doc.getString("eventType") ?: "",
                targetRole = doc.getString("targetRole") ?: "",
                detail = doc.getString("detail") ?: "",
                masterRead = doc.getBoolean("masterRead") ?: false,
            )
        }
    }
}

/** 마스터 전용 잠금 모드·알림 읽음 기준 (Firestore system_config/security_policy) */
data class SecurityPolicy(
    val maintenanceMode: Boolean = false,
    val lastReadAt: Long = 0L,
    val updatedAt: Long? = null,
) {
    companion object {
        fun fromDoc(doc: DocumentSnapshot): SecurityPolicy? {
            if (!doc.exists()) return null
            return SecurityPolicy(
                maintenanceMode = doc.getBoolean("maintenanceMode") ?: false,
                lastReadAt = doc.getLong("lastReadAt") ?: 0L,
                updatedAt = doc.getLong("updatedAt"),
            )
        }
    }
}


/**
 * 푸시 수신 기록 (Firestore push_receipts/{date}_{branchId}_{vehicleId}).
 * - 차량 앱이 FCM 알림을 실제로 받았을 때(source="fcm"), 알림을 눌러 열었을 때(source="notification_tap"),
 *   또는 체크리스트 화면을 열었을 때(source="app_open") 기록합니다.
 * - 백그라운드에서는 Android 가 알림을 시스템 트레이에 직접 띄워 onMessageReceived 가 불리지 않으므로,
 *   수신 기록이 없으면 관리자 화면에서 "발송됨(수신 대기)"로 솔직하게 표시합니다.
 */
data class PushReceipt(
    val id: String,
    val date: String,
    val branchId: String,
    val vehicleId: String,
    val callsign: String,
    val scheduledTime: String,
    val receivedAtMs: Long,
    val openedAtMs: Long?,
    /** fcm | notification_tap | app_open | local_alarm */
    val source: String,
) {
    val sourceLabel: String
        get() = when (source) {
            "fcm" -> "푸시 수신"
            "notification_tap" -> "알림 열람"
            "app_open" -> "앱 열기(확인)"
            "local_alarm" -> "예약 알림"
            else -> source
        }

    companion object {
        fun fromDoc(doc: DocumentSnapshot): PushReceipt? {
            if (!doc.exists()) return null
            val date = doc.getString("date") ?: return null
            val branchId = doc.getString("branchId") ?: return null
            val vehicleId = doc.getString("vehicleId") ?: return null
            return PushReceipt(
                id = doc.id,
                date = date,
                branchId = branchId,
                vehicleId = vehicleId,
                callsign = doc.getString("callsign") ?: "",
                scheduledTime = doc.getString("scheduledTime") ?: "",
                receivedAtMs = doc.getLong("receivedAtMs") ?: 0L,
                openedAtMs = doc.getLong("openedAtMs"),
                source = doc.getString("source") ?: "",
            )
        }
    }
}

/** 여러 지사 일괄 발송 예약 결과 (성공 지사 ID 목록 + 실패(지사 ID, 사유) 목록) */
data class BatchScheduleOutcome(
    val succeededBranchIds: List<String> = emptyList(),
    val failures: List<Pair<String, String>> = emptyList(),
)

/** CSV 내보내기용 하루치 데이터 (그날의 지사별 일정·제출 결과·푸시 수신 기록) */
data class CsvDayData(
    val date: String,
    /** branchId -> 그날 daily_schedules (없으면 null) */
    val schedules: Map<String, DailySchedule?> = emptyMap(),
    val submissions: List<CheckSubmission> = emptyList(),
    val receipts: List<PushReceipt> = emptyList(),
)

/**
 * 로그인 화면에서 기억해 두는 비민감 식별 정보 (이 기기의 SharedPreferences 에만 저장).
 * - 마스터: 이름 · 핸드폰번호 (비밀번호는 절대 저장하지 않음)
 * - 관리자(본부/소팀장): 소팀명 · 이름(명칭) · 핸드폰번호 (PIN 은 절대 저장하지 않음)
 * - 차량(호출부): 소팀명 · 호출부호 · 핸드폰번호 (PIN 은 절대 저장하지 않음)
 * - 마지막으로 사용한 로그인 탭
 */
data class RememberedLogin(
    val lastTab: String = "admin", // "admin" | "vehicle" | "master"
    val adminTeam: String = "",
    val adminName: String = "",
    val adminPhone: String = "",
    val vehicleTeam: String = "",
    val vehicleCallSign: String = "",
    val vehiclePhone: String = "",
    val masterName: String = "",
    val masterPhone: String = "",
)
