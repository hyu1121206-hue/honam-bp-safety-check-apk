package com.namwon.safetycheck

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.google.firebase.FirebaseApp
import com.namwon.safetycheck.data.AppReleaseInfo
import com.namwon.safetycheck.data.JoinMessages
import com.namwon.safetycheck.data.Role
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.Session
import com.namwon.safetycheck.data.TimeUtils
import com.namwon.safetycheck.service.BadgeHelper
import com.namwon.safetycheck.service.NotificationHelper
import com.namwon.safetycheck.service.PushReceiptWriter
import com.namwon.safetycheck.ui.AppUpdateDialog
import com.namwon.safetycheck.ui.BranchManagerScreen
import com.namwon.safetycheck.ui.HqDashboardScreen
import com.namwon.safetycheck.ui.LoadingBox
import com.namwon.safetycheck.ui.LoginScreen
import com.namwon.safetycheck.ui.MaintenanceScreen
import com.namwon.safetycheck.ui.MasterDashboardScreen
import com.namwon.safetycheck.ui.VehicleChecklistScreen
import com.namwon.safetycheck.ui.theme.SafetyCheckTheme
import kotlinx.coroutines.launch

/**
 * 호남안전ON 메인 액티비티.
 *
 * - 앱 시작: FCM 채널 생성, 알림 권한(POST_NOTIFICATIONS) 요청, 세션 복원 후 역할별 화면 라우팅
 *   · MASTER → MasterDashboardScreen (승인 대기 배너·본부 3명·지사/소팀장·발송 로그·미리보기)
 *   · HQ → HqDashboardScreen (전체 현황·일별 결과·CSV·체크리스트)
 *   · BRANCH_MANAGER → BranchManagerScreen (승인 전엔 실시간 대기 화면 → 승인 즉시 설정 화면)
 *   · VEHICLE → VehicleChecklistScreen (오늘의 안전 문구·이중 확인·날씨/사진·BP근무자)
 *
 * - 딥링크/알림 처리:
 *   · honambpsafety://join?tab=vehicle → 차량 가입/입장 탭으로 이동 (입력칸 빈칸 · 직접 입력)
 *   · honambpsafety://join-admin?tab=admin → 관리자 로그인 탭으로 이동 (입력칸 빈칸 · 직접 입력)
 *   · FCM 알림 탭(extras type=daily_check) → 차량 화면을 오늘 체크리스트로 새로고침
 */
class MainActivity : ComponentActivity() {

    data class CheckAlert(val date: String?, val time: String?)

    private val checkAlertState = mutableStateOf<CheckAlert?>(null)

    /** v1.2.25: 중대재해 알림 푸시 클릭 → [중대재해] 탭으로 바로 열기 (차량·소팀장·본부·마스터 공통) */
    private val disasterOpenState = mutableStateOf(false)

    /** 초대 링크로 열 때 이동할 가입 탭: "vehicle" | "admin" (자동 채움 없음) */
    private val inviteTabState = mutableStateOf<String?>(null)

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* 거부해도 앱 사용은 가능 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // v1.2.23: 상단 헤더(딥 네이비 #092049) 위에서 상태바 시계·배터리·와이파이 아이콘이 흰색으로 보이도록
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false
        FirebaseApp.initializeApp(this)
        NotificationHelper.createChannel(this)
        requestNotificationPermission()
        handleIntent(intent)

        setContent {
            SafetyCheckTheme {
                val repo = remember { SafetyRepository(applicationContext) }
                val scope = rememberCoroutineScope()
                var session by remember { mutableStateOf<Session?>(null) }
                var loading by remember { mutableStateOf(true) }
                // v1.2.4: 차량 강제 로그아웃(관리자가 차량 삭제·비활성) 안내 — 로그인 화면 배너로 표시
                var loginNotice by remember { mutableStateOf<String?>(null) }
                var pendingOpenToday by remember { mutableStateOf(false) }
                // 인앱 업데이트: system_config/app_release 실시간 구독 (로그인 전 익명 세션부터)
                var latestRelease by remember { mutableStateOf<AppReleaseInfo?>(null) }
                var dismissedReleaseCode by remember { mutableStateOf(0) }
                // 마스터 전용 잠금 모드(maintenanceMode) 실시간 상태
                var maintenanceOn by remember { mutableStateOf(false) }

                val checkAlert = checkAlertState.value
                val inviteTab = inviteTabState.value
                val disasterOpen = disasterOpenState.value

                // 전역 크래시 캐처(SafetyApp)가 저장해 둔 "이전 오류 보고서" — 있으면 첫 화면에 다이얼로그로 보여 줍니다.
                var lastCrash by remember { mutableStateOf(CrashLog.peek(applicationContext)) }

                LaunchedEffect(Unit) {
                    // 자동 로그인 체크박스가 켜져 있고, 서버 bindings/{uid} 가 유효할 때만 세션을 복원해
                    // 로그인 화면을 건너뜁니다. 체크가 꺼져 있으면 항상 로그인 화면부터 시작합니다.
                    session = if (runCatching { repo.isAutoLoginEnabled() }.getOrDefault(true)) {
                        val restored = repo.restoreSession()
                        // v1.2.20: 세션 복원 중 다른 기기 잠금으로 로그아웃된 경우 로그인 화면 배너로 안내
                        if (restored == null) {
                            runCatching { repo.consumeRestoreNotice() }.getOrNull()?.let { loginNotice = it }
                        }
                        restored
                    } else null
                    loading = false
                }

                LaunchedEffect(Unit) {
                    // 익명 인증이 준비되면 배포 정보(app_release)를 실시간으로 받아옵니다.
                    val uid = runCatching { repo.ensureSignedIn() }.getOrNull()
                    if (uid != null) {
                        runCatching { repo.observeLatestRelease().collect { latestRelease = it } }
                    }
                }
                LaunchedEffect(Unit) {
                    // 마스터 전용 잠금 모드(security_policy)도 실시간 구독
                    val uid = runCatching { repo.ensureSignedIn() }.getOrNull()
                    if (uid != null) {
                        runCatching { repo.observeSecurityPolicy().collect { maintenanceOn = it?.maintenanceMode == true } }
                    }
                }

                LaunchedEffect(session) {
                    val s = session
                    if (s != null) {
                        repo.syncFcmToken(s)
                        // FCM 수신 서비스(SafetyMessagingService)가 수신 기록을 쓸 수 있도록 차량 세션을 캐시
                        if (s.role == Role.VEHICLE) {
                            PushReceiptWriter.cacheVehicleSession(applicationContext, s.branchId, s.vehicleId, s.name)
                        } else {
                            PushReceiptWriter.clearVehicleSession(applicationContext)
                        }
                        if (checkAlertState.value != null && s.role == Role.VEHICLE) pendingOpenToday = true
                    } else {
                        PushReceiptWriter.clearVehicleSession(applicationContext)
                    }
                }
                LaunchedEffect(checkAlert) {
                    if (checkAlert != null && session?.role == Role.VEHICLE) pendingOpenToday = true
                }
                // 알림을 눌러 앱이 열렸을 때(push_receipts 없거나 열람 시각 비어 있으면) 알림 열람 기록
                LaunchedEffect(checkAlert, session) {
                    val s = session
                    val alert = checkAlert
                    if (s != null && s.role == Role.VEHICLE && alert != null) {
                        val d = alert.date?.takeIf { TimeUtils.isValidDate(it) } ?: TimeUtils.today()
                        runCatching {
                            repo.recordPushReceipt(s, d, alert.time, source = "notification_tap", opened = true)
                        }
                    }
                }

                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val current = session
                    when {
                        loading -> LoadingBox()
                        current == null -> LoginScreen(
                            repo = repo,
                            openTab = inviteTab,
                            onTabConsumed = { inviteTabState.value = null },
                            initialNotice = loginNotice,
                            onLoggedIn = { s ->
                                inviteTabState.value = null
                                loginNotice = null
                                session = s
                            },
                        )
                        // 마스터 전용 잠금 모드: 마스터를 제외한 모든 역할은 점검 안내 화면만 표시
                        maintenanceOn && current.role != Role.MASTER -> MaintenanceScreen(
                            session = current,
                            repo = repo,
                            onLogout = {
                                scope.launch {
                                    // v1.2.34: 로그아웃 시 알림 취소 + 미확인 배지 카운트 0 (홈 아이콘 배지 해제)
                                    runCatching { BadgeHelper.clearAll(applicationContext) }
                                    repo.logout()
                                    session = null
                                }
                            },
                        )
                        else -> when (current.role) {
                            Role.MASTER -> MasterDashboardScreen(
                                repo = repo,
                                session = current,
                                onLogout = {
                                    scope.launch {
                                        runCatching { BadgeHelper.clearAll(applicationContext) }
                                        repo.logout()
                                        session = null
                                    }
                                },
                                openDisasterOnStart = disasterOpen,
                                onConsumedDisaster = { disasterOpenState.value = false },
                            )
                            Role.HQ -> HqDashboardScreen(
                                repo = repo,
                                session = current,
                                onLogout = {
                                    scope.launch {
                                        runCatching { BadgeHelper.clearAll(applicationContext) }
                                        repo.logout()
                                        session = null
                                    }
                                },
                                openDisasterOnStart = disasterOpen,
                                onConsumedDisaster = { disasterOpenState.value = false },
                            )
                            Role.BRANCH_MANAGER -> BranchManagerScreen(
                                repo = repo,
                                session = current,
                                onLogout = {
                                    scope.launch {
                                        runCatching { BadgeHelper.clearAll(applicationContext) }
                                        repo.logout()
                                        session = null
                                    }
                                },
                                openDisasterOnStart = disasterOpen,
                                onConsumedDisaster = { disasterOpenState.value = false },
                            )
                            Role.VEHICLE -> VehicleChecklistScreen(
                                repo = repo,
                                session = current,
                                openTodayOnStart = pendingOpenToday,
                                onConsumedDeepLink = {
                                    pendingOpenToday = false
                                    checkAlertState.value = null
                                },
                                onLogout = {
                                    scope.launch {
                                        runCatching { BadgeHelper.clearAll(applicationContext) }
                                        repo.logout()
                                        session = null
                                    }
                                },
                                // v1.2.4: 차량 삭제·비활성 감지 → 즉시 강제 로그아웃 + 로그인 화면에 안내 배너
                                onForceLogout = { msg ->
                                    scope.launch {
                                        runCatching { BadgeHelper.clearAll(applicationContext) }
                                        runCatching { repo.logout() }
                                        loginNotice = msg
                                        session = null
                                    }
                                },
                                // v1.2.25: 중대재해 알림 푸시 클릭 → [중대재해] 탭 직행
                                openDisasterOnStart = disasterOpen,
                                onConsumedDisaster = { disasterOpenState.value = false },
                            )
                        }
                    }

                    // ---- 인앱 업데이트 안내 ----
                    // 현재 BuildConfig.VERSION_CODE < latestVersionCode 이면 자동으로 표시.
                    // forceUpdate 또는 현재 버전 < minRequiredVersionCode 이면 닫기 불가.
                    val release = latestRelease
                    if (release != null &&
                        BuildConfig.VERSION_CODE < release.latestVersionCode &&
                        dismissedReleaseCode != release.latestVersionCode
                    ) {
                        AppUpdateDialog(
                            info = release,
                            currentVersionCode = BuildConfig.VERSION_CODE,
                            currentVersionName = BuildConfig.VERSION_NAME,
                            onDismiss = { dismissedReleaseCode = release.latestVersionCode },
                        )
                    }

                    // ---- 이전 오류 보고서 보기 ----
                    // SafetyApp 의 전역 UncaughtExceptionHandler 가 저장한 마지막 크래시 요약입니다.
                    // (비밀번호·전화번호 같은 개인정보는 저장하지 않습니다)
                    val crash = lastCrash
                    if (crash != null) {
                        AlertDialog(
                            onDismissRequest = {
                                CrashLog.clear(applicationContext)
                                lastCrash = null
                            },
                            title = { Text("이전 오류 보고서 보기", fontWeight = FontWeight.Bold) },
                            text = {
                                Column(Modifier.verticalScroll(rememberScrollState())) {
                                    Text(
                                        "앱이 예기치 않게 종료될 때 남긴 마지막 기록입니다.\n확인을 누르면 삭제됩니다.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        crash.summary,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    CrashLog.clear(applicationContext)
                                    lastCrash = null
                                }) { Text("확인") }
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // v1.2.34: 앱으로 돌아오면 떠 있는 알림 개수 기준으로 미확인 배지 카운트 재동기화(알림이 없으면 0)
        runCatching { BadgeHelper.reconcile(applicationContext) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val data = intent.data
        if (data != null && data.scheme == JoinMessages.DEEP_LINK_SCHEME) {
            // 링크는 해당 가입 탭으로만 이동시킵니다. (소팀명·이름·호출부호·번호 자동 채움 없음)
            inviteTabState.value = when (data.host) {
                JoinMessages.DEEP_LINK_HOST -> "vehicle"
                JoinMessages.DEEP_LINK_ADMIN_HOST -> "admin"
                else -> return
            }
            return
        }
        val extras = intent.extras
        // v1.2.3: 알림 탭 → 차량 '안전체크' 탭 직행 (type=daily_check 또는 go=check extra)
        if (extras != null && (extras.getString("type") == "daily_check" || extras.getString("go") == "check")) {
            checkAlertState.value = CheckAlert(extras.getString("date"), extras.getString("time"))
        }
        // v1.2.25: 중대재해 알림 탭 → '중대재해' 탭 직행 (type=major_disaster 또는 go=disaster extra)
        if (extras != null && (extras.getString("go") == "disaster" || extras.getString("type") == "major_disaster")) {
            disasterOpenState.value = true
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
