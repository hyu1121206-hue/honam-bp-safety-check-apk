package com.namwon.safetycheck.data

import android.content.Context
import com.namwon.safetycheck.BuildConfig
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.Timestamp
import java.util.Date
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlin.random.Random

/** 최초 체크리스트 기본 항목 (앱에서 추가·수정·비활성화 가능) */
val DEFAULT_CHECKLIST: List<String> = listOf(
    "음주·숙취 없음 확인",
    "차량 외관·타이어·등화·브레이크 점검",
    "블랙박스 및 안전장비 이상 없음",
    "지연출발 금지 및 안전운행 확인",
)

/**
 * 호남안전ON Firestore 저장소.
 *
 * 로그인/가입 흐름 요약:
 *  - 모든 사용자는 Firebase 익명 인증으로 uid 를 받고, 이름+핸드폰번호(+선택 PIN)가
 *    Firestore 디렉터리와 일치할 때만 bindings/{uid} 문서를 만듭니다.
 *  - 역할: MASTER > HQ(최대 3명) > BRANCH_MANAGER(자기 지사만) > VEHICLE(본인 제출만)
 *  - 차량 가입: [호출부호 + 핸드폰번호] 를 지사팀장이 사전 등록한 vehicles 문서와 먼저 대조 →
 *    일치할 때만 가입(registered=true, registeredAt, fcmToken 저장) → 자동으로 해당 지사에 연결.
 *    일치하지 않으면 즉시 차단합니다.
 */
private const val MAX_LOGIN_FAILS_BEFORE_BLOCK = 5
private const val AUTO_LOCK_MINUTES = 15L
private const val SECURITY_PREFS = "safety_security_prefs"

// 자동 로그인 설정(비밀번호 아님 — 체크박스 값 하나만 기기에 저장)
private const val LOGIN_PREFS = "safety_login_prefs"
private const val KEY_AUTO_LOGIN = "auto_login_enabled"
// 로그인 화면 기억용 키 (이름·소팀명·호출부호·핸드폰번호·마지막 탭만 — PIN/비밀번호 키는 없음)
private const val KEY_LAST_TAB = "remember_last_tab"
private const val KEY_ADMIN_TEAM = "remember_admin_team"
private const val KEY_ADMIN_NAME = "remember_admin_name"
private const val KEY_ADMIN_PHONE = "remember_admin_phone"
private const val KEY_VEHICLE_TEAM = "remember_vehicle_team"
private const val KEY_VEHICLE_CALLSIGN = "remember_vehicle_callsign"
private const val KEY_VEHICLE_PHONE = "remember_vehicle_phone"
private const val KEY_MASTER_NAME = "remember_master_name"
private const val KEY_MASTER_PHONE = "remember_master_phone"
// v1.2.20: 1차량 = 1기기 잠금 — 이 기기에 지속 저장되는 고유 deviceId (UUID · 웹 localStorage 의 honam_device_id 와 같은 역할)
private const val DEVICE_PREFS = "safety_device_prefs"
private const val KEY_DEVICE_ID = "device_id"
private val DEVICE_ID_PATTERN = Regex("^[A-Za-z0-9._-]{8,64}$")

/** v1.2.20: 기기 잠금 확인 결과 (ok=false 면 notice 를 로그인 화면에 안내) */
private data class DeviceCheck(val ok: Boolean, val notice: String = "")

class SafetyRepository(private val appContext: Context? = null) {

    companion object {
        /**
         * 초대·가입 문자에 들어가는 APK 직다운 링크 기본값(무료 Firebase Hosting · 로그인 불필요 · 개인정보 없음).
         * Firestore(system_config/app_distribution · app_release)에 링크가 비어 있거나 읽지 못해도
         * 초대 문자가 "(APK 다운로드 링크는 …에게 문의하세요)" 안내 문구로 대체되지 않고
         * 실제 다운로드 링크가 들어가도록 합니다.
         */
        const val DEFAULT_APK_DOWNLOAD_URL =
            "https://honam-safety-on.web.app/honam-safety-on.apk"

        /** 푸시 수신 기록 문서 ID = {date}_{branchId}_{vehicleId} (FCM 서비스에서도 사용) */
        fun receiptDocId(date: String, branchId: String, vehicleId: String): String = "${date}_${branchId}_${vehicleId}"

        /**
         * v1.1.0: 알림 회차(스케줄 문서)에 대한 제출 문서 ID.
         *  - 그날 첫 예약 문서({branchId}_{date}) → 기존 하루 1건 문서 {branchId}_{date}_{vehicleId} (호환 유지)
         *  - 추가 예약 문서({branchId}_{date}_{HH:mm}) → {branchId}_{date}_{HHmm}_{vehicleId}
         */
        fun roundSubmissionDocId(branchId: String, date: String, vehicleId: String, scheduleId: String?, scheduledTime: String?): String {
            val legacyId = "${branchId}_$date"
            if (scheduleId.isNullOrBlank() || scheduleId == legacyId) return "${branchId}_${date}_$vehicleId"
            val hhmm = (scheduledTime ?: "").replace(":", "").trim()
            return "${branchId}_${date}_${hhmm}_$vehicleId"
        }

        /** 차량별 가장 최근 제출 하나 (하루에 여러 회차 제출이 있어도 현황·요약은 최신 기준) */
        fun latestByVehicle(submissions: List<CheckSubmission>): Map<String, CheckSubmission> =
            submissions.groupBy { it.vehicleId }.mapValues { (_, list) -> list.maxByOrNull { it.submittedAt }!! }

        /** 주간(07:00~18:59) / 야간(19:00~06:59) — 회차 배지 표시용 (v1.2.2 기준 변경) */
        fun isDaytimeTime(time: String): Boolean {
            val m = TimeUtils.parseMinutes(time) ?: 0
            return m in 420..1139
        }
    }

    /** v1.2.31: 푸시 수신 채널(FCM 토큰 또는 웹 푸시 구독)을 하나라도 가지고 있는지 — 웹앱 PWA 전용 차량도 재로그인·GPS 알림 대상 */
    private fun hasPushChannelData(d: Map<String, Any?>): Boolean {
        val fcm = !(d["fcmToken"] as? String).isNullOrBlank()
        val web = d["webPushActive"] == true || d["webPush"] == true
        return fcm || web
    }

    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance()

    private fun col(name: String) = db.collection(name)
    private fun hqCounterRef() = col("meta").document("hq_counter")
    private fun bindingRef(uid: String) = col("bindings").document(uid)
    private fun scheduleId(branchId: String, date: String) = "${branchId}_$date"
    private fun submissionId(branchId: String, date: String, vehicleId: String) = "${branchId}_${date}_$vehicleId"
    private fun receiptId(date: String, branchId: String, vehicleId: String) = "${date}_${branchId}_${vehicleId}"

    // 마지막 로그인 시도에서 추정된 대상 역할·지사 (자동 차단 기록용, 개인정보 없음)
    private var lastAttemptRole: String = "unknown"
    private var lastAttemptBranchId: String = ""
    // v1.2.27: 로그인 실패·자동 잠금 기록에 남길 호출부호 (입력값 또는 매칭된 차량 호출부호)
    private var lastAttemptCallsign: String = ""
    // v1.2.20: 세션 복원이 다른 기기 잠금으로 거부된 경우 로그인 화면에 보여 줄 안내
    var lastRestoreNotice: String? = null
        private set

    fun consumeRestoreNotice(): String? {
        val v = lastRestoreNotice
        lastRestoreNotice = null
        return v
    }

    private var memoryDeviceId: String? = null

    /**
     * v1.2.20: 이 기기 고유 deviceId — SharedPreferences 에 UUID 로 지속 저장(처음 한 번만 생성).
     * 1차량 = 1기기 잠금의 기준값입니다(웹앱의 localStorage UUID 와 같은 역할).
     */
    fun getOrCreateDeviceId(): String {
        val prefs = appContext?.getSharedPreferences(DEVICE_PREFS, Context.MODE_PRIVATE)
        val saved = prefs?.getString(KEY_DEVICE_ID, null)
        if (!saved.isNullOrBlank() && DEVICE_ID_PATTERN.matches(saved)) return saved
        if (prefs != null) {
            val id = java.util.UUID.randomUUID().toString()
            prefs.edit().putString(KEY_DEVICE_ID, id).apply()
            return id
        }
        return memoryDeviceId ?: java.util.UUID.randomUUID().toString().also { memoryDeviceId = it }
    }

    // ======================= 인증 / 세션 =======================

    suspend fun ensureSignedIn(): String {
        auth.currentUser?.let { return it.uid }
        val result = auth.signInAnonymously().await()
        return result.user?.uid
            ?: error("익명 로그인 실패: Firebase 콘솔 > Authentication > 로그인 방법에서 '익명'을 사용 설정하세요.")
    }

    suspend fun restoreSession(): Session? = runCatching { restoreSessionInner() }.getOrNull()

    /** 자동 로그인 세션 복원 본체 (v1.0.5: 어떤 예외가 나도 앱이 종료되지 않도록 바깥에서 runCatching 으로 감쌈) */
    private suspend fun restoreSessionInner(): Session? {
        val uid = auth.currentUser?.uid ?: return null
        val doc = runCatching { bindingRef(uid).get().await() }.getOrNull() ?: return null
        if (!doc.exists()) return null
        val role = Role.fromWire(doc.getString("role")) ?: return null
        val name = doc.getString("name") ?: return null
        val phone = doc.getString("phone") ?: return null
        // 보안 차단(연속 실패 자동 잠금 등) 중인 UID 는 세션 복원을 거부하고 로그인 화면으로 보냄
        val block = runCatching {
            SecurityBlock.fromDoc(col("security_blocks").document(uid).get().await())
        }.getOrNull()
        if (block?.isCurrentlyBlocking == true) {
            runCatching { bindingRef(uid).delete().await() }
            return null
        }
        val session = Session(uid, role, name, phone, doc.getString("branchId"), doc.getString("vehicleId"))
        val stillValid = runCatching { isSessionStillValid(session) }.getOrDefault(true)
        if (stillValid) {
            // v1.2.20: 차량은 세션 복원 때도 1차량=1기기 잠금 확인 — 비어 있으면 이 기기로 묶고, 다른 기기면 즉시 로그아웃 + 안내
            if (session.role == Role.VEHICLE) {
                val dev = ensureVehicleDevice(session.vehicleId)
                if (!dev.ok) {
                    runCatching { bindingRef(uid).delete().await() }
                    runCatching { auth.signOut() }
                    if (dev.notice.isNotEmpty()) lastRestoreNotice = dev.notice
                    return null
                }
            }
            return session
        }
        // 권한이 회수/비활성화된 세션 → 바인딩 삭제 후 로그아웃
        runCatching { bindingRef(uid).delete().await() }
        runCatching { auth.signOut() }
        return null
    }

    /**
     * v1.2.20: 차량 세션의 1차량=1기기 잠금 확인.
     *  · boundDeviceId 가 비어 있으면 현재 기기 deviceId 로 최초 1회 고정(규칙도 최초 1회만 허용)
     *  · 이미 다른 기기에 고정되어 있으면 ok=false + notice → 즉시 로그아웃
     *  · 문서가 없으면 ok=false(차량 삭제 등) · 일시적 네트워크 오류는 세션 유지
     */
    private suspend fun ensureVehicleDevice(vehicleId: String?): DeviceCheck {
        if (vehicleId.isNullOrBlank()) return DeviceCheck(false)
        val deviceId = getOrCreateDeviceId()
        val ref = col("vehicles").document(vehicleId)
        val snap = runCatching { ref.get().await() }.getOrElse { return DeviceCheck(true) }
        if (!snap.exists()) return DeviceCheck(false)
        val v = Vehicle.fromDoc(snap) ?: return DeviceCheck(false)
        if (v.isDeviceLockedBy(deviceId)) return DeviceCheck(false, VEHICLE_DEVICE_LOCKED_MESSAGE)
        if (v.needsDeviceBind) {
            val ok = runCatching {
                ref.update(
                    mapOf(
                        "boundDeviceId" to deviceId,
                        "boundAt" to System.currentTimeMillis(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }.isSuccess
            if (!ok) {
                // 다른 기기가 먼저 묶었을 수 있음 → 다시 확인. 그 밖의 오류(오프라인 등)는 세션 유지
                val re = runCatching { ref.get().await() }.getOrNull()
                val rv = if (re != null && re.exists()) Vehicle.fromDoc(re) else null
                if (rv != null && rv.isDeviceLockedBy(deviceId)) return DeviceCheck(false, VEHICLE_DEVICE_LOCKED_MESSAGE)
            }
        }
        return DeviceCheck(true)
    }

    private suspend fun isSessionStillValid(s: Session): Boolean = when (s.role) {
        Role.MASTER -> {
            // 마스터는 bindings 의 이름·전화해시·비밀번호해시가 system_config/master_admin 과
            // 모두 일치해야만 활성입니다. 규칙이 master_admin 읽기를 그 일치 여부로만 허용하므로,
            // 비밀번호 해시가 바뀐 뒤에는 PERMISSION_DENIED 가 나고 여기서 세션을 무효 처리합니다.
            val result = runCatching { col("system_config").document("master_admin").get().await() }
            val err = result.exceptionOrNull()
            when {
                result.isSuccess -> (result.getOrNull()?.exists() == true) && bindingRef(s.uid).get().await().exists()
                err is FirebaseFirestoreException &&
                    err.code == FirebaseFirestoreException.Code.PERMISSION_DENIED -> false
                // 오프라인 등 일시적 오류는 세션 유지(실제 데이터 접근은 규칙이 계속 검증)
                else -> true
            }
        }
        Role.HQ -> col("hq_admins").document(s.phone).get().await().exists()
        Role.BRANCH_MANAGER -> {
            val bid = s.branchId ?: return false
            val b = Branch.fromDoc(col("branches").document(bid).get().await()) ?: return false
            // 승인 대기/거절 상태도 화면에 보여줘야 하므로 명칭·활성 여부까지만 확인
            b.active && b.managerActive && b.managerDisplayTitle == s.name
        }
        Role.VEHICLE -> {
            val vid = s.vehicleId ?: return false
            val v = Vehicle.fromDoc(col("vehicles").document(vid).get().await()) ?: return false
            v.active && v.phone == s.phone
        }
    }

    /** bindings/{uid} 생성 공통 처리 (PIN 검증 포함) */
    private suspend fun saveBinding(
        uid: String,
        role: Role,
        name: String,
        phone: String,
        branchId: String?,
        vehicleId: String?,
        storedPinHash: String?,
        enteredPin: String,
    ): LoginOutcome {
        if (storedPinHash != null) {
            if (enteredPin.isEmpty()) {
                return LoginOutcome.Failure("이 계정은 PIN이 필요합니다. 4자리 PIN을 입력하세요.", pinRequired = true)
            }
            if (SecurityUtils.pinHash(enteredPin) != storedPinHash) {
                return LoginOutcome.Failure("PIN이 일치하지 않습니다.", pinRequired = true)
            }
        }
        bindingRef(uid).set(
            hashMapOf(
                "role" to role.wire,
                "name" to name,
                "phone" to phone,
                "branchId" to branchId,
                "vehicleId" to vehicleId,
                "pinHash" to storedPinHash,
                "createdAt" to FieldValue.serverTimestamp(),
            )
        ).await()
        return LoginOutcome.Success(Session(uid, role, name, phone, branchId, vehicleId))
    }

    // ----------------------- ① 관리자 로그인 (본부 / 지사팀장) -----------------------

    /**
     * v1.1.1: 로그인/입장 재시도 전 기존 바인딩 정리.
     *  - 이전 차량 바인딩(role=vehicle)이 남아 있는 상태(자동 로그인 OFF 등)로 [가입/입장]을 누르면
     *    규칙상 차량 역할은 vehicles 목록 조회가 막혀 PERMISSION_DENIED 가 났습니다.
     *  - 자기 bindings/{uid} 삭제는 규칙상 항상 허용되므로 시도 전에 지워 재입장이 에러 없이 성공하게 합니다.
     */
    private suspend fun clearOwnBindingBeforeLogin(uid: String): Boolean {
        // v1.2.27: 실패를 조용히 무시하지 않고 1회 재시도 — 그래도 실패하면 false
        for (attempt in 0 until 2) {
            if (runCatching { bindingRef(uid).delete().await() }.isSuccess) return true
            if (attempt == 0) delay(250)
        }
        return false
    }

    /**
     * 관리자(본부/지사팀장) 로그인 공개 래퍼.
     * - 로컬·원격 자동 잠금 확인 → 내부 로그인 → 실패 시 연속 실패 누적(5회에 15분 자동 잠금)
     */
    suspend fun loginAdmin(
        nameInput: String,
        phoneInput: String,
        pinInput: String,
        teamInput: String = "",
    ): LoginOutcome {
        checkLocalBlock("admin")?.let { return LoginOutcome.Failure(it) }
        val outcome = loginAdminInternal(nameInput, phoneInput, pinInput, teamInput)
        when (outcome) {
            is LoginOutcome.Success -> clearLocalFailures("admin")
            is LoginOutcome.Failure -> if (outcome.credentialFailure) {
                recordLoginFailure("admin", lastAttemptRole, lastAttemptBranchId)
            }
        }
        return outcome
    }

    private suspend fun loginAdminInternal(
        nameInput: String,
        phoneInput: String,
        pinInput: String,
        teamInput: String = "",
    ): LoginOutcome {
        lastAttemptRole = "hq"
        lastAttemptBranchId = ""
        lastAttemptCallsign = ""
        val name = nameInput.trim()
        val phone = PhoneUtils.normalize(phoneInput)
        val pin = pinInput.trim()
        if (name.isEmpty()) return LoginOutcome.Failure("소팀장 이름(또는 관리자 이름)을 입력하세요.", credentialFailure = false)
        if (!PhoneUtils.isValid(phone)) return LoginOutcome.Failure("핸드폰 번호를 정확히 입력하세요. (예: 010-1234-5678)", credentialFailure = false)
        if (pin.isNotEmpty() && !pin.matches(Regex("^\\d{4}$"))) {
            return LoginOutcome.Failure("PIN은 숫자 4자리입니다. (PIN 없는 계정은 비워두세요)", credentialFailure = false)
        }
        val uid = try {
            ensureSignedIn()
        } catch (e: Exception) {
            return LoginOutcome.Failure("로그인 준비 실패: ${e.message ?: "네트워크를 확인하세요."}")
        }
        clearOwnBindingBeforeLogin(uid)
        return try {
            // 1) 본부 관리자 (hq_admins 문서 ID = 핸드폰번호 숫자, 마스터가 사전 등록) — 소팀명 불필요
            val hqSnap = col("hq_admins").document(phone).get().await()
            if (hqSnap.exists() && hqSnap.getString("name") == name) {
                val admin = HqAdmin.fromDoc(hqSnap)
                if (admin?.isRejected == true) {
                    return LoginOutcome.Failure("본부 관리자 가입 신청이 거절되었습니다.\n마스터에게 문의하세요.")
                }
                val outcome = saveBinding(uid, Role.HQ, name, phone, null, null, hqSnap.getString("pinHash"), pin)
                if (outcome is LoginOutcome.Success && admin?.isApproved == false) {
                    // 마스터 승인 대기(PENDING)로 접수 + 신청 기록 저장
                    runCatching {
                        col("hq_admins").document(phone).set(
                            hashMapOf(
                                "requestedAt" to System.currentTimeMillis(),
                                "requestedPhone" to phone,
                                "phoneMatched" to true,
                                "updatedAt" to FieldValue.serverTimestamp(),
                            ),
                            SetOptions.merge(),
                        ).await()
                    }
                }
                return outcome
            }
            // 2) 지사팀장 (마스터가 등록한 '소팀명 + 소팀장 이름 + 핸드폰번호'로 매칭)
            val allBranches = col("branches").get().await().documents.mapNotNull { Branch.fromDoc(it) }
            val titled = allBranches.filter { it.active && it.hasManager && it.managerDisplayTitle == name }
            if (titled.isNotEmpty()) {
                // 소팀명은 가입하는 사람이 직접 입력한 값과 등록된 소팀명(displayTeamName)을 정규화 비교
                if (teamInput.isBlank()) {
                    return LoginOutcome.Failure("소팀명을 입력하세요. (예: 남원BP소팀)", credentialFailure = false)
                }
                val normalizedTeam = toTeamName(teamInput)
                val sameTeam = titled.filter { it.displayTeamName == normalizedTeam }
                if (sameTeam.isEmpty()) {
                    return LoginOutcome.Failure("소팀명이 일치하지 않습니다.\n등록된 소팀명을 확인하세요. (예: 남원BP소팀)")
                }
                // 사전 등록 번호와 같은 번호를 우선 선택, 없으면 승인 대기 중인 소팀의 신청으로 기록
                val branch = sameTeam.firstOrNull { it.managerPhone == phone }
                    ?: sameTeam.firstOrNull { it.approvalStatus == "PENDING" || it.approvalStatus == "REJECTED" }
                    ?: return LoginOutcome.Failure("소팀장으로 등록된 핸드폰 번호와 다릅니다.\n번호를 확인하거나 마스터에게 문의하세요.")
                lastAttemptRole = "branch_manager"
                lastAttemptBranchId = branch.id
                // v1.0.6: 거절(REJECTED) 상태도 로그인 후 [마스터 재승인이 필요합니다] 팝업에서
                // [재승인 요청하기] 버튼으로 재승인을 요청할 수 있도록 성공으로 처리합니다.
                // (승인 전에는 대기 화면만 보이며, 실제 데이터 접근은 규칙이 막습니다)
                val outcome = saveBinding(uid, Role.BRANCH_MANAGER, name, phone, branch.id, null, branch.managerPinHash, pin)
                if (outcome is LoginOutcome.Success && branch.approvalStatus != "APPROVED" && branch.approvalStatus != "REJECTED") {
                    // 마스터 승인 대기(PENDING) 상태로 전환 + 신청 번호 기록 (일치 여부 함께 저장)
                    runCatching {
                        col("branches").document(branch.id).set(
                            hashMapOf(
                                "requestedAt" to System.currentTimeMillis(),
                                "requestedPhone" to phone,
                                "phoneMatched" to (branch.managerPhone == phone),
                                "updatedAt" to FieldValue.serverTimestamp(),
                            ),
                            SetOptions.merge(),
                        ).await()
                    }
                }
                return outcome
            }
            // 3) 차량 계정이 관리자 탭으로 들어온 경우 안내
            val vehicles = col("vehicles").whereEqualTo("phone", phone).whereEqualTo("active", true).get().await()
                .documents.mapNotNull { Vehicle.fromDoc(it) }
            if (vehicles.any { callSignsMatch(it.callsign, name) || it.driverName == name }) {
                return LoginOutcome.Failure("차량 계정입니다. [차량 가입/입장] 탭에서 호출부호와 핸드폰번호로 입장해 주세요.")
            }
            LoginOutcome.Failure("등록된 관리자 정보를 찾을 수 없습니다.\n이름과 핸드폰 번호를 확인하거나 본부 관리자에게 권한 등록을 요청하세요.")
        } catch (e: Exception) {
            LoginOutcome.Failure("로그인 확인 실패: ${e.message ?: "네트워크를 확인하세요."}")
        }
    }

    // ----------------------- ② 차량 가입 / 입장 -----------------------

    /**
     * 가입 인증 순서:
     *  1. 입력한 [호출부호 + 핸드폰번호] 를 지사팀장이 사전 등록한 vehicles 문서(active = true)와 먼저 대조
     *  2. 일치하지 않거나 비활성(active=false) 차량이면 즉시 차단 (임의 가입 불가)
     *  3. 사전 등록된 차량과 일치하면 **마스터·소팀장의 추가 승인 없이 즉시** PIN 검증(설정된 차량만)
     *     → bindings 생성 → registered=true, registeredAt, fcmToken 저장 → 차량 체크리스트 화면 바로 진입
     *     (지사 approvalStatus 와 무관 — 지사가 보내준 차량은 바로 사용 가능. 현재 무료 Spark 기본 모드에서는
     *      OTP 없이 이 방식으로 즉시 가입. Phone Auth SMS OTP 확장 훅은 PhoneOtpVerifier.kt / ARCHITECTURE.md 참고)
     */
    suspend fun joinVehicle(
        callSignInput: String,
        phoneInput: String,
        pinInput: String,
        teamInput: String = "",
    ): LoginOutcome {
        checkLocalBlock("vehicle")?.let { return LoginOutcome.Failure(it) }
        val outcome = joinVehicleInternal(callSignInput, phoneInput, pinInput, teamInput)
        when (outcome) {
            is LoginOutcome.Success -> clearLocalFailures("vehicle")
            is LoginOutcome.Failure -> if (outcome.credentialFailure) {
                recordLoginFailure("vehicle", lastAttemptRole, lastAttemptBranchId, lastAttemptCallsign)
            }
        }
        return outcome
    }

    private suspend fun joinVehicleInternal(
        callSignInput: String,
        phoneInput: String,
        pinInput: String,
        teamInput: String = "",
    ): LoginOutcome {
        lastAttemptRole = "vehicle"
        lastAttemptBranchId = ""
        lastAttemptCallsign = ""
        val callsign = callSignInput.trim()
        lastAttemptCallsign = callsign
        val phone = PhoneUtils.normalize(phoneInput)
        val pin = pinInput.trim()
        if (callsign.isEmpty()) return LoginOutcome.Failure("호출부호를 입력하세요. (예: 592호)", credentialFailure = false)
        if (!PhoneUtils.isValid(phone)) return LoginOutcome.Failure("핸드폰 번호를 정확히 입력하세요. (예: 010-1234-5678)", credentialFailure = false)
        if (pin.isNotEmpty() && !pin.matches(Regex("^\\d{4}$"))) {
            return LoginOutcome.Failure("PIN은 숫자 4자리입니다. (PIN 없는 차량은 비워두세요)", credentialFailure = false)
        }
        val uid = try {
            ensureSignedIn()
        } catch (e: Exception) {
            return LoginOutcome.Failure("가입 준비 실패: ${e.message ?: "네트워크를 확인하세요."}")
        }
        val cleared = clearOwnBindingBeforeLogin(uid)
        // v1.2.27: 어느 단계(list · binding · update)에서 권한 오류가 났는지 메시지에 작게 표시
        var step = "list"
        return try {
            // 1) 사전 등록 대조: 핸드폰번호 + 호출부호
            val snap = col("vehicles").whereEqualTo("phone", phone).whereEqualTo("active", true).get().await()
            val matched = snap.documents.mapNotNull { Vehicle.fromDoc(it) }
                .firstOrNull { callSignsMatch(it.callsign, callsign) }
            if (matched == null) {
                // v1.2.4: 삭제·비활성(사용 중 해제) 차량은 재로그인 차단 — 비활성 차량이면 그 사유를 안내
                val inactive = runCatching {
                    col("vehicles").whereEqualTo("phone", phone).get().await()
                        .documents.mapNotNull { Vehicle.fromDoc(it) }
                        .firstOrNull { callSignsMatch(it.callsign, callsign) && !it.active }
                }.getOrNull()
                if (inactive != null) {
                    return LoginOutcome.Failure(
                        "관리자에 의해 차량 등록이 해제(비활성)되어 로그인할 수 없습니다.\n다시 이용하려면 지사팀장에게 차량 재등록을 요청하세요.",
                        credentialFailure = false,
                    )
                }
                // 사전 등록 데이터와 불일치 → 즉시 차단
                return LoginOutcome.Failure(
                    "지사팀장이 등록한 호출부호·핸드폰번호와 일치하지 않습니다.\n관리자에 의해 차량 등록이 해제(삭제)된 경우 로그인할 수 없습니다. 팀장님께 확인해 주세요.",
                )
            }
            lastAttemptBranchId = matched.branchId
            lastAttemptCallsign = matched.callsign.ifBlank { callsign }
            // v1.2.20: 1차량 = 1기기 잠금 — 이미 다른 기기에 연결된 차량이면 로그인 정보를 넣어도 즉시 차단
            val deviceId = getOrCreateDeviceId()
            if (matched.isDeviceLockedBy(deviceId)) {
                return LoginOutcome.Failure(VEHICLE_DEVICE_LOCKED_MESSAGE, credentialFailure = false)
            }
            // 1-2) 사전 등록 차량 = 지사(소팀장)가 보낸 차량 → 별도 승인 없이 바로 통과.
            //      (소팀명은 참고값이며, 비어 있거나 표기가 달라도 가입을 막지 않습니다. 차량 문서의 branchId 가 기준입니다.)
            // 2) 일치 → PIN 검증(설정된 차량만) → 바인딩 생성 → 가입 완료 저장
            step = "binding"
            val outcome = saveBinding(
                uid = uid,
                role = Role.VEHICLE,
                name = matched.callsign,
                phone = phone,
                branchId = matched.branchId,
                vehicleId = matched.id,
                storedPinHash = matched.pinHash,
                enteredPin = pin,
            )
            if (outcome !is LoginOutcome.Success) return outcome

            // 가입 완료 표시 + FCM 토큰 연결 (자동으로 해당 지사 소속 차량으로 연결됨)
            val token = runCatching { FirebaseMessaging.getInstance().token.await() }.getOrNull()
            val now = System.currentTimeMillis()
            val updates = mutableMapOf<String, Any>(
                "registered" to true,
                "registeredAt" to (matched.registeredAt ?: now),
                // v1.2.2: 가입·로그인 상태 — 웹앱 로그인도 가입 완료로 인정 + 실시간 로그인 배지
                "joinedAtMs" to (matched.joinedAtMs ?: now),
                "linkedUid" to uid,
                "isLoggedIn" to true,
                "lastLoginAtMs" to now,
                "updatedAt" to FieldValue.serverTimestamp(),
                // v1.2.21: 로그인 성공 → 재로그인 안내 요청 해제
                "reloginNoticePending" to false,
            )
            if (!token.isNullOrBlank()) updates["fcmToken"] = token
            // v1.2.20: 처음 로그인하는 기기 1대를 이 차량에 고정(boundDeviceId · boundAt) — 이후 다른 기기 로그인은 차단
            val bindNow = matched.needsDeviceBind
            if (bindNow) {
                updates["boundDeviceId"] = deviceId
                updates["boundAt"] = now
            }
            // 본인 차량 문서는 바인딩이 생긴 뒤라야 규칙(차량 본인 토큰/가입 필드만 수정)을 통과합니다.
            step = "update"
            val updateErr = runCatching { col("vehicles").document(matched.id).update(updates).await() }.exceptionOrNull()
            val updated = updateErr == null
            if (!updated && bindNow) {
                // 다른 기기가 먼저 묶은 경우(경합) → 차단하고 바인딩 정리. 그 밖의 일시 오류는 로그인 유지(세션 복원 때 재시도)
                val re = runCatching { col("vehicles").document(matched.id).get().await() }.getOrNull()
                val rv = if (re != null && re.exists()) Vehicle.fromDoc(re) else null
                if (rv != null && rv.isDeviceLockedBy(deviceId)) {
                    runCatching { bindingRef(uid).delete().await() }
                    return LoginOutcome.Failure(VEHICLE_DEVICE_LOCKED_MESSAGE, credentialFailure = false)
                }
            }
            // v1.2.27: 권한 오류는 숨기지 않고 어느 단계에서 막혔는지 알려 줍니다(다른 일시 오류는 기존처럼 로그인 유지)
            if (updateErr is FirebaseFirestoreException && updateErr.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) throw updateErr
            // v1.2.2: 로그인 기록 (vehicle_login_logs) — 실제 로그인 성공 시에만 기록
            runCatching {
                col("vehicle_login_logs").add(
                    hashMapOf(
                        "branchId" to matched.branchId, "vehicleId" to matched.id, "callsign" to matched.callsign,
                        "action" to "login", "platform" to "android", "atMs" to now,
                    )
                ).await()
            }

            LoginOutcome.Success(Session(uid, Role.VEHICLE, matched.callsign, phone, matched.branchId, matched.id))
        } catch (e: Exception) {
            // v1.1.1: 차량 로그인 화면에서 헷달리지 않도록 원인별 안내 (연속 실패 잠금 횟수에는 넣지 않음)
            // v1.2.27: 어느 단계(list · binding · update)에서 막혔는지 + 간단한 오류 코드를 작게 표시
            if ((e as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                val clearNote = if (!cleared) " · 이전 바인딩 정리 실패" else ""
                return LoginOutcome.Failure(
                    "가입 확인 중 일시적인 권한 오류가 발생했습니다. 잠시 후 [가입/입장]을 다시 눌러 주세요. 계속되면 지사팀장에게 문의하세요.\n(오류 위치: $step · permission-denied$clearNote)",
                    credentialFailure = false,
                )
            }
            LoginOutcome.Failure("가입 실패: ${e.message ?: "네트워크/규칙을 확인하세요."}")
        }
    }

    // ----------------------- ③ 마스터(개발자) 로그인 -----------------------

    /**
     * 이름 + 핸드폰번호 + 영문·숫자 비밀번호.
     * 클라이언트는 비밀번호를 SHA-256 해시로 바꿔 bindings 문서에 넣고,
     * Firestore 규칙이 system_config/master_admin 의 해시와 서버측에서 비교합니다.
     * (config 문서는 클라이언트가 읽지 않습니다)
     */
    suspend fun loginMaster(nameInput: String, phoneInput: String, passwordInput: String): LoginOutcome {
        checkLocalBlock("master")?.let { return LoginOutcome.Failure(it) }
        val outcome = loginMasterInternal(nameInput, phoneInput, passwordInput)
        when (outcome) {
            is LoginOutcome.Success -> clearLocalFailures("master")
            is LoginOutcome.Failure -> if (outcome.credentialFailure) {
                recordLoginFailure("master", lastAttemptRole, lastAttemptBranchId)
            }
        }
        return outcome
    }

    private suspend fun loginMasterInternal(nameInput: String, phoneInput: String, passwordInput: String): LoginOutcome {
        lastAttemptRole = "master"
        lastAttemptBranchId = ""
        lastAttemptCallsign = ""
        val name = nameInput.trim()
        val phone = PhoneUtils.normalize(phoneInput)
        val password = passwordInput.trim()
        if (name.isEmpty()) return LoginOutcome.Failure("마스터 이름을 입력하세요.", credentialFailure = false)
        if (!PhoneUtils.isValid(phone)) return LoginOutcome.Failure("핸드폰 번호를 정확히 입력하세요.", credentialFailure = false)
        if (password.isEmpty()) return LoginOutcome.Failure("비밀번호를 입력하세요.", credentialFailure = false)
        val uid = try {
            ensureSignedIn()
        } catch (e: Exception) {
            return LoginOutcome.Failure("로그인 준비 실패: ${e.message ?: "네트워크를 확인하세요."}")
        }
        clearOwnBindingBeforeLogin(uid)
        return try {
            bindingRef(uid).set(
                hashMapOf(
                    "role" to Role.MASTER.wire,
                    "name" to name,
                    "phone" to phone,
                    "phoneHash" to SecurityUtils.phoneHash(phone),
                    "passwordHash" to SecurityUtils.passwordHash(password),
                    "branchId" to null,
                    "vehicleId" to null,
                    "pinHash" to null,
                    "createdAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            LoginOutcome.Success(Session(uid, Role.MASTER, name, phone))
        } catch (e: Exception) {
            // 계정·설정 존재 여부를 드러내지 않는 일반 메시지
            LoginOutcome.Failure("이름, 핸드폰 번호 또는 비밀번호가 일치하지 않습니다. 다시 확인해 주세요.")
        }
    }

    // ----------------------- 부트스트랩: 첫 본부 관리자 -----------------------

    suspend fun hqCounterExists(): Boolean = hqCounterRef().get().await().exists()

    suspend fun hqCount(): Int = hqCounterRef().get().await().getLong("count")?.toInt() ?: 0

    /**
     * 아직 본부 관리자가 없을 때 첫 본부 관리자(1/3)를 등록합니다.
     * hq_admins 문서 + meta/hq_counter(=1) 를 한 배치로 쓴 뒤, 바인딩을 만듭니다.
     */
    suspend fun bootstrapFirstHq(nameInput: String, phoneInput: String, pinInput: String): LoginOutcome {
        val name = nameInput.trim()
        val phone = PhoneUtils.normalize(phoneInput)
        val pin = pinInput.trim()
        if (name.isEmpty()) return LoginOutcome.Failure("이름을 입력하세요.")
        if (!PhoneUtils.isValid(phone)) return LoginOutcome.Failure("핸드폰 번호를 정확히 입력하세요.")
        if (!pin.matches(Regex("^\\d{4}$"))) return LoginOutcome.Failure("초기 본부 관리자는 4자리 PIN을 반드시 설정하세요.")
        val uid = try {
            ensureSignedIn()
        } catch (e: Exception) {
            return LoginOutcome.Failure("설정 준비 실패: ${e.message}")
        }
        return try {
            if (hqCounterExists()) {
                return LoginOutcome.Failure("이미 본부 관리자가 등록되어 있습니다. [관리자 로그인] 탭을 이용하세요.")
            }
            val pinHash = SecurityUtils.pinHash(pin)
            val batch = db.batch()
            batch.set(
                col("hq_admins").document(phone),
                hashMapOf(
                    "name" to name,
                    "phone" to phone,
                    "pinHash" to pinHash,
                    // 첫 본부 관리자(설정자)는 마스터가 없는 초기 상태이므로 곧 바로 승인 상태
                    "approvalStatus" to "APPROVED",
                    "approvedAt" to System.currentTimeMillis(),
                    "requestedAt" to null,
                    "requestedPhone" to null,
                    "phoneMatched" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            )
            batch.set(
                hqCounterRef(),
                hashMapOf("count" to 1, "updatedAt" to FieldValue.serverTimestamp())
            )
            batch.commit().await()
            // 배치 커밋 후 바인딩 생성 (규칙이 hq_admins 존재를 확인할 수 있도록 별도 쓰기)
            saveBinding(uid, Role.HQ, name, phone, null, null, pinHash, pin)
        } catch (e: Exception) {
            LoginOutcome.Failure("초기 설정 실패: ${e.message ?: "Firestore 규칙/네트워크를 확인하세요."}")
        }
    }

    suspend fun logout() {
        // 로그아웃 = 자동 로그인 해제. 다음 실행에서 로그인 화면부터 시작합니다.
        setAutoLoginEnabled(false)
        val uid = auth.currentUser?.uid
        if (uid != null) {
            // v1.2.2: 차량이 [로그아웃]을 누르면 바인딩을 지우기 전에 isLoggedIn=false + 로그인 기록(logout) 남김
            runCatching {
                val b = bindingRef(uid).get().await()
                if (b.exists() && b.getString("role") == Role.VEHICLE.wire) {
                    val vid = b.getString("vehicleId")
                    if (!vid.isNullOrBlank()) {
                        recordVehicleLogout(
                            branchId = b.getString("branchId") ?: "",
                            vehicleId = vid,
                            callsign = b.getString("name") ?: "",
                            platform = "android",
                        )
                    }
                }
            }
            runCatching { bindingRef(uid).delete().await() }
        }
        runCatching { auth.signOut() }
    }

    /** v1.2.2: 차량 로그아웃 처리 — vehicles/{id}.isLoggedIn=false · lastLogoutAtMs + vehicle_login_logs(logout) */
    private suspend fun recordVehicleLogout(branchId: String, vehicleId: String, callsign: String, platform: String) {
        val now = System.currentTimeMillis()
        runCatching {
            // v1.2.21: fcmToken 이 남아 있는 차량은 재로그인 안내 푸시를 1회 예약합니다(기존 기기 토큰으로 발송)
            val doc = runCatching { col("vehicles").document(vehicleId).get().await() }.getOrNull()
            val d: Map<String, Any> = if (doc != null && doc.exists()) (doc.data ?: emptyMap()) else emptyMap()
            val patch = mutableMapOf<String, Any>(
                "isLoggedIn" to false, "lastLogoutAtMs" to now, "updatedAt" to FieldValue.serverTimestamp(),
            )
            if (hasPushChannelData(d)) {
                patch["reloginNoticePending"] = true
                patch["reloginNoticeReason"] = "logout"
                patch["reloginNoticeAt"] = now
                patch["reloginNoticeDeviceId"] = (d["boundDeviceId"] as? String) ?: ""
            }
            col("vehicles").document(vehicleId).update(patch).await()
        }
        runCatching {
            col("vehicle_login_logs").add(
                hashMapOf(
                    "branchId" to branchId, "vehicleId" to vehicleId, "callsign" to callsign,
                    "action" to "logout", "platform" to platform, "atMs" to now,
                )
            ).await()
        }
    }

    /**
     * v1.2.2: 차량 세션 복원(앱을 다시 열었을 때) — isLoggedIn=true · lastLoginAtMs=now 갱신.
     *  · joinedAtMs / linkedUid / registered 가 없는 기존 문서에도 자동으로 채워 가입 완료로 전환
     *  · 세션 복원마다 로그인 기록을 도배하지 않도록 vehicle_login_logs 는 남기지 않고,
     *    이미 로그인 상태이고 1분 이내면 쓰기를 건너뜁니다.
     */
    suspend fun markVehicleLoggedIn(session: Session) {
        if (session.role != Role.VEHICLE) return
        val vid = session.vehicleId ?: return
        runCatching {
            val ref = col("vehicles").document(vid)
            val d = ref.get().await()
            if (!d.exists()) return
            val now = System.currentTimeMillis()
            val last = d.safeLong("lastLoginAtMs") ?: 0L
            // v1.2.21: 재로그인 안내 요청이 남아 있으면 1분 이내라도 즉시 해제(요청이 대기 중이면 푸시가 나가면 안 됨)
            val hadPending = d.safeBool("reloginNoticePending") == true
            // v1.2.23: 접속한 앱 버전(appVersion)도 함께 기록 — 구버전이면 업데이트 안내 푸시 대상
            val appVersionOutdated = (d.safeString("appVersion") ?: "") != BuildConfig.VERSION_NAME
            if (d.safeBool("isLoggedIn") == true && now - last < 60_000L && !hadPending && !appVersionOutdated) return
            val patch = mutableMapOf<String, Any>(
                "isLoggedIn" to true, "lastLoginAtMs" to now, "updatedAt" to FieldValue.serverTimestamp(),
                "reloginNoticePending" to false,
                "appVersion" to BuildConfig.VERSION_NAME, "appVersionUpdatedAt" to now,
            )
            if ((d.safeLong("joinedAtMs") ?: 0L) <= 0L) patch["joinedAtMs"] = now
            if (d.safeString("linkedUid").isNullOrBlank()) patch["linkedUid"] = session.uid
            if (d.safeBool("registered") != true) {
                patch["registered"] = true
                if ((d.safeLong("registeredAt") ?: 0L) <= 0L) patch["registeredAt"] = now
            }
            ref.update(patch).await()
        }
    }

    // ----------------------- 자동 로그인 설정 -----------------------

    private fun loginPrefs() = appContext?.getSharedPreferences(LOGIN_PREFS, Context.MODE_PRIVATE)

    /**
     * 자동 로그인 체크박스 값(기본: 켜짐).
     * - 비밀번호·전화번호는 절대 저장하지 않고 이 Boolean 값 하나만 SharedPreferences 에 남깁니다.
     * - 실제 세션은 Firebase 익명 UID + 서버 bindings/{uid}(규칙이 해시를 검증)로만 복원됩니다.
     */
    fun isAutoLoginEnabled(): Boolean =
        loginPrefs()?.getBoolean(KEY_AUTO_LOGIN, true) ?: true

    fun setAutoLoginEnabled(enabled: Boolean) {
        loginPrefs()?.edit()?.putBoolean(KEY_AUTO_LOGIN, enabled)?.apply()
    }

    // ---- 로그인 화면 "지난번 입력 정보 기억" (비민감 식별 정보만 · PIN/비밀번호는 절대 저장 안 함) ----

    /** 기억해 둔 마지막 로그인 정보(이름·소팀명·호출부호·핸드폰번호·마지막 탭) 불러오기 */
    fun loadRememberedLogin(): RememberedLogin {
        val p = loginPrefs() ?: return RememberedLogin()
        return RememberedLogin(
            lastTab = p.getString(KEY_LAST_TAB, "admin") ?: "admin",
            adminTeam = p.getString(KEY_ADMIN_TEAM, "") ?: "",
            adminName = p.getString(KEY_ADMIN_NAME, "") ?: "",
            adminPhone = p.getString(KEY_ADMIN_PHONE, "") ?: "",
            vehicleTeam = p.getString(KEY_VEHICLE_TEAM, "") ?: "",
            vehicleCallSign = p.getString(KEY_VEHICLE_CALLSIGN, "") ?: "",
            vehiclePhone = p.getString(KEY_VEHICLE_PHONE, "") ?: "",
            masterName = p.getString(KEY_MASTER_NAME, "") ?: "",
            masterPhone = p.getString(KEY_MASTER_PHONE, "") ?: "",
        )
    }

    /**
     * 로그인 화면 입력값을 기억합니다. null 인 항목은 기존 값을 유지합니다.
     * 비밀번호·PIN 은 이 함수에 넘기는 항목 자체가 없습니다(저장 불가).
     */
    fun rememberLogin(
        lastTab: String? = null,
        adminTeam: String? = null,
        adminName: String? = null,
        adminPhone: String? = null,
        vehicleTeam: String? = null,
        vehicleCallSign: String? = null,
        vehiclePhone: String? = null,
        masterName: String? = null,
        masterPhone: String? = null,
    ) {
        val e = loginPrefs()?.edit() ?: return
        lastTab?.let { e.putString(KEY_LAST_TAB, it) }
        adminTeam?.let { e.putString(KEY_ADMIN_TEAM, it) }
        adminName?.let { e.putString(KEY_ADMIN_NAME, it) }
        adminPhone?.let { e.putString(KEY_ADMIN_PHONE, it) }
        vehicleTeam?.let { e.putString(KEY_VEHICLE_TEAM, it) }
        vehicleCallSign?.let { e.putString(KEY_VEHICLE_CALLSIGN, it) }
        vehiclePhone?.let { e.putString(KEY_VEHICLE_PHONE, it) }
        masterName?.let { e.putString(KEY_MASTER_NAME, it) }
        masterPhone?.let { e.putString(KEY_MASTER_PHONE, it) }
        e.apply()
    }

    /** 로그인 후 FCM 토큰을 현재 기기 토큰으로 갱신 */
    suspend fun syncFcmToken(session: Session) {
        runCatching {
            val token = FirebaseMessaging.getInstance().token.await()
            if (token.isBlank()) return@runCatching
            when (session.role) {
                Role.HQ -> col("hq_admins").document(session.phone)
                    .update(mapOf<String, Any>("fcmToken" to token, "updatedAt" to FieldValue.serverTimestamp())).await()
                Role.BRANCH_MANAGER -> session.branchId?.let { bid ->
                    col("branches").document(bid)
                        .update(mapOf<String, Any>("managerFcmToken" to token, "updatedAt" to FieldValue.serverTimestamp())).await()
                }
                Role.VEHICLE -> session.vehicleId?.let { vid ->
                    col("vehicles").document(vid)
                        .update(mapOf<String, Any>("fcmToken" to token, "updatedAt" to FieldValue.serverTimestamp())).await()
                }
                Role.MASTER -> Unit
            }
        }
    }

    // ======================= 본부 관리자 (최대 3명) =======================

    suspend fun listHqAdmins(): List<HqAdmin> =
        col("hq_admins").get().await().documents.mapNotNull { HqAdmin.fromDoc(it) }.sortedBy { it.name }

    /** 본부 관리자 목록 실시간 구독 (마스터 승인 대기 배너 갱신용) */
    fun observeHqAdmins(): Flow<List<HqAdmin>> = callbackFlow {
        val registration = col("hq_admins").addSnapshotListener { snap, _ ->
            // v1.0.5: 리스너 콜백에서 파싱 예외가 나면 메인 스레드 크래시 → 반드시 runCatching
            val list = runCatching {
                snap?.documents?.mapNotNull { HqAdmin.fromDoc(it) }?.sortedBy { it.name } ?: emptyList()
            }.getOrDefault(emptyList())
            trySend(list)
        }
        awaitClose { registration.remove() }
    }

    /**
     * 마스터가 본부 관리자 후보를 사전 등록 (이름 + 핸드폰번호 + 선택 PIN).
     * 등록 직후에는 approvalStatus = "PENDING"(승인 대기)이며,
     * 초대받은 사람이 앱에서 이름·번호로 로그인(가입 신청)하면 requestedAt 이 기록되고,
     * 마스터가 approveHqAdmin() 으로 승인해야 본부 권한이 켜집니다.
     */
    suspend fun addHqAdmin(nameInput: String, phoneInput: String, pinInput: String): Result<Unit> = runCatching {
        val name = nameInput.trim()
        val phone = PhoneUtils.normalize(phoneInput)
        val pin = pinInput.trim()
        if (name.isEmpty()) error("이름을 입력하세요.")
        if (name.length > 30) error("이름이 너무 깁니다.")
        if (!PhoneUtils.isValid(phone)) error("핸드폰 번호를 정확히 입력하세요.")
        if (pin.isNotEmpty() && !pin.matches(Regex("^\\d{4}$"))) error("PIN은 숫자 4자리입니다. (선택)")
        val current = hqCount()
        if (current >= 3) error("본부 관리자는 최대 3명까지 등록할 수 있습니다.")
        if (col("hq_admins").document(phone).get().await().exists()) error("같은 번호의 본부 관리자가 이미 있습니다.")
        val batch = db.batch()
        batch.set(
            col("hq_admins").document(phone),
            hashMapOf(
                "name" to name,
                "phone" to phone,
                "pinHash" to if (pin.isEmpty()) null else SecurityUtils.pinHash(pin),
                "approvalStatus" to "PENDING",
                "requestedAt" to null,
                "requestedPhone" to null,
                "phoneMatched" to false,
                "approvedAt" to null,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
        )
        batch.update(hqCounterRef(), hashMapOf("count" to current + 1, "updatedAt" to FieldValue.serverTimestamp()))
        batch.commit().await()
    }

    /** 마스터가 본부 관리자 수정 (이름 변경, 새 PIN 설정) */
    suspend fun updateHqAdmin(phone: String, nameInput: String, newPinInput: String): Result<Unit> = runCatching {
        val name = nameInput.trim()
        if (name.isEmpty()) error("이름을 입력하세요.")
        val newPin = newPinInput.trim()
        if (newPin.isNotEmpty() && !newPin.matches(Regex("^\\d{4}$"))) error("PIN은 숫자 4자리입니다.")
        val updates = mutableMapOf<String, Any>(
            "name" to name,
            "updatedAt" to FieldValue.serverTimestamp(),
        )
        if (newPin.isNotEmpty()) updates["pinHash"] = SecurityUtils.pinHash(newPin)
        col("hq_admins").document(phone).update(updates).await()
    }

    /** 마스터 최종 승인: 본부 관리자 후보의 가입 신청을 승인 (사전 등록 번호와 신청 번호 일치 시)" */
    suspend fun approveHqAdmin(phone: String): Result<Unit> = runCatching {
        val ref = col("hq_admins").document(phone)
        val admin = HqAdmin.fromDoc(ref.get().await()) ?: error("본부 관리자 정보를 찾을 수 없습니다.")
        if (admin.requestedAt == null) error("아직 가입 신청이 없습니다. 초대 후 상대가 앱에서 로그인해야 신청이 올라옵니다.")
        if (admin.requestedPhone != null && admin.requestedPhone != admin.phone) {
            error("신청 번호가 사전 등록 번호와 달라 승인할 수 없습니다.")
        }
        ref.set(
            hashMapOf(
                "approvalStatus" to "APPROVED",
                "approvedAt" to System.currentTimeMillis(),
                "phoneMatched" to true,
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
            SetOptions.merge(),
        ).await()
    }

    /** 마스터 거절 */
    suspend fun rejectHqAdmin(phone: String): Result<Unit> = runCatching {
        col("hq_admins").document(phone).set(
            hashMapOf(
                "approvalStatus" to "REJECTED",
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
            SetOptions.merge(),
        ).await()
    }

    suspend fun removeHqAdmin(phone: String, selfPhone: String): Result<Unit> = runCatching {
        if (selfPhone.isNotEmpty() && phone == selfPhone) error("본인 계정은 삭제할 수 없습니다.")
        val current = hqCount()
        if (current <= 1) error("마지막 본부 관리자는 삭제할 수 없습니다.")
        val batch = db.batch()
        batch.delete(col("hq_admins").document(phone))
        batch.update(hqCounterRef(), hashMapOf("count" to current - 1, "updatedAt" to FieldValue.serverTimestamp()))
        batch.commit().await()
    }

    // ======================= 지사 / 지사팀장 권한 =======================

    // v1.2.36: 메모리 조회 캐시(3분) — 날짜·탭 왕복 시 동일 조회 재사용(추가 Firestore 읽기 0)
    suspend fun listBranches(): List<Branch> = QueryCache.getOrLoad("branches:all") {
        col("branches").get().await().documents.mapNotNull { Branch.fromDoc(it) }.sortedBy { it.name }
    }

    suspend fun getBranch(branchId: String): Branch? =
        Branch.fromDoc(col("branches").document(branchId).get().await())

    /** 지사 문서 실시간 구독 (소팀장 승인 대기 화면이 승인 즉시 전환되도록) */
    fun observeBranch(branchId: String): Flow<Branch?> = callbackFlow {
        val registration = col("branches").document(branchId).addSnapshotListener { snap, _ ->
            val branch = runCatching { snap?.let { Branch.fromDoc(it) } }.getOrNull()
            trySend(branch)
        }
        awaitClose { registration.remove() }
    }

    /** 전체 지사 실시간 구독 (마스터 승인 대기 배너 갱신용) */
    fun observeBranches(): Flow<List<Branch>> = callbackFlow {
        val registration = col("branches").addSnapshotListener { snap, _ ->
            val list = runCatching {
                snap?.documents?.mapNotNull { Branch.fromDoc(it) }?.sortedBy { it.name } ?: emptyList()
            }.getOrDefault(emptyList())
            trySend(list)
        }
        awaitClose { registration.remove() }
    }

    /**
     * 지사 등록/수정 + 소팀장(지사팀장) 권한 등록.
     *  - 마스터(또는 본부)가 '소팀명'(name, 예: 남원BP소팀) + '소팀장 이름'(managerTitle, 예: 홍길동) + 핸드폰번호를 적으면
     *    approvalStatus = "PENDING"(승인 대기) 상태로 등록됩니다.
     *  - 소팀장이 앱 로그인 화면에서 같은 소팀명+이름+핸드폰번호로 신청하면 requestedAt/requestedPhone 이 기록되고,
     *    마스터가 승인(approveManager)해야 설정 권한이 켜집니다.
     *  - 핸드폰번호를 비우고 저장하면 소팀장 권한이 회수됩니다.
     *  - 기존 소팀장의 PIN 입력칸을 비우면 기존 PIN 해시를 유지합니다.
     */
    suspend fun saveBranch(
        branchId: String?,
        nameInput: String,
        managerTitleInput: String,
        managerPhoneInput: String,
        managerPinInput: String,
        active: Boolean,
    ): Result<Branch> = runCatching {
        val mPhone = PhoneUtils.normalize(managerPhoneInput)
        val mTitle = managerTitleInput.trim()
        val branchName = nameInput.trim()
        if (branchName.isEmpty()) error("소팀명을 입력하세요. (예: 남원BP소팀)")
        if (branchName.length > 40) error("소팀명이 너무 깁니다.")
        val ref = if (branchId.isNullOrBlank()) col("branches").document() else col("branches").document(branchId)
        val existing = if (branchId.isNullOrBlank()) null else ref.get().await()
        val prevBranch = existing?.let { Branch.fromDoc(it) }

        val data = mutableMapOf<String, Any?>(
            "name" to branchName,
            "active" to active,
            "updatedAt" to FieldValue.serverTimestamp(),
        )
        if (branchId.isNullOrBlank()) data["createdAt"] = FieldValue.serverTimestamp()

        var approvalStatus: String
        var requestedAt: Long? = prevBranch?.requestedAt
        var requestedPhone: String? = prevBranch?.requestedPhone
        var phoneMatched: Boolean = prevBranch?.phoneMatched ?: false
        var approvedAt: Long? = prevBranch?.approvedAt
        var pinHash: String? = prevBranch?.managerPinHash

        if (mPhone.isEmpty()) {
            // 소팀장 핸드폰번호를 비우면 권한 회수
            data["managerTitle"] = null
            data["managerName"] = null
            data["managerPhone"] = null
            data["managerActive"] = false
            data["managerPinHash"] = null
            approvalStatus = "NONE"
            requestedAt = null
            requestedPhone = null
            phoneMatched = false
            approvedAt = null
            pinHash = null
        } else {
            if (mTitle.isEmpty()) error("소팀장 이름을 입력하세요. (예: 홍길동)")
            if (mTitle.length > 30) error("소팀장 이름이 너무 깁니다.")
            if (!PhoneUtils.isValid(mPhone)) error("소팀장 핸드폰 번호를 정확히 입력하세요.")
            val mPin = managerPinInput.trim()
            if (mPin.isNotEmpty() && !mPin.matches(Regex("^\\d{4}$"))) error("PIN은 숫자 4자리입니다.")

            val managerChanged = prevBranch == null
                || prevBranch.managerPhone != mPhone
                || prevBranch.managerDisplayTitle != mTitle

            data["managerTitle"] = mTitle
            data["managerName"] = mTitle
            data["managerPhone"] = mPhone
            data["managerActive"] = true
            pinHash = when {
                mPin.isNotEmpty() -> SecurityUtils.pinHash(mPin)
                prevBranch != null && prevBranch.managerPhone == mPhone -> prevBranch.managerPinHash
                else -> null
            }
            data["managerPinHash"] = pinHash

            if (managerChanged) {
                // 새 소팀장 등록 → 승인 대기(PENDING)부터 시작. 소팀장이 앱에서 신청하면 requestedAt 기록
                approvalStatus = "PENDING"
                requestedAt = null
                requestedPhone = null
                phoneMatched = false
                approvedAt = null
            } else {
                approvalStatus = prevBranch?.approvalStatus ?: "PENDING"
            }
        }
        data["approvalStatus"] = approvalStatus
        data["requestedAt"] = requestedAt
        data["requestedPhone"] = requestedPhone
        data["phoneMatched"] = phoneMatched
        data["approvedAt"] = approvedAt
        ref.set(data, SetOptions.merge()).await()
        QueryCache.clear()

        Branch(
            id = ref.id,
            name = branchName,
            managerTitle = mTitle,
            managerName = mTitle,
            managerPhone = mPhone.ifEmpty { null },
            managerActive = mPhone.isNotEmpty(),
            managerPinHash = pinHash,
            active = active,
            approvalStatus = approvalStatus,
            requestedAt = requestedAt,
            requestedPhone = requestedPhone,
            phoneMatched = phoneMatched,
            approvedAt = approvedAt,
        )
    }

    /**
     * 마스터 최종 승인: 사전 등록 번호와 신청 번호가 같을 때만 승인.
     * 승인 즉시 approvalStatus = "APPROVED" → 소팀장 화면이 실시간(스냅샷 리스너)으로 설정 화면으로 전환됩니다.
     */
    suspend fun approveManager(branchId: String): Result<Unit> = runCatching {
        val ref = col("branches").document(branchId)
        val branch = Branch.fromDoc(ref.get().await()) ?: error("지사 정보를 찾을 수 없습니다.")
        if (branch.requestedPhone.isNullOrBlank()) error("아직 소팀장의 승인 요청이 없습니다.")
        if (branch.requestedPhone != branch.managerPhone) {
            error("신청 번호(${PhoneUtils.pretty(branch.requestedPhone)})가 사전 등록 번호(${PhoneUtils.pretty(branch.managerPhone ?: "")})와 달라 승인할 수 없습니다. 번호를 수정하거나 거절하세요.")
        }
        ref.set(
            hashMapOf(
                "approvalStatus" to "APPROVED",
                "approvedAt" to System.currentTimeMillis(),
                "phoneMatched" to true,
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
            SetOptions.merge(),
        ).await()
    }

    /**
     * v1.0.6: 소팀장 본인의 [재승인 요청하기]
     * - 승인이 해제/거절/대기 상태인 소팀장이 호출하면 approvalStatus = "PENDING" + 신청 기록으로 올립니다.
     * - 승인 자체는 기존처럼 마스터만 할 수 있습니다. (firestore.rules v1.0.6 허용)
     */
    suspend fun requestBranchApproval(branchId: String, phone: String): Result<Unit> = runCatching {
        val ref = col("branches").document(branchId)
        val branch = Branch.fromDoc(ref.get().await()) ?: error("지사 정보를 찾을 수 없습니다.")
        if (!branch.managerActive) error("소팀장 권한이 해제된 상태입니다. 마스터에게 재등록을 요청하세요.")
        ref.update(
            mapOf<String, Any>(
                "approvalStatus" to "PENDING",
                "requestedAt" to System.currentTimeMillis(),
                "requestedPhone" to phone,
                "phoneMatched" to (branch.managerPhone == phone),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
        ).await()
    }

    /**
     * v1.0.6: 승인된 소팀장 본인의 PIN 변경
     * - 기존 PIN(managerPinHash)이 있으면 현재 PIN 해시를 먼저 비교합니다.
     * - branches/{branchId}.managerPinHash 에 SHA-256 해시만 저장합니다(평문 저장 금지).
     */
    suspend fun changeManagerPin(branchId: String, currentPinInput: String, newPinInput: String): Result<Unit> = runCatching {
        val newPin = newPinInput.trim()
        val currentPin = currentPinInput.trim()
        if (!newPin.matches(Regex("^\\d{4}$"))) error("새 PIN은 숫자 4자리로 입력하세요.")
        val ref = col("branches").document(branchId)
        val branch = Branch.fromDoc(ref.get().await()) ?: error("지사 정보를 찾을 수 없습니다.")
        if (!branch.managerPinHash.isNullOrBlank()) {
            if (!currentPin.matches(Regex("^\\d{4}$"))) error("현재 PIN 4자리를 입력하세요.")
            if (SecurityUtils.pinHash(currentPin) != branch.managerPinHash) error("현재 PIN이 일치하지 않습니다.")
        }
        ref.update(
            mapOf<String, Any>(
                "managerPinHash" to SecurityUtils.pinHash(newPin),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
        ).await()
    }

    /** 마스터 거절 → 소팀장은 거절 안내 화면만 보게 됩니다. */
    suspend fun rejectManager(branchId: String): Result<Unit> = runCatching {
        col("branches").document(branchId).set(
            hashMapOf(
                "approvalStatus" to "REJECTED",
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
            SetOptions.merge(),
        ).await()
    }

    // ======================= 차량 (사전 등록 화이트리스트) =======================

    suspend fun listVehicles(branchId: String): List<Vehicle> = QueryCache.getOrLoad("vehicles:$branchId") {
        col("vehicles").whereEqualTo("branchId", branchId).get().await()
            .documents.mapNotNull { Vehicle.fromDoc(it) }
            .sortedBy { it.callsign }
    }

    /** v1.2.2: 지사 차량 목록 실시간 구독 (로그인 상태 배지 자동 반영) */
    fun observeVehicles(branchId: String): Flow<List<Vehicle>> = callbackFlow {
        val registration = col("vehicles").whereEqualTo("branchId", branchId)
            .addSnapshotListener { snap, _ ->
                val list = runCatching {
                    snap?.documents?.mapNotNull { Vehicle.fromDoc(it) }?.sortedBy { it.callsign } ?: emptyList()
                }.getOrDefault(emptyList())
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    /**
     * v1.2.4: 내 차량 문서 1건 실시간 구독 — 관리자가 차량을 삭제(null)하거나 비활성(active=false)하면
     *  즉시 감지해 차량 화면을 강제 로그아웃합니다.
     */
    fun observeVehicleDocument(vehicleId: String): Flow<Vehicle?> = callbackFlow {
        val registration = col("vehicles").document(vehicleId).addSnapshotListener { snap, _ ->
            val vehicle = runCatching { if (snap == null || !snap.exists()) null else Vehicle.fromDoc(snap) }.getOrNull()
            trySend(vehicle)
        }
        awaitClose { registration.remove() }
    }

    /** v1.2.2: 전체 차량 실시간 구독 (마스터·본부 현황) — branchId 별로 묶어서 사용 */
    fun observeAllVehicles(): Flow<List<Vehicle>> = callbackFlow {
        val registration = col("vehicles").addSnapshotListener { snap, _ ->
            val list = runCatching {
                snap?.documents?.mapNotNull { Vehicle.fromDoc(it) } ?: emptyList()
            }.getOrDefault(emptyList())
            trySend(list)
        }
        awaitClose { registration.remove() }
    }

    /** v1.2.2: 차량 로그인·로그아웃 기록 — 최신순 최대 50건 (소팀장은 branchId 로 자기 지사만 조회) */
    suspend fun listVehicleLoginLogs(vehicleId: String, branchId: String? = null, maxCount: Int = 50): List<VehicleLoginLog> {
        val base = col("vehicle_login_logs").whereEqualTo("vehicleId", vehicleId)
        val q = if (!branchId.isNullOrBlank()) base.whereEqualTo("branchId", branchId) else base
        return q.get().await().documents.mapNotNull { VehicleLoginLog.fromDoc(it) }
            .sortedByDescending { it.atMs }
            .take(maxCount)
    }

    suspend fun getVehicle(vehicleId: String): Vehicle? =
        Vehicle.fromDoc(col("vehicles").document(vehicleId).get().await())

    /**
     * 차량 등록/수정. [호출부호(예: 592호) + 담당지역(예: 무주) + 블루넷(로그인) 번호(phone) + 통화 가능 번호(contactPhone · 선택)] 로 화이트리스트 등록.
     * v1.2.18: contactPhone 은 📞 전화 연결에만 쓰이며 로그인 인증(phone)과 완전히 무관합니다(비어 있으면 null 저장).
     * @param pin null = (신규) PIN 없음 / (수정) 기존 PIN 유지, "" = PIN 해제, 4자리 = 새 PIN 설정
     */
    suspend fun saveVehicle(
        branchId: String,
        vehicleId: String?,
        callsignInput: String,
        areaInput: String,
        driverNameInput: String,
        phoneInput: String,
        contactPhoneInput: String,
        pin: String?,
        active: Boolean,
    ): Result<Vehicle> = runCatching {
        val callsign = callsignInput.trim()
        val area = areaInput.trim()
        val driverName = driverNameInput.trim().ifEmpty { null }
        val phone = PhoneUtils.normalize(phoneInput)
        val contactPhone = PhoneUtils.normalize(contactPhoneInput).ifEmpty { null }
        if (callsign.isEmpty()) error("호출부호를 입력하세요. (예: 592호)")
        if (callsign.length > 20) error("호출부호가 너무 깁니다.")
        if (area.length > 20) error("담당지역이 너무 깁니다.")
        if (!PhoneUtils.isValid(phone)) error("블루넷(로그인) 번호를 정확히 입력하세요.")
        if (contactPhone != null && !PhoneUtils.isValidContact(contactPhone)) error("통화 가능 번호를 정확히 입력하세요. (비우면 블루넷 번호로 연결)")
        if (pin != null && pin.isNotEmpty() && !pin.matches(Regex("^\\d{4}$"))) error("PIN은 숫자 4자리입니다.")

        val ref = if (vehicleId.isNullOrBlank()) col("vehicles").document() else col("vehicles").document(vehicleId)
        val existing = if (vehicleId.isNullOrBlank()) null else ref.get().await()
        val phoneChanged = existing != null && existing.getString("phone") != phone

        val data = mutableMapOf<String, Any?>(
            "branchId" to branchId,
            "callsign" to callsign,
            "area" to area,
            "driverName" to driverName,
            "phone" to phone,
            "contactPhone" to contactPhone,
            "active" to active,
            "updatedAt" to FieldValue.serverTimestamp(),
        )
        if (vehicleId.isNullOrBlank()) {
            data["createdAt"] = FieldValue.serverTimestamp()
            data["registered"] = false
            data["registeredAt"] = null
            data["fcmToken"] = null
            data["pinHash"] = null
        }
        if (pinChangedRequested(pin)) {
            data["pinHash"] = if (pin.isNullOrEmpty()) null else SecurityUtils.pinHash(pin)
        }
        if (phoneChanged) {
            // 번호가 바뀌면 새 번호로 다시 가입해야 함
            data["registered"] = false
            data["registeredAt"] = null
            data["fcmToken"] = null
            // v1.2.2: 번호가 바뀌면 새 번호로 다시 가입해야 하므로 로그인 상태·가입 정보 초기화
            data["joinedAtMs"] = null
            data["linkedUid"] = null
            data["isLoggedIn"] = false
            data["lastLoginAtMs"] = null
            // v1.2.20: 번호가 바뀌면 새 번호로 다시 로그인하므로 기기 고정도 해제
            data["boundDeviceId"] = null
            data["boundAt"] = null
        }
        ref.set(data, SetOptions.merge()).await()
        QueryCache.clear()
        val saved = ref.get().await()
        Vehicle.fromDoc(saved) ?: error("저장한 차량 정보를 불러오지 못했습니다.")
    }

    private fun pinChangedRequested(pin: String?): Boolean = pin != null

    suspend fun deleteVehicle(vehicleId: String): Result<Unit> = runCatching {
        col("vehicles").document(vehicleId).delete().await()
        QueryCache.clear()
    }

    /**
     * v1.2.20: [기기 초기화] — 소팀장/본부/마스터가 차량의 1기기 고정을 해제합니다.
     *  boundDeviceId=null · boundAt=null · isLoggedIn=false 로 초기화해 다음 로그인하는 기기 1대로 다시 고정됩니다.
     */
    suspend fun resetVehicleDevice(vehicleId: String): Result<Unit> = runCatching {
        if (vehicleId.isBlank()) error("차량 정보가 없습니다.")
        // v1.2.21: [기기 초기화]로 로그인이 해제되면 기존 fcmToken(기존 기기)으로 재로그인 안내 푸시를 1회 예약합니다.
        val before = runCatching { col("vehicles").document(vehicleId).get().await() }.getOrNull()
        val d: Map<String, Any> = if (before != null && before.exists()) (before.data ?: emptyMap()) else emptyMap()
        val patch = mutableMapOf<String, Any?>(
            "boundDeviceId" to null,
            "boundAt" to null,
            "isLoggedIn" to false,
            "lastLogoutAtMs" to System.currentTimeMillis(),
            "updatedAt" to FieldValue.serverTimestamp(),
        )
        if (hasPushChannelData(d)) {
            patch["reloginNoticePending"] = true
            patch["reloginNoticeReason"] = "reset"
            patch["reloginNoticeAt"] = System.currentTimeMillis()
            patch["reloginNoticeDeviceId"] = (d["boundDeviceId"] as? String) ?: ""
        }
        // update() 는 null 값을 받지 않으므로 set(merge) 로 기록합니다(웹 updateDoc 과 같은 결과: null 로 초기화).
        col("vehicles").document(vehicleId).set(patch, SetOptions.merge()).await()
        QueryCache.clear()
    }

    /**
     * v1.2.21: 관리자 [재로그인 알림] — 로그아웃된 차량에 재로그인 안내 푸시를 1회 예약합니다.
     *  @return true = 예약 완료 · false = fcmToken 없음(직접 전화/안내 문자 필요)
     */
    suspend fun requestReloginNotice(vehicleId: String): Result<Boolean> = runCatching {
        if (vehicleId.isBlank()) error("차량 정보가 없습니다.")
        val doc = col("vehicles").document(vehicleId).get().await()
        if (!doc.exists()) error("차량 정보를 찾을 수 없습니다.")
        val d = doc.data ?: emptyMap()
        // v1.2.31: fcmToken 이 없어도 웹 푸시 구독(webPushActive)이 있는 웹앱 PWA 차량은 예약 가능
        if (!hasPushChannelData(d)) return@runCatching false
        if (doc.safeBool("isLoggedIn") == true) error("이 차량은 지금 로그인 상태입니다.")
        val now = System.currentTimeMillis()
        col("vehicles").document(vehicleId).update(
            mapOf(
                "reloginNoticePending" to true,
                "reloginNoticeReason" to "manual",
                "reloginNoticeAt" to now,
                "reloginNoticeDeviceId" to ((d["boundDeviceId"] as? String) ?: ""),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
        ).await()
        true
    }

    /**
     * v1.2.21: 차량 권한 상태(알림·GPS) 기록 — 차량 앱이 로그인·홈 진입·권한 변경 시 호출합니다.
     *  notificationPermission: "granted" | "denied" | "default"(웹) / Android 는 granted|denied
     *  locationPermission: "granted" | "denied" | "prompt"(웹) / Android 는 granted|denied
     * v1.2.22: 위치(GPS)가 허용(granted)으로 바뀌면 대기 중인 [📍 GPS 켜기 알림] 요청을 자동 해제합니다.
     */
    suspend fun updateVehiclePermissions(vehicleId: String, notificationPermission: String, locationPermission: String): Result<Unit> = runCatching {
        if (vehicleId.isBlank()) return@runCatching
        val patch = mutableMapOf<String, Any>(
            "permissionsUpdatedAt" to System.currentTimeMillis(),
            "updatedAt" to FieldValue.serverTimestamp(),
        )
        if (notificationPermission.isNotBlank()) patch["notificationPermission"] = notificationPermission
        if (locationPermission.isNotBlank()) patch["locationPermission"] = locationPermission
        if (locationPermission == "granted") patch["gpsNoticePending"] = false
        col("vehicles").document(vehicleId).update(patch).await()
    }

    /**
     * v1.2.22: 관리자 [📍 GPS 켜기 알림] — 위치(GPS)가 꺼진 차량에 GPS 허용 요청 푸시를 1회 예약합니다.
     *  · 알림 허용(granted) + fcmToken 보유 차량만 발송 가능(알림이 꺼진 폰은 푸시 수신 불가).
     *  · gpsNoticePending=true · gpsNoticeAt=now → dispatch_pushes.py 워커가 1회 발송 후 gpsNoticePending=false.
     */
    suspend fun requestGpsNotice(vehicleId: String): Result<Boolean> = runCatching {
        if (vehicleId.isBlank()) error("차량 정보가 없습니다.")
        val doc = col("vehicles").document(vehicleId).get().await()
        if (!doc.exists()) error("차량 정보를 찾을 수 없습니다.")
        val d = doc.data ?: emptyMap()
        // v1.2.31: FCM 토큰이 없어도 웹 푸시 구독(webPushActive)이 있는 웹앱 PWA 차량은 GPS 켜기 알림 가능
        val np = doc.safeString("notificationPermission") ?: ""
        val webReady = d["webPushActive"] == true || d["webPush"] == true
        val fcmReady = !(d["fcmToken"] as? String).isNullOrBlank()
        if (!fcmReady && !webReady) {
            if (np == "denied" || np == "default") error("알림 권한이 꺼져 푸시를 보낼 수 없습니다. [권한 켜기 안내 복사] 또는 📞 전화로 요청하세요.")
            return@runCatching false
        }
        if (fcmReady && !webReady && np != "granted") error("알림 권한이 꺼져 푸시를 보낼 수 없습니다. [권한 켜기 안내 복사] 또는 📞 전화로 요청하세요.")
        val lp = doc.safeString("locationPermission") ?: ""
        if (lp == "granted") error("이 차량은 이미 위치(GPS)가 허용되어 있습니다.")
        val now = System.currentTimeMillis()
        col("vehicles").document(vehicleId).update(
            mapOf(
                "gpsNoticePending" to true,
                "gpsNoticeAt" to now,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
        ).await()
        true
    }

    /**
     * v1.2.31: 관리자 수동 [🔄 업데이트 알림 보내기] — 구버전 차량에 최신 버전 업데이트 요청 1회를 예약합니다.
     *  · vehicles/{id}.manualUpdateNoticePending=true · manualUpdateNoticeRequestedAtMs · manualUpdateNoticeRequestedBy 기록
     *  · 스케줄러(dispatch_pushes.py)가 다음 실행(1분 이내)에서 최신 버전 업데이트 요청을 FCM + 웹 푸시로 1회 즉시 발송 후 해제
     *  · 소팀장은 자기 지사 차량만, 본부·마스터는 전체 차량에 요청할 수 있습니다(firestore.rules).
     */
    suspend fun requestManualUpdateNotice(vehicleIds: List<String>, requestedBy: String): Result<Int> = runCatching {
        val ids = vehicleIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (ids.isEmpty()) error("업데이트 알림을 보낼 차량이 없습니다.")
        val by = requestedBy.trim().take(40)
        val now = System.currentTimeMillis()
        val batch = db.batch()
        for (id in ids) {
            batch.update(
                col("vehicles").document(id),
                mapOf<String, Any>(
                    "manualUpdateNoticePending" to true,
                    "manualUpdateNoticeRequestedAtMs" to now,
                    "manualUpdateNoticeRequestedBy" to by,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            )
        }
        batch.commit().await()
        ids.size
    }

    // ======================= v1.2.23: 앱 버전 기록 + 긴급 안전 메시지 =======================
    /** 앱 버전 기록 — 로그인·홈 진입 시 vehicles/{id}.appVersion · appVersionUpdatedAt 갱신 */
    suspend fun reportAppVersion(vehicleId: String): Result<Unit> = runCatching {
        if (vehicleId.isBlank()) return@runCatching
        col("vehicles").document(vehicleId).update(
            mapOf(
                "appVersion" to BuildConfig.VERSION_NAME,
                "appVersionUpdatedAt" to System.currentTimeMillis(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
        ).await()
    }

    /** 차량 화면 — 내 소팀(branchId) 문서 중 내 차량이 대상인 미확인(pending) 긴급 메시지 실시간 구독 */
    fun observeUrgentMessagesForVehicle(vehicleId: String, branchId: String): Flow<List<UrgentMessage>> = callbackFlow {
        val reg = col("urgent_messages").whereEqualTo("branchId", branchId).whereArrayContains("targetVehicleIds", vehicleId)
            .addSnapshotListener { snap, _ ->
                val list = runCatching {
                    snap?.documents?.mapNotNull { UrgentMessage.fromDoc(it) }
                        ?.filter { it.isPendingFor(vehicleId) }
                        ?.sortedBy { it.createdAt } ?: emptyList()
                }.getOrDefault(emptyList())
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    /** 차량 — 확인 완료(내 대상 항목만 pending → acked · ackedAt · ackText)
     *  v1.2.24: buttonMode=true(간편 확인)이면 문구 검증 없이 ackText = "버튼 확인", 아니면 문구 일치 검증 후 입력 원문 저장 */
    suspend fun ackUrgentMessage(msgId: String, vehicleId: String, ackRawInput: String, buttonMode: Boolean = false): Result<Unit> = runCatching {
        if (msgId.isBlank() || vehicleId.isBlank()) error("긴급 메시지 정보가 없습니다.")
        val ackText = if (buttonMode) {
            UrgentMessage.ACK_TEXT_BUTTON
        } else {
            if (!UrgentMessage.isAckValid(ackRawInput)) error("안내 문구를 정확히 입력해야 [확인 완료]를 누를 수 있습니다.")
            ackRawInput.trim()
        }
        col("urgent_messages").document(msgId).update(
            mapOf(
                "targets.$vehicleId.status" to "acked",
                "targets.$vehicleId.ackedAt" to System.currentTimeMillis(),
                "targets.$vehicleId.ackText" to ackText,
            )
        ).await()
    }

    /** 소팀장 — 자기 소팀(branchId == branchId) 긴급 메시지 실시간 구독 → dateKey 필터 */
    fun observeUrgentMessagesForManager(dateKey: String, branchId: String): Flow<List<UrgentMessage>> = callbackFlow {
        val reg = col("urgent_messages").whereEqualTo("branchId", branchId)
            .addSnapshotListener { snap, _ ->
                val list = runCatching {
                    snap?.documents?.mapNotNull { UrgentMessage.fromDoc(it) }
                        ?.filter { !it.deleted && it.dateKey == dateKey }
                        ?.sortedByDescending { it.createdAt } ?: emptyList()
                }.getOrDefault(emptyList())
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    /** 본부·마스터 — 선택한 날짜(dateKey) 전체 긴급 메시지 실시간 구독 */
    fun observeUrgentMessagesOnDate(dateKey: String): Flow<List<UrgentMessage>> = callbackFlow {
        val reg = col("urgent_messages").whereEqualTo("dateKey", dateKey)
            .addSnapshotListener { snap, _ ->
                val list = runCatching {
                    snap?.documents?.mapNotNull { UrgentMessage.fromDoc(it) }
                        ?.filter { !it.deleted }
                        ?.sortedByDescending { it.createdAt } ?: emptyList()
                }.getOrDefault(emptyList())
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    /** 관리자·소팀장 — 긴급 메시지 삭제(반복 푸시 즉시 중단) */
    suspend fun deleteUrgentMessage(msgId: String): Result<Unit> = runCatching {
        col("urgent_messages").document(msgId).delete().await()
    }

    /** 관리자·소팀장 — 긴급 메시지 즉시 발송: 소팀(branchId)마다 urgent_messages 문서 1개 생성
     *  v1.2.24: ackMode — "button"(간편 확인) | "text"(문구 입력 확인 · 기본값) */
    suspend fun createUrgentMessage(
        session: Session, titleInput: String, bodyInput: String,
        vehicles: List<Pair<String, String>>,  // (vehicleId, branchId)
        ackModeInput: String = UrgentMessage.ACK_MODE_TEXT,
    ): Result<List<String>> = runCatching {
        val body = bodyInput.trim()
        if (body.isEmpty()) error("안전 문구 본문을 입력하세요.")
        if (body.length > 500) error("안전 문구는 500자 이하로 입력하세요.")
        val title = titleInput.trim().ifEmpty { "🚨 긴급 안전 메시지" }
        val pairs = vehicles.map { it.first.trim() to it.second.trim() }.filter { it.first.isNotEmpty() && it.second.isNotEmpty() }.distinctBy { it.first }
        if (pairs.isEmpty()) error("발송할 차량을 1대 이상 선택하세요.")
        val grouped = pairs.groupBy({ it.second }, { it.first })
        if (session.role == Role.BRANCH_MANAGER && grouped.keys.any { it != (session.branchId ?: "") }) error("자기 소팀 차량만 발송할 수 있습니다.")
        val now = System.currentTimeMillis()
        val dateKey = TimeUtils.kstDateOfMs(now)
        val ackMode = UrgentMessage.normalizeAckMode(ackModeInput)
        val out = mutableListOf<String>()
        for ((bid, ids) in grouped) {
            val targets = ids.associateWith {
                mapOf("status" to "pending", "ackedAt" to null, "ackText" to null, "sendCount" to 0, "lastSentAt" to 0L)
            }
            val data = mapOf(
                "branchId" to bid, "branchIds" to listOf(bid),
                "targetVehicleIds" to ids, "targets" to targets,
                "title" to title, "body" to body,
                "createdByName" to session.name, "createdByRole" to session.role.wire,
                "createdByBranchId" to (session.branchId ?: ""),
                "createdAt" to now, "dateKey" to dateKey, "deleted" to false,
                "maxSends" to 10, "intervalMs" to 180000L,
                "ackMode" to ackMode,
            )
            out += col("urgent_messages").add(data).await().id
        }
        out
    }

    /** 지사 문서 삭제 (마스터·본부만 가능 · firestore.rules 의 branches delete 권한과 대응) */
    suspend fun deleteBranch(branchId: String): Result<Unit> = runCatching {
        if (branchId.isBlank()) error("지사 정보가 없습니다.")
        try {
            col("branches").document(branchId).delete().await()
        } catch (e: Exception) {
            val raw = e.message ?: "삭제 실패"
            error(
                when {
                    raw.contains("PERMISSION_DENIED", ignoreCase = true) -> "권한이 없어 지사를 삭제할 수 없습니다."
                    else -> raw
                }
            )
        }
    }

    // ======================= 체크리스트 템플릿 =======================

    suspend fun listTemplates(): List<ChecklistItem> =
        col("checklist_templates").get().await().documents.mapNotNull { ChecklistItem.fromDoc(it) }
            .sortedBy { it.order }

    suspend fun saveTemplate(itemId: String?, textInput: String, order: Int, active: Boolean): Result<Unit> = runCatching {
        val text = textInput.trim()
        if (text.isEmpty()) error("항목 내용을 입력하세요.")
        val ref = if (itemId.isNullOrBlank()) col("checklist_templates").document() else col("checklist_templates").document(itemId)
        val data = hashMapOf<String, Any?>(
            "text" to text,
            "order" to order,
            "active" to active,
            "updatedAt" to FieldValue.serverTimestamp(),
        )
        if (itemId.isNullOrBlank()) data["createdAt"] = FieldValue.serverTimestamp()
        ref.set(data, SetOptions.merge()).await()
        QueryCache.clear()
    }

    /**
     * v1.2.21: 점검 관리 항목 [삭제] — 항목 문서를 완전히 삭제합니다(마스터·본부·소팀장).
     *  이미 제출된 과거 기록(submissions.checkedItems 등)은 텍스트 스냅샷이라 영향받지 않습니다.
     */
    suspend fun deleteTemplate(itemId: String): Result<Unit> = runCatching {
        if (itemId.isBlank()) error("삭제할 항목이 없습니다.")
        try {
            col("checklist_templates").document(itemId).delete().await()
        } catch (e: Exception) {
            val raw = e.message ?: ""
            error(
                if (raw.contains("PERMISSION_DENIED", ignoreCase = true)) "권한이 없어 항목을 삭제할 수 없습니다."
                else raw.ifBlank { "항목을 삭제하지 못했습니다." }
            )
        }
    }

    suspend fun seedDefaultTemplates(): Result<Unit> = runCatching {
        if (col("checklist_templates").get().await().documents.isNotEmpty()) {
            error("이미 체크리스트 항목이 있습니다.")
        }
        val batch = db.batch()
        DEFAULT_CHECKLIST.forEachIndexed { index, text ->
            batch.set(
                col("checklist_templates").document(),
                hashMapOf(
                    "text" to text,
                    "order" to (index + 1),
                    "active" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            )
        }
        batch.commit().await()
    }

    // ======================= 날짜별 알림 일정 + 안전 문구 =======================

    suspend fun getSchedule(branchId: String, date: String): DailySchedule? =
        DailySchedule.fromDoc(col("daily_schedules").document(scheduleId(branchId, date)).get().await())

    // ======================= v1.0.8: 스케줄 시작(요청 리스트) =======================

    /** 같은 날 추가 예약(주간·야간 등) 문서 ID = {branchId}_{date}_{HH:mm} — 첫 예약은 기존 {branchId}_{date} 그대로 */
    private fun scheduleSlotId(branchId: String, date: String, time: String) = "${branchId}_${date}_$time"

    /** 한 지사의 모든 예약(오늘 이후 예약 + 지난 내역). 정렬은 화면에서 한다. */
    suspend fun listSchedules(branchId: String): List<DailySchedule> = QueryCache.getOrLoad("schedules:branch:$branchId") {
        col("daily_schedules").whereEqualTo("branchId", branchId).get().await()
            .documents.mapNotNull { DailySchedule.fromDoc(it) }
    }

    /** 특정 날짜의 모든 예약(그날 주간·야간 여러 건 포함), 시각 오름차순 */
    suspend fun listSchedulesOnDate(branchId: String, date: String): List<DailySchedule> = QueryCache.getOrLoad("schedules:$branchId:$date") {
        col("daily_schedules").whereEqualTo("branchId", branchId).whereEqualTo("date", date).get().await()
            .documents.mapNotNull { DailySchedule.fromDoc(it) }
            .sortedBy { it.time }
    }

    /**
     * v1.2.5: 지사 알림 일정 실시간 구독 — 관리자가 발송 알림을 [삭제]·변경하면
     *  열려 있는 차량 화면(홈·안전체크)에 새로고침 없이 즉시 반영됩니다.
     */
    fun observeSchedules(branchId: String): Flow<List<DailySchedule>> = callbackFlow {
        val registration = col("daily_schedules").whereEqualTo("branchId", branchId)
            .addSnapshotListener { snap, _ ->
                val list = runCatching {
                    snap?.documents?.mapNotNull { DailySchedule.fromDoc(it) }
                        ?.sortedWith(compareBy({ it.date }, { it.time })) ?: emptyList()
                }.getOrDefault(emptyList())
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    /**
     * v1.2.9: 지사 1곳의 그날 알림 일정 실시간 구독 — 절약 모드에서 펼친 소팀만 구독.
     */
    fun observeSchedulesOfBranchOnDate(branchId: String, date: String): Flow<List<DailySchedule>> = callbackFlow {
        val registration = col("daily_schedules").whereEqualTo("branchId", branchId).whereEqualTo("date", date)
            .addSnapshotListener { snap, _ ->
                val list = runCatching {
                    snap?.documents?.mapNotNull { DailySchedule.fromDoc(it) }?.sortedBy { it.time } ?: emptyList()
                }.getOrDefault(emptyList())
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    /**
     * v1.2.6: 특정 날짜 전체 지사 알림 일정 실시간 구독 — 본부·마스터 [현황] 탭.
     *  관리자가 발송 알림을 [삭제]하는 즉시 차량 카드의 X / N회·회차 배지가 새로고침 없이 갱신됩니다.
     */
    fun observeSchedulesOnDate(date: String): Flow<List<DailySchedule>> = callbackFlow {
        val registration = col("daily_schedules").whereEqualTo("date", date)
            .addSnapshotListener { snap, _ ->
                val list = runCatching {
                    snap?.documents?.mapNotNull { DailySchedule.fromDoc(it) }
                        ?.sortedWith(compareBy({ it.date }, { it.time })) ?: emptyList()
                }.getOrDefault(emptyList())
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    /**
     * v1.0.8: 스케줄 시작 — 선택한 날짜·시각·안전 문구로 예약(status = "scheduled")을 등록한다.
     * - 그날 첫 예약이면 기존 문서 ID `{branchId}_{date}` (기존 dispatch_pushes.py·앱과 100% 호환)
     * - 같은 날 다른 시각(주간·야간 등) 추가 예약이면 `{branchId}_{date}_{HH:mm}`
     * - 같은 날짜·같은 시각 예약이 이미 있으면 오류( 아래 요청 리스트에서 취소 후 다시 등록 )
     * - 과거 날짜는 등록할 수 없다.
     */
    suspend fun requestSchedule(
        branchId: String,
        date: String,
        time: String,
        safetyMessages: List<String>,
        repeatIntervalMinutes: Int = 5,
        maxRepeatCount: Int = 6,
        // v1.2.7: 관리자가 체크한 발송 대상 차량 ID 목록(1대 이상 필수). null 이면 기존 호환(전체 대상)
        targetVehicleIds: List<String>? = null,
    ): Result<DailySchedule> = runCatching {
        if (!TimeUtils.isValidDate(date)) error("날짜 형식이 올바르지 않습니다.")
        if (!TimeUtils.isValidTime(time)) error("시각 형식이 올바르지 않습니다. (예: 04:30)")
        val today = TimeUtils.today()
        if (date < today) error("과거 날짜는 선택할 수 없습니다.")
        if (date == today && (TimeUtils.parseMinutes(time) ?: 0) <= TimeUtils.nowMinutes()) {
            error("오늘은 이미 지난 시각입니다. 더 늦은 시각을 선택하세요.")
        }
        if (repeatIntervalMinutes < 5) error("재알림 간격은 최소 5분입니다. (GitHub Actions 무료 Cron 최소 주기)")
        if (maxRepeatCount < 0 || maxRepeatCount > 12) error("최대 재알림 횟수는 0~12회 사이로 정하세요.")
        val messages = normalizeSafetyMessages(safetyMessages)
        if (messages.isEmpty()) error("안전 문구를 최소 1개 입력하세요.")
        // v1.2.7: 체크된 차량 ID 정규화 — 1대 이상 선택 필수(빈 배열이면 오류)
        val targetIds = targetVehicleIds?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct() ?: emptyList()
        if (targetVehicleIds != null && targetIds.isEmpty()) error("발송할 차량을 1대 이상 선택하세요.")

        val legacyId = scheduleId(branchId, date)
        val legacy = runCatching { DailySchedule.fromDoc(col("daily_schedules").document(legacyId).get().await()) }.getOrNull()
        val targetId: String
        if (legacy == null) {
            targetId = legacyId
        } else if (legacy.time == time) {
            if (legacy.status == "sent") error("같은 날짜·시각(${date} ${time})에 이미 발송된 예약이 있습니다. 다른 시각을 선택하세요.")
            targetId = legacyId // 같은 시각의 예약이 아직 발송 전 → 문구를 새로 저장
        } else {
            val slotId = scheduleSlotId(branchId, date, time)
            val slot = runCatching { DailySchedule.fromDoc(col("daily_schedules").document(slotId).get().await()) }.getOrNull()
            if (slot != null) {
                error(
                    if (slot.status == "sent") "같은 날짜·시각(${date} ${time})에 이미 발송된 예약이 있습니다. 다른 시각을 선택하세요."
                    else "이미 같은 날짜·시각(${date} ${time})에 예약이 있습니다. 아래 요청 리스트에서 취소 후 다시 등록하세요."
                )
            }
            targetId = slotId
        }

        col("daily_schedules").document(targetId).set(
            hashMapOf(
                "branchId" to branchId,
                "date" to date,
                "time" to time,
                "mode" to "manual",
                "rangeStart" to null,
                "rangeEnd" to null,
                "safetyMessages" to messages,
                "targetVehicleIds" to targetIds,
                "repeatIntervalMinutes" to repeatIntervalMinutes,
                "maxRepeatCount" to maxRepeatCount,
                "repeatCount" to 0,
                "status" to "scheduled",
                "sentAt" to null,
                "sentCount" to null,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
        ).await()
        QueryCache.clear() // v1.2.36: 쓰기 후 조회 캐시 즉시 무효화
        DailySchedule(
            id = targetId,
            branchId = branchId,
            date = date,
            time = time,
            mode = "manual",
            safetyMessages = messages,
            status = "scheduled",
            sentAt = null,
            repeatIntervalMinutes = repeatIntervalMinutes,
            maxRepeatCount = maxRepeatCount,
            repeatCount = 0,
            targetVehicleIds = targetIds,
        )
    }

    /** v1.2.4: 예약 취소·삭제 — 예정은 [취소], 발송 완료(sent)·놓침 포함 모든 상태는 [삭제]로 지울 수 있다. */
    suspend fun deleteSchedule(schedule: DailySchedule): Result<Unit> = runCatching {
        col("daily_schedules").document(schedule.id).delete().await()
        QueryCache.clear()
    }

    /** 주간(07:00~18:59) / 야간(19:00~06:59) 구분 — 표시용 배지 (v1.2.2 기준 변경) */
    fun isDaytime(time: String): Boolean = isDaytimeTime(time)

    /**
     * 하루에 예약이 여러 건(주간·야간 등)일 때 지금 보여 줄 예약 하나.
     * 발송된 예약이 있으면 가장 최근 발송분, 없으면 지금 이후 가장 가까운 예정, 그것도 없으면 첫 예약.
     */
    fun pickScheduleOnDate(list: List<DailySchedule>): DailySchedule? {
        if (list.isEmpty()) return null
        val sent = list.filter { it.status == "sent" }.maxByOrNull { it.sentAt ?: 0L }
        if (sent != null) return sent
        val now = TimeUtils.nowMinutes()
        val upcoming = list.filter { it.status == "scheduled" && (TimeUtils.parseMinutes(it.time) ?: 0) >= now }
            .minByOrNull { TimeUtils.parseMinutes(it.time) ?: 0 }
        return upcoming ?: list.minByOrNull { it.time }
    }

    /** 그날 예약 중 지금 기준 대표 예약 하나(차량 화면 등) */
    suspend fun getActiveScheduleOnDate(branchId: String, date: String): DailySchedule? =
        pickScheduleOnDate(listSchedulesOnDate(branchId, date))

    /** 날짜별 시각·안전 문구 직접 저장 (mode = "manual") */
    suspend fun saveSchedule(
        branchId: String,
        date: String,
        time: String,
        mode: String,
        safetyMessages: List<String>,
        rangeStart: String? = null,
        rangeEnd: String? = null,
        repeatIntervalMinutes: Int = 5,
        maxRepeatCount: Int = 6,
    ): Result<Unit> = runCatching {
        if (!TimeUtils.isValidDate(date)) error("날짜 형식이 올바르지 않습니다.")
        if (!TimeUtils.isValidTime(time)) error("시각 형식이 올바르지 않습니다. (예: 04:30)")
        if (repeatIntervalMinutes < 5) error("재알림 간격은 최소 5분입니다. (GitHub Actions 무료 Cron 최소 주기)")
        if (maxRepeatCount < 0 || maxRepeatCount > 12) error("최대 재알림 횟수는 0~12회 사이로 정하세요.")
        val messages = normalizeSafetyMessages(safetyMessages)
        col("daily_schedules").document(scheduleId(branchId, date)).set(
            hashMapOf(
                "branchId" to branchId,
                "date" to date,
                "time" to time,
                "mode" to mode,
                "rangeStart" to rangeStart,
                "rangeEnd" to rangeEnd,
                "safetyMessages" to messages,
                "repeatIntervalMinutes" to repeatIntervalMinutes,
                "maxRepeatCount" to maxRepeatCount,
                "repeatCount" to 0,
                "status" to "scheduled",
                "sentAt" to null,
                "sentCount" to null,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
        ).await()
    }

    /**
     * 선택한 여러 지사에 같은 날짜·시각 예약을 한 번에 저장(일괄 발송 예약).
     * - 대상은 각 지사가 관리하는 활성 호출부(차량) 전체이며, 같은 safetyMessages 가 동일하게 발송됩니다.
     * - 지사별로 저장을 시도해 성공/실패를 각각 모읍니다(한 지사가 실패해도 나머지는 저장).
     * - 이미 발송 완료(status == "sent")된 날짜는 규칙상 덮어쓸 수 없으므로 실패 사유와 함께 건너뜁니다.
     * - 문서 형식은 기존 saveSchedule 과 100% 동일(dispatch_pushes.py · firestore.rules 호환).
     */
    suspend fun saveScheduleBatch(
        branchIds: List<String>,
        date: String,
        time: String,
        safetyMessages: List<String>,
        repeatIntervalMinutes: Int = 5,
        maxRepeatCount: Int = 6,
    ): Result<BatchScheduleOutcome> = runCatching {
        val targets = branchIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (targets.isEmpty()) error("발송 대상 소팀을 1개 이상 선택하세요.")
        if (!TimeUtils.isValidDate(date)) error("날짜 형식이 올바르지 않습니다.")
        if (!TimeUtils.isValidTime(time)) error("시각 형식이 올바르지 않습니다. (예: 04:30)")
        if (date == TimeUtils.today() && (TimeUtils.parseMinutes(time) ?: 0) <= TimeUtils.nowMinutes()) {
            error("오늘은 이미 지난 시각입니다. 더 늦은 시각을 선택하거나 내일 날짜를 선택하세요.")
        }
        if (repeatIntervalMinutes < 5) error("재알림 간격은 최소 5분입니다. (GitHub Actions 무료 Cron 최소 주기)")
        if (maxRepeatCount < 0 || maxRepeatCount > 12) error("최대 재알림 횟수는 0~12회 사이로 정하세요.")
        val messages = normalizeSafetyMessages(safetyMessages)
        if (messages.isEmpty()) error("발송할 안전 문구가 없습니다.")

        val succeeded = mutableListOf<String>()
        val failed = mutableListOf<Pair<String, String>>()
        for (branchId in targets) {
            try {
                val existing = runCatching { getSchedule(branchId, date) }.getOrNull()
                if (existing?.status == "sent") {
                    failed += branchId to "이미 발송 완료된 날짜입니다."
                    continue
                }
                col("daily_schedules").document(scheduleId(branchId, date)).set(
                    hashMapOf(
                        "branchId" to branchId,
                        "date" to date,
                        "time" to time,
                        "mode" to "manual",
                        "rangeStart" to null,
                        "rangeEnd" to null,
                        "safetyMessages" to messages,
                        "repeatIntervalMinutes" to repeatIntervalMinutes,
                        "maxRepeatCount" to maxRepeatCount,
                        "repeatCount" to 0,
                        "status" to "scheduled",
                        "sentAt" to null,
                        "sentCount" to null,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
                succeeded += branchId
            } catch (e: Exception) {
                val raw = e.message ?: "저장 실패"
                val reason = when {
                    raw.contains("PERMISSION_DENIED", ignoreCase = true) -> "권한이 없어 저장할 수 없습니다."
                    raw.contains("UNAVAILABLE", ignoreCase = true) || raw.contains("network", ignoreCase = true) ->
                        "네트워크 오류로 저장하지 못했습니다."
                    else -> raw
                }
                failed += branchId to reason
            }
        }
        BatchScheduleOutcome(succeededBranchIds = succeeded, failures = failed)
    }

    /**
     * fromDate 부터 days 일 동안 [startTime~endTime] 범위 안에서 매일 다른 랜덤 시각을 만들어 저장.
     * - 전날과 같은 시각이 나오지 않게 다시 뽑음
     * - 이미 발송 완료(status=sent)된 날짜는 건너뜀
     * - 오늘 날짜는 지금부터 5분 뒤 이후 시각만 선택 (이미 지난 시각 방지)
     */
    suspend fun generateRandomSchedules(
        branchId: String,
        startTime: String,
        endTime: String,
        fromDate: String,
        days: Int,
        safetyMessages: List<String>,
        repeatIntervalMinutes: Int = 5,
        maxRepeatCount: Int = 6,
        // v1.2.7: 체크된 발송 대상 차량(1대 이상 필수). null 이면 기존 호환(전체)
        targetVehicleIds: List<String>? = null,
    ): Result<List<DailySchedule>> = runCatching {
        val s = TimeUtils.parseMinutes(startTime) ?: error("시작 시각 형식이 올바르지 않습니다.")
        val e = TimeUtils.parseMinutes(endTime) ?: error("종료 시각 형식이 올바르지 않습니다.")
        if (s > e) error("시작 시각이 종료 시각보다 늦습니다.")
        if (e - s < 1) error("랜덤 시각을 만들려면 시간 범위를 2분 이상으로 넓혀 주세요.")
        if (!TimeUtils.isValidDate(fromDate)) error("날짜 형식이 올바르지 않습니다.")
        val messages = normalizeSafetyMessages(safetyMessages)
        // v1.2.7: 랜덤 자동 생성도 체크된 대상 차량(1대 이상)에게만 발송
        val targetIds = targetVehicleIds?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct() ?: emptyList()
        if (targetVehicleIds != null && targetIds.isEmpty()) error("발송할 차량을 1대 이상 선택하세요.")
        val today = TimeUtils.today()
        val nowMin = TimeUtils.nowMinutes()

        var prevTime: String? = runCatching { getSchedule(branchId, TimeUtils.minusDay(fromDate)) }.getOrNull()?.time
        val created = mutableListOf<DailySchedule>()
        val batch = db.batch()
        var writes = 0

        for (i in 0 until days) {
            val date = TimeUtils.plusDays(fromDate, i.toLong())
            val existing = runCatching { getSchedule(branchId, date) }.getOrNull()
            if (existing?.status == "sent") {
                prevTime = existing.time
                continue
            }
            val lo = if (date == today) maxOf(s, nowMin + 5) else s
            if (lo > e) {
                prevTime = existing?.time ?: prevTime
                continue
            }
            var candidate = Random.nextInt(lo, e + 1)
            var tries = 0
            val takenTimes = listOfNotNull(prevTime, existing?.time).toSet()
            while (TimeUtils.formatMinutes(candidate) in takenTimes && tries < 40) {
                candidate = Random.nextInt(lo, e + 1)
                tries++
            }
            if (TimeUtils.formatMinutes(candidate) in takenTimes) {
                candidate = if (candidate >= e) lo else candidate + 1
            }
            val t = TimeUtils.formatMinutes(candidate)
            prevTime = t

            // v1.0.8: 그날 예약이 이미 있으면 기존 문서를 덮지 않고 추가 슬롯 ID({branchId}_{date}_{HH:mm})에 저장
            val docId = if (existing == null) scheduleId(branchId, date) else scheduleSlotId(branchId, date, t)
            batch.set(
                col("daily_schedules").document(docId),
                hashMapOf(
                    "branchId" to branchId,
                    "date" to date,
                    "time" to t,
                    "mode" to "random",
                    "rangeStart" to startTime,
                    "rangeEnd" to endTime,
                    "safetyMessages" to messages,
                    "targetVehicleIds" to targetIds,
                    "repeatIntervalMinutes" to repeatIntervalMinutes.coerceAtLeast(5),
                    "maxRepeatCount" to maxRepeatCount.coerceIn(0, 12),
                    "repeatCount" to 0,
                    "status" to "scheduled",
                    "sentAt" to null,
                    "sentCount" to null,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            )
            writes++
            created += DailySchedule(
                id = docId,
                branchId = branchId,
                date = date,
                time = t,
                mode = "random",
                safetyMessages = messages,
                status = "scheduled",
                sentAt = null,
                repeatIntervalMinutes = repeatIntervalMinutes.coerceAtLeast(5),
                maxRepeatCount = maxRepeatCount.coerceIn(0, 12),
                repeatCount = 0,
                targetVehicleIds = targetIds,
            )
        }
        if (writes > 0) batch.commit().await()
        if (created.isEmpty()) error("생성한 일정이 없습니다. 오늘은 남은 시간이 없거나 모든 날짜가 이미 발송되었습니다.")
        created
    }

    // ======================= 제출 결과 =======================

    suspend fun getSubmission(branchId: String, date: String, vehicleId: String): CheckSubmission? =
        CheckSubmission.fromDoc(col("submissions").document(submissionId(branchId, date, vehicleId)).get().await())

    suspend fun listVehicleSubmissions(branchId: String, vehicleId: String, limit: Int = 14): List<CheckSubmission> = QueryCache.getOrLoad("subs:vehicle:$branchId:$vehicleId:$limit") {
        col("submissions").whereEqualTo("branchId", branchId).whereEqualTo("vehicleId", vehicleId).get().await()
            .documents.mapNotNull { CheckSubmission.fromDoc(it) }
            .sortedByDescending { it.date }
            .take(limit)
    }

    /** v1.2.4: 내 제출 문서 전체(최근 24시간·날짜별 넘김 화면용 — 제한 없음) */
    suspend fun listVehicleSubmissionsAll(branchId: String, vehicleId: String): List<CheckSubmission> =
        col("submissions").whereEqualTo("branchId", branchId).whereEqualTo("vehicleId", vehicleId).get().await()
            .documents.mapNotNull { CheckSubmission.fromDoc(it) }

    /** v1.1.0: 그날 내 제출 문서 전체(알림 회차별로 여러 건일 수 있음) */
    suspend fun listVehicleSubmissionsOnDate(branchId: String, vehicleId: String, date: String): List<CheckSubmission> =
        col("submissions").whereEqualTo("branchId", branchId).whereEqualTo("vehicleId", vehicleId).whereEqualTo("date", date)
            .get().await()
            .documents.mapNotNull { CheckSubmission.fromDoc(it) }

    /** v1.2.18: 제출이 ‘현재 살아 있는 이 스케줄’의 제출인지 엄격 판정
     *  - submission.scheduleId 가 스케줄 id 와 정확히 일치해야 함(없거나 다른 id = 기존/삭제된 회차 → 제외)
     *  - scheduledTime 이 있으면 스케줄 시각과 같아야 함
     *  - 스케줄이 다시 만들어진 시각(createdAt)보다 이전에 제출된 것이면 예전(삭제된) 회차의 제출로 보고 제외
     *    (하루 첫 예약 문서 ID {branchId}_{date} 는 삭제 후 같은 날 다시 만들면 재사용되기 때문) */
    fun submissionMatchesSchedule(sub: CheckSubmission, sc: DailySchedule): Boolean {
        if (sub.scheduleId.isNullOrBlank() || sub.scheduleId != sc.id) return false
        val st = sub.scheduledTime
        if (!st.isNullOrBlank() && sc.time.isNotBlank() && st != sc.time) return false
        val created = sc.createdAt
        if (created != null && created > 0L && sub.submittedAt > 0L && sub.submittedAt < created) return false
        return true
    }

    /** v1.1.0: 오늘(그날) 알림 회차별 스케줄·제출을 짝지어 화면용 목록으로 반환 */
    fun buildVehicleRounds(
        branchId: String,
        date: String,
        vehicleId: String,
        schedules: List<DailySchedule>,
        submissions: List<CheckSubmission>,
    ): List<SafetyRound> {
        val legacyId = "${branchId}_$date"
        val used = mutableSetOf<String>()
        val rounds = mutableListOf<SafetyRound>()
        schedules.sortedBy { it.time }.forEach { sc ->
            // v1.2.7: 발송 대상 차량이 지정된 스케줄은 체크된 차량에게만 회차로 잡힌다 (제외 차량 화면·X/N회 집계에서 빠짐)
            if (!sc.targetsVehicle(vehicleId)) return@forEach
            val isLegacy = sc.id == legacyId
            val docId = roundSubmissionDocId(branchId, date, vehicleId, sc.id, sc.time)
            // v1.2.18: scheduleId 엄격 매칭만 인정 — 예전 ‘하루 1건 문서’ fallback 제거
            val sub = submissions.firstOrNull { it.id !in used && submissionMatchesSchedule(it, sc) }
            if (sub != null) used.add(sub.id)
            val msgs = sc.safetyMessages.takeIf { it.isNotEmpty() }
                ?: sub?.safetyMessages?.takeIf { it.isNotEmpty() }
                ?: DEFAULT_SAFETY_MESSAGES
            rounds += SafetyRound(schedule = sc, submission = sub, docId = docId, messages = msgs, isLegacySlot = isLegacy)
        }
        // 어떤 스케줄과도 짝이 안 된 제출(예: 예약 없이 제출, 이전 앱의 하루 1건 문서)도 별도 카드로 보여 준다
        submissions.filter { it.id !in used }.sortedBy { it.submittedAt }.forEach { sub ->
            rounds += SafetyRound(
                schedule = null, submission = sub, docId = sub.id,
                messages = sub.safetyMessages.takeIf { it.isNotEmpty() } ?: DEFAULT_SAFETY_MESSAGES,
                isLegacySlot = sub.id == legacyId,
            )
        }
        return rounds
    }

    /** 홈 화면 대표 회차: 미제출인 발송분(가장 최근) → 발송분 중 가장 최근 → 가까운 예정 → 첫 회차 */
    fun pickCurrentRound(rounds: List<SafetyRound>): SafetyRound? {
        if (rounds.isEmpty()) return null
        val sentRounds = rounds.filter { it.schedule?.isSent == true || it.submission != null }
        val unsubmittedSent = sentRounds.filter { it.submission == null }
            .maxByOrNull { it.schedule?.sentAt ?: 0L }
        if (unsubmittedSent != null) return unsubmittedSent
        val latestSent = sentRounds.maxByOrNull { it.schedule?.sentAt ?: it.submission?.submittedAt ?: 0L }
        if (latestSent != null) return latestSent
        val now = TimeUtils.nowMinutes()
        val upcoming = rounds.filter {
            it.schedule != null && it.schedule.status == "scheduled" &&
                (TimeUtils.parseMinutes(it.schedule.time) ?: 0) >= now
        }.minByOrNull { TimeUtils.parseMinutes(it.schedule?.time ?: "") ?: 0 }
        return upcoming ?: rounds.minByOrNull { it.time }
    }

    suspend fun listSubmissionsOfBranchOnDate(branchId: String, date: String): List<CheckSubmission> = QueryCache.getOrLoad("subs:branch:$branchId:$date") {
        col("submissions").whereEqualTo("branchId", branchId).whereEqualTo("date", date).get().await()
            .documents.mapNotNull { CheckSubmission.fromDoc(it) }
    }

    suspend fun listSubmissionsOnDate(date: String): List<CheckSubmission> = QueryCache.getOrLoad("subs:date:$date") {
        col("submissions").whereEqualTo("date", date).get().await()
            .documents.mapNotNull { CheckSubmission.fromDoc(it) }
    }

    /** v1.2.6: 지사 제출 실시간 구독 (특정 날짜) — 소팀장 [오늘 현황] X / N회·회차 배지 즉시 갱신 */
    fun observeSubmissionsOfBranchOnDate(branchId: String, date: String): Flow<List<CheckSubmission>> = callbackFlow {
        val registration = col("submissions").whereEqualTo("branchId", branchId).whereEqualTo("date", date)
            .addSnapshotListener { snap, _ ->
                val list = runCatching {
                    snap?.documents?.mapNotNull { CheckSubmission.fromDoc(it) } ?: emptyList()
                }.getOrDefault(emptyList())
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    /** v1.2.6: 전체 제출 실시간 구독 (특정 날짜) — 본부·마스터 [현황] 탭 */
    fun observeSubmissionsOnDate(date: String): Flow<List<CheckSubmission>> = callbackFlow {
        val registration = col("submissions").whereEqualTo("date", date)
            .addSnapshotListener { snap, _ ->
                val list = runCatching {
                    snap?.documents?.mapNotNull { CheckSubmission.fromDoc(it) } ?: emptyList()
                }.getOrDefault(emptyList())
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    /**
     * 오늘의 안전체크 제출 (이중 확인 서버 검증 포함):
     *  - checkedMessageIndices 가 safetyMessages 의 모든 인덱스를 포함(모든 문구 체크)
     *  - confirmText == "확인완료"
     *  - weather 필수, 폭설/결빙/빙판 선택 시 현장 사진(photoBase64) 필수
     */
    suspend fun submitChecklist(
        session: Session,
        date: String,
        scheduledTime: String?,
        checkedItemIds: List<String>,
        checkedItems: List<String>,
        memo: String,
        callsign: String,
        driverName: String?,
        safetyMessages: List<String>,
        checkedMessageIndices: List<Int>,
        confirmText: String,
        weather: String,
        photoBase64: String?,
        workerName: String,
        scheduleId: String? = null,
    ): Result<Unit> = runCatching {
        val branchId = session.branchId ?: error("소속 지사 정보가 없습니다.")
        val vehicleId = session.vehicleId ?: error("차량 정보가 없습니다.")
        val worker = workerName.trim()
        if (worker.isEmpty()) error("BP근무자 이름을 입력해야 제출할 수 있습니다.")
        if (worker.length > 30) error("BP근무자 이름이 너무 깁니다.")
        if (safetyMessages.isEmpty()) error("안전 문구가 없습니다.")
        if (safetyMessages.size > MAX_SAFETY_MESSAGES) error("안전 문구는 최대 ${MAX_SAFETY_MESSAGES}개까지입니다.")
        val allChecked = safetyMessages.indices.all { it in checkedMessageIndices }
        if (!allChecked) error("모든 안전 문구를 체크해야 제출할 수 있습니다.")
        val normalizedConfirm = confirmText.filter { !it.isWhitespace() }
        if (normalizedConfirm != CONFIRM_TEXT) error("정확히 '$CONFIRM_TEXT'를 입력해야 제출할 수 있습니다.")
        val weatherValue = weather.trim()
        if (weatherValue.isEmpty()) error("오늘의 날씨·환경을 선택하세요.")
        if (weatherValue in PHOTO_REQUIRED_WEATHERS && photoBase64.isNullOrBlank()) {
            error("${weatherValue} 선택 시 현장 사진을 촬영해 첨부해야 제출할 수 있습니다.")
        }
        val photo = photoBase64?.takeIf { it.isNotBlank() }
        if (photo != null && photo.length > MAX_PHOTO_BASE64_CHARS) {
            error("사진 용량이 너무 큽니다. 다시 촬영하거나 더 작은 사진을 선택하세요.")
        }
        val legacyScheduleId = "${branchId}_$date"
        val effectiveScheduleId = scheduleId?.takeIf { it.isNotBlank() } ?: legacyScheduleId
        val isSlotRound = effectiveScheduleId != legacyScheduleId
        if (isSlotRound && !Regex("^[0-9]{2}:[0-9]{2}$").matches(scheduledTime ?: "")) {
            error("알림 시각 정보가 없어 제출할 수 없습니다. 화면을 새로고침 후 다시 시도하세요.")
        }
        val docId = roundSubmissionDocId(branchId, date, vehicleId, effectiveScheduleId, scheduledTime)
        val ref = col("submissions").document(docId)
        ref.set(
            hashMapOf(
                "branchId" to branchId,
                "vehicleId" to vehicleId,
                "callsign" to callsign,
                "driverName" to driverName,
                "date" to date,
                "checkedItemIds" to checkedItemIds,
                "checkedItems" to checkedItems,
                "memo" to memo.trim(),
                "safetyMessages" to safetyMessages,
                "checkedMessageIndices" to safetyMessages.indices.filter { it in checkedMessageIndices },
                "safetyMessageChecked" to true,
                "confirmText" to CONFIRM_TEXT,
                "scheduledTime" to scheduledTime,
                "scheduleId" to effectiveScheduleId,
                "submittedAt" to System.currentTimeMillis(),
                "weather" to weatherValue,
                "photoBase64" to photo,
                "workerName" to worker,
            ),
            SetOptions.merge(),
        ).await()
        QueryCache.clear() // v1.2.36: 쓰기 후 조회 캐시 즉시 무효화
        // 참고용: 차량 문서에도 마지막 BP근무자 이름 기록 (실패해도 제출은 유지)
        runCatching {
            col("vehicles").document(vehicleId).update(
                mapOf<String, Any>("workerName" to worker, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
        }
    }

    // ======================= 안전 문구 템플릿 (safety_templates) =======================

    /** 내장 기본 템플릿(폭설/결빙/한파/비·미끄럼/야간·심야) + 내가 저장한 템플릿 */
    suspend fun listSafetyTemplates(): List<SafetyTemplate> {
        val custom = col("safety_templates").get().await().documents
            .mapNotNull { SafetyTemplate.fromDoc(it) }
            .sortedBy { it.order }
        return custom + BUILT_IN_SAFETY_TEMPLATES
    }

    /** 지사팀장이 직접 쓴 안전 문구를 템플릿으로 저장 */
    suspend fun saveSafetyTemplate(titleInput: String, messagesInput: List<String>): Result<SafetyTemplate> = runCatching {
        val title = titleInput.trim()
        if (title.isEmpty()) error("템플릿 이름을 입력하세요. (예: 폭설, 한파)")
        if (title.length > 30) error("템플릿 이름이 너무 깁니다.")
        val messages = messagesInput.map { it.trim() }.filter { it.isNotEmpty() }.take(MAX_SAFETY_MESSAGES)
        if (messages.isEmpty()) error("저장할 안전 문구가 없습니다.")
        val existing = col("safety_templates").get().await().documents.size
        val ref = col("safety_templates").document()
        ref.set(
            hashMapOf(
                "title" to title,
                "messages" to messages,
                "order" to (existing + 1),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
        ).await()
        SafetyTemplate(id = ref.id, title = title, messages = messages, builtIn = false, order = existing + 1)
    }

    /** 내가 저장한 템플릿 삭제 (내장 템플릿은 삭제 불가) */
    suspend fun deleteSafetyTemplate(templateId: String): Result<Unit> = runCatching {
        if (templateId.startsWith("builtin_")) error("기본 제공 템플릿은 삭제할 수 없습니다.")
        col("safety_templates").document(templateId).delete().await()
    }

    // ======================= 배포 설정 / 발송 로그 =======================

    /**
     * 초대·가입 문자에 넣을 APK 다운로드 링크.
     *  ① system_config/app_distribution.apkDownloadUrl
     *  ② 비어 있으면 system_config/app_release.apkDownloadUrl
     *  ③ 그래도 없거나 읽지 못하면 DEFAULT_APK_DOWNLOAD_URL
     * 어느 단계에서 예외가 나도 빈 문자열을 돌려주지 않아, 문자가 안내 문구로 대체되는 일이 없습니다.
     */
    suspend fun getApkDownloadUrl(): String {
        val fromDistribution = runCatching {
            col("system_config").document("app_distribution").get().await()
                .getString("apkDownloadUrl")?.trim().orEmpty()
        }.getOrDefault("")
        if (fromDistribution.startsWith("http://") || fromDistribution.startsWith("https://")) {
            return fromDistribution
        }
        val fromRelease = runCatching {
            col("system_config").document("app_release").get().await()
                .getString("apkDownloadUrl")?.trim().orEmpty()
        }.getOrDefault("")
        if (fromRelease.startsWith("http://") || fromRelease.startsWith("https://")) {
            return fromRelease
        }
        return DEFAULT_APK_DOWNLOAD_URL
    }

    suspend fun saveApkDownloadUrl(urlInput: String): Result<Unit> = runCatching {
        val url = urlInput.trim()
        if (url.isNotEmpty() && !url.startsWith("http")) error("다운로드 링크는 http 또는 https 로 시작해야 합니다.")
        col("system_config").document("app_distribution").set(
            hashMapOf("apkDownloadUrl" to url, "updatedAt" to FieldValue.serverTimestamp()),
            SetOptions.merge(),
        ).await()
    }

    suspend fun listPushLogs(limit: Int = 30): List<PushLog> =
        col("push_logs").orderBy("sentAtMs", Query.Direction.DESCENDING).limit(limit.toLong()).get().await()
            .documents.mapNotNull { PushLog.fromDoc(it) }

    // ======================= 푸시 수신 기록 (push_receipts/{date}_{branchId}_{vehicleId}) =======================

    /** 해당 날짜의 모든 차량 수신 기록 (마스터·본부·같은 지사 팀장만 규칙상 조회 가능) */
    suspend fun listPushReceiptsOnDate(date: String): List<PushReceipt> = QueryCache.getOrLoad("receipts:date:$date") {
        col("push_receipts").whereEqualTo("date", date).get().await()
            .documents.mapNotNull { PushReceipt.fromDoc(it) }
    }

    /** v1.2.6: 푸시 수신 기록 실시간 구독 (특정 날짜) — 본부·마스터 [현황] 탭 */
    fun observePushReceiptsOnDate(date: String): Flow<List<PushReceipt>> = callbackFlow {
        val registration = col("push_receipts").whereEqualTo("date", date)
            .addSnapshotListener { snap, _ ->
                val list = runCatching {
                    snap?.documents?.mapNotNull { PushReceipt.fromDoc(it) } ?: emptyList()
                }.getOrDefault(emptyList())
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    suspend fun getPushReceipt(date: String, branchId: String, vehicleId: String): PushReceipt? =
        PushReceipt.fromDoc(col("push_receipts").document(receiptId(date, branchId, vehicleId)).get().await())

    /** v1.2.8: 지사 범위 푸시 수신 기록 — 소팀장 오늘 현황(규칙상 같은 지사만 목록 조회 허용) */
    suspend fun listPushReceiptsOfBranchOnDate(branchId: String, date: String): List<PushReceipt> = QueryCache.getOrLoad("receipts:branch:$branchId:$date") {
        col("push_receipts").whereEqualTo("branchId", branchId).whereEqualTo("date", date).get().await()
            .documents.mapNotNull { PushReceipt.fromDoc(it) }
    }

    /** v1.2.8: 지사 범위 푸시 수신 기록 실시간 구독 — 소팀장 오늘 현황 */
    fun observePushReceiptsOfBranchOnDate(branchId: String, date: String): Flow<List<PushReceipt>> = callbackFlow {
        val registration = col("push_receipts").whereEqualTo("branchId", branchId).whereEqualTo("date", date)
            .addSnapshotListener { snap, _ ->
                val list = runCatching {
                    snap?.documents?.mapNotNull { PushReceipt.fromDoc(it) } ?: emptyList()
                }.getOrDefault(emptyList())
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    /* ---------------- v1.2.33: 오늘안전다짐 (safety_pledges · 웹앱 v1.2.32 와 동일) ----------------
     *  · 문서 ID = {branchId}_{vehicleId}_{shiftDate}_{shift} (결정적 ID → 차량 진입 시 getDoc 1 read)
     *  · 차량(BP)은 본인 문서 읽기/생성만 가능(수정·삭제·타 차량 차단 — firestore.rules)
     *  · 소팀장은 자기 branchId 읽기, 본부·마스터는 전체 읽기 */
    private fun parsePledgeDoc(doc: com.google.firebase.firestore.DocumentSnapshot): SafetyPledge? =
        SafetyPledge.fromMap(doc.id, doc.data ?: emptyMap())

    /** 차량 진입 시 현재 교대 회차 문서 1건 getDoc — 없으면 null (필수 팝업 표시) */
    suspend fun getSafetyPledge(branchId: String, vehicleId: String, shiftDate: String, shift: String): SafetyPledge? {
        val id = SafetyPledgeRules.docId(branchId, vehicleId, shiftDate, shift)
        val snap = col(SafetyPledgeRules.COLLECTION).document(id).get().await()
        return if (snap.exists()) parsePledgeDoc(snap) else null
    }

    /** 차량(BP) 오늘안전다짐 제출 — 입력 검증 후 결정적 ID 문서 생성(1 write) */
    suspend fun submitSafetyPledge(
        branchId: String,
        vehicleId: String,
        callsign: String,
        round: PledgeRound,
        workerName: String,
        text: String,
        appVersion: String = BuildConfig.VERSION_NAME,
    ): Result<SafetyPledge> = runCatching {
        val nameV = SafetyPledgeRules.validateName(workerName)
        if (!nameV.ok) error(nameV.message)
        val textV = SafetyPledgeRules.validateText(text)
        if (!textV.ok) error(textV.message)
        if (!TimeUtils.isValidDate(round.shiftDate) || (round.shift != SafetyPledgeRules.SHIFT_DAY && round.shift != SafetyPledgeRules.SHIFT_NIGHT)) {
            error("교대 시간 정보를 확인하지 못했습니다. 잠시 후 다시 시도해 주세요.")
        }
        val cs = callsign.trim()
        if (cs.isEmpty()) error("호출부호 정보를 확인하지 못했습니다. 잠시 후 다시 시도해 주세요.")
        val id = SafetyPledgeRules.docId(branchId, vehicleId, round.shiftDate, round.shift)
        val data = hashMapOf<String, Any?>(
            "branchId" to branchId,
            "vehicleId" to vehicleId,
            "callsign" to cs.take(40),
            "shiftDate" to round.shiftDate,
            "shift" to round.shift,
            "workerName" to nameV.value,
            "text" to textV.value,
            "status" to round.status,
            "createdAtMs" to System.currentTimeMillis(),
            "appVersion" to appVersion.take(20),
        )
        val ref = col(SafetyPledgeRules.COLLECTION).document(id)
        try {
            ref.set(data).await()
            QueryCache.clear() // v1.2.36: 쓰기 후 조회 캐시 즉시 무효화
            SafetyPledge.fromMap(id, data) ?: error("제출 내용을 확인하지 못했습니다.")
        } catch (e: Exception) {
            // 같은 회차 문서가 이미 있으면(다른 기기·재시도) 생성은 거부되지만 이미 제출된 것이므로 성공으로 안내
            val snap = runCatching { ref.get().await() }.getOrNull()
            if (snap != null && snap.exists()) {
                parsePledgeDoc(snap) ?: error(e.message ?: "제출하지 못했습니다. 잠시 후 다시 시도해 주세요.")
            } else {
                throw e
            }
        }
    }

    suspend fun listPledgesOnDate(date: String): List<SafetyPledge> = QueryCache.getOrLoad("pledges:date:$date") {
        runCatching {
            col(SafetyPledgeRules.COLLECTION).whereEqualTo("shiftDate", date).get().await()
                .documents.mapNotNull { parsePledgeDoc(it) }
        }.getOrDefault(emptyList())
    }

    suspend fun listPledgesOfBranchOnDate(branchId: String, date: String): List<SafetyPledge> = QueryCache.getOrLoad("pledges:branch:$branchId:$date") {
        runCatching {
            col(SafetyPledgeRules.COLLECTION).whereEqualTo("branchId", branchId).whereEqualTo("shiftDate", date).get().await()
                .documents.mapNotNull { parsePledgeDoc(it) }
        }.getOrDefault(emptyList())
    }

    /** 본부·마스터 — 그 날짜 전체 오늘안전다짐 실시간 구독 */
    fun observePledgesOnDate(date: String): Flow<List<SafetyPledge>> = callbackFlow {
        val registration = col(SafetyPledgeRules.COLLECTION).whereEqualTo("shiftDate", date)
            .addSnapshotListener { snap, err ->
                if (err != null) { close(err); return@addSnapshotListener }
                val list = runCatching { snap?.documents?.mapNotNull { parsePledgeDoc(it) } ?: emptyList() }.getOrDefault(emptyList())
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    /** 소팀장(자기 지사) · 본부/마스터 절약 모드(펼친 소팀) — 그 날짜 오늘안전다짐 실시간 구독 */
    fun observePledgesOfBranchOnDate(branchId: String, date: String): Flow<List<SafetyPledge>> = callbackFlow {
        val registration = col(SafetyPledgeRules.COLLECTION).whereEqualTo("branchId", branchId).whereEqualTo("shiftDate", date)
            .addSnapshotListener { snap, err ->
                if (err != null) { close(err); return@addSnapshotListener }
                val list = runCatching { snap?.documents?.mapNotNull { parsePledgeDoc(it) } ?: emptyList() }.getOrDefault(emptyList())
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    /**
     * CSV 내보내기(일별·월별)용 하루치 데이터 묶음.
     * - onlyBranchId 가 null 이면 마스터·본부(전체 지사), 값이 있으면 지사팀장(해당 지사만) 범위로 조회합니다.
     * - 수신 기록은 규칙상 목록 조회가 허용된 역할(마스터·본부·같은 지사 소팀장)만 성공하며,
     *   그 외에는 빈 목록으로 대체합니다.
     */
    suspend fun loadCsvDayData(
        date: String,
        branches: List<Branch>,
        onlyBranchId: String? = null,
    ): CsvDayData {
        val targetBranches = if (onlyBranchId == null) branches else branches.filter { it.id == onlyBranchId }
        // v1.2.29: 하루에 여러 회차(주간·야간 등)가 있을 수 있어 그날 전체 회차 목록도 함께 — CSV 회차별 행에 사용
        val scheduleLists = targetBranches.associate { b ->
            b.id to runCatching { listSchedulesOnDate(b.id, date) }.getOrDefault(emptyList())
        }
        val scheduleMap = targetBranches.associate { b -> b.id to pickScheduleOnDate(scheduleLists[b.id] ?: emptyList()) }
        val subs = if (onlyBranchId != null) {
            listSubmissionsOfBranchOnDate(onlyBranchId, date)
        } else {
            listSubmissionsOnDate(date)
        }
        val recs = runCatching {
            val query = if (onlyBranchId != null) {
                col("push_receipts").whereEqualTo("branchId", onlyBranchId).whereEqualTo("date", date)
            } else {
                col("push_receipts").whereEqualTo("date", date)
            }
            query.get().await().documents.mapNotNull { PushReceipt.fromDoc(it) }
        }.getOrDefault(emptyList())
        // v1.1.1: 안전 뉴스 시청 기록(건/회) — CSV '안전뉴스 시청(건/회)' 열
        val views = runCatching {
            val query = if (onlyBranchId != null) {
                col("news_views").whereEqualTo("branchId", onlyBranchId).whereEqualTo("date", date)
            } else {
                col("news_views").whereEqualTo("date", date)
            }
            query.get().await().documents.mapNotNull { NewsView.fromDoc(it) }
        }.getOrDefault(emptyList())
        return CsvDayData(date = date, schedules = scheduleMap, submissions = subs, receipts = recs, newsViews = views, scheduleLists = scheduleLists)
    }

    /**
     * 차량 앱에서 알림 수신/알림 열람/체크리스트 화면 진입을 push_receipts 에 기록.
     * - 처음 기록할 때만 receivedAtMs 를 저장하고, 이미 있으면 openedAtMs(열람 시각)만 보강합니다.
     * - opened=true 는 알림을 눌러 화면에 진입했을 때의 열람 시각입니다.
     * - 규칙상 활성 차량 본인만 자신의 문서(date_branchId_vehicleId)를 만들 수 있습니다.
     */
    suspend fun recordPushReceipt(
        session: Session,
        date: String,
        scheduledTime: String?,
        source: String,
        opened: Boolean = false,
    ): Result<Unit> = runCatching {
        if (session.role != Role.VEHICLE) return@runCatching
        val branchId = session.branchId ?: error("지사 정보가 없습니다.")
        val vehicleId = session.vehicleId ?: error("차량 정보가 없습니다.")
        if (!TimeUtils.isValidDate(date)) error("날짜 형식이 올바르지 않습니다.")
        val ref = col("push_receipts").document(receiptId(date, branchId, vehicleId))
        val snap = ref.get().await()
        val now = System.currentTimeMillis()
        if (!snap.exists()) {
            val data = hashMapOf<String, Any?>(
                "date" to date,
                "branchId" to branchId,
                "vehicleId" to vehicleId,
                "callsign" to session.name,
                "scheduledTime" to (scheduledTime ?: ""),
                "receivedAtMs" to now,
                "receivedAt" to FieldValue.serverTimestamp(),
                "source" to source,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            if (opened) data["openedAtMs"] = now
            ref.set(data).await()
        } else {
            val updates = hashMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
            if (snap.getLong("receivedAtMs") == null) {
                updates["receivedAtMs"] = now
                updates["receivedAt"] = FieldValue.serverTimestamp()
                updates["source"] = source
            }
            if (opened && snap.getLong("openedAtMs") == null) updates["openedAtMs"] = now
            if (updates.size > 1) ref.update(updates).await()
        }
        QueryCache.clear()
    }

    // ======================= 앱 업데이트 / 배포 정보 (system_config/app_release) =======================

    private fun appReleaseRef() = col("system_config").document("app_release")

    suspend fun getAppRelease(): AppReleaseInfo? =
        AppReleaseInfo.fromDoc(appReleaseRef().get().await())

    /** 앱 업데이트 정보 실시간 구독 (마스터가 배포 정보를 바꾸면 열려 있는 모든 폰에 즉시 반영) */
    fun observeLatestRelease(): Flow<AppReleaseInfo?> = callbackFlow {
        val registration = appReleaseRef().addSnapshotListener { snap, _ ->
            // v1.0.5: 서버 문서 필드 타입이 달라도 리스너(메인 스레드)에서 앱이 죽지 않도록 runCatching
            val info = runCatching { snap?.let { AppReleaseInfo.fromDoc(it) } }.getOrNull()
            trySend(info)
        }
        awaitClose { registration.remove() }
    }

    /**
     * 마스터가 새 버전 배포 정보를 저장 (system_config/app_release).
     * 규칙상 수정은 isActiveMaster() 만 허용하며, 아래 형식을 저장 전에 한 번 더 검사합니다.
     */
    suspend fun saveAppRelease(
        latestVersionCode: Int,
        latestVersionName: String,
        minRequiredVersionCode: Int,
        apkDownloadUrl: String,
        sha256Hex: String,
        forceUpdate: Boolean,
        releaseNotes: String,
    ): Result<Unit> = runCatching {
        if (latestVersionCode < 1) error("새 버전 번호(versionCode)는 1 이상이어야 합니다.")
        if (latestVersionCode > 1_000_000) error("versionCode 가 너무 큽니다.")
        val versionName = latestVersionName.trim()
        if (versionName.isEmpty()) error("새 버전 이름을 입력하세요. (예: 1.0.1)")
        if (versionName.length > 30) error("버전 이름이 너무 깁니다.")
        if (minRequiredVersionCode < 1) error("최소 요구 버전은 1 이상이어야 합니다.")
        if (minRequiredVersionCode > latestVersionCode) error("최소 요구 버전은 새 버전 번호보다 클 수 없습니다.")
        val url = apkDownloadUrl.trim()
        if (!url.startsWith("https://") || url.length < 12) error("다운로드 링크는 https:// 로 시작해야 합니다.")
        if (url.length > 500) error("다운로드 링크가 너무 깁니다.")
        val sha = sha256Hex.trim().lowercase()
        if (sha.isNotEmpty() && !sha.matches(Regex("^[0-9a-f]{64}$"))) {
            error("SHA-256 은 64자리 16진수 값이어야 합니다. (모르면 비워두세요)")
        }
        val notes = releaseNotes.trim()
        if (notes.length > 1000) error("변경 사항은 1000자 이내로 적어주세요.")
        appReleaseRef().set(
            hashMapOf(
                "latestVersionCode" to latestVersionCode,
                "latestVersionName" to versionName,
                "minRequiredVersionCode" to minRequiredVersionCode,
                "apkDownloadUrl" to url,
                "sha256" to sha,
                "forceUpdate" to forceUpdate,
                "releaseNotes" to notes,
                // ⚠ updatedAt 은 반드시 숫자(epoch millis)로 유지! 구버전 앱들이 doc.getLong("updatedAt") 으로 읽기 때문에
                //   Timestamp(timestampValue)로 저장하면 앱 시작 직후 크래시가 난다 (v1.0.4 배포 사고).
                "updatedAt" to System.currentTimeMillis(),
            )
        ).await()
        // 초대 문자(getApkDownloadUrl)가 먼저 읽는 app_distribution 에도 같은 링크를 맞춰 둡니다.
        // (예전에는 app_release 에만 링크가 저장되어 초대 문자가 링크 대신 안내 문구로 나갔습니다.)
        runCatching {
            col("system_config").document("app_distribution").set(
                hashMapOf("apkDownloadUrl" to url, "updatedAt" to FieldValue.serverTimestamp()),
                SetOptions.merge(),
            ).await()
        }
    }

    // ======================= 오늘의 안전 뉴스 (system_config/safety_news) =======================

    private fun safetyNewsRef() = col("system_config").document("safety_news")

    suspend fun getSafetyNews(): SafetyNews? =
        runCatching { SafetyNews.fromDoc(safetyNewsRef().get().await()) }.getOrNull()

    /** 오늘의 안전 뉴스 실시간 구독 — 서버 문서가 매일 새 영상으로 바뀌면 앱 업데이트 없이 즉시 반영 */
    fun observeSafetyNews(): Flow<SafetyNews?> = callbackFlow {
        val registration = safetyNewsRef().addSnapshotListener { snap, _ ->
            val news = runCatching { snap?.let { SafetyNews.fromDoc(it) } }.getOrNull()
            trySend(news)
        }
        awaitClose { registration.remove() }
    }

    // ======================= v1.2.25: 중대재해 알림 (system_config/major_disaster_alerts) =======================
    //  · 로그인한 모든 차량·관리자가 읽을 수 있습니다(규칙: get 허용 · 클라이언트 쓰기 전면 차단).
    //  · 아래 자동 갱신은 GitHub Actions 스케줄러가 Firebase Admin SDK 로만 기록합니다.

    private fun majorDisasterRef() = col("system_config").document(MajorDisasterFeed.DOC_ID)

    suspend fun getMajorDisasterAlerts(): MajorDisasterFeed? =
        runCatching { MajorDisasterFeed.fromDoc(majorDisasterRef().get().await()) }.getOrNull()

    // ======================= v1.1.1: 안전 뉴스 시청 횟수 (news_views/{date}_{branchId}_{vehicleId}) =======================

    private fun newsViewRef(date: String, branchId: String, vehicleId: String) =
        col("news_views").document("${date}_${branchId}_${vehicleId}")

    suspend fun getNewsView(date: String, branchId: String, vehicleId: String): NewsView? =
        runCatching { NewsView.fromDoc(newsViewRef(date, branchId, vehicleId).get().await()) }.getOrNull()

    /** 해당 날짜의 안전 뉴스 시청 기록 (소팀장: 자기 지사만 · 본부/마스터: 전체) */
    suspend fun listNewsViewsOnDate(date: String, onlyBranchId: String? = null): List<NewsView> = QueryCache.getOrLoad("newsviews:$date:${onlyBranchId ?: "all"}") {
        runCatching {
            val query = if (onlyBranchId != null) {
                col("news_views").whereEqualTo("branchId", onlyBranchId).whereEqualTo("date", date)
            } else {
                col("news_views").whereEqualTo("date", date)
            }
            query.get().await().documents.mapNotNull { NewsView.fromDoc(it) }
        }.getOrDefault(emptyList())
    }

    /**
     * 차량이 '▶ 공식 영상 재생'을 눌러 실제 재생 모달을 열 때마다 시청 기록 +1.
     * news_views/{date}_{branchId}_{vehicleId}: viewCount 누적, videoIds 중복 제거, lastViewedAtMs(숫자), lastVideoTitle.
     */
    suspend fun recordNewsView(
        session: Session,
        date: String,
        videoId: String,
        title: String,
        callsign: String,
    ): Result<NewsView> = runCatching {
        if (session.role != Role.VEHICLE) error("차량 계정만 시청 기록을 남길 수 있습니다.")
        val branchId = session.branchId ?: error("지사 정보가 없습니다.")
        val vehicleId = session.vehicleId ?: error("차량 정보가 없습니다.")
        if (!TimeUtils.isValidDate(date)) error("날짜 형식이 올바르지 않습니다.")
        val vid = videoId.trim().take(64)
        if (vid.isEmpty()) error("영상 정보가 없습니다.")
        val ref = newsViewRef(date, branchId, vehicleId)
        val prev = runCatching { NewsView.fromDoc(ref.get().await()) }.getOrNull()
        val now = System.currentTimeMillis()
        val videoIds = ((prev?.videoIds ?: emptyList()) + vid).distinct().take(50)
        val callSignValue = (prev?.callsign?.takeIf { it.isNotBlank() } ?: callsign.ifBlank { session.name }).take(40)
        val titleValue = title.trim().ifBlank { prev?.lastVideoTitle ?: "" }.take(200)
        val count = (prev?.viewCount ?: 0) + 1
        ref.set(
            mapOf(
                "date" to date,
                "branchId" to branchId,
                "vehicleId" to vehicleId,
                "callsign" to callSignValue,
                "viewCount" to count,
                "videoIds" to videoIds,
                "lastViewedAtMs" to now,
                "lastVideoTitle" to titleValue,
            )
        ).await()
        QueryCache.clear()
        NewsView(
            id = ref.id, date = date, branchId = branchId, vehicleId = vehicleId,
            callsign = callSignValue, viewCount = count, videoIds = videoIds,
            lastViewedAtMs = now, lastVideoTitle = titleValue,
        )
    }

    // ======================= 보안: 연속 실패 자동 차단 / 점검 모드 / 감사 로그 =======================

    private fun securityPrefs() = appContext?.getSharedPreferences(SECURITY_PREFS, Context.MODE_PRIVATE)

    /**
     * 로컬(SharedPreferences) 잠금 상태 확인.
     * - 잠겨 있으면 남은 시간 안내 문구를, 아니면 null 을 돌려줍니다.
     * - 원격(security_blocks)에서 관리자가 해제(active=false)했거나 기간이 지났으면 로컬 잠금도 풀립니다.
     */
    private suspend fun checkLocalBlock(kind: String): String? {
        val p = securityPrefs() ?: return null
        val perm = p.getBoolean("block_perm_$kind", false)
        val until = p.getLong("block_until_$kind", 0L)
        val now = System.currentTimeMillis()
        if (!perm && until <= now) return null
        // 관리자가 원격에서 해제했는지 확인
        val uid = auth.currentUser?.uid
        if (uid != null) {
            val doc = runCatching { col("security_blocks").document(uid).get().await() }.getOrNull()
            val remote = doc?.let { SecurityBlock.fromDoc(it) }
            if (remote != null && !remote.isCurrentlyBlocking) {
                p.edit().remove("block_until_$kind").remove("block_perm_$kind")
                    .putInt("block_count_$kind", 0).apply()
                return null
            }
        }
        if (perm) {
            return "보안 정책으로 이 기기의 로그인이 차단되었습니다.\n마스터 또는 관리자에게 잠금 해제를 요청하세요."
        }
        val leftSec = ((until - now) / 1000 + 1).coerceAtLeast(1)
        val m = leftSec / 60
        val sec = leftSec % 60
        return "연속 ${MAX_LOGIN_FAILS_BEFORE_BLOCK}회 로그인 실패로 자동 잠금되었습니다.\n${m}분 ${sec}초 후에 다시 시도할 수 있습니다."
    }

    private fun clearLocalFailures(kind: String) {
        securityPrefs()?.edit()?.putInt("fail_$kind", 0)?.apply()
    }

    /** 연속 실패 누적 → 5회째에 15분 자동 잠금(반복되면 영구 잠금 플래그), 감사 로그·차단 문서 기록 */
    private suspend fun recordLoginFailure(kind: String, targetRole: String, branchId: String, callsign: String = "") {
        val uid = auth.currentUser?.uid ?: ""
        val p = securityPrefs()
        var count = 1
        var blockedNow = false
        var permanent = false
        var until = 0L
        if (p != null) {
            count = p.getInt("fail_$kind", 0) + 1
            if (count >= MAX_LOGIN_FAILS_BEFORE_BLOCK) {
                val prevBlocks = p.getInt("block_count_$kind", 0)
                permanent = prevBlocks >= 2
                until = System.currentTimeMillis() + AUTO_LOCK_MINUTES * 60_000L
                p.edit().putInt("fail_$kind", 0)
                    .putInt("block_count_$kind", prevBlocks + 1)
                    .putLong("block_until_$kind", until)
                    .putBoolean("block_perm_$kind", permanent)
                    .apply()
                blockedNow = true
            } else {
                p.edit().putInt("fail_$kind", count).apply()
            }
        }
        val roleForLog = targetRole.ifEmpty { "unknown" }
        // v1.2.27: 로그인 실패·자동 잠금 기록에 입력/매칭된 호출부호 · 지사 ID 저장
        val cs = callsign.ifBlank { lastAttemptCallsign }.trim().take(40)
        val bid = branchId.trim().take(60)
        runCatching {
            writeAuditLog(
                eventType = if (blockedNow) "auto_lock" else "login_failed",
                targetRole = roleForLog,
                detail = if (blockedNow) {
                    if (permanent) "반복 차단으로 영구 잠금 ($kind)"
                    else "연속 ${MAX_LOGIN_FAILS_BEFORE_BLOCK}회 실패로 ${AUTO_LOCK_MINUTES}분 자동 잠금 ($kind)"
                } else {
                    "$kind 로그인 실패 ${count}회"
                },
                callsign = cs,
                branchId = bid,
            )
        }
        if (blockedNow) {
            runCatching {
                if (uid.isNotEmpty()) {
                    col("security_blocks").document(uid).set(
                        hashMapOf(
                            "blockedAt" to System.currentTimeMillis(),
                            "reason" to "연속 로그인 실패 ${MAX_LOGIN_FAILS_BEFORE_BLOCK}회 ($kind)",
                            "lockedUntil" to Timestamp(Date(until)),
                            "permanent" to permanent,
                            "active" to true,
                            "targetRole" to roleForLog,
                            "branchId" to bid,
                            "callsign" to cs,
                        )
                    ).await()
                }
            }
        }
    }

    /** 보안 감사 로그 1건 추가 (비밀번호·전화번호 원문 절대 금지 — 역할·사유만) */
    private suspend fun writeAuditLog(eventType: String, targetRole: String, detail: String, callsign: String = "", branchId: String = "") {
        val uid = auth.currentUser?.uid ?: return
        runCatching {
            val data = hashMapOf<String, Any>(
                "createdAt" to System.currentTimeMillis(),
                "uid" to uid,
                "eventType" to eventType.take(40),
                "targetRole" to targetRole.ifEmpty { "unknown" }.take(30),
                "detail" to detail.take(300),
                "masterRead" to false,
            )
            val cs = callsign.trim().take(40)
            val bid = branchId.trim().take(60)
            if (cs.isNotEmpty()) data["callsign"] = cs
            if (bid.isNotEmpty()) data["branchId"] = bid
            col("security_audit_logs").document().set(data).await()
        }
    }

    /** 점검 모드 차단 / 차단 상태 접근 시도 기록 (화면에서 호출) */
    suspend fun logSecurityEvent(eventType: String, targetRole: String, detail: String) {
        writeAuditLog(eventType, targetRole, detail)
    }

    // -------- system_config/security_policy --------

    private fun securityPolicyRef() = col("system_config").document("security_policy")

    suspend fun getSecurityPolicy(): SecurityPolicy? =
        SecurityPolicy.fromDoc(securityPolicyRef().get().await())

    /** 마스터 전용 잠금 모드·마지막 읽음 시각 실시간 구독 */
    fun observeSecurityPolicy(): Flow<SecurityPolicy?> = callbackFlow {
        val registration = securityPolicyRef().addSnapshotListener { snap, _ ->
            val policy = runCatching { snap?.let { SecurityPolicy.fromDoc(it) } }.getOrNull()
            trySend(policy)
        }
        awaitClose { registration.remove() }
    }

    /** 마스터 전용 잠금 모드 켜기/끄기 (system_config/security_policy) */
    suspend fun setMaintenanceMode(enabled: Boolean): Result<Unit> = runCatching {
        val prev = runCatching { getSecurityPolicy() }.getOrNull()
        securityPolicyRef().set(
            hashMapOf(
                "maintenanceMode" to enabled,
                "economyMode" to (prev?.economyMode ?: true),
                "lastReadAt" to (prev?.lastReadAt ?: 0L),
                "updatedAt" to System.currentTimeMillis(),
            )
        ).await()
        runCatching {
            writeAuditLog(
                eventType = "maintenance_mode",
                targetRole = "master",
                detail = if (enabled) "마스터 전용 잠금 모드 켬" else "마스터 전용 잠금 모드 끔",
            )
        }
    }

    /** v1.2.9: 실시간 조회 절약 모드 켜기/끄기 — 모든 마스터/본부 기기에 실시간 반영(observeSecurityPolicy) */
    suspend fun setEconomyMode(enabled: Boolean): Result<Unit> = runCatching {
        val prev = runCatching { getSecurityPolicy() }.getOrNull()
        securityPolicyRef().set(
            hashMapOf(
                "maintenanceMode" to (prev?.maintenanceMode ?: false),
                "economyMode" to enabled,
                "lastReadAt" to (prev?.lastReadAt ?: 0L),
                "updatedAt" to System.currentTimeMillis(),
            )
        ).await()
        runCatching {
            writeAuditLog(
                eventType = "economy_mode",
                targetRole = "master",
                detail = if (enabled) "실시간 조회 절약 모드 켬 — 접힌 소팀 실시간 구독 안 함(펼칠 때만 구독)" else "실시간 조회 절약 모드 끔 — 전체 소팀 실시간 구독",
            )
        }
    }

    /** 마스터가 보안 알림을 모두 확인 처리 (lastReadAt = 지금) */
    suspend fun markSecurityLogsRead(): Result<Unit> = runCatching {
        val prev = runCatching { getSecurityPolicy() }.getOrNull()
        securityPolicyRef().set(
            hashMapOf(
                "maintenanceMode" to (prev?.maintenanceMode ?: false),
                "economyMode" to (prev?.economyMode ?: true),
                "lastReadAt" to System.currentTimeMillis(),
                "updatedAt" to System.currentTimeMillis(),
            )
        ).await()
    }

    // -------- security_audit_logs (마스터 전용 조회) --------

    suspend fun listSecurityAuditLogs(limit: Int = 50): List<SecurityAuditLog> {
        val logs = col("security_audit_logs").orderBy("createdAt", Query.Direction.DESCENDING).limit(limit.toLong()).get().await()
            .documents.mapNotNull { SecurityAuditLog.fromDoc(it) }
        // v1.2.27: 감사 로그에도 '남원BP소팀 · 595호 [남원]' 표시 (기존 기록은 vehicles.linkedUid 보조 매칭)
        if (logs.none { it.targetRole == "vehicle" }) return logs
        val lookupSession = Session(uid = "", role = Role.MASTER, name = "", phone = "")
        val vehicles = loadSecurityVehicles(lookupSession)
        val branchNames = loadSecurityBranchNames(lookupSession)
        return logs.map { decorateSecurityLog(it, vehicles, branchNames) }
    }

    /** 마스터 화면 실시간 보안 알림 구독 (최신 20건) */
    fun observeSecurityAuditLogs(limit: Int = 20): Flow<List<SecurityAuditLog>> = callbackFlow {
        val registration = col("security_audit_logs")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(limit.toLong())
            .addSnapshotListener { snap, _ ->
                val logs = runCatching {
                    snap?.documents?.mapNotNull { SecurityAuditLog.fromDoc(it) } ?: emptyList()
                }.getOrDefault(emptyList())
                trySend(logs)
            }
        awaitClose { registration.remove() }
    }

    // -------- security_blocks (역할별 해제 권한 분리) --------

    /**
     * 차단 목록 조회.
     * - 마스터·본부: 전체
     * - 지사팀장: 자기 지사(branchId) 차량 차단만 (규칙의 list 조건과 같은 where 필터)
     */
    suspend fun listSecurityBlocks(session: Session): List<SecurityBlock> {
        val query = when (session.role) {
            Role.MASTER, Role.HQ -> col("security_blocks")
            Role.BRANCH_MANAGER -> col("security_blocks").whereEqualTo("branchId", session.branchId ?: "")
            else -> return emptyList()
        }
        val blocks = query.get().await().documents.mapNotNull { SecurityBlock.fromDoc(it) }
            .sortedByDescending { it.blockedAt }
        // v1.2.27: 차량 차단은 '남원BP소팀 · 595호 [남원]'처럼 누구인지 보이게 표시
        if (blocks.none { it.targetRole == "vehicle" }) return blocks
        val vehicles = loadSecurityVehicles(session)
        val branchNames = loadSecurityBranchNames(session)
        return blocks.map { decorateSecurityBlock(it, vehicles, branchNames) }
    }

    /** v1.2.27: 보안 기록 대상 차량 표시 보강용 차량 목록 (권한 범위: 마스터·본부=전체, 소팀장=본인 지사) */
    private suspend fun loadSecurityVehicles(session: Session): List<Vehicle> = runCatching {
        when (session.role) {
            Role.MASTER, Role.HQ -> col("vehicles").get().await().documents.mapNotNull { Vehicle.fromDoc(it) }
            Role.BRANCH_MANAGER -> col("vehicles").whereEqualTo("branchId", session.branchId ?: "").get().await()
                .documents.mapNotNull { Vehicle.fromDoc(it) }
            else -> emptyList()
        }
    }.getOrDefault(emptyList())

    private suspend fun loadSecurityBranchNames(session: Session): Map<String, String> = runCatching {
        val list: List<Branch> = when (session.role) {
            Role.MASTER, Role.HQ -> col("branches").get().await().documents.mapNotNull { Branch.fromDoc(it) }
            Role.BRANCH_MANAGER -> listOfNotNull(getBranch(session.branchId ?: ""))
            else -> emptyList()
        }
        list.associate { it.id to it.displayTeamName }
    }.getOrDefault(emptyMap())

    private fun decorateSecurityBlock(b: SecurityBlock, vehicles: List<Vehicle>, branchNames: Map<String, String>): SecurityBlock {
        if (b.targetRole != "vehicle") return b
        val stored = b.callsign.trim()
        val vByUid = vehicles.firstOrNull { !it.linkedUid.isNullOrBlank() && it.linkedUid == b.uid }
        val v = vByUid ?: if (stored.isNotEmpty()) {
            vehicles.firstOrNull { callSignsMatch(it.callsign, stored) && (b.branchId.isBlank() || it.branchId == b.branchId) }
        } else null
        val cs = stored.ifEmpty { v?.callsign ?: "" }
        val bid = b.branchId.ifBlank { v?.branchId ?: "" }
        return b.copy(callsign = cs, area = v?.area ?: "", branchName = branchNames[bid] ?: "")
    }

    private fun decorateSecurityLog(l: SecurityAuditLog, vehicles: List<Vehicle>, branchNames: Map<String, String>): SecurityAuditLog {
        if (l.targetRole != "vehicle") return l
        val stored = l.callsign.trim()
        val vByUid = vehicles.firstOrNull { !it.linkedUid.isNullOrBlank() && it.linkedUid == l.uid }
        val v = vByUid ?: if (stored.isNotEmpty()) {
            vehicles.firstOrNull { callSignsMatch(it.callsign, stored) && (l.branchId.isBlank() || it.branchId == l.branchId) }
        } else null
        val cs = stored.ifEmpty { v?.callsign ?: "" }
        val bid = l.branchId.ifBlank { v?.branchId ?: "" }
        return l.copy(callsign = cs, branchId = bid, area = v?.area ?: "", branchName = branchNames[bid] ?: "")
    }

    /**
     * 자동 잠금 해제 (active=false, unlockedAt, unlockedByRole 기록).
     * - 마스터: 모든 차단 해제 가능 (master/unknown 포함)
     * - 본부: hq/branch_manager/vehicle 차단 해제 가능
     * - 지사팀장: 자기 지사 vehicle 차단 해제 가능
     */
    suspend fun unlockSecurityBlock(block: SecurityBlock, session: Session): Result<Unit> = runCatching {
        val allowed = when (session.role) {
            Role.MASTER -> true
            Role.HQ -> block.targetRole in listOf("hq", "branch_manager", "vehicle")
            Role.BRANCH_MANAGER -> block.targetRole == "vehicle" && block.branchId.isNotEmpty() && block.branchId == session.branchId
            else -> false
        }
        if (!allowed) error("이 차단은 해제할 권한이 없습니다. 마스터에게 요청하세요.")
        col("security_blocks").document(block.uid).update(
            mapOf<String, Any>(
                "active" to false,
                "unlockedAt" to System.currentTimeMillis(),
                "unlockedByRole" to session.role.wire,
            )
        ).await()
        // 해제 이력은 마스터가 볼 수 있게 감사 로그에 남깁니다(대상 UID 앞 8자만).
        writeAuditLog(
            eventType = "unlocked_by_admin",
            targetRole = block.targetRole,
            detail = "${session.role.label}(${session.name})가 자동 잠금 해제 · 대상 UID ${block.uid.take(8)}… · 사유 ${block.reason}",
        )
    }
    // ======================= v1.2.9: 마스터 원터치 DB 최적화·정리 · 절약 진단 리포트 =======================
    //  절대 삭제 금지: vehicles · branches · submissions · monthly_inspections · daily_schedules · system_config 등
    //  운영/점검 원본은 건드리지 않습니다. 30일 지난 vehicle_login_logs · push_receipts 만 정리합니다.

    private suspend fun countAgg(name: String, vararg equalsFilters: Pair<String, Any>): Long {
        var q: Query = col(name)
        for ((f, v) in equalsFilters) q = q.whereEqualTo(f, v)
        return q.count().get(AggregateSource.SERVER).await().count
    }

    private suspend fun cleanupCollectionOlderThan(name: String, field: String, cutoff: Any, maxBatches: Int = 25, batchSize: Int = 400): Int {
        var deleted = 0
        for (i in 0 until maxBatches) {
            val snap = col(name).whereLessThan(field, cutoff).limit(batchSize.toLong()).get().await()
            if (snap.isEmpty) break
            val batch = db.batch()
            snap.documents.forEach { batch.delete(it.reference) }
            batch.commit().await()
            deleted += snap.size()
            if (snap.size() < batchSize) break
        }
        return deleted
    }

    /** v1.2.9: DB 상태 점검 리포트 — 등록 차량·소팀·총 로그·오늘 추정 쓰기/읽기 비중(무료 Spark 한도 기준) */
    suspend fun getDbHealthReport(): DbHealthReport {
        val date = TimeUtils.today()
        val dayStart = TimeUtils.kstDayStartMs(date)
        val branches = runCatching { listBranches() }.getOrDefault(emptyList())
        val vehicleDocs = runCatching { col("vehicles").get().await().documents.mapNotNull { Vehicle.fromDoc(it) } }.getOrDefault(emptyList())
        val hqTotal = runCatching { countAgg("hq_admins") }.getOrDefault(0L)
        val loginLogsTotal = runCatching { countAgg("vehicle_login_logs") }.getOrDefault(0L)
        val receiptsTotal = runCatching { countAgg("push_receipts") }.getOrDefault(0L)

        val activeBranchIds = branches.filter { it.active }.map { it.id }.toSet()
        val activeVehicles = vehicleDocs.filter { it.active }
        val activeVehicleIds = activeVehicles.map { it.id }.toSet()
        val orphanVehicles = activeVehicles.count { it.branchId !in activeBranchIds }

        val todayReceipts = runCatching { countAgg("push_receipts", "date" to date) }.getOrDefault(0L)
        val todaySubs = runCatching { countAgg("submissions", "date" to date) }.getOrDefault(0L)
        val todaySchedules = runCatching { countAgg("daily_schedules", "date" to date) }.getOrDefault(0L)
        val todayNews = runCatching { countAgg("news_views", "date" to date) }.getOrDefault(0L)
        val todayLogins = runCatching { col("vehicle_login_logs").whereGreaterThanOrEqualTo("atMs", dayStart).count().get(AggregateSource.SERVER).await().count }.getOrDefault(0L)
        val todayInspections = runCatching { col("monthly_inspections").whereGreaterThanOrEqualTo("createdAtMs", dayStart).count().get(AggregateSource.SERVER).await().count }.getOrDefault(0L)

        // 오늘 고아 수신 기록·중복 문서 점검(오늘 문서만 소량 조회)
        val todayReceiptDocs = runCatching {
            col("push_receipts").whereEqualTo("date", date).get().await().documents.mapNotNull { PushReceipt.fromDoc(it) }
        }.getOrDefault(emptyList())
        val todaySubDocs = runCatching {
            col("submissions").whereEqualTo("date", date).get().await().documents.mapNotNull { CheckSubmission.fromDoc(it) }
        }.getOrDefault(emptyList())
        val orphanTodayReceipts = todayReceiptDocs.count { it.vehicleId !in activeVehicleIds }
        val duplicateTodaySubs = todaySubDocs.groupBy { "${it.branchId}|${it.vehicleId}|${it.scheduledTime}" }.count { it.value.size > 1 }
        var expiredBlocks = 0
        runCatching {
            val blocks = listSecurityBlocks(Session(uid = "", role = Role.MASTER, name = "", phone = ""))
            expiredBlocks = blocks.count { it.active && it.isExpired }
        }

        val todayWrites = todayReceipts + todaySubs + todaySchedules + todayNews + todayLogins + todayInspections
        val perOpenReads = activeVehicles.size + branches.size + (todayReceipts + todaySubs + todaySchedules + todayNews).toInt()
        val adminDevices = (1 + hqTotal).toInt()
        val estReads = perOpenReads * 3L + todayWrites * adminDevices
        val readsPct = (estReads.toDouble() / 50000.0 * 1000.0).coerceAtMost(1000.0).let { Math.round(it) / 10.0 }
        val writesPct = (todayWrites.toDouble() / 20000.0 * 1000.0).coerceAtMost(1000.0).let { Math.round(it) / 10.0 }
        val worst = maxOf(readsPct, writesPct)
        val (level, label) = when {
            worst < 30.0 -> "green" to "무료 한도 여유 🟢"
            worst < 60.0 -> "amber" to "무료 한도 주의 🟡"
            else -> "red" to "무료 한도 임박 🔴"
        }
        return DbHealthReport(
            date = date, branchesActive = activeBranchIds.size, branchesTotal = branches.size,
            vehiclesActive = activeVehicles.size, vehiclesTotal = vehicleDocs.size, orphanVehicles = orphanVehicles,
            loginLogsTotal = loginLogsTotal, receiptsTotal = receiptsTotal, logsTotal = loginLogsTotal + receiptsTotal,
            expiredBlocks = expiredBlocks, orphanTodayReceipts = orphanTodayReceipts, duplicateTodaySubs = duplicateTodaySubs,
            todayWrites = todayWrites, estReads = estReads, readsPct = readsPct, writesPct = writesPct,
            perOpenReads = perOpenReads, adminDevices = adminDevices, statusLevel = level, statusLabel = label,
        )
    }

    /** v1.2.9: 원터치 ⚡ 지금 DB 최적화·정리 — 30일 지난 로그인 기록·푸시 수신 기록만 안전 삭제 */
    suspend fun optimizeDatabase(): Result<DbCleanupResult> = runCatching {
        val now = System.currentTimeMillis()
        val cutoffMs = now - 30L * 24 * 3600 * 1000
        val cutoffDate = TimeUtils.kstDateOfMs(cutoffMs)
        val deletedLoginLogs = cleanupCollectionOlderThan("vehicle_login_logs", "atMs", cutoffMs)
        val deletedPushReceipts = cleanupCollectionOlderThan("push_receipts", "date", cutoffDate)
        val report = getDbHealthReport()
        runCatching {
            writeAuditLog(
                eventType = "db_cleanup", targetRole = "master",
                detail = "DB 최적화 정리 · 로그인 기록 ${deletedLoginLogs}건 · 푸시 수신 기록 ${deletedPushReceipts}건 삭제 ($cutoffDate 이전 · 30일 초과분만)",
            )
        }
        DbCleanupResult(deletedLoginLogs, deletedPushReceipts, cutoffDate, report)
    }

    // ======================= v1.2.0: 정기점검 (monthly_inspections/{branchId}_{type}_{YYYY-MM}_{vehicleId}_{createdAtMs}) =======================

    private fun inspectionDocId(branchId: String, type: String, month: String, vehicleId: String, ts: Long) =
        "${branchId}_${type}_${month}_${vehicleId}_$ts"

    /** 내 차량의 정기점검 기록 (최신순 · type null 이면 3종 전체) */
    suspend fun listVehicleInspections(branchId: String, vehicleId: String, type: String? = null): List<MonthlyInspection> = QueryCache.getOrLoad("insp:vehicle:$branchId:$vehicleId:${type ?: "all"}") {
        runCatching {
            var q = col("monthly_inspections").whereEqualTo("branchId", branchId).whereEqualTo("vehicleId", vehicleId)
            if (type != null) q = q.whereEqualTo("type", type)
            q.get().await().documents.mapNotNull { MonthlyInspection.fromDoc(it) }.sortedByDescending { it.createdAtMs }
        }.getOrDefault(emptyList())
    }

    suspend fun listInspectionsByMonth(month: String, type: String, onlyBranchId: String? = null): List<MonthlyInspection> = QueryCache.getOrLoad("insp:month:$month:$type:${onlyBranchId ?: "all"}") {
        runCatching {
            var q = col("monthly_inspections").whereEqualTo("month", month).whereEqualTo("type", type)
            if (onlyBranchId != null) q = q.whereEqualTo("branchId", onlyBranchId)
            q.get().await().documents.mapNotNull { MonthlyInspection.fromDoc(it) }.sortedBy { it.createdAtMs }
        }.getOrDefault(emptyList())
    }

    suspend fun listInspectionsByQuarter(quarter: String, type: String, onlyBranchId: String? = null): List<MonthlyInspection> = QueryCache.getOrLoad("insp:quarter:$quarter:$type:${onlyBranchId ?: "all"}") {
        runCatching {
            var q = col("monthly_inspections").whereEqualTo("quarter", quarter).whereEqualTo("type", type)
            if (onlyBranchId != null) q = q.whereEqualTo("branchId", onlyBranchId)
            q.get().await().documents.mapNotNull { MonthlyInspection.fromDoc(it) }.sortedBy { it.createdAtMs }
        }.getOrDefault(emptyList())
    }

    /** 현황 탭용: 이번 달(사다리·블랙박스) + 이번 분기(소화기) 정기점검 통합 조회 — v1.2.36 탭 순서 사다리 → 블랙박스 → 소화기 */
    suspend fun listInspectionsForOverview(onlyBranchId: String? = null): List<MonthlyInspection> {
        val now = InspectionPeriod.kstNow()
        val month = InspectionPeriod.monthKey(now)
        val quarter = InspectionPeriod.quarterKey(now)
        return QueryCache.getOrLoad("insp:overview:${onlyBranchId ?: "all"}:${InspectionPeriod.kstDateStr(now)}") {
            listInspectionsByMonth(month, "ladder", onlyBranchId) +
                listInspectionsByMonth(month, "blackbox", onlyBranchId) +
                listInspectionsByQuarter(quarter, "extinguisher", onlyBranchId)
        }
    }

    /** v1.2.26: 내 차량 정기점검 실시간 구독 — 관리자·차량 삭제/제출/수정 즉시 반영 (최신순) */
    fun observeVehicleInspections(branchId: String, vehicleId: String): Flow<List<MonthlyInspection>> = callbackFlow {
        val registration = col("monthly_inspections")
            .whereEqualTo("branchId", branchId).whereEqualTo("vehicleId", vehicleId)
            .addSnapshotListener { snap, _ ->
                val list = runCatching {
                    snap?.documents?.mapNotNull { MonthlyInspection.fromDoc(it) } ?: emptyList()
                }.getOrDefault(emptyList()).sortedByDescending { it.createdAtMs }
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    /** v1.2.26: 월·종류 정기점검 실시간 구독 (관리자 점검 탭 · 삭제 즉시 목록·집계 갱신) */
    fun observeInspectionsByMonth(month: String, type: String, onlyBranchId: String? = null): Flow<List<MonthlyInspection>> = callbackFlow {
        var q = col("monthly_inspections").whereEqualTo("month", month).whereEqualTo("type", type)
        if (onlyBranchId != null) q = q.whereEqualTo("branchId", onlyBranchId)
        val registration = q.addSnapshotListener { snap, _ ->
            val list = runCatching {
                snap?.documents?.mapNotNull { MonthlyInspection.fromDoc(it) } ?: emptyList()
            }.getOrDefault(emptyList()).sortedBy { it.createdAtMs }
            trySend(list)
        }
        awaitClose { registration.remove() }
    }

    /** v1.2.26: 분기·종류 정기점검 실시간 구독 (소화기) */
    fun observeInspectionsByQuarter(quarter: String, type: String, onlyBranchId: String? = null): Flow<List<MonthlyInspection>> = callbackFlow {
        var q = col("monthly_inspections").whereEqualTo("quarter", quarter).whereEqualTo("type", type)
        if (onlyBranchId != null) q = q.whereEqualTo("branchId", onlyBranchId)
        val registration = q.addSnapshotListener { snap, _ ->
            val list = runCatching {
                snap?.documents?.mapNotNull { MonthlyInspection.fromDoc(it) } ?: emptyList()
            }.getOrDefault(emptyList()).sortedBy { it.createdAtMs }
            trySend(list)
        }
        awaitClose { registration.remove() }
    }

    /** v1.2.26: 현황 탭용 정기점검 3종 실시간 통합 구독 — 관리자·차량 삭제/제출 즉시 상태 배지·집계 갱신 */
    fun observeInspectionsForOverview(onlyBranchId: String? = null): Flow<List<MonthlyInspection>> = callbackFlow {
        val now = InspectionPeriod.kstNow()
        val month = InspectionPeriod.monthKey(now)
        val quarter = InspectionPeriod.quarterKey(now)
        val parts = arrayOf<List<MonthlyInspection>>(emptyList(), emptyList(), emptyList())
        val send: (List<MonthlyInspection>) -> Unit = { trySend(it) }
        fun buildQuery(field: String, value: String, type: String): Query {
            var q = col("monthly_inspections").whereEqualTo(field, value).whereEqualTo("type", type)
            if (onlyBranchId != null) q = q.whereEqualTo("branchId", onlyBranchId)
            return q
        }
        fun listen(index: Int, q: Query) = q.addSnapshotListener { snap, _ ->
            parts[index] = runCatching {
                snap?.documents?.mapNotNull { MonthlyInspection.fromDoc(it) } ?: emptyList()
            }.getOrDefault(emptyList())
            send(parts[0] + parts[1] + parts[2])
        }
        val r1 = listen(0, buildQuery("month", month, "blackbox"))
        val r2 = listen(1, buildQuery("month", month, "ladder"))
        val r3 = listen(2, buildQuery("quarter", quarter, "extinguisher"))
        awaitClose { r1.remove(); r2.remove(); r3.remove() }
    }

    /** v1.2.26: 정기점검 기록 삭제 — 권한은 Firestore 규칙이 강제(차량=본인 문서만 · 소팀장=본인 지사 · 본부/마스터=전체) */
    suspend fun deleteInspection(session: Session?, insp: MonthlyInspection): Result<Unit> = runCatching {
        if (session != null && session.role == Role.VEHICLE) {
            val bid = session.branchId ?: error("지사 정보가 없습니다.")
            val vid = session.vehicleId ?: error("차량 정보가 없습니다.")
            if (insp.branchId != bid || insp.vehicleId != vid) error("본인 차량의 점검 기록만 삭제할 수 있습니다.")
        }
        col("monthly_inspections").document(insp.id).delete().await()
        QueryCache.clear() // v1.2.36: 삭제 후 조회 캐시 즉시 무효화
    }

    private fun validateInspectionItems(schema: InspectionTypeDef, itemsIn: Map<String, String>): Map<String, String> {
        val clean = linkedMapOf<String, String>()
        schema.items.forEach { it ->
            val v = (itemsIn[it.key] ?: "").trim().take(120)
            if (v.isEmpty()) error("'${it.label}' 항목에 답해 주세요.")
            if (it.kind == "choice" && v !in it.options) error("'${it.label}' 항목 값이 올바르지 않습니다.")
            clean[it.key] = v
        }
        return clean
    }

    private fun validateInspectionPhotos(photos: List<String>): List<String> {
        val clean = photos.filter { it.isNotBlank() }
        if (clean.isEmpty()) error("사진을 최소 1장 이상 첨부해 주세요")
        if (clean.size > MAX_INSPECTION_PHOTOS) error("사진은 최대 ${MAX_INSPECTION_PHOTOS}장까지 첨부할 수 있습니다.")
        clean.forEach { if (it.length > MAX_INSPECTION_PHOTO_BASE64_CHARS) error("사진 용량이 너무 큽니다. 다시 촬영하거나 더 작은 사진을 선택하세요.") }
        return clean
    }

    /** 차량이 정기점검 제출 (블랙박스·사다리 월 1회 · 소화기 분기 1회 · 사진 필수 최소 1장 최대 2장) */
    suspend fun submitInspection(
        session: Session,
        type: String,
        date: String,
        callsign: String,
        area: String,
        branchName: String,
        itemsIn: Map<String, String>,
        notes: String,
        photos: List<String>,
    ): Result<MonthlyInspection> = runCatching {
        if (session.role != Role.VEHICLE) error("차량 계정만 정기점검을 제출할 수 있습니다.")
        val branchId = session.branchId ?: error("지사 정보가 없습니다.")
        val vehicleId = session.vehicleId ?: error("차량 정보가 없습니다.")
        val schema = INSPECTION_TYPES.firstOrNull { it.key == type } ?: error("점검 종류가 올바르지 않습니다.")
        if (!TimeUtils.isValidDate(date)) error("날짜 형식이 올바르지 않습니다.")
        val month = date.take(7)
        val q = (date.substring(5, 7).toInt() - 1) / 3 + 1
        val quarter = "${date.take(4)}-Q$q"
        val clean = validateInspectionItems(schema, itemsIn)
        val cleanPhotos = validateInspectionPhotos(photos)
        val now = System.currentTimeMillis()
        val docId = inspectionDocId(branchId, type, month, vehicleId, now)
        val hasIssue = schema.items.any { (clean[it.key] ?: "") in INSPECTION_BAD_VALUES }
        val callSignValue = callsign.trim().take(40).ifBlank { session.name }
        val areaValue = area.trim().take(30)
        val branchNamValue = branchName.trim().take(60)
        val notesValue = notes.trim().take(1000)
        val data = hashMapOf<String, Any?>(
            "type" to type, "branchId" to branchId, "branchName" to branchNamValue,
            "vehicleId" to vehicleId, "callsign" to callSignValue, "area" to areaValue,
            "month" to month, "quarter" to quarter, "date" to date, "createdAtMs" to now,
            "blackboxType" to (clean["type"] ?: ""), "items" to clean, "versionDate" to (clean["version"] ?: ""),
            "notes" to notesValue, "hasIssue" to hasIssue, "photos" to cleanPhotos,
            "inspectorName" to callSignValue,
        )
        col("monthly_inspections").document(docId).set(data).await()
        QueryCache.clear() // v1.2.36: 쓰기 후 조회 캐시 즉시 무효화
        MonthlyInspection(
            id = docId, type = type, branchId = branchId, branchName = branchNamValue, vehicleId = vehicleId,
            callsign = callSignValue, area = areaValue, month = month, quarter = quarter, date = date,
            createdAtMs = now, blackboxType = clean["type"] ?: "", items = clean, versionDate = clean["version"] ?: "",
            notes = notesValue, hasIssue = hasIssue, photos = cleanPhotos, inspectorName = callSignValue,
        )
    }

    /** 제출기록 상세 → [내용 수정]: 차량 본인 문서의 항목·기타·사진만 다시 저장 (type·기간·작성시각 유지) */
    suspend fun updateInspection(
        session: Session,
        existing: MonthlyInspection,
        itemsIn: Map<String, String>,
        notes: String,
        photos: List<String>,
    ): Result<MonthlyInspection> = runCatching {
        if (session.role != Role.VEHICLE) error("차량 계정만 정기점검을 수정할 수 있습니다.")
        val schema = existing.schema
        val clean = validateInspectionItems(schema, itemsIn)
        val cleanPhotos = validateInspectionPhotos(photos)
        val notesValue = notes.trim().take(1000)
        val hasIssue = schema.items.any { (clean[it.key] ?: "") in INSPECTION_BAD_VALUES }
        val data = hashMapOf<String, Any?>(
            "type" to existing.type, "branchId" to existing.branchId, "branchName" to existing.branchName,
            "vehicleId" to existing.vehicleId, "callsign" to existing.callsign, "area" to existing.area,
            "month" to existing.month, "quarter" to existing.quarter, "date" to existing.date,
            "createdAtMs" to existing.createdAtMs,
            "blackboxType" to (clean["type"] ?: ""), "items" to clean, "versionDate" to (clean["version"] ?: ""),
            "notes" to notesValue, "hasIssue" to hasIssue, "photos" to cleanPhotos,
            "inspectorName" to existing.inspectorName,
        )
        col("monthly_inspections").document(existing.id).set(data).await()
        QueryCache.clear() // v1.2.36: 쓰기 후 조회 캐시 즉시 무효화
        existing.copy(
            items = clean, blackboxType = clean["type"] ?: "", versionDate = clean["version"] ?: "",
            notes = notesValue, hasIssue = hasIssue, photos = cleanPhotos,
        )
    }


    /* ---------------- v1.2.36: 정기점검 관리자 답변(피드백) ---------------- */
    /**
     * 관리자 답변 작성·수정 — 소팀장(본인 지사)·본부·마스터만 가능(규칙이 서버에서도 adminReply* 3개 필드만 허용).
     * 차량 화면은 이미 열려 있는 observeVehicleInspections 실시간 구독으로 새로고침 없이 즉시 반영됩니다.
     */
    suspend fun saveInspectionReply(session: Session, insp: MonthlyInspection, replyText: String, roleLabel: String = ""): Result<Unit> = runCatching {
        if (session.role == Role.VEHICLE) error("관리자만 점검 답변을 작성할 수 있습니다.")
        if (session.role == Role.BRANCH_MANAGER && !session.branchId.isNullOrBlank() && insp.branchId != session.branchId) {
            error("자기 지사 점검 기록에만 답변할 수 있습니다.")
        }
        val text = replyText.trim()
        if (text.isEmpty()) error("답변 내용을 입력하세요.")
        if (text.length > 1000) error("답변은 1000자 이하로 입력하세요.")
        val role = roleLabel.ifBlank {
            when (session.role) {
                Role.MASTER -> "마스터"
                Role.HQ -> "본부 관리자"
                else -> "소팀장"
            }
        }
        val by = listOf(role, session.name).filter { it.isNotBlank() }.joinToString(" ").trim().take(60)
        col("monthly_inspections").document(insp.id).update(
            mapOf(
                "adminReply" to text,
                "adminReplyBy" to by,
                "adminReplyAtMs" to System.currentTimeMillis(),
            )
        ).await()
        QueryCache.clear()
    }

    /** 관리자 답변 삭제 — 3개 필드를 빈 값으로 초기화(규칙: adminReply* 필드만 update) */
    suspend fun deleteInspectionReply(session: Session, insp: MonthlyInspection): Result<Unit> = runCatching {
        if (session.role == Role.VEHICLE) error("관리자만 점검 답변을 삭제할 수 있습니다.")
        if (session.role == Role.BRANCH_MANAGER && !session.branchId.isNullOrBlank() && insp.branchId != session.branchId) {
            error("자기 지사 점검 기록의 답변만 삭제할 수 있습니다.")
        }
        col("monthly_inspections").document(insp.id).update(
            mapOf("adminReply" to "", "adminReplyBy" to "", "adminReplyAtMs" to 0L)
        ).await()
        QueryCache.clear()
    }

}
