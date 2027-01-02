package com.namwon.safetycheck.data

import com.google.firebase.firestore.DocumentSnapshot
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** v1.2.20: 1차량 = 1기기 잠금 — 이미 다른 기기에 고정된 차량을 로그인·세션 복원할 때 보여 주는 안내(웹 util.js 와 같은 문구) */
const val VEHICLE_DEVICE_LOCKED_MESSAGE =
    "이미 다른 기기에 연결된 차량입니다. 기기를 바꾸셨다면 소팀장에게 [기기 초기화]를 요청해 주세요."

/**
 * Firestore 문서 필드 읽기 안전 헬퍼 (v1.0.5).
 *
 * 서버 데이터의 필드 타입이 앱이 기대하는 타입과 다르면(예: 숫자 필드가 Timestamp 로 바뀐 경우)
 * Firebase 의 getLong()/getString()/getBoolean()/getTimestamp() 는 RuntimeException 을 던집니다.
 * 실시간 스냅샷 리스너(메인 스레드) 안에서 이 예외가 나면 앱이 즉시 종료되므로
 * (v1.0.4 배포 사고: app_release.updatedAt 이 Timestamp 로 기록되어 앱 시작 직후 종료),
 * 모든 fromDoc 파싱은 아래 헬퍼로 타입을 관대하게 읽고 실패해도 예외를 밖으로 던지지 않습니다.
 */
fun DocumentSnapshot.safeLong(field: String): Long? = runCatching {
    when (val v = get(field)) {
        null -> null
        is Long -> v
        is Int -> v.toLong()
        is Short -> v.toLong()
        is Byte -> v.toLong()
        is Number -> v.toLong()
        is com.google.firebase.Timestamp -> v.toDate().time
        is java.util.Date -> v.time
        is String -> v.trim().toLongOrNull()
        else -> null
    }
}.getOrNull()

fun DocumentSnapshot.safeString(field: String): String? = runCatching {
    when (val v = get(field)) {
        null -> null
        is String -> v
        is Number, is Boolean -> v.toString()
        else -> null
    }
}.getOrNull()

fun DocumentSnapshot.safeBool(field: String): Boolean? = runCatching {
    when (val v = get(field)) {
        null -> null
        is Boolean -> v
        else -> null
    }
}.getOrNull()

/** Timestamp / Date / 숫자(밀리초) 어느 형태로 저장돼 있어도 밀리초 Long 으로 읽습니다. */
fun DocumentSnapshot.safeTimestampMillis(field: String): Long? = runCatching {
    when (val v = get(field)) {
        null -> null
        is com.google.firebase.Timestamp -> v.toDate().time
        is java.util.Date -> v.time
        is Number -> v.toLong()
        else -> null
    }
}.getOrNull()

/** v1.2.5: 안전 문구는 하루 최대 7개까지 지사팀장이 설정할 수 있습니다. */
const val MAX_SAFETY_MESSAGES = 7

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

/** 안전 문구 목록 정리: 공백 제거, 빈 항목 제외, 최대 7개, 비어 있으면 기본 문구 사용 */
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
            val name = doc.safeString("name") ?: return null
            return HqAdmin(
                phone = doc.id,
                name = name,
                pinHash = doc.safeString("pinHash"),
                fcmToken = doc.safeString("fcmToken"),
                // 예전 문서 호환: approvalStatus 필드가 없으면 승인된 것으로 간주
                approvalStatus = doc.safeString("approvalStatus") ?: "APPROVED",
                requestedAt = doc.safeLong("requestedAt"),
                requestedPhone = doc.safeString("requestedPhone"),
                phoneMatched = doc.safeBool("phoneMatched") ?: false,
                approvedAt = doc.safeLong("approvedAt"),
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
            val name = doc.safeString("name") ?: return null
            val title = doc.safeString("managerTitle") ?: doc.safeString("managerName") ?: ""
            val managerPhone = doc.safeString("managerPhone")
            // approvalStatus 필드가 없는 예전 문서는 팀장이 있으면 승인된 것으로 간주(호환)
            val approval = doc.safeString("approvalStatus")
                ?: if (!managerPhone.isNullOrBlank()) "APPROVED" else "NONE"
            return Branch(
                id = doc.id,
                name = name,
                managerTitle = title,
                managerName = doc.safeString("managerName") ?: title,
                managerPhone = managerPhone,
                managerActive = doc.safeBool("managerActive") ?: false,
                managerPinHash = doc.safeString("managerPinHash"),
                active = doc.safeBool("active") ?: true,
                approvalStatus = approval,
                requestedAt = doc.safeLong("requestedAt"),
                requestedPhone = doc.safeString("requestedPhone"),
                phoneMatched = doc.safeBool("phoneMatched") ?: false,
                approvedAt = doc.safeLong("approvedAt"),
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
    /** v1.2.18: 통화 가능 번호(선택 · 📞 전화 연결 전용 · 블루넷 로그인 인증과 무관 · 빈 문자열이면 미등록) */
    val contactPhone: String = "",
    val pinHash: String? = null,
    val active: Boolean = true,
    /** 앱 회원가입(호출부호+핸드폰번호 매칭 + FCM 연결) 완료 여부 */
    val registered: Boolean = false,
    val registeredAt: Long? = null,
    val fcmToken: String? = null,
    /** 마지막으로 제출한 BP근무자 이름 (참고용 · BP근무자는 매일 달라질 수 있음) */
    val workerName: String = "",
    // v1.2.2: 가입·로그인 상태 (웹앱 로그인도 가입 완료) + 실시간 로그인 배지
    val joinedAtMs: Long? = null,
    val linkedUid: String? = null,
    val isLoggedIn: Boolean = false,
    val lastLoginAtMs: Long? = null,
    val lastLogoutAtMs: Long? = null,
    val webPush: Boolean = false,
    /** v1.2.20: 1차량 = 1기기 잠금 — 최초 로그인한 기기의 deviceId(비어 있으면 아직 미연결) */
    val boundDeviceId: String = "",
    val boundAt: Long? = null,
    /** v1.2.21: 차량 권한 상태 — 알림("granted"|"denied"|"default") · 위치("granted"|"denied"|"prompt") · 빈 문자열이면 아직 기록 전 */
    val notificationPermission: String = "",
    val locationPermission: String = "",
    val permissionsUpdatedAt: Long? = null,
    /** v1.2.21: 재로그인 안내 푸시 요청 큐 — 로그아웃/[기기 초기화]/관리자 [재로그인 알림] 시 기록 */
    val reloginNoticePending: Boolean = false,
    val reloginNoticeReason: String = "",
    val reloginNoticeAt: Long? = null,
    val reloginNoticeDeviceId: String = "",
    /** v1.2.22: 위치(GPS) 켜기 알림 요청 큐 — 소팀장 [📍 GPS 켜기 알림] 시 기록, 푸시 워커가 1회 발송 후 해제 · GPS 허용되면 자동 해제 */
    val gpsNoticePending: Boolean = false,
    val gpsNoticeAt: Long? = null,
    /** v1.2.23: 차량 앱 버전(로그인·홈 진입 시 기록) + 업데이트 안내 발송 상태(워커가 기록) */
    val appVersion: String = "",
    val appVersionUpdatedAt: Long? = null,
    val updateNoticeVersion: String = "",
    val updateNoticeCount: Int = 0,
    val updateNoticeLastSentAt: Long? = null,
    /** v1.2.31: 웹 푸시 구독 활성 요약 플래그(웹앱 차량이 구독 성공/해제 시 기록 — 버튼·대기열 판단용) */
    val webPushActive: Boolean = false,
    /** v1.2.31: 관리자 수동 [🔄 업데이트 알림 보내기] 요청 큐 — 스케줄러가 다음 실행에서 1회 즉시 발송 후 해제 */
    val manualUpdateNoticePending: Boolean = false,
    val manualUpdateNoticeRequestedAtMs: Long? = null,
    val manualUpdateNoticeRequestedBy: String = "",
    val manualUpdateNoticeSentAtMs: Long? = null,
    val manualUpdateNoticeTargetVersion: String = "",
) {
    /** v1.2.23: 앱 버전 기록이 없는(구버전) 차량인지 */
    val isAppVersionUnknown: Boolean get() = appVersion.isBlank()

    /** v1.2.23: 최신 버전과 다르면 구버전 — 펼침/접힘 카드 표시용 */
    fun isAppVersionOutdated(latestVersionName: String): Boolean {
        val latest = latestVersionName.trim()
        return latest.isNotEmpty() && appVersion.trim() != latest
    }

    /** v1.2.23: 펼침 카드 버전 문구 — 예: "버전: v1.2.23" / "구버전 v1.2.21" / "버전 미확인(구버전)" */
    fun appVersionLabel(latestVersionName: String): String {
        val av = appVersion.trim()
        if (av.isEmpty()) return "버전 미확인(구버전)"
        return if (isAppVersionOutdated(latestVersionName)) "구버전 v$av" else "버전: v$av"
    }

    /** v1.2.23: 이번 최신 버전에서 발송된 업데이트 알림 횟수 (없으면 0) */
    fun updateNoticeCountFor(latestVersionName: String): Int {
        val latest = latestVersionName.trim()
        if (updateNoticeCount <= 0) return 0
        if (updateNoticeVersion.isNotBlank() && latest.isNotEmpty() && updateNoticeVersion.trim() != latest) return 0
        return updateNoticeCount
    }

    /** v1.2.21: 푸시 토큰 보유 여부 — 재로그인 알림을 예약할 수 있는지 */
    val hasFcmToken: Boolean get() = !fcmToken.isNullOrBlank()

    /** v1.2.31: 웹 푸시 구독 보유 여부 — webPushActive 요약 플래그 또는 기존 webPush 필드 */
    val hasWebPushChannel: Boolean get() = webPushActive || webPush
    /** v1.2.31: 푸시 수신 채널(FCM 토큰 또는 웹 푸시) 보유 — 재로그인 알림 가능 */
    val hasPushChannel: Boolean get() = hasFcmToken || hasWebPushChannel
    /** v1.2.31: [🔔 재로그인 알림] 가능 — 로그아웃 상태 + 푸시 수신 채널 보유 */
    val canSendReloginNotice: Boolean get() = !isLoggedIn && hasPushChannel

    /** v1.2.22: 위치(GPS) 꺼짐 여부 — denied/prompt */
    val isGpsOff: Boolean get() = locationPermission == "denied" || locationPermission == "prompt"
    /** v1.2.22: [📍 GPS 켜기 알림] 푸시 가능 — GPS 꺼짐 + (FCM 토큰·알림 허용 또는 웹 푸시) (v1.2.31 웹 푸시 지원) */
    val canSendGpsNotice: Boolean get() = isGpsOff && ((hasFcmToken && notificationPermission == "granted") || hasWebPushChannel)
    /** v1.2.22: 아직 권한 정보를 한 번도 보내지 않은 구버전(미갱신) 차량인지 */
    val isLegacyPermissionUnreported: Boolean get() = (permissionsUpdatedAt ?: 0L) <= 0L

    /** v1.2.21: 접힘 카드에 표시할 권한 경고 칩 — 기록 전(빈 값)은 표시하지 않음 */
    val permissionWarnings: List<String>
        get() = buildList {
            if (notificationPermission == "denied" || notificationPermission == "default") add("알림 꺼짐")
            if (locationPermission == "denied" || locationPermission == "prompt") add("GPS 꺼짐")
        }
    /** v1.2.20: 다른 기기에 고정되어 이 기기로는 로그인·사용할 수 없는 상태인지 (웹 isVehicleDeviceLocked 와 동일) */
    fun isDeviceLockedBy(currentDeviceId: String): Boolean {
        val bound = boundDeviceId.trim()
        val mine = currentDeviceId.trim()
        return bound.isNotEmpty() && bound != mine
    }

    /** v1.2.20: 최초 1회 기기 고정이 필요한지 — boundDeviceId 가 비어 있으면 지금 기기로 묶는다 */
    val needsDeviceBind: Boolean
        get() = boundDeviceId.trim().isEmpty()
    /** 예: "592호 [무주]" */
    val displayCallSign: String
        get() {
            val base = formatCallSign(callsign)
            return if (area.isNotBlank()) "$base [$area]" else base
        }

    /** v1.2.18: 📞 전화 연결 번호 — 통화 가능 번호(contactPhone)가 있으면 그 번호, 없으면 블루넷(로그인) 번호(phone) */
    val callPhone: String
        get() = contactPhone.ifBlank { phone }

    /** v1.2.2: 카드 제목 — 호출부호와 대상자 이름이 같으면(예: 590호 [남원] · 590호) 한 번만 표시 */
    val displayTitle: String
        get() {
            val dn = driverName?.trim().orEmpty()
            val dup = dn.isNotEmpty() && (dn == callsign || dn == formatCallSign(callsign) || dn == displayCallSign)
            return if (dn.isEmpty() || dup) displayCallSign else "$displayCallSign · $dn"
        }

    /** v1.2.2: 가입 완료 = registered / joinedAtMs / linkedUid / lastLoginAtMs / fcmToken / webPush 중 하나라도 있으면 */
    val joined: Boolean
        get() = registered || (joinedAtMs ?: 0L) > 0L || !linkedUid.isNullOrBlank() ||
            (lastLoginAtMs ?: 0L) > 0L || !fcmToken.isNullOrBlank() || webPush

    /** 가입 완료 (v1.2.2 — 웹앱 로그인도 가입으로 인정) */
    val joinCompleted: Boolean
        get() = joined

    companion object {
        fun fromDoc(doc: DocumentSnapshot): Vehicle? {
            if (!doc.exists()) return null
            val callsign = doc.safeString("callsign") ?: return null
            val branchId = doc.safeString("branchId") ?: return null
            val phone = doc.safeString("phone") ?: return null
            return Vehicle(
                id = doc.id,
                branchId = branchId,
                callsign = callsign,
                area = doc.safeString("area") ?: "",
                driverName = doc.safeString("driverName"),
                phone = phone,
                contactPhone = doc.safeString("contactPhone") ?: "",
                pinHash = doc.safeString("pinHash"),
                active = doc.safeBool("active") ?: true,
                registered = doc.safeBool("registered") ?: false,
                registeredAt = doc.safeLong("registeredAt"),
                fcmToken = doc.safeString("fcmToken"),
                workerName = doc.safeString("workerName") ?: "",
                joinedAtMs = doc.safeLong("joinedAtMs"),
                linkedUid = doc.safeString("linkedUid"),
                isLoggedIn = doc.safeBool("isLoggedIn") ?: false,
                lastLoginAtMs = doc.safeLong("lastLoginAtMs"),
                lastLogoutAtMs = doc.safeLong("lastLogoutAtMs"),
                webPush = doc.safeBool("webPush") ?: false,
                // v1.2.20: 1차량 = 1기기 잠금
                boundDeviceId = doc.safeString("boundDeviceId") ?: "",
                boundAt = doc.safeLong("boundAt"),
                // v1.2.21: 권한 상태(알림·GPS) + 재로그인 안내 요청 큐
                notificationPermission = doc.safeString("notificationPermission") ?: "",
                locationPermission = doc.safeString("locationPermission") ?: "",
                permissionsUpdatedAt = doc.safeLong("permissionsUpdatedAt"),
                reloginNoticePending = doc.safeBool("reloginNoticePending") ?: false,
                reloginNoticeReason = doc.safeString("reloginNoticeReason") ?: "",
                reloginNoticeAt = doc.safeLong("reloginNoticeAt"),
                reloginNoticeDeviceId = doc.safeString("reloginNoticeDeviceId") ?: "",
                // v1.2.22: 위치(GPS) 켜기 알림 요청 큐
                gpsNoticePending = doc.safeBool("gpsNoticePending") ?: false,
                gpsNoticeAt = doc.safeLong("gpsNoticeAt"),
                // v1.2.23: 차량 앱 버전 + 업데이트 안내 발송 상태
                appVersion = doc.safeString("appVersion") ?: "",
                appVersionUpdatedAt = doc.safeLong("appVersionUpdatedAt"),
                updateNoticeVersion = doc.safeString("updateNoticeVersion") ?: "",
                updateNoticeCount = doc.safeLong("updateNoticeCount")?.toInt() ?: 0,
                updateNoticeLastSentAt = doc.safeLong("updateNoticeLastSentAt"),
                // v1.2.31: 웹 푸시 활성 요약 플래그 + 관리자 수동 업데이트 알림 요청 큐
                webPushActive = doc.safeBool("webPushActive") ?: false,
                manualUpdateNoticePending = doc.safeBool("manualUpdateNoticePending") ?: false,
                manualUpdateNoticeRequestedAtMs = doc.safeLong("manualUpdateNoticeRequestedAtMs"),
                manualUpdateNoticeRequestedBy = doc.safeString("manualUpdateNoticeRequestedBy") ?: "",
                manualUpdateNoticeSentAtMs = doc.safeLong("manualUpdateNoticeSentAtMs"),
                manualUpdateNoticeTargetVersion = doc.safeString("manualUpdateNoticeTargetVersion") ?: "",
            )
        }
    }
}

/** v1.2.23: 긴급 안전 메시지 대상 차량 상태 (urgent_messages/{id}.targets[vehicleId]) */
data class UrgentTarget(
    val status: String = "pending",
    val ackedAt: Long? = null,
    val ackText: String = "",
    val sendCount: Int = 0,
    val lastSentAt: Long? = null,
) {
    val isAcked: Boolean get() = status == "acked"
}

/** v1.2.23: 긴급 안전 메시지 (urgent_messages/{msgId}) — 즉시 발송 · 타이핑/버튼 확인 · 3분×10회 반복 푸시
 *  v1.2.24: ackMode — "button"(간편 확인: 버튼만) | "text"(문구 입력 확인 · 기본값, 필드 없음 포함) */
data class UrgentMessage(
    val id: String,
    val title: String = "",
    val body: String = "",
    val branchIds: List<String> = emptyList(),
    val targetVehicleIds: List<String> = emptyList(),
    val targets: Map<String, UrgentTarget> = emptyMap(),
    val createdByName: String = "",
    val createdByRole: String = "",
    val createdByBranchId: String = "",
    val createdAt: Long = 0L,
    val dateKey: String = "",
    val deleted: Boolean = false,
    val maxSends: Int = 10,
    val intervalMs: Long = 180000L,
    val ackMode: String = ACK_MODE_TEXT,
) {
    val totalCount: Int get() = targetVehicleIds.size
    val ackedCount: Int get() = targetVehicleIds.count { targets[it]?.isAcked == true }
    /** v1.2.24: 간편 확인(버튼만 눌러 확인) 모드인지 */
    val isButtonAck: Boolean get() = ackMode == ACK_MODE_BUTTON
    fun targetFor(vehicleId: String): UrgentTarget = targets[vehicleId] ?: UrgentTarget()
    fun isPendingFor(vehicleId: String): Boolean = !deleted && targets[vehicleId]?.isAcked == false

    companion object {
        const val ACK_TEXT = "확인했습니다 안전하게 근무하겠습니다"
        const val ACK_TEXT_BUTTON = "버튼 확인"
        const val ACK_MODE_BUTTON = "button"
        const val ACK_MODE_TEXT = "text"
        /** 모든 공백 제거 후 비교 — 띄어쓰기 무관 */
        fun normalizeAck(input: String): String = input.filterNot { it.isWhitespace() }
        fun isAckValid(input: String): Boolean = normalizeAck(input) == normalizeAck(ACK_TEXT)
        /** v1.2.24: 저장된 ackMode 정규화 — "button" 외에는 모두 "text" */
        fun normalizeAckMode(raw: String?): String = if (raw == ACK_MODE_BUTTON) ACK_MODE_BUTTON else ACK_MODE_TEXT

        fun fromDoc(doc: DocumentSnapshot): UrgentMessage? = runCatching {
            val rawTargets = doc.get("targets") as? Map<*, *> ?: emptyMap<Any, Any>()
            val rawIds = (doc.get("targetVehicleIds") as? List<*>)?.mapNotNull { it as? String }?.filter { it.isNotBlank() } ?: emptyList()
            val ids = if (rawIds.isNotEmpty()) rawIds else rawTargets.keys.mapNotNull { it as? String }
            val targets = ids.associateWith { vid ->
                val t = rawTargets[vid] as? Map<*, *> ?: emptyMap<Any, Any>()
                UrgentTarget(
                    status = (t["status"] as? String) ?: "pending",
                    ackedAt = (t["ackedAt"] as? Number)?.toLong(),
                    ackText = (t["ackText"] as? String) ?: "",
                    sendCount = (t["sendCount"] as? Number)?.toInt() ?: 0,
                    lastSentAt = (t["lastSentAt"] as? Number)?.toLong(),
                )
            }
            UrgentMessage(
                id = doc.id,
                title = doc.safeString("title") ?: "",
                body = doc.safeString("body") ?: "",
                branchIds = (doc.get("branchIds") as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                targetVehicleIds = ids,
                targets = targets,
                createdByName = doc.safeString("createdByName") ?: "",
                createdByRole = doc.safeString("createdByRole") ?: "",
                createdByBranchId = doc.safeString("createdByBranchId") ?: "",
                createdAt = doc.safeLong("createdAt") ?: 0L,
                dateKey = doc.safeString("dateKey") ?: "",
                deleted = doc.safeBool("deleted") ?: false,
                maxSends = doc.safeLong("maxSends")?.toInt() ?: 10,
                intervalMs = doc.safeLong("intervalMs") ?: 180000L,
                ackMode = normalizeAckMode(doc.safeString("ackMode")),
            )
        }.getOrNull()
    }
}

/** v1.2.2: 차량 로그인·로그아웃 기록 (vehicle_login_logs/{logId}) */
data class VehicleLoginLog(
    val id: String,
    val branchId: String = "",
    val vehicleId: String = "",
    val callsign: String = "",
    val action: String = "login",
    val platform: String = "android",
    val atMs: Long = 0L,
) {
    val isLogin: Boolean get() = action == "login"
    val platformLabel: String get() = if (platform == "android") "안드로이드 앱" else "웹앱"

    companion object {
        fun fromDoc(doc: DocumentSnapshot): VehicleLoginLog? {
            val atMs = doc.safeLong("atMs") ?: return null
            val action = doc.safeString("action") ?: return null
            if (action != "login" && action != "logout") return null
            return VehicleLoginLog(
                id = doc.id,
                branchId = doc.safeString("branchId") ?: "",
                vehicleId = doc.safeString("vehicleId") ?: "",
                callsign = doc.safeString("callsign") ?: "",
                action = action,
                platform = if (doc.safeString("platform") == "android") "android" else "web",
                atMs = atMs,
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
    /** 그날 보낼 안전 문구 (1~7개) */
    val safetyMessages: List<String>,
    val status: String,
    val sentAt: Long?,
    /** v1.2.18: 이 스케줄 문서가 만들어진 시각(ms) — 삭제 후 같은 ID 로 다시 만든 회차에 예전 제출이 붙지 않도록 비교합니다. */
    val createdAt: Long? = null,
    /** 미제출 차량 재알림 간격(분), 기본 5분 */
    val repeatIntervalMinutes: Int = 5,
    /** 최대 재알림 횟수(스팸 방지), 기본 6회 */
    val maxRepeatCount: Int = 6,
    /** 지금까지 보낸 재알림 횟수 */
    val repeatCount: Int = 0,
    /** v1.2.7: 발송 대상 차량 ID 목록 — 비어 있으면 기존 스케줄 호환(전체 차량 대상) */
    val targetVehicleIds: List<String> = emptyList(),
    /** v1.2.35: 스케줄 문서의 근무구분 값(있으면 CSV 근무구분에 우선 사용 · day/night/주간/야간) */
    val shift: String = "",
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

    /** v1.2.7: 발송 대상 차량이 지정되지 않았는지(비어 있으면 기존 스케줄처럼 전체 차량 대상) */
    val targetsAllVehicles: Boolean get() = targetVehicleIds.isEmpty()

    /** v1.2.7: 이 스케줄이 해당 차량을 발송 대상으로 하는지 (대상 미지정 = 전체) */
    fun targetsVehicle(vehicleId: String): Boolean = targetVehicleIds.isEmpty() || vehicleId in targetVehicleIds

    /** v1.2.7: 요청 리스트 표시용 대상 문구 — "전체" 또는 "선택 N대 (999호, 998호)" (웹 scheduleTargetLabel 과 동일) */
    fun targetLabel(vehicles: List<Vehicle>): String {
        if (targetVehicleIds.isEmpty()) return "전체"
        val names = targetVehicleIds.map { id ->
            vehicles.firstOrNull { it.id == id }?.callsign?.trim()?.takeIf { it.isNotEmpty() } ?: id
        }
        val shown = names.take(5).joinToString(", ")
        val more = if (names.size > 5) " 외 ${names.size - 5}대" else ""
        return "선택 ${targetVehicleIds.size}대 ($shown$more)"
    }

    companion object {
        fun fromDoc(doc: DocumentSnapshot): DailySchedule? {
            if (!doc.exists()) return null
            val branchId = doc.safeString("branchId") ?: return null
            val date = doc.safeString("date") ?: return null
            val time = doc.safeString("time") ?: return null

            // 새 형식(safetyMessages 리스트) 우선, 예전 형식(safetyMessage 문자열) 호환
            val rawList = doc.get("safetyMessages") as? List<*>
            val parsed = rawList?.mapNotNull { it as? String }?.map { it.trim() }?.filter { it.isNotEmpty() }
            val messages = when {
                !parsed.isNullOrEmpty() -> parsed.take(MAX_SAFETY_MESSAGES)
                !doc.safeString("safetyMessage").isNullOrBlank() -> listOf(doc.safeString("safetyMessage")!!)
                else -> DEFAULT_SAFETY_MESSAGES
            }
            return DailySchedule(
                id = doc.id,
                branchId = branchId,
                date = date,
                time = time,
                mode = doc.safeString("mode") ?: "manual",
                safetyMessages = messages,
                status = doc.safeString("status") ?: "scheduled",
                sentAt = doc.safeLong("sentAt"),
                createdAt = doc.safeTimestampMillis("createdAt"),
                repeatIntervalMinutes = (doc.safeLong("repeatIntervalMinutes") ?: 5L).toInt().coerceAtLeast(1),
                maxRepeatCount = (doc.safeLong("maxRepeatCount") ?: 6L).toInt().coerceAtLeast(0),
                repeatCount = (doc.safeLong("repeatCount") ?: 0L).toInt().coerceAtLeast(0),
                // v1.2.7: 발송 대상 차량 ID 목록 — 없거나 비어 있으면 기존 스케줄 호환(전체 대상)
                targetVehicleIds = (doc.get("targetVehicleIds") as? List<*>)
                    ?.mapNotNull { (it as? String)?.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.distinct()
                    ?: emptyList(),
                // v1.2.35: 근무구분(shift) — 있으면 CSV 근무구분에 우선 사용
                shift = doc.safeString("shift") ?: "",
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
            val text = doc.safeString("text") ?: return null
            return ChecklistItem(
                id = doc.id,
                text = text,
                order = (doc.safeLong("order") ?: 0L).toInt(),
                active = doc.safeBool("active") ?: true,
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
    /** v1.1.0: 이 제출이 어느 알림 회차(스케줄 문서 ID)에 대한 것인지. 예: 남원BP소팀_2026-12-31_15:35. 없으면 그날 첫 예약 회차로 호환 처리 */
    val scheduleId: String? = null,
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
            val branchId = doc.safeString("branchId") ?: return null
            val vehicleId = doc.safeString("vehicleId") ?: return null
            val date = doc.safeString("date") ?: return null
            val rawMsgs = doc.get("safetyMessages") as? List<*>
            val msgs = rawMsgs?.mapNotNull { it as? String }?.filter { it.isNotBlank() }
                ?: listOfNotNull(doc.safeString("safetyMessage")?.takeIf { it.isNotBlank() })
            val rawIdx = doc.get("checkedMessageIndices") as? List<*>
            val indices = rawIdx?.mapNotNull { (it as? Number)?.toInt() } ?: emptyList()
            return CheckSubmission(
                id = doc.id,
                branchId = branchId,
                vehicleId = vehicleId,
                callsign = doc.safeString("callsign") ?: "",
                driverName = doc.safeString("driverName"),
                date = date,
                checkedItemIds = doc.stringList("checkedItemIds"),
                checkedItems = doc.stringList("checkedItems"),
                memo = doc.safeString("memo") ?: "",
                safetyMessages = msgs,
                checkedMessageIndices = indices,
                safetyMessageChecked = doc.safeBool("safetyMessageChecked") ?: false,
                confirmText = doc.safeString("confirmText") ?: "",
                scheduledTime = doc.safeString("scheduledTime"),
                scheduleId = doc.safeString("scheduleId"),
                submittedAt = doc.safeLong("submittedAt") ?: 0L,
                weather = doc.safeString("weather") ?: "",
                photoBase64 = doc.safeString("photoBase64"),
                workerName = doc.safeString("workerName") ?: "",
            )
        }
    }
}

/**
 * v1.1.0: 알림 회차 하나 — 스케줄(알림)과 내 제출을 짝지은 화면용 모델.
 *  - schedule 이 null 이면: 예약 없이 제출된 기록이거나(유산) 빈 상태
 *  - docId: 이 회차에 제출할 때 쓰는 문서 ID
 */
data class SafetyRound(
    val schedule: DailySchedule?,
    val submission: CheckSubmission?,
    val docId: String,
    val messages: List<String>,
    val isLegacySlot: Boolean,
) {
    val time: String get() = schedule?.time ?: submission?.scheduledTime.orEmpty()
    val isSubmitted: Boolean get() = submission != null
    /** 알림이 실제로 발송된 회차인지(제출 완료 포함) */
    val isSent: Boolean get() = schedule?.isSent == true || submission != null
    val summary: String
        get() {
            val first = messages.firstOrNull() ?: ""
            val extra = messages.size - 1
            return if (extra > 0) "$first 외 ${extra}건" else first
        }
    val key: String get() = docId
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
                date = doc.safeString("date") ?: "",
                time = doc.safeString("time") ?: "",
                branchId = doc.safeString("branchId") ?: "",
                safetyMessage = doc.safeString("safetyMessage") ?: "",
                messageCount = maxOf(count, 1),
                sentAtMs = doc.safeLong("sentAtMs") ?: 0L,
                sentCount = (doc.safeLong("sentCount") ?: 0L).toInt(),
                failedCount = (doc.safeLong("failedCount") ?: 0L).toInt(),
                targetCount = (doc.safeLong("targetCount") ?: 0L).toInt(),
                status = doc.safeString("status") ?: "",
                note = doc.safeString("note") ?: "",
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
            val title = doc.safeString("title") ?: return null
            val raw = doc.get("messages") as? List<*>
            val msgs = raw?.mapNotNull { it as? String }?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
            if (msgs.isEmpty()) return null
            return SafetyTemplate(
                id = doc.id,
                title = title,
                messages = msgs.take(MAX_SAFETY_MESSAGES),
                builtIn = false,
                order = (doc.safeLong("order") ?: 0L).toInt(),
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
        /**
         * v1.0.5: 서버(app_release) 문서 필드 타입이 예상과 달라도 절대 예외를 던지지 않습니다.
         * (v1.0.4 배포 사고: updatedAt 이 Timestamp 로 기록되자 getLong() 이 RuntimeException 을 던져
         *  앱 시작 직후 실시간 리스너 콜백에서 앱이 종료됨 → safeLong 이 Timestamp 도 밀리초로 읽어 해결)
         */
        fun fromDoc(doc: DocumentSnapshot): AppReleaseInfo? = runCatching {
            if (!doc.exists()) return null
            val code = (doc.safeLong("latestVersionCode") ?: 0L).toInt()
            if (code <= 0) return null
            AppReleaseInfo(
                latestVersionCode = code,
                latestVersionName = doc.safeString("latestVersionName") ?: "",
                minRequiredVersionCode = (doc.safeLong("minRequiredVersionCode") ?: 1L).toInt(),
                apkDownloadUrl = doc.safeString("apkDownloadUrl") ?: "",
                sha256 = doc.safeString("sha256") ?: "",
                forceUpdate = doc.safeBool("forceUpdate") ?: false,
                releaseNotes = doc.safeString("releaseNotes") ?: "",
                updatedAt = doc.safeLong("updatedAt"),
            )
        }.getOrNull()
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
    /** v1.2.27: 로그인 실패·자동 잠금 시 입력/매칭된 호출부호 · 지역 · 소팀명(보조 매칭) */
    val callsign: String = "",
    val area: String = "",
    val branchName: String = "",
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

    /** v1.2.27: '595호 [남원]' / 번호를 못 찾으면 '차량 (번호 미확인)' */
    val vehicleLabel: String
        get() {
            val cs = callsign.trim()
            if (cs.isEmpty()) return "차량 (번호 미확인)"
            return formatCallSign(cs) + if (area.isNotBlank()) " [$area]" else ""
        }

    /** v1.2.27: '남원BP소팀 · 595호 [남원]' (차량이 아니면 역할명) */
    val targetLabel: String
        get() = if (targetRole != "vehicle") roleLabel
        else listOf(branchName.trim(), vehicleLabel).filter { it.isNotEmpty() }.distinct().joinToString(" · ")

    companion object {
        fun fromDoc(doc: DocumentSnapshot): SecurityBlock? {
            if (!doc.exists()) return null
            return SecurityBlock(
                uid = doc.id,
                blockedAt = doc.safeLong("blockedAt") ?: 0L,
                reason = doc.safeString("reason") ?: "",
                lockedUntil = doc.safeTimestampMillis("lockedUntil"),
                permanent = doc.safeBool("permanent") ?: false,
                active = doc.safeBool("active") ?: false,
                targetRole = doc.safeString("targetRole") ?: "unknown",
                branchId = doc.safeString("branchId") ?: "",
                unlockedAt = doc.safeLong("unlockedAt"),
                unlockedByRole = doc.safeString("unlockedByRole"),
                callsign = doc.safeString("callsign") ?: "",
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
    /** v1.2.27: 로그인 시도 호출부호·지사 ID·지역·소팀명 (기존 기록은 linkedUid 보조 매칭으로 채움) */
    val callsign: String = "",
    val branchId: String = "",
    val area: String = "",
    val branchName: String = "",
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

    val roleLabel: String
        get() = when (targetRole) {
            "master" -> "마스터"
            "hq" -> "본부 관리자"
            "branch_manager" -> "지사팀장"
            "vehicle" -> "차량"
            else -> "미상(무단 의심)"
        }

    val vehicleLabel: String
        get() {
            val cs = callsign.trim()
            if (cs.isEmpty()) return "차량 (번호 미확인)"
            return formatCallSign(cs) + if (area.isNotBlank()) " [$area]" else ""
        }

    /** v1.2.27: '남원BP소팀 · 595호 [남원]' (차량이 아니면 역할명) */
    val targetLabel: String
        get() = if (targetRole != "vehicle") roleLabel
        else listOf(branchName.trim(), vehicleLabel).filter { it.isNotEmpty() }.distinct().joinToString(" · ")

    companion object {
        fun fromDoc(doc: DocumentSnapshot): SecurityAuditLog? {
            if (!doc.exists()) return null
            return SecurityAuditLog(
                id = doc.id,
                createdAt = doc.safeLong("createdAt") ?: 0L,
                uid = doc.safeString("uid") ?: "",
                eventType = doc.safeString("eventType") ?: "",
                targetRole = doc.safeString("targetRole") ?: "",
                detail = doc.safeString("detail") ?: "",
                masterRead = doc.safeBool("masterRead") ?: false,
                callsign = doc.safeString("callsign") ?: "",
                branchId = doc.safeString("branchId") ?: "",
            )
        }
    }
}

/** 마스터 전용 잠금 모드·알림 읽음 기준 (Firestore system_config/security_policy) */
data class SecurityPolicy(
    val maintenanceMode: Boolean = false,
    // v1.2.9: 실시간 조회 절약 모드 — 필드가 없으면 기본 ON(접힌 소팀 실시간 구독 안 함)
    val economyMode: Boolean = true,
    val lastReadAt: Long = 0L,
    val updatedAt: Long? = null,
) {
    companion object {
        fun fromDoc(doc: DocumentSnapshot): SecurityPolicy? = runCatching {
            if (!doc.exists()) return null
            SecurityPolicy(
                maintenanceMode = doc.safeBool("maintenanceMode") ?: false,
                economyMode = doc.safeBool("economyMode") ?: true,
                lastReadAt = doc.safeLong("lastReadAt") ?: 0L,
                updatedAt = doc.safeLong("updatedAt"),
            )
        }.getOrNull()
    }
}

/** v1.2.9: 마스터 [보안 관리] — DB 상태 점검 리포트 */
data class DbHealthReport(
    val date: String = "",
    val branchesActive: Int = 0,
    val branchesTotal: Int = 0,
    val vehiclesActive: Int = 0,
    val vehiclesTotal: Int = 0,
    val orphanVehicles: Int = 0,
    val loginLogsTotal: Long = 0L,
    val receiptsTotal: Long = 0L,
    val logsTotal: Long = 0L,
    val expiredBlocks: Int = 0,
    val orphanTodayReceipts: Int = 0,
    val duplicateTodaySubs: Int = 0,
    val todayWrites: Long = 0L,
    val estReads: Long = 0L,
    val readsPct: Double = 0.0,
    val writesPct: Double = 0.0,
    val perOpenReads: Int = 0,
    val adminDevices: Int = 1,
    val statusLevel: String = "green",
    val statusLabel: String = "무료 한도 여유 🟢",
    val retentionDays: Int = 30,
    val readsLimit: Long = 50000L,
    val writesLimit: Long = 20000L,
)

/** v1.2.9: 원터치 DB 최적화·정리 결과 */
data class DbCleanupResult(
    val deletedLoginLogs: Int = 0,
    val deletedPushReceipts: Int = 0,
    val cutoffDate: String = "",
    val report: DbHealthReport = DbHealthReport(),
)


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
            val date = doc.safeString("date") ?: return null
            val branchId = doc.safeString("branchId") ?: return null
            val vehicleId = doc.safeString("vehicleId") ?: return null
            return PushReceipt(
                id = doc.id,
                date = date,
                branchId = branchId,
                vehicleId = vehicleId,
                callsign = doc.safeString("callsign") ?: "",
                scheduledTime = doc.safeString("scheduledTime") ?: "",
                receivedAtMs = doc.safeLong("receivedAtMs") ?: 0L,
                openedAtMs = doc.safeLong("openedAtMs"),
                source = doc.safeString("source") ?: "",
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
    /** v1.1.1: 그날 차량별 안전 뉴스 시청 기록 (news_views/{date}_{branchId}_{vehicleId}) */
    val newsViews: List<NewsView> = emptyList(),
    /** v1.2.29: branchId -> 그날 daily_schedules 전체 회차(시간순) — CSV 회차별 행에 사용 */
    val scheduleLists: Map<String, List<DailySchedule>> = emptyMap(),
)

/**
 * 안전 뉴스 시청 횟수 (Firestore news_views/{date}_{branchId}_{vehicleId}) — v1.1.1.
 * - 차량이 '▶ 공식 영상 재생'을 눌러 실제 재생 모달을 열 때마다 viewCount +1 · videoIds 추가(중복 제거).
 * - 관리자(소팀장·본부·마스터) 현황 카드에 '안전뉴스 X/4건 (Y회)' 배지로 표시합니다. (v1.2.16: 영상 4건)
 */
data class NewsView(
    val id: String,
    val date: String,
    val branchId: String,
    val vehicleId: String,
    val callsign: String = "",
    val viewCount: Int = 0,
    val videoIds: List<String> = emptyList(),
    val lastViewedAtMs: Long = 0L,
    val lastVideoTitle: String = "",
) {
    /** 시청한 영상 건수(중복 제거 · 최대 TARGET_COUNT건 — v1.2.16: 4건) */
    val distinctCount: Int
        get() {
            val n = videoIds.filter { it.isNotBlank() }.toSet().size
            val padded = if (n == 0 && viewCount > 0) 1 else n
            return padded.coerceAtMost(TARGET_COUNT)
        }

    /** 예: "2건 (3회)" */
    val summary: String
        get() = "${if (viewCount > 0) distinctCount else 0}건 (${viewCount}회)"

    companion object {
        /** v1.2.16: 하루 안전뉴스 영상 목표 건수(공식 방송사 영상 4건) */
        const val TARGET_COUNT = 4

        fun fromDoc(doc: DocumentSnapshot): NewsView? = runCatching {
            if (!doc.exists()) return null
            val date = doc.safeString("date") ?: return null
            val branchId = doc.safeString("branchId") ?: return null
            val vehicleId = doc.safeString("vehicleId") ?: return null
            val rawVideos = doc.get("videoIds") as? List<*>
            NewsView(
                id = doc.id,
                date = date,
                branchId = branchId,
                vehicleId = vehicleId,
                callsign = doc.safeString("callsign") ?: "",
                viewCount = (doc.safeLong("viewCount") ?: 0L).toInt().coerceAtLeast(0),
                videoIds = rawVideos?.mapNotNull { (it as? String)?.takeIf { s -> s.isNotBlank() } } ?: emptyList(),
                lastViewedAtMs = doc.safeLong("lastViewedAtMs") ?: 0L,
                lastVideoTitle = doc.safeString("lastVideoTitle") ?: "",
            )
        }.getOrNull()
    }
}

/**
 * 오늘의 안전 뉴스 항목 (공식 방송사 유튜브 뉴스 영상 · 저작권 안전 임베드용).
 * Firestore system_config/safety_news.items[] 한 건.
 */
data class SafetyNewsItem(
    val title: String = "",
    val source: String = "",
    val youtubeUrl: String = "",
    val videoId: String = "",
    val summary: String = "",
    val region: String = "",
)

/**
 * 오늘의 안전 뉴스 (Firestore system_config/safety_news).
 * 서버 문서만 매일 새 공식 뉴스 영상으로 바뀌면 앱 업데이트 없이 차량 화면에 즉시 반영됩니다.
 */
data class SafetyNews(
    val date: String = "",
    val updatedAt: Long? = null,
    val items: List<SafetyNewsItem> = emptyList(),
) {
    companion object {
        fun fromDoc(doc: DocumentSnapshot): SafetyNews? = runCatching {
            if (!doc.exists()) return null
            val rawItems = doc.get("items")
            val items = (rawItems as? List<*>)?.mapNotNull { entry ->
                val m = entry as? Map<*, *> ?: return@mapNotNull null
                val videoId = (m["videoId"] as? String)?.trim().orEmpty()
                val youtubeUrl = (m["youtubeUrl"] as? String)?.trim().orEmpty()
                if (videoId.isEmpty() && youtubeUrl.isEmpty()) return@mapNotNull null
                SafetyNewsItem(
                    title = (m["title"] as? String)?.trim().orEmpty(),
                    source = (m["source"] as? String)?.trim().orEmpty(),
                    youtubeUrl = youtubeUrl.ifEmpty { "https://www.youtube.com/watch?v=$videoId" },
                    videoId = videoId,
                    summary = (m["summary"] as? String)?.trim().orEmpty(),
                    region = (m["region"] as? String)?.trim().orEmpty(),
                )
            }?.take(4) ?: emptyList() // v1.2.16: 공식 방송사 뉴스 영상 최대 4건
            SafetyNews(
                date = doc.safeString("date") ?: "",
                updatedAt = doc.safeLong("updatedAt"),
                items = items,
            )
        }.getOrNull()
    }
}

/**
 * v1.2.25: ⚠️ 중대재해 알림 항목 — Firestore system_config/major_disaster_alerts.alerts[] 한 건.
 * (GitHub Actions 스케줄러가 Google News RSS + 고용노동부 보도자료에서 2시간마다 자동 수집)
 */
data class MajorDisasterAlert(
    val id: String = "",
    val title: String = "",
    val date: String = "",
    val region: String = "",
    val industry: String = "",
    val accidentType: String = "기타",
    val summary: String = "",
    val prevention: String = "",
    val source: String = "",
    val url: String = "",
    val fetchedAt: Long = 0L,
) {
    /** 사고 유형(비어 있으면 기타) — 추락 / 끼임 / 감전 / 질식 / 화재·폭발 / 기타 */
    val type: String get() = accidentType.ifBlank { "기타" }
    /** 지역 · 업종 한 줄 */
    val locationLine: String get() = listOf(region, industry).filter { it.isNotBlank() }.joinToString(" · ")
}

/**
 * v1.2.25: ⚠️ 중대재해 알림 문서 (Firestore system_config/major_disaster_alerts).
 *  · alerts: 최신 최대 15건 · latestAlertId · updatedAt(epoch millis, 정수)
 *  · alertNotifiedIds: 자동 푸시로 이미 알린 글 id (중복 푸시 방지용 — 앱에서는 읽지 않음)
 */
data class MajorDisasterFeed(
    val alerts: List<MajorDisasterAlert> = emptyList(),
    val latestAlertId: String = "",
    val updatedAt: Long? = null,
) {
    companion object {
        const val DOC_ID = "major_disaster_alerts"
        const val MAX_ALERTS = 15

        fun fromDoc(doc: DocumentSnapshot): MajorDisasterFeed? = runCatching {
            if (!doc.exists()) return null
            val raw = doc.get("alerts")
            val alerts = (raw as? List<*>)?.mapNotNull { entry ->
                val m = entry as? Map<*, *> ?: return@mapNotNull null
                val title = (m["title"] as? String)?.trim().orEmpty()
                if (title.isEmpty()) return@mapNotNull null
                MajorDisasterAlert(
                    id = (m["id"] as? String)?.trim().orEmpty(),
                    title = title,
                    date = (m["date"] as? String)?.trim().orEmpty(),
                    region = (m["region"] as? String)?.trim().orEmpty(),
                    industry = (m["industry"] as? String)?.trim().orEmpty(),
                    accidentType = (m["accidentType"] as? String)?.trim().orEmpty().ifEmpty { "기타" },
                    summary = (m["summary"] as? String)?.trim().orEmpty(),
                    prevention = (m["prevention"] as? String)?.trim().orEmpty(),
                    source = (m["source"] as? String)?.trim().orEmpty(),
                    url = (m["url"] as? String)?.trim().orEmpty(),
                    fetchedAt = (m["fetchedAt"] as? Number)?.toLong() ?: 0L,
                )
            }?.take(MAX_ALERTS) ?: emptyList()
            MajorDisasterFeed(
                alerts = alerts,
                latestAlertId = doc.safeString("latestAlertId") ?: "",
                updatedAt = doc.safeLong("updatedAt"),
            )
        }.getOrNull()
    }
}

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


// ======================= v1.2.0: 정기점검 (블랙박스 점검 · 사다리 점검 · 차량용 소화기 점검) =======================

/** 정기점검 사진 — 필수 최소 1장 · 최대 2장 · 장당 Base64 300,000자(≈225KB) 이하 */
const val MAX_INSPECTION_PHOTOS = 2
const val MAX_INSPECTION_PHOTO_BASE64_CHARS = 300_000
const val INSPECTION_PHOTO_MAX_SIDE_PX = 800

/** 불량으로 보는 응답 값 */
val INSPECTION_BAD_VALUES: Set<String> = setOf("불량", "미완료", "이상")

/** 소화기 분기 점검 해당 월 (KST 1·4·7·10월 — v1.2.10: 작성은 해당 월 전체 · 미제출 자동 팝업은 1~2일) */
val EXTINGUISHER_MONTHS: Set<Int> = setOf(1, 4, 7, 10)

data class InspectionItemDef(
    val key: String,
    val label: String,
    val kind: String, // "text" | "choice"
    val options: List<String> = emptyList(),
    val placeholder: String = "",
    val defaultValue: String = "",
)

data class InspectionTypeDef(
    val key: String,       // "blackbox" | "ladder" | "extinguisher"
    val label: String,     // "블랙박스" | "사다리" | "소화기"
    val menuLabel: String, // "블랙박스 점검" | "사다리 점검" | "차량용 소화기 점검"
    val icon: String,
    val period: String,    // "month" | "quarter"
    val items: List<InspectionItemDef>,
)

/** 점검표 원문 항목 (웹앱 INSPECTION_TYPES 와 100% 동일) */
val INSPECTION_TYPES: List<InspectionTypeDef> = listOf(
    InspectionTypeDef(
        key = "ladder", label = "사다리", menuLabel = "사다리 점검", icon = "🪜", period = "month",
        items = listOf(
            InspectionItemDef("bolts", "사다리를 구성하는 볼트, 고정나사는 양호한가?", "choice", listOf("양호", "불량")),
            InspectionItemDef("frame", "사다리 프레임, 발판은 닳거나 깨지지 않았는가?", "choice", listOf("양호", "불량")),
            InspectionItemDef("slip", "발판 미끄럼방지 부분은 양호한가?", "choice", listOf("양호", "불량")),
            InspectionItemDef("bent", "사다리 프레임이나 발판은 구부러지지 않았는가?", "choice", listOf("양호", "불량")),
            InspectionItemDef("hinge", "사다리 안전장치(힌지/안전고리)는 잘 작동되는가?", "choice", listOf("양호", "불량")),
            InspectionItemDef("loose", "전체 부품이 느슨하고 흔들리지 않는가?", "choice", listOf("양호", "불량")),
            InspectionItemDef("hingejoint", "경첩 이음쇠는 양호한가?", "choice", listOf("양호", "불량")),
            InspectionItemDef("boardwear", "발판은 깨지거나 닳지 않았는가?", "choice", listOf("양호", "불량")),
        ),
    ),
    InspectionTypeDef(
        key = "blackbox", label = "블랙박스", menuLabel = "블랙박스 점검", icon = "📹", period = "month",
        items = listOf(
            InspectionItemDef("type", "블랙박스 종류는 무엇인가?", "text", placeholder = "예: 스마트카로졸음", defaultValue = "스마트카로졸음"),
            InspectionItemDef("power", "블랙박스 작동 상태는 양호한가?", "choice", listOf("양호", "불량")),
            InspectionItemDef("exterior", "블랙박스 외관상태는 양호한가?", "choice", listOf("양호", "불량")),
            InspectionItemDef("install", "블랙박스 설치상태는 양호한가?", "choice", listOf("양호", "불량")),
            InspectionItemDef("attach", "블랙박스 부착상태는 양호한가?", "choice", listOf("양호", "불량")),
            InspectionItemDef("innercam", "블랙박스 내부카메라 부착상태는 양호한가?", "choice", listOf("양호", "불량")),
            InspectionItemDef("cushion", "졸음예방 진동방석은 정상 작동하는가?", "choice", listOf("양호", "불량")),
            InspectionItemDef("uds", "졸음예방 UDS(눈감지기)는 정상 작동하는가?", "choice", listOf("양호", "불량")),
            InspectionItemDef("sd", "예비 SD카드는 구비되어 있는가?", "choice", listOf("양호", "불량")),
            InspectionItemDef("update", "안전운전도우미 업데이트는 하였는가?", "choice", listOf("완료", "미완료")),
            InspectionItemDef("version", "안전운전도우미 버전 일자 작성", "text", placeholder = "예: 12월 14일"),
        ),
    ),
    InspectionTypeDef(
        key = "extinguisher", label = "소화기", menuLabel = "차량용 소화기 점검", icon = "🧯", period = "quarter",
        items = listOf(
            InspectionItemDef("lost", "소화기는 분실되지 않았는가?", "choice", listOf("양호", "불량")),
            InspectionItemDef("pin", "소화기 안전핀은 빠지지 않고 고정되어 있는가?", "choice", listOf("양호", "불량")),
            InspectionItemDef("gauge", "소화기 게이지는 초록색에 위치해 있는가?", "choice", listOf("양호", "불량")),
            InspectionItemDef("age", "소화기 내구년한 이내에 있는가?", "choice", listOf("양호", "불량")),
            InspectionItemDef("use", "소화기 사용에 문제가 없는가?", "choice", listOf("양호", "불량")),
            InspectionItemDef("spares", "지사 보유 예비 차량용 소화기는 몇대인가?", "text", placeholder = "예: 2"),
        ),
    ),
)

fun inspectionTypeOf(key: String): InspectionTypeDef = INSPECTION_TYPES.firstOrNull { it.key == key } ?: INSPECTION_TYPES.first()

/** KST(Asia/Seoul) 기준 연·월·일 */
object InspectionPeriod {
    private val KST: ZoneId = ZoneId.of("Asia/Seoul")
    fun kstNow(): LocalDate = LocalDate.now(KST)
    fun kstDateStr(date: LocalDate = kstNow()): String = date.format(DateTimeFormatter.ISO_LOCAL_DATE)
    fun monthKey(date: LocalDate = kstNow()): String = "%04d-%02d".format(date.year, date.monthValue)
    fun quarterKey(date: LocalDate = kstNow()): String = "%04d-Q%d".format(date.year, (date.monthValue - 1) / 3 + 1)
    /** v1.2.10: 소화기 분기 점검 작성·업로드 가능 기간 — 1·4·7·10월 해당 월 전체(KST · 1일~말일) */
    fun isExtinguisherOpen(date: LocalDate = kstNow()): Boolean = date.monthValue in EXTINGUISHER_MONTHS
    /** v1.2.36: 소화기 분기 점검 미제출 자동 팝업 기간 — 1·4·7·10월 1~10일(KST · 업로드할 때까지) */
    fun isExtinguisherPopupDay(date: LocalDate = kstNow()): Boolean = date.monthValue in EXTINGUISHER_MONTHS && date.dayOfMonth in 1..10
    /** v1.2.19: 블랙박스 정기점검 미제출 자동 팝업 기간 — 매월 15일~말일(KST) · 작성·업로드는 매월 1일~말일 언제든 가능 */
    fun isBlackboxPopupDay(date: LocalDate = kstNow()): Boolean = date.dayOfMonth >= 15
    /** v1.2.36: 정기점검 통합 미제출 알림 팝업 기간 — 매월 1~2일(사다리) + 1·4·7·10월 1~10일(소화기) + 매월 15일~말일(블랙박스) (KST) */
    fun isMonthlyInspectionPopupDay(date: LocalDate = kstNow()): Boolean = date.dayOfMonth in 1..2 || date.dayOfMonth >= 15 || (date.monthValue in EXTINGUISHER_MONTHS && date.dayOfMonth in 1..10)
    /** 다음 분기 점검 기간 안내 (예: "4월(1~30일)" / "2027년 4월(1~30일)") — 해당 월 내내 작성 가능 */
    fun nextExtinguisherPeriodLabel(date: LocalDate = kstNow()): String {
        if (isExtinguisherOpen(date)) return "${date.monthValue}월 (진행 중)"
        for (i in 1..12) {
            val t = LocalDate.of(date.year, date.monthValue, 1).plusMonths(i.toLong())
            if (t.monthValue in EXTINGUISHER_MONTHS) {
                return (if (t.year == date.year) "" else "${t.year}년 ") + "${t.monthValue}월(1~${t.lengthOfMonth()}일)"
            }
        }
        return ""
    }
    fun quarterLabel(q: String): String {
        val m = Regex("^(\\d{4})-Q([1-4])$").matchEntire(q) ?: return q
        return "${m.groupValues[1]}년 ${m.groupValues[2]}분기"
    }
    fun plusQuarters(q: String, n: Int): String {
        val m = Regex("^(\\d{4})-Q([1-4])$").matchEntire(q) ?: return q
        val idx = m.groupValues[1].toInt() * 4 + (m.groupValues[2].toInt() - 1) + n
        return "%04d-Q%d".format(idx / 4, (idx % 4) + 1)
    }
    fun monthLabel(monthKey: String): String {
        val m = Regex("^(\\d{4})-(\\d{2})$").matchEntire(monthKey) ?: return monthKey
        return "${m.groupValues[1]}년 ${m.groupValues[2].toInt()}월"
    }
}

/** 정기점검 1건 (monthly_inspections/{branchId}_{type}_{YYYY-MM}_{vehicleId}_{createdAtMs}) */
data class MonthlyInspection(
    val id: String,
    val type: String,
    val branchId: String,
    val branchName: String = "",
    val vehicleId: String,
    val callsign: String = "",
    val area: String = "",
    val month: String = "",
    val quarter: String = "",
    val date: String = "",
    val createdAtMs: Long = 0L,
    val blackboxType: String = "",
    val items: Map<String, String> = emptyMap(),
    val versionDate: String = "",
    val notes: String = "",
    val hasIssue: Boolean = false,
    val photos: List<String> = emptyList(),
    val inspectorName: String = "",
    // v1.2.36: 관리자 답변(피드백) — 소팀장·본부·마스터만 수정 가능(차량은 규칙으로 차단)
    val adminReply: String = "",
    val adminReplyBy: String = "",
    val adminReplyAtMs: Long = 0L,
) {
    val schema: InspectionTypeDef get() = inspectionTypeOf(type)
    /** 불량·미완료 항목 [{key,label,value}] */
    val issues: List<Pair<InspectionItemDef, String>>
        get() = schema.items.mapNotNull { it to (items[it.key] ?: "").trim() }.filter { it.second in INSPECTION_BAD_VALUES }
    val displayCallSign: String get() = (if (callsign.endsWith("호")) callsign else callsign + "호") + (if (area.isNotBlank()) " [$area]" else "")

    companion object {
        fun fromDoc(doc: DocumentSnapshot): MonthlyInspection? = runCatching {
            if (!doc.exists()) return null
            val type = doc.safeString("type") ?: return null
            val branchId = doc.safeString("branchId") ?: return null
            val vehicleId = doc.safeString("vehicleId") ?: return null
            val rawItems = doc.get("items") as? Map<*, *>
            val itemsMap = mutableMapOf<String, String>()
            rawItems?.forEach { (k, v) -> if (k is String && v is String) itemsMap[k] = v }
            val rawPhotos = doc.get("photos") as? List<*>
            val photos = rawPhotos?.mapNotNull { (it as? String)?.takeIf { s -> s.isNotBlank() } }?.take(MAX_INSPECTION_PHOTOS) ?: emptyList()
            MonthlyInspection(
                id = doc.id, type = type, branchId = branchId,
                branchName = doc.safeString("branchName") ?: "",
                vehicleId = vehicleId,
                callsign = doc.safeString("callsign") ?: "",
                area = doc.safeString("area") ?: "",
                month = doc.safeString("month") ?: "",
                quarter = doc.safeString("quarter") ?: "",
                date = doc.safeString("date") ?: "",
                createdAtMs = doc.safeLong("createdAtMs") ?: 0L,
                blackboxType = doc.safeString("blackboxType") ?: "",
                items = itemsMap,
                versionDate = doc.safeString("versionDate") ?: "",
                notes = doc.safeString("notes") ?: "",
                hasIssue = doc.safeBool("hasIssue") ?: false,
                photos = photos,
                inspectorName = doc.safeString("inspectorName") ?: "",
                adminReply = doc.safeString("adminReply") ?: "",
                adminReplyBy = doc.safeString("adminReplyBy") ?: "",
                adminReplyAtMs = doc.safeLong("adminReplyAtMs") ?: 0L,
            )
        }.getOrNull()
    }
}

/** 이번 기간(월/분기) 기준 해당 종류 점검 목록 (최신순) */
fun List<MonthlyInspection>.inCurrentPeriod(type: String): List<MonthlyInspection> {
    val now = InspectionPeriod.kstNow()
    val period = if (type == "extinguisher") InspectionPeriod.quarterKey(now) else InspectionPeriod.monthKey(now)
    return filter { it.type == type && (if (type == "extinguisher") it.quarter == period else it.month == period) }
        .sortedByDescending { it.createdAtMs }
}

/** v1.2.19: 팝업 내 블랙박스 항목 안내 문구(웹·Android 공통) */
const val BLACKBOX_POPUP_NOTICE: String = "해당 월로 업데이트 후 업로드해 주세요 (펌웨어 업데이트 확인 후 등록 · 이상 시 언제든 미리 등록 가능)"

/**
 * v1.2.13 / v1.2.19: 이번 달 통합 정기점검 팝업 대상(미제출 항목) — 웹 `pendingMonthlyInspectionTypes` 와 동일 규칙
 *  - 매월 1~2일: 사다리 점검(해당 월 미제출 시) + 1·4·7·10월만 차량용 소화기 점검(해당 분기 미제출 시)
 *  - 매월 15일~말일: 블랙박스 점검(해당 월 미제출 시 · 펌웨어 업데이트 확인 후 등록 안내)
 *  - 그 외 날짜(3~14일): 팝업 없음 · 이미 제출한 항목은 자동 제외
 */
fun List<MonthlyInspection>.pendingMonthlyInspectionTypes(date: LocalDate = InspectionPeriod.kstNow()): List<String> {
    val out = ArrayList<String>()
    val month = InspectionPeriod.monthKey(date)
    val quarter = InspectionPeriod.quarterKey(date)
    fun has(type: String): Boolean = any {
        it.type == type && (if (type == "extinguisher") it.quarter == quarter else it.month == month)
    }
    val earlyPopupDay = date.dayOfMonth == 1 || date.dayOfMonth == 2
    // v1.2.36: 탭 순서 사다리 → 블랙박스 → 소화기 · 소화기 팝업은 분기월 1~10일
    if (earlyPopupDay && !has("ladder")) out.add("ladder")
    if (date.dayOfMonth >= 15 && !has("blackbox")) out.add("blackbox")
    if (InspectionPeriod.isExtinguisherPopupDay(date) && date.monthValue in EXTINGUISHER_MONTHS && !has("extinguisher")) out.add("extinguisher")
    return out
}

/** 점검 상태: "done" | "issue" | "none" */
fun inspectionStatusOf(list: List<MonthlyInspection>): String = when {
    list.isEmpty() -> "none"
    list.any { it.issues.isNotEmpty() } -> "issue"
    else -> "done"
}

fun inspectionStatusLabel(status: String): String = when (status) {
    "done" -> "완료"; "issue" -> "불량"; else -> "미제출"
}
