package com.namwon.safetycheck

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.namwon.safetycheck.data.AppReleaseInfo
import com.namwon.safetycheck.data.JoinMessages
import com.namwon.safetycheck.data.Role
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.Session
import com.namwon.safetycheck.service.NotificationHelper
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

    /** 초대 링크로 열 때 이동할 가입 탭: "vehicle" | "admin" (자동 채움 없음) */
    private val inviteTabState = mutableStateOf<String?>(null)

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* 거부해도 앱 사용은 가능 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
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
                var pendingOpenToday by remember { mutableStateOf(false) }
                // 인앱 업데이트: system_config/app_release 실시간 구독 (로그인 전 익명 세션부터)
                var latestRelease by remember { mutableStateOf<AppReleaseInfo?>(null) }
                var dismissedReleaseCode by remember { mutableStateOf(0) }
                // 마스터 전용 잠금 모드(maintenanceMode) 실시간 상태
                var maintenanceOn by remember { mutableStateOf(false) }

                val checkAlert = checkAlertState.value
                val inviteTab = inviteTabState.value

                LaunchedEffect(Unit) {
                    session = repo.restoreSession()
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
                        if (checkAlertState.value != null && s.role == Role.VEHICLE) pendingOpenToday = true
                    }
                }
                LaunchedEffect(checkAlert) {
                    if (checkAlert != null && session?.role == Role.VEHICLE) pendingOpenToday = true
                }

                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val current = session
                    when {
                        loading -> LoadingBox()
                        current == null -> LoginScreen(
                            repo = repo,
                            openTab = inviteTab,
                            onTabConsumed = { inviteTabState.value = null },
                            onLoggedIn = { s ->
                                inviteTabState.value = null
                                session = s
                            },
                        )
                        // 마스터 전용 잠금 모드: 마스터를 제외한 모든 역할은 점검 안내 화면만 표시
                        maintenanceOn && current.role != Role.MASTER -> MaintenanceScreen(
                            session = current,
                            repo = repo,
                            onLogout = {
                                scope.launch {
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
                                        repo.logout()
                                        session = null
                                    }
                                },
                            )
                            Role.HQ -> HqDashboardScreen(
                                repo = repo,
                                session = current,
                                onLogout = {
                                    scope.launch {
                                        repo.logout()
                                        session = null
                                    }
                                },
                            )
                            Role.BRANCH_MANAGER -> BranchManagerScreen(
                                repo = repo,
                                session = current,
                                onLogout = {
                                    scope.launch {
                                        repo.logout()
                                        session = null
                                    }
                                },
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
                                        repo.logout()
                                        session = null
                                    }
                                },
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
                }
            }
        }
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
        if (extras != null && extras.getString("type") == "daily_check") {
            checkAlertState.value = CheckAlert(extras.getString("date"), extras.getString("time"))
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
