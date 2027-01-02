package com.namwon.safetycheck.ui

import android.widget.Toast
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.provider.Settings
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.namwon.safetycheck.data.CONFIRM_TEXT
import com.namwon.safetycheck.data.CheckSubmission
import com.namwon.safetycheck.data.ChecklistItem
import com.namwon.safetycheck.data.DEFAULT_SAFETY_MESSAGES
import com.namwon.safetycheck.data.DailySchedule
import com.namwon.safetycheck.data.LocalAlarmScheduler
import com.namwon.safetycheck.data.InspectionPeriod
import com.namwon.safetycheck.data.MonthlyInspection
import com.namwon.safetycheck.data.inCurrentPeriod
import com.namwon.safetycheck.data.BLACKBOX_POPUP_NOTICE
import com.namwon.safetycheck.data.pendingMonthlyInspectionTypes
import com.namwon.safetycheck.data.inspectionStatusOf
import com.namwon.safetycheck.data.inspectionStatusLabel
import com.namwon.safetycheck.data.inspectionTypeOf
import com.namwon.safetycheck.data.INSPECTION_TYPES
import androidx.compose.material3.AlertDialog
import com.namwon.safetycheck.data.NewsView
import com.namwon.safetycheck.data.PHOTO_REQUIRED_WEATHERS
import com.namwon.safetycheck.data.PledgeRound
import com.namwon.safetycheck.data.Role
import com.namwon.safetycheck.data.SafetyPledgeRules
import com.namwon.safetycheck.data.SafetyNews
import com.namwon.safetycheck.data.SafetyNewsItem
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.SafetyRound
import com.namwon.safetycheck.data.Session
import com.namwon.safetycheck.data.TimeUtils
import com.namwon.safetycheck.data.UrgentMessage
import com.namwon.safetycheck.data.Vehicle
import com.namwon.safetycheck.data.VEHICLE_DEVICE_LOCKED_MESSAGE
import com.namwon.safetycheck.data.WEATHER_OPTIONS
// v1.2.34: 홈 화면 아이콘 미확인 알림 배지 해제(긴급 확인 · 오늘안전다짐 제출)
import com.namwon.safetycheck.service.BadgeHelper
import com.namwon.safetycheck.data.isConfirmTextValid
import com.namwon.safetycheck.util.PhotoUtils
import com.namwon.safetycheck.util.josaIga
import com.namwon.safetycheck.util.managerRoleLabel
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL

/** v1.2.0: 차량 화면 탭 (홈 · 안전체크 · 정기점검 3종 · 안전뉴스 · ⚠️ 중대재해 · 제출기록) — v1.2.25 중대재해 탭 추가
 *  v1.2.30: 상단 가로 스크롤 탭 바 → 하단 고정 내비 5탭(홈 · 안전체크 · 뉴스 · 정기점검 · 제출기록) + 상단 세부 탭.
 *   잎 탭(enum 값)은 그대로 유지하고, 하단 그룹(VehicleNavGroups)으로 묶어 이동합니다. */
private enum class VehicleTab(val label: String, val icon: String) {
    HOME("홈", "🏠"),
    CHECK("안전체크", "✅"),
    INSPECT_BLACKBOX("블랙박스 점검", "📹"),
    INSPECT_LADDER("사다리 점검", "🪜"),
    INSPECT_EXTINGUISHER("차량용 소화기 점검", "🧯"),
    NEWS("안전뉴스", "📺"),
    DISASTER("중대재해", "⚠️"),
    HISTORY("제출기록", "📋"),
}

/** v1.2.30: 대원(차량) 하단 고정 내비 5탭 — 관리자 AppBottomNav/AppSubTabRow 와 같은 컴포넌트·디자인·동작(가로 스크롤 0)
 *  · 홈 · 안전체크 · 뉴스(안전뉴스 · 중대재해) · 정기점검(블랙박스 · 사다리 · 차량용 소화기) · 제출기록
 *  · 세부 탭이 있는 그룹(뉴스 · 정기점검)만 상단 AppSubTabRow 를 표시하고 그룹별 마지막 선택을 기억합니다. */
private val VehicleNavGroups = listOf(
    NavGroup("home", "홈", Icons.Default.Home, emptyList()),
    NavGroup("check", "안전체크", Icons.Default.CheckCircle, emptyList()),
    NavGroup("news", "뉴스", Icons.Default.List, listOf(SubTabItem("news", "안전뉴스"), SubTabItem("disaster", "중대재해"))),
    NavGroup("inspect", "정기점검", Icons.Default.Build, listOf(SubTabItem("inspect_ladder", "사다리 점검"), SubTabItem("inspect_blackbox", "블랙박스 점검"), SubTabItem("inspect_extinguisher", "차량용 소화기 점검"))),
    NavGroup("history", "제출기록", Icons.Default.DateRange, emptyList()),
)

private fun vehicleTabKey(tab: VehicleTab): String = when (tab) {
    VehicleTab.HOME -> "home"
    VehicleTab.CHECK -> "check"
    VehicleTab.NEWS -> "news"
    VehicleTab.DISASTER -> "disaster"
    VehicleTab.INSPECT_BLACKBOX -> "inspect_blackbox"
    VehicleTab.INSPECT_LADDER -> "inspect_ladder"
    VehicleTab.INSPECT_EXTINGUISHER -> "inspect_extinguisher"
    VehicleTab.HISTORY -> "history"
}

private fun vehicleTabOfKey(key: String): VehicleTab = when (key) {
    "home" -> VehicleTab.HOME
    "check" -> VehicleTab.CHECK
    "news" -> VehicleTab.NEWS
    "disaster" -> VehicleTab.DISASTER
    "inspect_blackbox" -> VehicleTab.INSPECT_BLACKBOX
    "inspect_ladder" -> VehicleTab.INSPECT_LADDER
    "inspect_extinguisher" -> VehicleTab.INSPECT_EXTINGUISHER
    "history" -> VehicleTab.HISTORY
    else -> VehicleTab.HOME
}

private fun vehicleGroupOf(tab: VehicleTab): NavGroup {
    val key = vehicleTabKey(tab)
    return VehicleNavGroups.firstOrNull { g -> g.key == key || g.subs.any { it.key == key } } ?: VehicleNavGroups[0]
}

private data class VehicleLoad(
    val vehicle: Vehicle?,
    val templates: List<ChecklistItem>,
    val schedules: List<DailySchedule>,
    val submissions: List<CheckSubmission>,
    val history: List<CheckSubmission>,
    val branchName: String,
    val newsView: NewsView? = null,
    val inspections: List<MonthlyInspection> = emptyList(),
    // v1.2.4: 지사 전체 알림 회차 · 내 제출 전체 (최근 24시간 + 날짜별 넘김 화면용)
    val allSchedules: List<DailySchedule> = emptyList(),
    val allSubmissions: List<CheckSubmission> = emptyList(),
)

/** 안전체크 작성 폼 상태 (회차 다이얼로그가 열릴 때마다 새로 생성 → BP근무자 빈칸 시작) */
private class CheckFormState {
    var workerName by mutableStateOf("")
    var checkedIds by mutableStateOf<Set<String>>(emptySet())
    var memo by mutableStateOf("")
    var checkedMsgIndices by mutableStateOf<Set<Int>>(emptySet())
    var weather by mutableStateOf("")
    var photoBase64 by mutableStateOf<String?>(null)
    var confirmInput by mutableStateOf("")
}

/**
 * 차량(대원) 화면 — v1.1.0 4개 탭(홈 · 안전체크 · 안전뉴스 · 제출기록).
 *  - 홈: 오늘(대표) 알림 시각 · 알림 받기(끄기 불가) · 오늘의 안전 메시지 카드(→ 안전체크 탭) · 오늘 회차별 제출 현황
 *  - 안전체크: 오늘(및 최근) 받은 알림 회차별 카드 목록 → 미제출 [▶ 안전체크 작성하기] / 제출 완료 [보기 / 수정]
 *  - 안전뉴스: 오늘의 안전 뉴스(공식 방송사 영상 2~4건)
 *  - 제출기록: 내 최근 제출 기록
 *
 * 알림 회차별 독립 제출: 첫 예약 회차는 기존 하루 1건 문서, 추가 예약 회차는 {branchId}_{date}_{HHmm}_{vehicleId}.
 */
@Composable
fun VehicleChecklistScreen(
    repo: SafetyRepository,
    session: Session,
    openTodayOnStart: Boolean,
    onConsumedDeepLink: () -> Unit,
    onLogout: () -> Unit,
    logoutLabel: String = "로그아웃",
    onForceLogout: ((String) -> Unit)? = null,
    // v1.2.25: 중대재해 알림 푸시 클릭(go=disaster) → [중대재해] 탭 직행
    openDisasterOnStart: Boolean = false,
    onConsumedDisaster: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val branchId = session.branchId
    val vehicleId = session.vehicleId
    val today = TimeUtils.today()

    var vehicle by remember { mutableStateOf<Vehicle?>(null) }
    // v1.2.22: 필수 권한 게이트(알림·GPS) — 차량 로그인 후 둘 다 허용해야 홈 진입. denied 면 단계별 안내를 화면에 펼침
    var notiPermState by remember { mutableStateOf(currentNotificationPermissionState(context)) }
    var locPermState by remember { mutableStateOf(currentLocationPermissionState(context)) }
    var permGuideKind by remember { mutableStateOf<String?>(null) } // 홈 배너에서 차단 상태일 때 보여 줄 단계별 안내 모달("noti"|"gps")
    var templates by remember { mutableStateOf<List<ChecklistItem>>(emptyList()) }
    var schedules by remember { mutableStateOf<List<DailySchedule>>(emptyList()) }
    var submissions by remember { mutableStateOf<List<CheckSubmission>>(emptyList()) }
    // v1.2.4: 안전체크 탭 — 최근 24시간 기본(checkDate = null) + 날짜별 넘김(checkDate = "YYYY-MM-DD")
    var allSchedules by remember { mutableStateOf<List<DailySchedule>>(emptyList()) }
    var allSubmissions by remember { mutableStateOf<List<CheckSubmission>>(emptyList()) }
    var checkDate by remember { mutableStateOf<String?>(null) }
    var dialogRoundDate by remember { mutableStateOf(today) }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var history by remember { mutableStateOf<List<CheckSubmission>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    // v1.0.9: 소속 팀명으로 소팀장 호칭(예: 남원BP소팀장)을 표시하기 위해 자기 지사 문서 1건만 조회
    var branchName by remember { mutableStateOf("") }

    var tab by remember { mutableStateOf(if (openDisasterOnStart) VehicleTab.DISASTER else VehicleTab.HOME) }
    // v1.2.30: 하단 내비 그룹별 마지막으로 보던 잎 탭 기억 (예: 뉴스→중대재해, 정기점검→사다리 점검)
    var lastTabByGroup by remember { mutableStateOf<Map<String, VehicleTab>>(emptyMap()) }
    LaunchedEffect(tab) { lastTabByGroup = lastTabByGroup + (vehicleGroupOf(tab).key to tab) }
    // 회차 다이얼로그: 열려 있는 회차의 key(docId) — null 이면 닫힘
    var dialogRoundKey by remember { mutableStateOf<String?>(null) }
    var dialogStartEdit by remember { mutableStateOf(false) }
    // 알림 탭으로 진입했을 때 미제출 회차 작성창을 자동으로 열어 줄지
    var autoOpenCheck by remember { mutableStateOf(false) }

    // v1.2.13: 내 정기점검 기록(블랙박스·사다리·소화기) · 통합 미제출 팝업(매월 1~2일) · 탭별 작성 신호 · 상세/수정 다이얼로그 상태
    var inspections by remember { mutableStateOf<List<MonthlyInspection>>(emptyList()) }
    var showInspectionPopup by remember { mutableStateOf(false) }
    // v1.2.23: 긴급 안전 메시지 — 미확인 시 닫을 수 없는 자동 팝업 + 타이핑 확인
    var urgentMessages by remember { mutableStateOf<List<UrgentMessage>>(emptyList()) }
    var urgentAckInput by remember { mutableStateOf("") }
    var urgentAckBusy by remember { mutableStateOf(false) }
    var pendingInspectionTypes by remember { mutableStateOf<List<String>>(emptyList()) }
    var blackboxCreateSignal by remember { mutableIntStateOf(0) }
    var ladderCreateSignal by remember { mutableIntStateOf(0) }
    var extCreateSignal by remember { mutableIntStateOf(0) }
    var historyDetailCheck by remember { mutableStateOf<CheckSubmission?>(null) }
    var historyEditCheck by remember { mutableStateOf<CheckSubmission?>(null) }
    var historyDetailInsp by remember { mutableStateOf<MonthlyInspection?>(null) }
    var historyEditInsp by remember { mutableStateOf<MonthlyInspection?>(null) }
    // v1.2.26: 제출기록 상세 모달 [삭제] — 확인 팝업 후 삭제 (관리자 현황·집계에도 함께 반영)
    var historyDeleteInsp by remember { mutableStateOf<MonthlyInspection?>(null) }
    var historyInspDeleting by remember { mutableStateOf(false) }

    // v1.2.33: 오늘안전다짐 — 현재 교대 회차 문서가 없으면 전체화면 필수 팝업(권한 게이트 통과 후)
    //  · 결정적 ID({branchId}_{vehicleId}_{shiftDate}_{shift}) getDoc 1 read 로 미작성 여부 확인
    //  · 입력 초안은 교대 시간 변경·재렌더에도 유지(빈 값으로 자동 채우지 않음)
    var pledgeRound by remember { mutableStateOf<PledgeRound?>(SafetyPledgeRules.roundAt(System.currentTimeMillis())) }
    var pledgeDone by remember { mutableStateOf(false) }
    var pledgeChecked by remember { mutableStateOf(false) }
    var pledgeDocIdState by remember { mutableStateOf("") }
    var pledgeNameDraft by remember { mutableStateOf("") }
    var pledgeTextDraft by remember { mutableStateOf("") }

    // 오늘의 안전 뉴스 (system_config/safety_news 실시간 구독 — 매일 자동 교체)
    var safetyNews by remember { mutableStateOf<SafetyNews?>(null) }
    // v1.1.1: 오늘 내 안전 뉴스 시청 기록 · 주행 중(GPS 15km/h 이상) 차단 / 정차 확인 체크 폴백
    var newsView by remember { mutableStateOf<NewsView?>(null) }
    var blockedSpeedKmh by remember { mutableStateOf<Float?>(null) }
    var stationaryItem by remember { mutableStateOf<SafetyNewsItem?>(null) }
    var speedCheckItem by remember { mutableStateOf<SafetyNewsItem?>(null) }
    var pendingNewsItem by remember { mutableStateOf<SafetyNewsItem?>(null) }
    // v1.2.12: GPS 날씨 카드(홈·안전뉴스 탭 상단) + 오늘의 날씨 안전뉴스 상세 팝업 (차량 홈 첫 화면은 항상 HOME)
    val weather = rememberWeatherState()
    var showWeatherDetail by remember { mutableStateOf(false) }

    LaunchedEffect(reloadKey) {
        if (branchId == null || vehicleId == null) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        // v1.2.28: 화면 이탈·재조회로 인한 코루틴 정상 취소(CancellationException)는 에러 배너로 표시하지 않음
        runCatchingCancellable {
            val v = repo.getVehicle(vehicleId)
            val t = repo.listTemplates().filter { it.active }.sortedBy { it.order }
            // v1.2.4: 지사 전체 알림 회차 + 내 제출 전체를 불러와 오늘/최근 24시간/날짜별 화면에 쓴다
            val allScs = runCatching { repo.listSchedules(branchId) }.getOrDefault(emptyList())
            val allSubs = runCatching { repo.listVehicleSubmissionsAll(branchId, vehicleId) }.getOrDefault(emptyList())
            // v1.2.7: 내 차량이 발송 대상(targetVehicleIds)에 포함된 스케줄만 사용 (대상 미지정 = 전체 호환)
            val scs = allScs.filter { it.date == today && it.targetsVehicle(vehicleId) }.sortedBy { it.time }
            val subs = allSubs.filter { it.date == today }
            val hist = repo.listVehicleSubmissions(branchId, vehicleId, 14)
            // 차량 역할은 자기 지사 문서 1건만 조회 가능(firestore.rules) — 실패해도 화면은 그대로 동작
            val br = runCatching { repo.getBranch(branchId) }.getOrNull()
            // v1.1.1: 오늘 내 안전 뉴스 시청 기록(재생 열람 횟수)
            val nv = runCatching { repo.getNewsView(today, branchId, vehicleId) }.getOrNull()
            // v1.2.0: 내 정기점검 기록 전체(블랙박스·사다리·소화기 · 최신순)
            val insps = runCatching { repo.listVehicleInspections(branchId, vehicleId, null) }.getOrDefault(emptyList())
            // 앞으로 7일 로컬 백업 알람 동기화 (FCM 지연/누락 대비) — 그날 예약이 여러 건이면 모두 등록
            val upcoming = (0..6).flatMap { i ->
                runCatching { repo.listSchedulesOnDate(branchId, TimeUtils.plusDays(today, i.toLong())) }
                    .getOrDefault(emptyList())
            }.filter { it.targetsVehicle(vehicleId) }.map { it.date to it.time }
            runCatching { LocalAlarmScheduler.sync(context, upcoming) }
            VehicleLoad(v, t, scs, subs, hist, br?.name.orEmpty(), nv, insps, allScs, allSubs)
        }.onSuccess { load ->
            vehicle = load.vehicle
            templates = load.templates
            schedules = load.schedules
            submissions = load.submissions
            history = load.history
            branchName = load.branchName
            newsView = load.newsView
            inspections = load.inspections
            allSchedules = load.allSchedules
            allSubmissions = load.allSubmissions
            nowMs = System.currentTimeMillis()
            message = null
            val sentSched = load.schedules.filter { it.isSent }.maxByOrNull { it.sentAt ?: 0L }
            if (sentSched != null) {
                // 알림이 이미 발송된 날: 수신 기록이 비어 있으면 이 화면을 연 시각을 수신 기록으로 남김
                runCatching { repo.recordPushReceipt(session, today, sentSched.time, source = "app_open", opened = false) }
            }
        }.onFailure { message = it.message ?: "불러오지 못했습니다." }
        loading = false
    }

    // v1.2.4: 내 차량 문서 실시간 구독 — 관리자가 차량을 삭제·비활성화하면 즉시 강제 로그아웃
    // v1.2.20: 1차량 = 1기기 잠금 — 내 기기로 고정된 차량이 다른 기기 값으로 바뀌면(소팀장 [기기 초기화] 후 다른 기기가 먼저 묶음)
    //          즉시 강제 로그아웃 + '이미 다른 기기에 연결된 차량입니다...' 안내
    var vehicleRevoked by remember { mutableStateOf(false) }
    val myDeviceId = remember { runCatching { repo.getOrCreateDeviceId() }.getOrDefault("") }
    // v1.2.21: 차량 권한 상태(알림·GPS) 보고 — 화면을 열 때마다(재조회 포함) 현재 권한을 vehicles 문서에 기록
    //  관리자 현황 카드의 '알림 꺼짐 / GPS 꺼짐' 경고 칩과 '권한 상태' 줄에 표시됩니다.
    // v1.2.22: 로컬 상태(notiPermState·locPermState)도 함께 갱신 → 필수 권한 게이트가 바로 열리고/닫힘.
    suspend fun reportCurrentPermissions() {
        val vid = vehicleId ?: return
        val np = currentNotificationPermissionState(context)
        val lp = currentLocationPermissionState(context)
        notiPermState = np; locPermState = lp
        runCatching { repo.updateVehiclePermissions(vehicleId = vid, notificationPermission = np, locationPermission = lp) }
    }
    LaunchedEffect(vehicleId, reloadKey) {
        if (vehicleId != null) reportCurrentPermissions()
    }
    // v1.2.23: 앱 버전 기록(로그인·홈 진입 시) — 구버전이면 워커가 업데이트 안내 푸시
    LaunchedEffect(vehicleId, reloadKey) {
        val vid = vehicleId ?: return@LaunchedEffect
        runCatching { repo.reportAppVersion(vid) }
    }
    // v1.2.33: 오늘안전다짐 — 현재 시각(KST)의 교대 회차로 문서 존재 확인 (같은 회차면 추가 읽기 없이 상태만 갱신)
    suspend fun checkPledge(nowMs: Long = System.currentTimeMillis()) {
        val bid = branchId ?: return
        val vid = vehicleId ?: return
        val round = SafetyPledgeRules.roundAt(nowMs)
        val docId = SafetyPledgeRules.docId(bid, vid, round.shiftDate, round.shift)
        val cur = pledgeRound
        if (cur != null && cur.roundKey == round.roundKey && pledgeDocIdState == docId) {
            if (cur.status != round.status) pledgeRound = round
            pledgeChecked = true
            return
        }
        val existing = runCatching { repo.getSafetyPledge(bid, vid, round.shiftDate, round.shift) }.getOrNull()
        pledgeRound = round
        pledgeDocIdState = docId
        pledgeDone = existing != null
        pledgeChecked = true
    }
    // 차량 진입·재조회 시 1회 확인 (권한 게이트 통과 후 이 결과로 필수 팝업 표시)
    LaunchedEffect(branchId, vehicleId, reloadKey) {
        if (branchId != null && vehicleId != null) checkPledge()
    }
    // v1.2.33: 30초마다 교대 경계(07:00 · 19:00)와 정시 마감(10:00 · 21:00) 체크 — 회차가 바뀌면 새 회차 문서 1 read 확인, 상태만 바뀌면 화면만 갱신
    LaunchedEffect(branchId, vehicleId) {
        if (branchId == null || vehicleId == null) return@LaunchedEffect
        while (true) {
            delay(30_000L)
            if (vehicleRevoked) continue
            val cur = pledgeRound ?: continue
            val r = SafetyPledgeRules.roundAt(System.currentTimeMillis())
            if (r.roundKey != cur.roundKey) checkPledge()
            else if (r.status != cur.status) pledgeRound = r
        }
    }
    // v1.2.23: 내 차량이 대상인 미확인 긴급 메시지 실시간 구독 → 닫을 수 없는 자동 팝업
    LaunchedEffect(vehicleId, branchId) {
        val vid = vehicleId ?: return@LaunchedEffect
        val bid = branchId ?: return@LaunchedEffect
        runCatching { repo.observeUrgentMessagesForVehicle(vid, bid).collect { list -> urgentMessages = list } }
    }
    // v1.2.26: 내 정기점검 기록 실시간 구독 — 관리자·차량 삭제/제출/수정 즉시 홈 미제출 팝업·정기점검 탭·제출기록 반영
    LaunchedEffect(vehicleId, branchId) {
        val vid = vehicleId ?: return@LaunchedEffect
        val bid = branchId ?: return@LaunchedEffect
        runCatching { repo.observeVehicleInspections(bid, vid).collect { list -> inspections = list } }
    }
    LaunchedEffect(urgentMessages.firstOrNull()?.id) {
        urgentAckInput = ""
        urgentAckBusy = false
    }
    // v1.2.22: 설정 화면에서 권한을 켜고 앱으로 돌아오면 자동으로 다시 검사 → 둘 다 허용이면 게이트가 즉시 닫힘
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (vehicleId != null) scope.launch { reportCurrentPermissions(); checkPledge() }
    }
    LaunchedEffect(vehicleId) {
        val vid = vehicleId ?: return@LaunchedEffect
        runCatching {
            repo.observeVehicleDocument(vid).collect { v ->
                if (vehicleRevoked) return@collect
                val msg = when {
                    v == null || !v.active -> "관리자에 의해 차량 등록이 해제(삭제)되어 로그아웃되었습니다."
                    myDeviceId.isNotEmpty() && v.isDeviceLockedBy(myDeviceId) -> VEHICLE_DEVICE_LOCKED_MESSAGE
                    else -> null
                }
                if (msg != null) {
                    vehicleRevoked = true
                    val cb = onForceLogout
                    if (cb != null) cb(msg) else onLogout()
                }
            }
        }
    }

    LaunchedEffect(openTodayOnStart) {
        if (openTodayOnStart) {
            // 새 알림으로 진입 → 안전체크 탭의 미제출 회차 작성창을 곧바로 연다
            autoOpenCheck = true
            onConsumedDeepLink()
            reloadKey++
        }
    }

    // v1.2.25: 중대재해 알림 푸시 클릭으로 진입하면 [중대재해] 탭을 연다
    LaunchedEffect(openDisasterOnStart) {
        if (openDisasterOnStart) {
            tab = VehicleTab.DISASTER
            onConsumedDisaster()
        }
    }

    // 오늘의 안전 뉴스 실시간 구독: 서버(system_config/safety_news)가 바뀌면 즉시 새 영상으로 교체
    LaunchedEffect(Unit) {
        repo.observeSafetyNews().collect { news ->
            if (news != null) safetyNews = news
        }
    }

    // v1.2.13 / v1.2.19: 차량 홈 진입 시 미제출 정기점검이 1개 이상이면 통합 팝업 1개만 표시
    //  - 매월 1~2일(KST): 사다리(매월) + 1·4·7·10월 차량용 소화기 · 매월 15일~말일(KST): 블랙박스(펌웨어 업데이트 확인 후 등록 안내)
    //  - 이미 제출한 항목은 자동 제외 · 전부 제출했으면 팝업 없음 · [오늘 그만 보기]는 KST 날짜 키로 SharedPreferences 에 저장
    val inspPopupPrefs = remember { context.getSharedPreferences("honam_insp_popup_v1213", Context.MODE_PRIVATE) }
    // v1.2.33: 오늘안전다짐 필수 팝업이 떠 있는 동안에는 정기점검 팝업을 겹쳐 띄우지 않습니다(제출 후 pledgeDone=true → 표시)
    LaunchedEffect(tab, loading, inspections, pledgeDone) {
        if (tab == VehicleTab.HOME && !loading && pledgeDone) {
            val nowDate = InspectionPeriod.kstNow()
            val todayKey = InspectionPeriod.kstDateStr(nowDate)
            val dismissedToday = inspPopupPrefs.getString("dismissedDate", "") == todayKey
            if (InspectionPeriod.isMonthlyInspectionPopupDay(nowDate) && !dismissedToday) {
                val due = inspections.pendingMonthlyInspectionTypes(nowDate)
                if (due.isNotEmpty()) {
                    pendingInspectionTypes = due
                    showInspectionPopup = true
                }
            }
        }
    }

    // v1.2.4: 특정 날짜의 알림 회차 + 내 제출 상태 목록 (날짜별 넘김)
    //  v1.2.10: 소팀장이 등록한 스케줄이 없는 날은 임의의 기본 회차를 만들지 않는다 — 발송 알림 없음(빈 상태)
    fun roundsForDate(date: String): List<SafetyRound> {
        if (branchId == null || vehicleId == null) return emptyList()
        val scs = allSchedules.filter { it.date == date }.sortedBy { it.time }
        val subs = allSubmissions.filter { it.date == date }
        // v1.2.5: 관리자가 삭제한 알림(스케줄)의 흔적(제출 전용 회차)은 안전체크·홈 회차 목록에서 제외 — 제출기록 탭에는 그대로 남습니다.
        return repo.buildVehicleRounds(branchId, date, vehicleId, scs, subs).filter { it.schedule != null }
    }
    // 오늘 회차 구성(홈·알림 진입 등 기존 화면용)
    val rounds: List<SafetyRound> = remember(schedules, submissions, allSchedules, allSubmissions) {
        roundsForDate(today)
    }
    // v1.2.4: 안전체크 탭 목록 — 최근 24시간 기본(checkDate == null) 또는 선택한 날짜
    val checkIs24h: Boolean = checkDate == null
    val checkRoundsWithDate: List<Pair<String, SafetyRound>> = remember(checkDate, allSchedules, allSubmissions, nowMs) {
        val viewDate = checkDate
        if (viewDate != null) {
            roundsForDate(viewDate).map { viewDate to it }
        } else {
            val from = nowMs - 24 * 3600 * 1000L
            val to = nowMs + 24 * 3600 * 1000L
            val out = mutableListOf<Pair<String, SafetyRound>>()
            for (date in listOf(TimeUtils.minusDay(today), today, TimeUtils.plusDays(today, 1))) {
                for (r in roundsForDate(date)) {
                    val at = (if (r.time.isNotBlank()) runCatching { TimeUtils.dateTimeMillis(date, r.time) }.getOrNull() else null)
                        ?: runCatching { TimeUtils.dateTimeMillis(date, "00:00") }.getOrNull()
                        ?: continue
                    if (at < from || at > to) continue
                    val sentish = r.isSent || r.isSubmitted || r.schedule?.isMissed == true
                    val todayScheduled = date == today && r.schedule?.status == "scheduled"
                    if (sentish || todayScheduled) out += (date to r)
                }
            }
            out.sortedWith(compareBy({ it.first }, { it.second.time }))
        }
    }
    val checkWindowLabel: String = remember(nowMs) {
        "${TimeUtils.formatStamp(nowMs - 24 * 3600 * 1000L)} ~ ${TimeUtils.formatStamp(nowMs + 24 * 3600 * 1000L)}"
    }
    val currentRound: SafetyRound? = remember(rounds) { repo.pickCurrentRound(rounds) }
    val vehicleTitle = vehicle?.displayCallSign ?: session.name
    // v1.0.9: '지사팀장' 대신 로그인한 차량의 소속 팀명 기반 호칭(예: 남원BP소팀장이) 자동 표시
    val roleLabel = managerRoleLabel(branchName)
    val roleIga = josaIga(roleLabel)
    val unsubmittedRounds = rounds.filter { !it.isSubmitted }

    // v1.2.5: 지사 알림 일정 실시간 구독 — 관리자가 발송 알림을 [삭제]하는 순간
    //  열려 있는 차량 홈·안전체크 탭에서도 새로고침 없이 즉시 사라집니다.
    //  해당 회차 작성 모달을 열고 있었다면 안전하게 닫고 "관리자가 해당 알림을 삭제했습니다" 안내를 표시합니다.
    var scheduleSig by remember { mutableStateOf("") }
    LaunchedEffect(branchId) {
        val bid = branchId ?: return@LaunchedEffect
        runCatching {
            repo.observeSchedules(bid).collect { list ->
                val sig = list.joinToString("\n") { "${it.id}|${it.status}|${it.sentAt ?: 0}|${it.safetyMessages.joinToString("\u241F")}" }
                val changed = sig != scheduleSig
                scheduleSig = sig
                // 1) 열려 있던 모달의 알림(스케줄)이 삭제됐는지 먼저 확인 (현재 상태 기준)
                val openKey = dialogRoundKey
                val openSchedId = if (openKey != null) {
                    roundsForDate(dialogRoundDate).firstOrNull { it.key == openKey }?.schedule?.id
                } else null
                allSchedules = list
                // v1.2.7: 내 차량이 발송 대상인 스케줄만 (제외 차량 화면에는 보이지 않음)
                val vid = vehicleId
                schedules = list.filter { it.date == today && (vid == null || it.targetsVehicle(vid)) }.sortedBy { it.time }
                if (openKey != null && openSchedId != null && list.none { it.id == openSchedId }) {
                    dialogRoundKey = null
                    message = null
                    info = "관리자가 해당 알림을 삭제했습니다."
                    return@collect
                }
                // 2) 홈·안전체크 탭 회차 목록 즉시 갱신 (allSchedules 상태 변경 → 자동 재구성)
                if (changed) { /* no-op: 상태 변경으로 화면이 다시 그려집니다 */ }
            }
        }
    }


    // 알림 탭 진입 → 안전체크 탭 + 미제출 새 회차(가장 최근 발송) 작성창 자동 열기
    LaunchedEffect(rounds, loading, autoOpenCheck) {
        if (autoOpenCheck && !loading) {
            tab = VehicleTab.CHECK
            val target = rounds.filter { it.isSent && !it.isSubmitted }.maxByOrNull { it.schedule?.sentAt ?: 0L }
            if (target != null) {
                dialogStartEdit = true
                dialogRoundDate = today
                dialogRoundKey = target.key
            }
            autoOpenCheck = false
        }
    }

    if (branchId == null || vehicleId == null) {
        Column(Modifier.fillMaxSize()) {
            AppTopBar(title = "호남안전ON", subtitle = session.name, onLogout = onLogout, logoutLabel = logoutLabel)
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("차량 정보가 연결되어 있지 않습니다. [차량 가입/입장]에서 다시 가입해 주세요.")
                Spacer(Modifier.height(12.dp))
                Button(onClick = onLogout) { Text(logoutLabel) }
            }
        }
        return
    }

    val openRoundDialog: (SafetyRound, Boolean, String) -> Unit = { r, edit, date ->
        // v1.2.10: 소팀장이 등록·발송한 스케줄이 없는 회차는 새로 작성할 수 없습니다 (제출기록 열람·수정은 기존처럼 허용)
        if (r.submission == null && r.schedule == null) {
            message = null
            info = "오늘 발송된 안전 알림이 없습니다."
        } else {
            message = null; info = null
            dialogStartEdit = edit
            dialogRoundDate = date
            dialogRoundKey = r.key
        }
    }
    val goCheckTab: (Boolean) -> Unit = { openSingleIfOne ->
        tab = VehicleTab.CHECK
        // 미제출 회차가 딱 1건이면 바로 작성창을 열어 준다
        if (openSingleIfOne && unsubmittedRounds.size == 1) openRoundDialog(unsubmittedRounds.first(), true, today)
    }

    // v1.1.1: 위치 권한 요청 결과 → 허용되면 GPS 속도 측정, 거절되면 '정차 중입니다' 확인 체크로 폴백
    // v1.2.22: 권한 상태를 갱신·보고 → 필수 권한 게이트/배너에 즉시 반영
    val locationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true || result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val item = pendingNewsItem
        pendingNewsItem = null
        if (item != null) {
            if (granted) speedCheckItem = item else stationaryItem = item
        }
        scope.launch { reportCurrentPermissions() }
    }
    // v1.2.22: 알림 권한 요청(Android 13+ POST_NOTIFICATIONS) 결과 → 상태 갱신·보고
    val notiPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
        scope.launch { reportCurrentPermissions() }
    }
    fun requestNotificationPermissionFromUi() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val runtimeGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!runtimeGranted) { notiPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS); return }
        }
        // 런타임 권한은 있으나 시스템 알림이 꺼져 있음(설정에서 끔) → 앱 설정에서 켜도록 안내
        permGuideKind = "noti"
    }
    fun requestLocationPermissionFromUi() {
        if (!hasLocationPermission(context)) {
            locationPermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        } else {
            permGuideKind = "gps"
        }
    }

    // 실제 재생할 때마다 news_views viewCount +1 · videoIds 추가 (재생 열람 횟수 기준)
    val startPlayNews: (SafetyNewsItem) -> Unit = { item ->
        // v1.2.14: Compose Dialog(서브윈도우) 안 WebView 재생 → 음성만 나오고 영상이 검게 가려지는 문제(Surface 충돌)를 막기 위해
        //  하드웨어 가속 전용 Activity(순수 View)로 재생합니다.
        YoutubePlayerActivity.start(context, item)
        scope.launch {
            val vid = item.videoId.ifBlank {
                Regex("v=([A-Za-z0-9_-]{11})").find(item.youtubeUrl)?.groupValues?.getOrNull(1) ?: ""
            }
            val res = runCatching { repo.recordNewsView(session, today, vid, item.title, vehicle?.callsign ?: session.name) }.getOrNull()
            res?.onSuccess { nv -> newsView = nv }
        }
    }

    // '▶ 공식 영상 재생' → 2단계 안전 체크: GPS 속도 확인(>=15km/h 차단) · 확인 불가 시 정차 확인 체크
    val requestNewsPlay: (SafetyNewsItem) -> Unit = { item ->
        if (hasLocationPermission(context)) {
            speedCheckItem = item
        } else {
            pendingNewsItem = item
            locationPermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    LaunchedEffect(speedCheckItem) {
        val item = speedCheckItem ?: return@LaunchedEffect
        val kmh = measureSpeedKmh(context)
        speedCheckItem = null
        when {
            kmh == null -> stationaryItem = item
            kmh >= DRIVING_SPEED_KMH -> blockedSpeedKmh = kmh
            else -> startPlayNews(item)
        }
    }

    // ==================== v1.2.23: 긴급 메시지 확인 완료 처리 ====================
    //  v1.2.24: ackMode == "button"(간편 확인)이면 문구 입력 없이 [확인 완료]만 누르면 확인(ackText "버튼 확인")
    val confirmUrgent: (UrgentMessage) -> Unit = { msg ->
        val vid = vehicleId
        val buttonMode = msg.isButtonAck
        if (!urgentAckBusy && vid != null && (buttonMode || UrgentMessage.isAckValid(urgentAckInput))) {
            urgentAckBusy = true
            scope.launch {
                val r = runCatching { repo.ackUrgentMessage(msg.id, vid, urgentAckInput, buttonMode) }.getOrNull()
                urgentAckBusy = false
                if (r?.isSuccess == true) {
                    urgentAckInput = ""
                    info = "긴급 안전 메시지 확인 완료! 반복 알림이 중지됩니다."
                    // v1.2.34: 긴급 메시지 확인 완료 → 모든 알림 취소 + 미확인 배지 카운트 0
                    runCatching { BadgeHelper.clearAll(context) }
                } else {
                    message = r?.exceptionOrNull()?.message ?: "확인 처리에 실패했습니다."
                }
            }
        }
    }

    // ==================== v1.2.22: 필수 권한 게이트 — 알림·GPS 둘 다 허용해야 홈 진입 (차량 전용) ====================
    if (notiPermState != "granted" || locPermState != "granted") {
        VehiclePermissionGateScreen(
            vehicleTitle = vehicleTitle,
            notiGranted = notiPermState == "granted",
            locGranted = locPermState == "granted",
            notiDenied = notiPermState == "denied",
            locDenied = locPermState == "denied",
            onRequestNoti = { requestNotificationPermissionFromUi() },
            onRequestLoc = { requestLocationPermissionFromUi() },
            onRecheck = { scope.launch { reportCurrentPermissions() } },
            onOpenSettings = { openAppSettings(context) },
            onLogout = onLogout,
            logoutLabel = logoutLabel,
        )
        // 게이트에서 차단 상태 안내 모달(홈 배너에서 넘어온 경우)
        permGuideKind?.let { kind ->
            AndroidPermissionGuideDialog(kind = kind, onDismiss = { permGuideKind = null }, onOpenSettings = { openAppSettings(context) })
        }
        // v1.2.23: 권한 게이트 중에도 긴급 안전 메시지 팝업은 반드시 표시
        UrgentMessagePopupHost(
            messages = urgentMessages, input = urgentAckInput, onInputChange = { urgentAckInput = it },
            busy = urgentAckBusy, onConfirm = confirmUrgent,
        )
        return
    }

    // ==================== v1.2.33: 오늘안전다짐 필수 팝업 — 권한 게이트 통과 후, 현재 교대 회차 문서가 없으면 전체화면 닫기 불가 ====================
    //  · 닫기·뒤로가기(BackHandler)·하단 내비·다른 탭 이동 불가 — 제출 성공 즉시 팝업 해제 → 홈 이동
    val activePledgeRound = pledgeRound
    if (!loading && pledgeChecked && activePledgeRound != null && !pledgeDone) {
        PledgeGateScreen(
            round = activePledgeRound,
            nameDraft = pledgeNameDraft,
            textDraft = pledgeTextDraft,
            onNameChange = { pledgeNameDraft = it.replace("\n", " ").take(SafetyPledgeRules.MAX_NAME_CHARS) },
            onTextChange = { pledgeTextDraft = it.take(SafetyPledgeRules.MAX_TEXT_CHARS) },
            onSubmit = submit@{ name, text ->
                val bid = branchId
                val vid = vehicleId
                if (bid == null || vid == null) return@submit "차량 정보가 없습니다."
                val nowRound = SafetyPledgeRules.roundAt(System.currentTimeMillis())
                if (nowRound.roundKey != activePledgeRound.roundKey) {
                    checkPledge()
                    return@submit "교대 시간이 바뀌어 새 회차로 다시 불러왔습니다. 다시 작성해 주세요."
                }
                val cs = (vehicle?.callsign ?: session.name).trim().ifEmpty { session.name }
                val res = runCatching { repo.submitSafetyPledge(bid, vid, cs, nowRound, name, text) }
                val err = res.exceptionOrNull()
                if (err == null && res.getOrNull() != null) {
                    pledgeRound = nowRound
                    pledgeDocIdState = SafetyPledgeRules.roundDocId(bid, vid, nowRound)
                    pledgeDone = true
                    pledgeNameDraft = ""
                    pledgeTextDraft = ""
                    tab = VehicleTab.HOME
                    message = null
                    info = "오늘안전다짐을 제출했습니다."
                    Toast.makeText(context, "오늘안전다짐을 제출했습니다. 안전한 하루 되세요!", Toast.LENGTH_SHORT).show()
                    // v1.2.34: 오늘안전다짐 제출 완료 → 미확인 배지 카운트 0 · 알림 취소
                    runCatching { BadgeHelper.clearAll(context) }
                    null
                } else {
                    err?.message ?: "제출하지 못했습니다. 잠시 후 다시 시도해 주세요."
                }
            },
        )
        // 긴급 안전 메시지가 있으면 오늘안전다짐 팝업 위에 함께 표시
        UrgentMessagePopupHost(
            messages = urgentMessages, input = urgentAckInput, onInputChange = { urgentAckInput = it },
            busy = urgentAckBusy, onConfirm = confirmUrgent,
        )
        return
    }

    // v1.2.30: 하단 고정 내비 5탭 + 상단 세부 탭 (관리자 화면과 동일한 Components 의 AppBottomNav / AppSubTabRow)
    val currentGroup = vehicleGroupOf(tab)
    fun selectGroup(groupKey: String) {
        if (groupKey == currentGroup.key) return
        val g = VehicleNavGroups.firstOrNull { it.key == groupKey } ?: VehicleNavGroups[0]
        val target = lastTabByGroup[groupKey] ?: if (g.subs.isNotEmpty()) vehicleTabOfKey(g.subs.first().key) else vehicleTabOfKey(g.key)
        tab = target
    }
    Scaffold(
        topBar = {
            Column {
                AppTopBar(
                    title = "호남안전ON",
                    subtitle = "$vehicleTitle 차량 · ${TimeUtils.dayLabel(today)}",
                    onLogout = onLogout,
                    logoutLabel = logoutLabel,
                )
                AppSubTabRow(currentGroup.subs, vehicleTabKey(tab)) { key -> tab = vehicleTabOfKey(key) }
            }
        },
        bottomBar = {
            AppBottomNav(VehicleNavGroups, currentGroup.key) { key -> selectGroup(key) }
        },
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            MessageBanner(message)
            MessageBanner(info, isError = false)
            // v1.2.31: 세부 탭 좌우 스와이프 전환 (뉴스 안전뉴스↔중대재해 · 정기점검 3종)
            SubTabSwipeBox(
                subs = currentGroup.subs,
                selectedKey = vehicleTabKey(tab),
                onSelect = { key -> tab = vehicleTabOfKey(key) },
                modifier = Modifier.fillMaxWidth().weight(1f),
            ) {
            when (tab) {
                VehicleTab.HOME -> HomeTabContent(
                    rounds = rounds,
                    currentRound = currentRound,
                    roleLabel = roleLabel,
                    roleIga = roleIga,
                    notiGranted = notiPermState == "granted",
                    locGranted = locPermState == "granted",
                    onEnableNoti = { if (notiPermState == "denied") permGuideKind = "noti" else requestNotificationPermissionFromUi() },
                    onEnableLoc = { if (locPermState == "denied") permGuideKind = "gps" else requestLocationPermissionFromUi() },
                    onRefresh = { reloadKey++ },
                    onOpenMessageCard = { goCheckTab(true) },
                    onOpenNews = { tab = VehicleTab.NEWS },
                    onOpenWeather = { showWeatherDetail = true },
                    pledgeDone = pledgeDone,
                    newsView = newsView,
                    news = safetyNews,
                    weather = weather,
                    onRoundClick = { r ->
                        if (r.isSubmitted) { tab = VehicleTab.CHECK; openRoundDialog(r, false, today) }
                        else { tab = VehicleTab.CHECK; openRoundDialog(r, true, today) }
                    },
                )
                VehicleTab.CHECK -> CheckListTabContent(
                    today = today,
                    isLast24h = checkIs24h,
                    viewDate = checkDate,
                    rounds = checkRoundsWithDate,
                    windowLabel = checkWindowLabel,
                    templates = templates,
                    roleLabel = roleLabel,
                    onPrev = {
                        checkDate = if (checkIs24h) TimeUtils.minusDay(today) else checkDate?.let { TimeUtils.minusDay(it) }
                        message = null; info = null
                    },
                    onNext = {
                        checkDate = if (checkIs24h) TimeUtils.plusDays(today, 1) else checkDate?.let { TimeUtils.plusDays(it, 1) }
                        message = null; info = null
                    },
                    onToday = { checkDate = null; message = null; info = null },
                    onWrite = { r, date -> openRoundDialog(r, true, date) },
                    onView = { r, date -> openRoundDialog(r, false, date) },
                )
                VehicleTab.INSPECT_BLACKBOX -> InspectionVehicleTab(
                    repo = repo, session = session, vehicle = vehicle, branchName = branchName,
                    allInspections = inspections, type = "blackbox", onChanged = { reloadKey++ },
                    openCreateSignal = blackboxCreateSignal,
                )
                VehicleTab.INSPECT_LADDER -> InspectionVehicleTab(
                    repo = repo, session = session, vehicle = vehicle, branchName = branchName,
                    allInspections = inspections, type = "ladder", onChanged = { reloadKey++ },
                    openCreateSignal = ladderCreateSignal,
                )
                VehicleTab.INSPECT_EXTINGUISHER -> InspectionVehicleTab(
                    repo = repo, session = session, vehicle = vehicle, branchName = branchName,
                    allInspections = inspections, type = "extinguisher", onChanged = { reloadKey++ },
                    openCreateSignal = extCreateSignal,
                )
                VehicleTab.NEWS -> NewsTabContent(
                    news = safetyNews,
                    newsView = newsView,
                    weather = weather,
                    onPlay = requestNewsPlay,
                    onOpenWeatherDetail = { showWeatherDetail = true },
                )
                // v1.2.25: ⚠️ 중대재해 알림 (차량·관리자 공용 화면)
                VehicleTab.DISASTER -> MajorDisasterTab(repo)
                VehicleTab.HISTORY -> HistoryTabContent(
                    history = history,
                    inspections = inspections,
                    onCheckClick = { sub -> historyDetailCheck = sub },
                    onInspectClick = { insp -> historyDetailInsp = insp },
                )
            }
            }
        }
    }

    // v1.2.23: 긴급 안전 메시지 자동 팝업(닫기 불가 · 타이핑 확인 후 acked 저장 → 팝업 닫힘)
    UrgentMessagePopupHost(
        messages = urgentMessages, input = urgentAckInput, onInputChange = { urgentAckInput = it },
        busy = urgentAckBusy, onConfirm = confirmUrgent,
    )

    // ---- 회차 작성/보기 다이얼로그 (v1.2.4: 날짜별 회차도 원래 날짜로 작성/수정) ----
    val dialogRound = dialogRoundKey?.let { key ->
        (if (dialogRoundDate == today) rounds else roundsForDate(dialogRoundDate)).firstOrNull { it.key == key }
    }
    if (dialogRoundKey != null && dialogRound != null) {
        CheckRoundDialog(
            repo = repo,
            session = session,
            date = dialogRoundDate,
            round = dialogRound,
            vehicle = vehicle,
            templates = templates,
            roleLabel = roleLabel,
            roleIga = roleIga,
            startEdit = dialogStartEdit,
            onDismiss = { submitted ->
                dialogRoundKey = null
                if (submitted) {
                    info = "안전체크를 제출했습니다."
                    reloadKey++
                }
            },
        )
    }

    // v1.2.12: 오늘의 날씨 안전뉴스 상세 팝업 (날씨 카드 · 4번째 뉴스 카드 · 홈 4번째 줄)
    if (showWeatherDetail) {
        WeatherDetailDialog(state = weather, onDismiss = { showWeatherDetail = false })
    }

    // v1.1.1: 주행 중 차단 경고 · 정차 확인 체크 폴백 팝업
    val blockedKmh = blockedSpeedKmh
    if (blockedKmh != null) {
        DrivingBlockedDialog(kmh = blockedKmh, onDismiss = { blockedSpeedKmh = null })
    }
    stationaryItem?.let { item ->
        StationaryConfirmDialog(
            onPlay = { stationaryItem = null; startPlayNews(item) },
            onDismiss = { stationaryItem = null },
        )
    }

    // v1.2.0: 제출기록 상세 → [내용 수정]
    historyDetailCheck?.let { sub ->
        CheckHistoryDetailDialog(
            sub = sub,
            onDismiss = { historyDetailCheck = null },
            onEdit = { historyDetailCheck = null; historyEditCheck = sub },
        )
    }
    historyEditCheck?.let { sub ->
        CheckRoundDialog(
            repo = repo, session = session, date = sub.date,
            round = SafetyRound(null, sub, sub.id, sub.safetyMessages.ifEmpty { DEFAULT_SAFETY_MESSAGES }, true),
            vehicle = vehicle, templates = templates, roleLabel = roleLabel, roleIga = roleIga,
            startEdit = true,
            onDismiss = { submitted ->
                historyEditCheck = null
                if (submitted) { info = "안전체크를 수정했습니다."; reloadKey++ }
            },
        )
    }
    historyDetailInsp?.let { insp ->
        InspectionDetailDialog(
            branchName = branchName,
            callsign = vehicle?.callsign ?: insp.callsign,
            area = vehicle?.area ?: insp.area,
            inspections = inspections.filter { it.vehicleId == insp.vehicleId },
            type = insp.type,
            onDismiss = { historyDetailInsp = null },
            onEdit = { historyDetailInsp = null; historyEditInsp = it },
            onDelete = { historyDetailInsp = null; historyDeleteInsp = it },
        )
    }
    // v1.2.26: 차량 본인 점검 기록 삭제 확인 팝업
    historyDeleteInsp?.let { target ->
        InspectionDeleteConfirmDialog(
            insp = target, vehicleDelete = true, deleting = historyInspDeleting,
            onDismiss = { if (!historyInspDeleting) historyDeleteInsp = null },
            onConfirm = {
                if (!historyInspDeleting) {
                    historyInspDeleting = true
                    scope.launch {
                        val r = runCatching { repo.deleteInspection(session, target) }.getOrNull()
                        historyInspDeleting = false
                        if (r?.isSuccess == true) {
                            historyDeleteInsp = null
                            info = "${target.schema.menuLabel} 기록을 삭제했습니다."
                            reloadKey++
                        } else {
                            Toast.makeText(context, r?.exceptionOrNull()?.message ?: "점검 기록을 삭제하지 못했습니다.", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            },
        )
    }
    historyEditInsp?.let { insp ->
        InspectionFormDialog(
            repo = repo, session = session, vehicle = vehicle, branchName = branchName,
            type = insp.type, existing = insp,
            onDismiss = { historyEditInsp = null },
            onSaved = {
                historyEditInsp = null
                info = "${insp.schema.menuLabel}을(를) 수정했습니다."
                reloadKey++
            },
        )
    }

    // v1.2.13 / v1.2.19: 정기점검 통합 미제출 안내 팝업 (팝업 3개 대신 딱 1개)
    //  - 1~2일: 사다리·소화기 / 15일~말일: 블랙박스(펌웨어 업데이트 확인 후 등록 안내)
    if (showInspectionPopup) {
        AlertDialog(
            onDismissRequest = { showInspectionPopup = false },
            title = { Text("📋 이번 달 미제출 정기점검 안내", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text("이번 달 아직 제출되지 않은 정기점검이 있습니다.", fontWeight = FontWeight.SemiBold)
                    Text(
                        "사다리·블랙박스는 월 1회(사다리 1~2일 · 블랙박스 15일~말일 안내), 차량용 소화기는 분기 점검(1·4·7·10월 1~10일) 미제출 시 안내합니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    pendingInspectionTypes.forEach { type ->
                        val schema = inspectionTypeOf(type)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("${schema.icon} ${schema.menuLabel}", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                    Text("미제출", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                                }
                                Text(
                                    (if (type == "extinguisher") "${InspectionPeriod.quarterLabel(InspectionPeriod.quarterKey())} 점검" else "${InspectionPeriod.monthLabel(InspectionPeriod.monthKey())} 점검") +
                                        " · ${com.namwon.safetycheck.data.SafetyCulture.INSPECTION_RULE_TEXT[type] ?: ""} · ${schema.items.size}개 항목",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (type == "blackbox") {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        BLACKBOX_POPUP_NOTICE,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Button(
                                    onClick = {
                                        showInspectionPopup = false
                                        when (type) {
                                            "blackbox" -> { tab = VehicleTab.INSPECT_BLACKBOX; blackboxCreateSignal += 1 }
                                            "ladder" -> { tab = VehicleTab.INSPECT_LADDER; ladderCreateSignal += 1 }
                                            else -> { tab = VehicleTab.INSPECT_EXTINGUISHER; extCreateSignal += 1 }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("${schema.label} 점검하기") }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showInspectionPopup = false
                    runCatching {
                        inspPopupPrefs.edit().putString("dismissedDate", InspectionPeriod.kstDateStr()).apply()
                    }
                }) { Text("오늘 그만 보기") }
            },
            dismissButton = { TextButton(onClick = { showInspectionPopup = false }) { Text("닫기") } },
        )
    }
}

/* ======================= v1.2.23: 긴급 안전 메시지 자동 팝업(닫기 불가 · 타이핑/버튼 확인) =======================
   v1.2.24: ackMode == "button"(간편 확인)이면 입력창 없이 [확인 완료] 버튼이 바로 활성화, "text"(기본)는 문구 입력 필요 */
@Composable
private fun UrgentMessagePopupHost(
    messages: List<UrgentMessage>,
    input: String,
    onInputChange: (String) -> Unit,
    busy: Boolean,
    onConfirm: (UrgentMessage) -> Unit,
) {
    val msg = messages.firstOrNull() ?: return
    val buttonMode = msg.isButtonAck
    val valid = buttonMode || UrgentMessage.isAckValid(input)
    AlertDialog(
        // 확인 완료 전까지 닫을 수 없습니다 (뒤로가기·바깥 터치 무시)
        onDismissRequest = { },
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text("🚨 긴급 안전 메시지 도착", fontWeight = FontWeight.Bold, color = Color(0xFFB42318)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Surface(shape = RoundedCornerShape(50), color = Color(0xFFB42318)) {
                    Text(
                        "🚨 긴급 안전 메시지", color = Color.White, fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    msg.title.ifBlank { "🚨 긴급 안전 메시지" },
                    fontWeight = FontWeight.ExtraBold,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                val sender = listOf(msg.createdByName, if (msg.createdAt > 0) TimeUtils.formatStampSec(msg.createdAt) else "")
                    .filter { it.isNotBlank() }.joinToString(" · ")
                if (sender.isNotBlank()) {
                    Text(
                        "보낸 사람: $sender",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Surface(shape = RoundedCornerShape(10.dp), color = Color(0xFFFFF7F5), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        msg.body, fontWeight = FontWeight.Bold, color = Color(0xFF7A1A12),
                        modifier = Modifier.padding(10.dp),
                    )
                }
                Spacer(Modifier.height(10.dp))
                if (buttonMode) {
                    // v1.2.24: 간편 확인 — 입력창 없이 안내 1줄 + 바로 활성화된 [확인 완료] 버튼
                    Text(
                        "확인 후 아래 [확인 완료] 버튼을 눌러 주세요.",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    Text(
                        "아래 문구를 직접 입력해야 확인 버튼이 켜집니다",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(6.dp))
                    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            UrgentMessage.ACK_TEXT, color = MaterialTheme.colorScheme.onPrimary,
                            fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = input,
                        onValueChange = onInputChange,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("확인 문구 입력") },
                        placeholder = { Text("여기에 직접 입력해 주세요") },
                    )
                    if (input.isNotBlank() && !valid) {
                        Text(
                            "입력한 문구가 안내 문구와 다릅니다. 띄어쓰기는 상관없습니다.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(msg) }, enabled = valid && !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) "확인 중…" else "확인 완료")
            }
        },
    )
}

/* v1.2.30: 기존 상단 가로 스크롤 탭 바(VehicleTabBar)는 관리자와 같은 하단 고정 내비 5탭 + 상단 세부 탭(AppBottomNav·AppSubTabRow)으로 교체됨 */

/* ======================= 공용 배지 ======================= */
@Composable
private fun DayNightPill(time: String) {
    if (time.isBlank()) return
    if (SafetyRepository.isDaytimeTime(time)) StatusPill("☀ 주간", PillAmberBg, PillAmberFg)
    else StatusPill("🌙 야간", PillBlueBg, PillBlueFg)
}

@Composable
private fun RoundStatusPill(round: SafetyRound) {
    when {
        round.isSubmitted -> StatusPill("제출 완료", PillGreenBg, PillGreenFg)
        round.schedule?.isMissed == true -> StatusPill("알림 놓침", PillRedBg, PillRedFg)
        round.isSent -> StatusPill("미제출", PillRedBg, PillRedFg)
        round.schedule != null -> StatusPill("알림 예정", PillBlueBg, PillBlueFg)
        else -> StatusPill("알림 없음", PillGrayBg, PillGrayFg)
    }
}

/* ======================= 탭 1: 홈 ======================= */
@Composable
private fun HomeTabContent(
    rounds: List<SafetyRound>,
    currentRound: SafetyRound?,
    roleLabel: String,
    roleIga: String,
    // v1.2.22: 홈 상단 권한 유도 배너 (🔔 알림 켜기 · 📍 GPS 켜기)
    notiGranted: Boolean,
    locGranted: Boolean,
    onEnableNoti: () -> Unit,
    onEnableLoc: () -> Unit,
    onRefresh: () -> Unit,
    onOpenMessageCard: () -> Unit,
    onRoundClick: (SafetyRound) -> Unit,
    onOpenNews: () -> Unit,
    onOpenWeather: () -> Unit,
    newsView: NewsView?,
    news: SafetyNews?,
    weather: WeatherUiState,
    pledgeDone: Boolean = false,
) {
    val sc = currentRound?.schedule
    val msgs = currentRound?.messages ?: DEFAULT_SAFETY_MESSAGES
    val todayRounds = rounds.filter { it.schedule != null || it.submission != null }
    // v1.2.10: 소팀장이 등록한 오늘(대상 차량 포함) 스케줄 존재 여부 — 없으면 작성 카드·버튼을 표시하지 않는다
    val hasSchedule = todayRounds.any { it.schedule != null }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        // ---- v1.2.22: 홈 상단 권한 유도 배너 — 알림이 꺼졌거나 GPS가 꺼져 있으면 눈에 띄게 안내 ----
        if (!notiGranted) {
            PermissionBannerCard(
                title = "🔔 알림이 꺼져 있어 안전 알림을 받을 수 없습니다.",
                subtitle = "탭해서 알림을 허용해 주세요.",
                buttonText = "🔔 알림 켜기",
                warning = true,
                onClick = onEnableNoti,
            )
            Spacer(Modifier.height(8.dp))
        }
        if (!locGranted) {
            PermissionBannerCard(
                title = "📍 위치(GPS)가 꺼져 있어 현재 위치 날씨를 볼 수 없습니다.",
                subtitle = "탭해서 위치(GPS)를 허용해 주세요.",
                buttonText = "📍 GPS 켜기",
                warning = false,
                onClick = onEnableLoc,
            )
            Spacer(Modifier.height(8.dp))
        }
        // ---- v1.2.35: 심플 리디자인 — 지금 할 일 1장 크게 → 예약 예정 카드 → 오늘 날씨 1줄 → 오늘의 안전문화 ----
        val unsubmittedSent = todayRounds.filter { it.schedule?.status == "sent" && !it.isSubmitted }
            .sortedBy { it.time }
        val scheduledUpcoming = todayRounds.filter { it.schedule != null && !it.isSubmitted && it.schedule?.status == "scheduled" }
            .sortedBy { it.time }
        var nowTick by remember { mutableStateOf(System.currentTimeMillis()) }
        val nextScheduledAt = scheduledUpcoming.mapNotNull { TimeUtils.parseMinutes(it.time) }
            .map { TimeUtils.dateTimeMillis(TimeUtils.today(), "%02d:%02d".format(it / 60, it % 60)) }
            .filter { it > nowTick }.minOrNull()
        LaunchedEffect(nextScheduledAt) {
            if (nextScheduledAt != null) {
                delay(maxOf(500L, nextScheduledAt - System.currentTimeMillis() + 300L))
                nowTick = System.currentTimeMillis()
            }
        }
        run {
            val heroTitle: String
            val heroSub: String
            var heroBtn: String? = null
            var heroTone = "todo"
            val firstUnsub = unsubmittedSent.firstOrNull()
            when {
                firstUnsub != null -> {
                    val dn = if ((TimeUtils.parseMinutes(firstUnsub.time) ?: 0) in 7 * 60..18 * 60) "주간" else "야간"
                    heroTitle = "미제출 안전체크 작성"
                    heroSub = "${firstUnsub.time} $dn 안전체크 · 아직 제출하지 않았어요" + (if (unsubmittedSent.size > 1) " (외 ${unsubmittedSent.size - 1}건)" else "")
                    heroBtn = "바로 작성하기 →"
                }
                scheduledUpcoming.isNotEmpty() -> {
                    val r0 = scheduledUpcoming.first()
                    val dn = if ((TimeUtils.parseMinutes(r0.time) ?: 0) in 7 * 60..18 * 60) "주간" else "야간"
                    heroTitle = "예약 예정 안전체크"; heroSub = "${r0.time} $dn 안전체크 · 시간이 되면 작성 버튼이 열려요"; heroTone = "wait"
                }
                pledgeDone && !hasSchedule -> { heroTitle = "오늘 안전체크 완료"; heroSub = "오늘 예약된 안전 알림이 없습니다."; heroTone = "done" }
                pledgeDone -> { heroTitle = "오늘 안전체크 완료"; heroSub = "오늘 할 일을 모두 마쳤어요. 안전한 하루 되세요!"; heroTone = "done" }
                else -> { heroTitle = "오늘 안전체크"; heroSub = if (hasSchedule) "제출할 안전체크를 확인해 주세요." else "오늘 예약된 알림이 없습니다."; heroBtn = if (hasSchedule) "안전체크 열기 →" else null }
            }
            TodoHeroCard(
                title = heroTitle, subtitle = heroSub, buttonLabel = heroBtn, tone = heroTone,
                onButton = if (firstUnsub != null) ({ onRoundClick(firstUnsub) }) else if (hasSchedule) ({ onOpenMessageCard() }) else null,
            )
            Spacer(Modifier.height(10.dp))
            scheduledUpcoming.forEach { r ->
                val mins = TimeUtils.parseMinutes(r.time) ?: 0
                val dn = if (mins in 7 * 60..18 * 60) "주간" else "야간"
                val atMs = TimeUtils.dateTimeMillis(TimeUtils.today(), "%02d:%02d".format(mins / 60, mins % 60))
                val reached = nowTick >= atMs
                ReservedRoundCard(time = r.time, dayNight = dn, reached = reached, onClick = { onRoundClick(r) })
                Spacer(Modifier.height(8.dp))
            }
            // ---- 오늘 날씨 1줄 (기존 GPS 날씨 모듈 재사용 · 추가 비용 0원) ----
            WeatherOneLineCard(state = weather, onOpenDetail = onOpenWeather)
            Spacer(Modifier.height(10.dp))
            // ---- 오늘의 안전문화 (주간/야간 작성 시간 · 이달 정기점검 · 슬로건 · 뉴스 확인하기→) ----
            SafetyCultureCard(nowMs = nowTick, onGoNews = onOpenNews)
            Spacer(Modifier.height(10.dp))
        }
        if (!hasSchedule) {
            // ---- v1.2.10: 발송된 안전 알림이 없는 날 — 깔끔한 빈 상태만 안내 ----
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "오늘 알림",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    StatusPill("발송 알림 없음", PillGrayBg, PillGrayFg)
                    Spacer(Modifier.width(4.dp))
                    TextButton(onClick = onRefresh) { Text("새로고침") }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "🔕 오늘 발송된 안전 알림이 없습니다.",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "${roleLabel}${roleIga} 오늘 안전 알림을 등록하지 않았습니다. 소팀장이 알림을 등록하면 이 화면과 [안전체크] 탭에 표시됩니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            // ---- 오늘(대표) 알림 시각 ----
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "오늘 알림 시각" + (if (todayRounds.size > 1) " · 오늘 ${todayRounds.size}회차" else ""),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    when {
                        sc == null && currentRound?.submission == null && todayRounds.isEmpty() -> StatusPill("발송 알림 없음", PillGrayBg, PillGrayFg)
                        currentRound?.isSubmitted == true && currentRound.schedule?.isSent != true -> StatusPill("제출 완료", PillGreenBg, PillGreenFg)
                        sc?.isSent == true -> StatusPill("알림 발송됨" + (sc.sentAt?.let { " " + TimeUtils.formatClock(it) } ?: ""), PillGreenBg, PillGreenFg)
                        sc?.isMissed == true -> StatusPill("알림 놓침", PillRedBg, PillRedFg)
                        sc != null -> StatusPill("알림 예정", PillBlueBg, PillBlueFg)
                        else -> StatusPill("제출 완료", PillGreenBg, PillGreenFg)
                    }
                    Spacer(Modifier.width(4.dp))
                    TextButton(onClick = onRefresh) { Text("새로고침") }
                }
                Spacer(Modifier.height(4.dp))
                val timeText = currentRound?.time?.takeIf { it.isNotBlank() } ?: "미설정"
                Text(
                    timeText,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (sc == null && currentRound?.submission == null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "오늘 발송된 안전 알림이 없습니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (sc != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "제출 전 ${sc.repeatIntervalMinutes}분 간격 · 최대 ${sc.maxRepeatCount}회 재알림 (${sc.repeatCount}/${sc.maxRepeatCount}회 발송)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "알림이 새로 올 때마다 안전체크를 새로 제출합니다. 이미 제출한 회차는 다시 알림하지 않습니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        // ---- 알림 받기 (끄기 불가 · 필수 안전 알림) ----
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🔔 알림 받기", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                StatusPill("수신 중 · 끄기 불가", PillGreenBg, PillGreenFg)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "이 기기로 안전 알림이 자동으로 옵니다. 안전 확인 알림은 앱 안에서 끌 수 없습니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(10.dp))
        // ---- v1.2.16: 오늘의 안전 뉴스 5건 (공식 방송사 영상 4건 + 5번째 🌤️ 날씨·기상 안전뉴스) ----
        HomeNewsCard(
            news = news,
            newsView = newsView,
            weather = weather,
            onOpenNews = onOpenNews,
            onOpenWeather = onOpenWeather,
        )

        if (!hasSchedule) {
            Spacer(Modifier.height(24.dp))
            return@Column
        }

        Spacer(Modifier.height(10.dp))
        // ---- 오늘의 안전 메시지 (탭하면 안전체크 탭으로 이동) ----
        Surface(
            color = Color(0xFFFFF4CE),
            contentColor = Color(0xFF3D2E00),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onOpenMessageCard),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "오늘의 안전 메시지 (${msgs.size}개)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    Text("⌄", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color(0xFF8A5A00))
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "${roleLabel}${roleIga} 오늘 보낸 안전 문구입니다. 모든 문구를 읽고 하나씩 체크한 뒤 '확인완료'를 입력해 주세요.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "눌러서 안전체크 탭으로 이동",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF8A5A00),
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        // ---- 오늘 회차별 제출 현황 요약 ----
        SectionCard {
            Text("오늘 회차별 제출 현황", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            if (todayRounds.isEmpty()) {
                Text(
                    "오늘 발송된 안전 알림이 없습니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                todayRounds.sortedBy { it.time }.forEach { r ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onRoundClick(r) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DayNightPill(r.time)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            r.time.ifBlank { "알림 없음" },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        RoundStatusPill(r)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    "회차를 누르면 안전체크 탭에서 작성·확인할 수 있습니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/* ======================= 탭 2: 안전체크 (v1.2.4: 최근 24시간 기본 + 이전날/다음날 넘김 · 회차별 카드 목록) ======================= */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CheckListTabContent(
    today: String,
    isLast24h: Boolean,
    viewDate: String?,
    rounds: List<Pair<String, SafetyRound>>,
    windowLabel: String,
    templates: List<ChecklistItem>,
    roleLabel: String,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
    onWrite: (SafetyRound, String) -> Unit,
    onView: (SafetyRound, String) -> Unit,
) {
    // v1.2.11: 회차별 알림 카드 아코디언 — 이미 제출한 회차는 접힘, 아직 제출 전(예정·미제출)인 회차는 펼침
    var expandedKeys by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    val roundKey = { rd: String, r: SafetyRound -> "$rd|${r.key}" }
    val isOpen = { rd: String, r: SafetyRound -> expandedKeys[roundKey(rd, r)] ?: (r.submission == null) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Text("안전체크", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            if (isLast24h) "최근 24시간 ($windowLabel) · 알림 ${rounds.count { it.second.schedule != null || it.second.submission != null }}회차"
            else "${TimeUtils.dayLabel(viewDate ?: today)} (${viewDate ?: today}) · 알림 ${rounds.size}회차",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))

        // ---- 날짜 넘김: ◀ 이전날 · 오늘(MM-DD) · 최근 24시간 · 다음날 ▶ ----
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(
                onClick = onPrev,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
            ) { Text("◀ 이전날", fontSize = 12.sp, maxLines = 1, textAlign = TextAlign.Center) }
            if (isLast24h) {
                Button(
                    onClick = onToday,
                    modifier = Modifier.weight(1.5f),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                ) { Text("오늘(${today.drop(5)}) · 최근 24시간", fontSize = 12.sp, maxLines = 1, textAlign = TextAlign.Center) }
            } else {
                OutlinedButton(
                    onClick = onToday,
                    modifier = Modifier.weight(1.5f),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                ) { Text("오늘(${today.drop(5)}) · 최근 24시간", fontSize = 12.sp, maxLines = 1, textAlign = TextAlign.Center) }
            }
            OutlinedButton(
                onClick = onNext,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
            ) { Text("다음날 ▶", fontSize = 12.sp, maxLines = 1, textAlign = TextAlign.Center) }
        }
        if (!isLast24h && viewDate != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                "${TimeUtils.dayLabel(viewDate)} 알림 회차를 보고 있습니다. [오늘 · 최근 24시간]을 누르면 바로 돌아갑니다.",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        if (templates.isEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                "체크리스트 항목이 아직 없습니다. ${roleLabel} 또는 본부 관리자에게 문의하세요.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (rounds.isEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                if (isLast24h) "오늘 발송된 안전 알림이 없습니다. 소팀장이 안전 알림을 등록하면 이 화면에 표시됩니다."
                else "${TimeUtils.dayLabel(viewDate ?: today)}에는 발송된 안전 알림이 없습니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (rounds.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = { expandedKeys = rounds.associate { (rd, r) -> roundKey(rd, r) to true } },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) { Text("전체 펼치기") }
                OutlinedButton(
                    onClick = { expandedKeys = rounds.associate { (rd, r) -> roundKey(rd, r) to false } },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) { Text("전체 접기") }
            }
        }
        Spacer(Modifier.height(10.dp))

        rounds.forEach { (roundDate, r) ->
            val open = isOpen(roundDate, r)
            val toggle = { expandedKeys = expandedKeys + (roundKey(roundDate, r) to !open) }
            SectionCard {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { toggle() }
                        .padding(vertical = 2.dp)
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        DayNightPill(r.time)
                        Text(
                            if (r.time.isNotBlank()) "${r.time} 알림" else "안전 알림",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        RoundStatusPill(r)
                    }
                }
                if (open) {
                    Spacer(Modifier.height(8.dp))
                    if (roundDate != today) {
                        Text(
                            "알림 날짜 · ${TimeUtils.dayLabel(roundDate)} ($roundDate)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    // v1.2.11: 펼친 본문 — 안전 문구 전체 표시
                    if (r.messages.isNotEmpty()) {
                        Text(
                            "안전 문구 ${r.messages.size}개",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        r.messages.forEachIndexed { i, m ->
                            Text("${i + 1}. $m", style = MaterialTheme.typography.bodySmall)
                        }
                    } else {
                        Text(
                            r.summary.ifBlank { "안전 문구를 불러오는 중입니다." },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (r.submission != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "BP근무자 ${r.submission.workerName.ifBlank { "-" }} · 제출 ${TimeUtils.formatStamp(r.submission.submittedAt)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (r.schedule != null && !r.schedule.isSent && !r.schedule.isMissed) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "알림 예정 · 알림이 오면 이 카드에서 바로 작성합니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    if (r.isSubmitted) {
                        OutlinedButton(onClick = { onView(r, roundDate) }, modifier = Modifier.fillMaxWidth()) {
                            Text("보기 / 수정")
                        }
                    } else {
                        Button(onClick = { onWrite(r, roundDate) }, enabled = r.schedule != null, modifier = Modifier.fillMaxWidth()) {
                            Text("▶ 안전체크 작성하기")
                        }
                    }
                } else {
                    // v1.2.11: 접힌 요약 한 줄(제출 시각 또는 안내)
                    val subInfo = r.submission?.let { "제출 ${TimeUtils.formatStamp(it.submittedAt)} · BP근무자 ${it.workerName.ifBlank { "-" }}" }
                        ?: (r.schedule?.takeIf { it.isMissed }?.let { "알림 놓침" } ?: r.summary)
                    if (subInfo.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            subInfo,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        Text(
            "회차마다 따로 제출합니다. BP근무자 이름은 작성할 때마다 새로 입력합니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
    }
}

/* ======================= 탭 3: 안전뉴스 (v1.2.16: GPS 날씨 카드 + 영상 4건 + 5번째 🌤️ 날씨·기상 안전뉴스 = 5건) ======================= */
@Composable
private fun NewsTabContent(
    news: SafetyNews?,
    newsView: NewsView?,
    weather: WeatherUiState,
    onPlay: (SafetyNewsItem) -> Unit,
    onOpenWeatherDetail: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        WeatherCard(state = weather, onOpenDetail = onOpenWeatherDetail)
        Spacer(Modifier.height(10.dp))
        SafetyNewsList(
            news = news,
            vehicleMode = true,
            newsView = newsView,
            weather = weather,
            onPlay = onPlay,
            onOpenWeatherDetail = onOpenWeatherDetail,
        )
        Spacer(Modifier.height(14.dp))
    }
}

/* ======================= 탭: 제출기록 (v1.2.0: 일일 안전체크 + 정기점검 3종 → 상세 팝업 · 내용 수정) ======================= */
private data class HistoryEntry(val at: Long, val sub: CheckSubmission?, val insp: MonthlyInspection?)

@Composable
private fun HistoryTabContent(
    history: List<CheckSubmission>,
    inspections: List<MonthlyInspection>,
    onCheckClick: (CheckSubmission) -> Unit,
    onInspectClick: (MonthlyInspection) -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Text("내 최근 제출 기록", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            "카드를 누르면 상세 보기 · [내용 수정]으로 다시 고칠 수 있습니다. (일일 안전체크 + 블랙박스·사다리·소화기 점검)",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        val entries = (history.map { HistoryEntry(it.submittedAt, it, null) } + inspections.map { HistoryEntry(it.createdAtMs, null, it) })
            .sortedByDescending { it.at }
        if (entries.isEmpty()) EmptyHint("아직 제출 기록이 없습니다.")
        entries.take(30).forEach { e ->
            val sub = e.sub
            val insp = e.insp
            if (sub != null) {
                SectionCard(Modifier.clickable { onCheckClick(sub) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(TimeUtils.dayLabel(sub.date), fontWeight = FontWeight.SemiBold)
                            if (!sub.scheduledTime.isNullOrBlank()) {
                                Text("알림 시각 ${sub.scheduledTime}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        StatusPill("제출 완료 ${TimeUtils.formatClock(sub.submittedAt)}", PillGreenBg, PillGreenFg)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "일일 안전체크 · BP근무자 ${sub.workerName.ifBlank { "-" }} · 문구 체크 ${sub.checkedMessageIndices.size}/${sub.safetyMessages.size}" +
                            (if (sub.weather.isNotBlank()) " · 날씨 ${sub.weather}" else "") +
                            (if (sub.hasPhoto) " · 사진 있음" else ""),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (sub.memo.isNotBlank()) Text("메모: ${sub.memo}", style = MaterialTheme.typography.bodySmall)
                    Text("눌러서 상세 보기 · 내용 수정 ▸", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
            } else if (insp != null) {
                val schema = insp.schema
                SectionCard(Modifier.clickable { onInspectClick(insp) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${schema.icon} ${schema.menuLabel}", fontWeight = FontWeight.SemiBold)
                            Text("${insp.date} · 제출 ${TimeUtils.formatClock(insp.createdAtMs)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (insp.issues.isNotEmpty()) StatusPill("이상 ${insp.issues.size}건", PillRedBg, PillRedFg)
                        else StatusPill("양호", PillGreenBg, PillGreenFg)
                    }
                    Spacer(Modifier.height(4.dp))
                    if (insp.issues.isNotEmpty()) {
                        Text("불량 ${insp.issues.size}건 · " + insp.issues.joinToString(", ") { it.first.label }, style = MaterialTheme.typography.bodySmall, color = PillRedFg, fontWeight = FontWeight.SemiBold)
                    } else {
                        Text("${schema.items.size}개 항목 모두 양호", style = MaterialTheme.typography.bodySmall, color = PillGreenFg, fontWeight = FontWeight.SemiBold)
                    }
                    if (insp.notes.isNotBlank()) Text("기타: ${insp.notes}", style = MaterialTheme.typography.bodySmall)
                    Text("눌러서 상세 보기 · 내용 수정 ▸", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** 일일 안전체크 제출 상세 팝업 — 전체 항목·날씨·사진 확대 + [내용 수정] */
@Composable
private fun CheckHistoryDetailDialog(sub: CheckSubmission, onDismiss: () -> Unit, onEdit: () -> Unit) {
    var zoom by remember { mutableStateOf<String?>(null) }
    // v1.2.18: SafeDialog — 맨 위 제목·맨 아래 [내용 수정]/[닫기] 버튼은 고정, 가운데 본문만 스크롤(상태바·내비게이션 바에 안 가림)
    val subLine = TimeUtils.dayLabel(sub.date) +
        (sub.scheduledTime?.takeIf { it.isNotBlank() }?.let { " · 알림 $it" } ?: "") +
        " · 제출 ${TimeUtils.formatStamp(sub.submittedAt)}"
    SafeDialog(
        onDismissRequest = onDismiss,
        title = "안전체크 제출 상세",
        subtitle = subLine,
        buttons = {
            Button(onClick = onEdit, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("내용 수정", fontWeight = FontWeight.Bold) }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("닫기") }
        },
    ) {
                SectionCard {
                    Text("BP근무자 ${sub.workerName.ifBlank { "-" }}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text("확인한 안전 문구 (${sub.checkedMessageIndices.size}/${sub.safetyMessages.size})", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    sub.safetyMessages.forEachIndexed { i, m ->
                        val ok = i in sub.checkedMessageIndices
                        Text((if (ok) "✓ " else "- ") + m, style = MaterialTheme.typography.bodySmall, color = if (ok) PillGreenFg else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (sub.checkedItems.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text("오늘의 안전 체크리스트", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        sub.checkedItems.forEach { Text("✓ $it", style = MaterialTheme.typography.bodySmall, color = PillGreenFg) }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("✓ '$CONFIRM_TEXT' 입력 완료 (${sub.confirmText})", style = MaterialTheme.typography.bodySmall)
                    if (sub.weather.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        StatusPill("날씨·환경 ${sub.weather}", PillBlueBg, PillBlueFg)
                    }
                    if (sub.memo.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text("특이사항: ${sub.memo}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (sub.hasPhoto && sub.photoBase64 != null) {
                        Spacer(Modifier.height(6.dp))
                        Text("현장 사진 (눌러서 확대)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        PhotoThumbnail(photoBase64 = sub.photoBase64, size = 120, onClick = { zoom = sub.photoBase64 })
                    }
                }
    }
    zoom?.let { b64 -> PhotoZoomDialog(photoBase64 = b64, onDismiss = { zoom = null }) }
}

/* ======================= 회차 작성 / 보기 / 수정 다이얼로그 ======================= */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CheckRoundDialog(
    repo: SafetyRepository,
    session: Session,
    date: String,
    round: SafetyRound,
    vehicle: Vehicle?,
    templates: List<ChecklistItem>,
    roleLabel: String,
    roleIga: String,
    startEdit: Boolean,
    onDismiss: (submitted: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sub = round.submission
    val msgs = if (sub != null && sub.safetyMessages.isNotEmpty()) sub.safetyMessages else round.messages

    val form = remember(round.key) { CheckFormState() }
    var editing by remember(round.key) { mutableStateOf(startEdit || sub == null) }
    var submitting by remember(round.key) { mutableStateOf(false) }
    var error by remember(round.key) { mutableStateOf<String?>(null) }
    var zoomPhoto by remember(round.key) { mutableStateOf<String?>(null) }
    var pendingCameraUri by remember(round.key) { mutableStateOf<Uri?>(null) }
    // v1.2.29: 날씨 선택 필수 — 미선택 [제출] 시 안내 문구 + 날씨 선택 영역으로 스크롤/포커스
    var weatherError by remember(round.key) { mutableStateOf(false) }
    val weatherBring = remember { BringIntoViewRequester() }
    val weatherFocus = remember { FocusRequester() }

    val confirmNormalized = form.confirmInput.filter { !it.isWhitespace() }
    val confirmOk = confirmNormalized == CONFIRM_TEXT
    val confirmWrong = confirmNormalized.isNotEmpty() && !confirmOk

    val takePictureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            val b64 = PhotoUtils.loadAndCompress(context, uri)
            if (b64 != null) { form.photoBase64 = b64; error = null }
            else error = "사진을 처리하지 못했습니다. 다시 촬영해 주세요."
        }
    }
    val pickImageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val b64 = PhotoUtils.loadAndCompress(context, uri)
            if (b64 != null) { form.photoBase64 = b64; error = null }
            else error = "사진을 처리하지 못했습니다(용량/형식). 다른 사진을 선택해 주세요."
        }
    }

    fun startEditing() {
        val s = sub ?: return
        form.checkedIds = s.checkedItemIds.filter { id -> templates.any { it.id == id } }.toSet()
        form.memo = s.memo
        form.checkedMsgIndices = s.checkedMessageIndices.filter { it in msgs.indices }.toSet()
        form.weather = s.weather
        form.photoBase64 = s.photoBase64
        form.confirmInput = ""
        // 수정 제출도 근무자 이름은 새로 입력
        form.workerName = ""
        error = null
        editing = true
    }

    // v1.2.18: SafeDialog — 맨 위 제목·맨 아래 버튼은 고정, 긴 본문(안전 문구·체크리스트·날씨·메모)만 스크롤
    val remaining = templates.count { it.id !in form.checkedIds }
    val msgsRemaining = msgs.indices.count { it !in form.checkedMsgIndices }
    val isSubmitEnabled = form.workerName.isNotBlank() &&
        templates.isNotEmpty() &&
        remaining == 0 &&
        msgsRemaining == 0 &&
        form.weather.isNotEmpty() &&
        confirmOk
    val doSubmit: () -> Unit = doSubmit@{
        submitting = true
        error = null
        scope.launch {
            val checkedList = templates.filter { it.id in form.checkedIds }
            val roundScheduleId = round.schedule?.id ?: sub?.scheduleId
            val roundTime = round.schedule?.time ?: sub?.scheduledTime
            repo.submitChecklist(
                session = session,
                date = date,
                scheduledTime = roundTime,
                checkedItemIds = checkedList.map { it.id },
                checkedItems = checkedList.map { it.text },
                memo = form.memo,
                callsign = vehicle?.callsign ?: session.name,
                driverName = vehicle?.driverName,
                safetyMessages = msgs,
                checkedMessageIndices = form.checkedMsgIndices.sorted(),
                confirmText = confirmNormalized,
                weather = form.weather,
                photoBase64 = form.photoBase64,
                workerName = form.workerName,
                scheduleId = roundScheduleId,
            ).onSuccess { onDismiss(true) }
                .onFailure { error = it.message ?: "제출 실패" }
            submitting = false
        }
    }
    SafeDialog(
        onDismissRequest = { if (!submitting) onDismiss(false) },
        title = if (round.time.isNotBlank()) "${round.time} 알림 · 안전체크" else "안전 알림 · 안전체크",
        subtitle = "${TimeUtils.dayLabel(date)} · ${roleLabel}${roleIga} 보낸 안전 문구 ${msgs.size}개",
        dismissable = !submitting,
        buttons = {
            if (!editing && sub != null) {
                OutlinedButton(onClick = { startEditing() }, modifier = Modifier.fillMaxWidth()) { Text("내용 수정") }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = { onDismiss(false) }, modifier = Modifier.fillMaxWidth()) { Text("닫기") }
            } else {
                Button(
                    onClick = {
                        // v1.2.29: 날씨 미선택이면 제출을 막고 "날씨를 선택해 주세요." 안내 + 날씨 선택 영역으로 스크롤/포커스
                        if (isSubmitEnabled) {
                            weatherError = false
                            doSubmit()
                        } else if (form.weather.isEmpty()) {
                            weatherError = true
                            scope.launch {
                                runCatching { weatherBring.bringIntoView() }
                                runCatching { weatherFocus.requestFocus() }
                            }
                        }
                    },
                    enabled = !submitting,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Text(
                        if (submitting) "제출 중…" else if (sub == null) "제출하기" else "수정 제출하기",
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { if (sub != null) editing = false else onDismiss(false) },
                    enabled = !submitting,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (sub != null) "수정 취소" else "닫기") }
            }
        },
    ) {
                MessageBanner(error)

                if (!editing && sub != null) {
                    // ============ 제출 완료 보기 ============
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = PillGreenFg, modifier = Modifier.size(28.dp))
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text("안전체크 제출 완료", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = PillGreenFg)
                                Text(
                                    "BP근무자 ${sub.workerName.trim().ifBlank { "-" }}입니다 · 제출 시각 ${TimeUtils.formatStamp(sub.submittedAt)}" +
                                        (sub.scheduledTime?.let { " · 알림 $it" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("확인한 안전 문구 (${sub.checkedMessageIndices.size}/${sub.safetyMessages.size})", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        sub.safetyMessages.forEachIndexed { i, m ->
                            val ok = i in sub.checkedMessageIndices
                            Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(vertical = 2.dp)) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    tint = if (ok) PillGreenFg else PillGrayFg,
                                    modifier = Modifier.padding(top = 3.dp).size(18.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(m, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = PillGreenFg, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("'$CONFIRM_TEXT' 입력 완료 (${sub.confirmText})", style = MaterialTheme.typography.bodyMedium)
                        }
                        if (sub.checkedItems.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text("체크리스트", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            sub.checkedItems.forEach { txt ->
                                Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(vertical = 2.dp)) {
                                    Icon(Icons.Default.Check, contentDescription = null, tint = PillGreenFg, modifier = Modifier.padding(top = 3.dp).size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(txt, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                }
                            }
                        }
                        if (sub.weather.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("날씨·환경", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, modifier = Modifier.width(72.dp))
                                StatusPill(sub.weather, PillBlueBg, PillBlueFg)
                            }
                        }
                        if (sub.hasPhoto && sub.photoBase64 != null) {
                            Spacer(Modifier.height(8.dp))
                            Text("현장 사진 (눌러서 확대)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                            PhotoThumbnail(photoBase64 = sub.photoBase64, size = 120, onClick = { zoomPhoto = sub.photoBase64 })
                        }
                        if (sub.memo.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text("특이사항 메모", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            Text(sub.memo, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                } else {
                    // ============ 작성 / 수정 폼 ============
                    // BP근무자 (회차마다 빈칸에서 직접 입력)
                    SectionCard {
                        Text("BP근무자 (근무자 이름 · 매번 직접 입력)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "BP근무자 ${form.workerName.trim().ifBlank { "[이름 입력]" }} 입니다",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (form.workerName.isBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = form.workerName,
                            onValueChange = { form.workerName = it.take(30) },
                            label = { Text("BP근무자 이름") },
                            placeholder = { Text("예: 홍길동") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "근무자가 매일 달라지므로 알림 회차를 열 때마다 근무자 이름을 직접 입력해야 제출됩니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    SectionCard {
                        Text("① 안전 문구 확인 체크 (모두 체크해야 제출)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        msgs.forEachIndexed { index, msg ->
                            val checked = index in form.checkedMsgIndices
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        form.checkedMsgIndices = if (checked) form.checkedMsgIndices - index else form.checkedMsgIndices + index
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { on ->
                                        form.checkedMsgIndices = if (on) form.checkedMsgIndices + index else form.checkedMsgIndices - index
                                    },
                                )
                                Text(
                                    msg,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f).padding(top = 12.dp),
                                )
                            }
                        }
                        Text(
                            "체크 ${msgs.indices.count { it in form.checkedMsgIndices }}/${msgs.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (msgs.indices.all { it in form.checkedMsgIndices }) PillGreenFg else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    SectionCard {
                        Text("② 오늘의 안전 체크리스트", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        if (templates.isEmpty()) {
                            Text(
                                "체크리스트 항목이 아직 없습니다. ${roleLabel} 또는 본부 관리자에게 문의하세요.",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        templates.forEach { item ->
                            val checked = item.id in form.checkedIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { form.checkedIds = if (checked) form.checkedIds - item.id else form.checkedIds + item.id }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { on -> form.checkedIds = if (on) form.checkedIds + item.id else form.checkedIds - item.id },
                                )
                                Text(item.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    // 날씨·환경 + 현장 사진
                    // v1.2.29: 날씨 선택 필수 — 초기값 미선택("") · 라벨에 날씨 * 표시 · 미선택 [제출] 시 차단 + 안내 + 스크롤/포커스
                    SectionCard(modifier = Modifier.bringIntoViewRequester(weatherBring)) {
                        Text("③ 오늘의 날씨·환경 (날씨 * · 필수)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        if (weatherError && form.weather.isEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text("날씨를 선택해 주세요.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(8.dp))
                        WEATHER_OPTIONS.chunked(4).forEach { chunk ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 3.dp)) {
                                chunk.forEach { w ->
                                    WeatherChip(
                                        text = w, selected = form.weather == w,
                                        onClick = {
                                            form.weather = if (form.weather == w) "" else w
                                            if (form.weather.isNotEmpty()) weatherError = false
                                        },
                                        modifier = if (w == WEATHER_OPTIONS.first()) Modifier.focusRequester(weatherFocus) else Modifier,
                                    )
                                }
                            }
                        }
                        val photoHint = form.weather in PHOTO_REQUIRED_WEATHERS || form.memo.isNotBlank()
                        if (photoHint) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                if (form.weather in PHOTO_REQUIRED_WEATHERS) "'${form.weather}' 선택 · 특이사항이 있으면 현장 사진을 함께 첨부해 주세요 (선택)"
                                else "특이사항이 적혀 있으면 현장 사진을 함께 첨부해 주세요 (선택)",
                                color = PillAmberFg,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("특이사항·폭설/결빙 사진 (특이사항 있을 때만 첨부)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "평소에는 사진 없이 제출됩니다. 사고·도로 이상·폭설·결빙 등 특이사항이 있을 때만 찍어 주세요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        if (form.photoBase64 != null) {
                            PhotoThumbnail(photoBase64 = form.photoBase64!!, size = 140, onClick = { zoomPhoto = form.photoBase64 })
                            Spacer(Modifier.height(6.dp))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    val uri = PhotoUtils.createCameraUri(context)
                                    pendingCameraUri = uri
                                    takePictureLauncher.launch(uri)
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text("카메라 촬영") }
                            OutlinedButton(
                                onClick = {
                                    pickImageLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text("갤러리 선택") }
                        }
                        if (form.photoBase64 != null) {
                            TextButton(onClick = { form.photoBase64 = null }) {
                                Text("사진 삭제", color = MaterialTheme.colorScheme.error)
                            }
                        }
                        Text(
                            "사진은 자동으로 긴 변 800px·JPEG 압축되어 저장됩니다(무료 한도 유지).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    // ④ 특이사항 메모 + ⑤ 확인완료 입력
                    SectionCard {
                        Text("④ 특이사항 / 건의 메모 (선택)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = form.memo,
                            onValueChange = { form.memo = it },
                            label = { Text("특이사항·건의 (선택 입력)") },
                            placeholder = { Text("예: 폭설로 ○○구간 우회, 타이어 공기압 보충 필요") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 3,
                        )
                        Spacer(Modifier.height(14.dp))
                        Text("⑤ 확인완료 입력 (필수)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "아래 칸에 정확히 \"$CONFIRM_TEXT\" 라고 직접 입력해 주세요.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(4.dp))
                        OutlinedTextField(
                            value = form.confirmInput,
                            onValueChange = { form.confirmInput = it },
                            label = { Text("확인 입력") },
                            placeholder = { Text(CONFIRM_TEXT) },
                            singleLine = true,
                            isError = confirmWrong,
                            supportingText = {
                                when {
                                    confirmOk -> Text("확인 완료되었습니다.", color = PillGreenFg)
                                    confirmWrong -> Text("정확히 '$CONFIRM_TEXT'를 입력해 주세요.", color = MaterialTheme.colorScheme.error)
                                    else -> Text("공백은 자동으로 무시됩니다.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    if (!isSubmitEnabled && templates.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        val hints = buildList {
                            if (form.workerName.isBlank()) add("BP근무자 이름 입력")
                            if (msgsRemaining > 0) add("안전 문구 체크 ${msgsRemaining}개 남음")
                            if (remaining > 0) add("체크리스트 ${remaining}개 남음")
                            if (form.weather.isEmpty()) add("날씨 선택(필수)")
                            if (!confirmOk) add("'$CONFIRM_TEXT' 입력")
                        }
                        Text(
                            "제출하려면: " + hints.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
    }

    zoomPhoto?.let { b64 -> PhotoZoomDialog(photoBase64 = b64, onDismiss = { zoomPhoto = null }) }
}

/* ======================= v1.1.1: 주행 중 안전 뉴스 영상 시청 차단 ======================= */

/** 주행 중 차단 기준 속도(km/h) — 이 값 이상이면 재생을 차단합니다 */
private const val DRIVING_SPEED_KMH = 15f

private fun hasLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

/**
 * 현재 위치 속도를 km/h 로 측정합니다.
 *  - GPS(없으면 NETWORK) 프로바이더로 현재 위치를 요청하고, 위치에 속도(hasSpeed)가 있을 때만 값을 돌려줍니다.
 *  - 권한 없음·위치 꺼짐·시간 초과·속도 없음·SecurityException 등은 모두 null → '정차 중입니다' 확인 체크로 폴백.
 */
private suspend fun measureSpeedKmh(context: Context): Float? {
    if (!hasLocationPermission(context)) return null
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val providers = ArrayList<String>()
    runCatching { if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) providers.add(LocationManager.GPS_PROVIDER) }
    runCatching { if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) providers.add(LocationManager.NETWORK_PROVIDER) }
    for (p in providers) {
        val kmh = currentSpeedKmhOnce(context, lm, p, 6000L)
        if (kmh != null) return kmh
    }
    return null
}

private suspend fun currentSpeedKmhOnce(context: Context, lm: LocationManager, provider: String, timeoutMs: Long): Float? =
    withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine<Float?> { cont ->
            val signal = CancellationSignal()
            cont.invokeOnCancellation { runCatching { signal.cancel() } }
            try {
                LocationManagerCompat.getCurrentLocation(
                    lm, provider, signal, ContextCompat.getMainExecutor(context)
                ) { loc ->
                    if (cont.isActive) {
                        val sp = loc?.speed
                        val kmh = if (loc != null && loc.hasSpeed() && sp != null && !sp.isNaN() && sp >= 0f) sp * 3.6f else null
                        cont.resume(kmh)
                    }
                }
            } catch (e: SecurityException) {
                if (cont.isActive) cont.resume(null)
            } catch (e: Exception) {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

/** 🚫 주행 중(GPS 15km/h 이상) 영상 시청 차단 경고 팝업 */
@Composable
private fun DrivingBlockedDialog(kmh: Float, onDismiss: () -> Unit) {
    val shown = Math.round(kmh * 10f) / 10f
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(16.dp), color = Color.White, contentColor = Color(0xFF111827)) {
            Column(Modifier.padding(18.dp)) {
                Text("🚫 주행 중 영상 시청 차단", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = PillRedFg)
                Spacer(Modifier.height(10.dp))
                Surface(color = PillRedBg, contentColor = PillRedFg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "🚫 주행 중에는 안전 뉴스 영상을 시청할 수 없습니다. 안전한 곳에 정차한 뒤 시청해 주세요.",
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "현재 감지 속도: ${shown} km/h (기준 ${DRIVING_SPEED_KMH.toInt()} km/h 이상)",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = PillRedFg,
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("확인") }
            }
        }
    }
}

/** 정차 확인 체크 폴백 팝업 — 체크해야 [영상 재생] 버튼이 활성화됩니다 */
@Composable
private fun StationaryConfirmDialog(onPlay: () -> Unit, onDismiss: () -> Unit) {
    var checked by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(16.dp), color = Color.White, contentColor = Color(0xFF111827)) {
            Column(Modifier.padding(18.dp)) {
                Text("정차 확인", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Surface(color = PillAmberBg, contentColor = PillAmberFg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "현재 이동 속도를 확인할 수 없습니다. 안전한 곳에 정차 중인가요?",
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { checked = !checked },
                ) {
                    Checkbox(checked = checked, onCheckedChange = { checked = it })
                    Text("네, 정차 중입니다 (운전 중 아님)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(12.dp))
                Button(onClick = onPlay, enabled = checked, modifier = Modifier.fillMaxWidth()) { Text("영상 재생") }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("닫기") }
            }
        }
    }
}

/* ======================= v1.2.21: 차량 권한 상태(알림·GPS) 판정 ======================= */

/** Android 알림 권한 상태 — Android 13+ POST_NOTIFICATIONS 허용 + 시스템 알림 켜짐 → "granted", 아니면 "denied" */
private fun currentNotificationPermissionState(context: Context): String {
    val runtimeGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    } else true
    val enabled = runCatching { NotificationManagerCompat.from(context).areNotificationsEnabled() }.getOrDefault(false)
    return if (runtimeGranted && enabled) "granted" else "denied"
}

/** Android 위치 권한 상태 — 정확/대략 위치 중 하나라도 허용이면 "granted", 아니면 "denied" */
private fun currentLocationPermissionState(context: Context): String {
    val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    return if (fine || coarse) "granted" else "denied"
}

/* ======================= v1.2.22: 필수 권한 게이트 · 권한 유도 배너 · 단계별 안내 ======================= */

/** 앱 설정 화면 열기 (알림·위치 권한을 켜는 곳) */
private fun openAppSettings(context: Context) {
    runCatching {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

/** 홈 상단 권한 유도 배너 카드 (🔔 알림 켜기 · 📍 GPS 켜기) */
@Composable
private fun PermissionBannerCard(
    title: String,
    subtitle: String,
    buttonText: String,
    warning: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (warning) Color(0xFFFFF7E0) else PillBlueBg
    val fg = if (warning) Color(0xFF5A3E00) else Color(0xFF003594)
    Surface(color = bg, contentColor = fg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold)
                Text(subtitle, style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.width(8.dp))
            Button(onClick = onClick) { Text(buttonText, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold) }
        }
    }
}

/** 단계별 권한 안내 블록 (안드로이드 앱 + 웹앱(크롬)) — denied 일 때 화면 안에 펼쳐 보여 줍니다. */
@Composable
private fun AndroidPermissionGuideBlock(kind: String, onOpenSettings: (() -> Unit)? = null) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Column(Modifier.fillMaxWidth().padding(10.dp)) {
            Text("어디서 켜나요?", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(4.dp))
            Text("📱 안드로이드 앱", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold)
            if (kind == "noti") {
                Text(
                    "· 홈 화면의 호남안전ON 아이콘 길게 누르기 → ⓘ 앱 정보 → 알림 → 알림 허용\n· 또는 설정 앱 → 애플리케이션 → 호남안전ON → 알림 → 알림 허용",
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                Text(
                    "· 홈 화면의 호남안전ON 아이콘 길게 누르기 → ⓘ 앱 정보 → 권한 → 위치 → 허용\n· 또는 설정 앱 → 애플리케이션 → 호남안전ON → 권한 → 위치 → 허용",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text("🌐 웹앱(크롬)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold)
            if (kind == "noti") {
                Text("· 크롬 ⋮ → 설정 → 사이트 설정 → 알림 → honam-safety-on.web.app → 허용", style = MaterialTheme.typography.bodySmall)
            } else {
                Text("· 크롬 ⋮ → 설정 → 사이트 설정 → 위치 → honam-safety-on.web.app → 허용", style = MaterialTheme.typography.bodySmall)
            }
            if (onOpenSettings != null) {
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                    Text("⚙ 앱 설정 열기", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** 홈 배너에서 차단 상태일 때 보여 주는 단계별 안내 모달 */
@Composable
private fun AndroidPermissionGuideDialog(kind: String, onDismiss: () -> Unit, onOpenSettings: () -> Unit) {
    SafeDialog(
        onDismissRequest = onDismiss,
        title = if (kind == "noti") "🔔 알림 켜는 방법" else "📍 위치(GPS) 켜는 방법",
        subtitle = "아래 순서대로 설정에서 권한을 켜 주세요.",
        buttons = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("닫기") }
                Button(onClick = { onOpenSettings(); onDismiss() }, modifier = Modifier.weight(1f)) { Text("⚙ 앱 설정 열기") }
            }
        },
    ) {
        AndroidPermissionGuideBlock(kind = kind, onOpenSettings = null)
    }
}

/** v1.2.22: 차량 필수 권한 게이트 화면 — 알림·위치(GPS) 둘 다 허용하기 전까지 홈으로 넘어가지 않습니다. */
@Composable
private fun VehiclePermissionGateScreen(
    vehicleTitle: String,
    notiGranted: Boolean,
    locGranted: Boolean,
    notiDenied: Boolean,
    locDenied: Boolean,
    onRequestNoti: () -> Unit,
    onRequestLoc: () -> Unit,
    onRecheck: () -> Unit,
    onOpenSettings: () -> Unit,
    onLogout: () -> Unit,
    logoutLabel: String,
) {
    Column(Modifier.fillMaxSize()) {
        AppTopBar(
            title = "호남안전ON",
            subtitle = "$vehicleTitle 차량 · 필수 권한 설정",
            onLogout = onLogout,
            logoutLabel = logoutLabel,
        )
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        ) {
            SectionCard {
                Text("🔐", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(4.dp))
                Text("필수 권한을 허용해 주세요", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "안전 알림을 받고 현재 위치 날씨를 보려면 알림과 위치(GPS) 권한을 모두 허용해야 합니다. 허용하면 자동으로 홈 화면으로 넘어갑니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            // 1) 알림 권한 카드
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("🔔 알림 권한", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (notiGranted) StatusPill("허용 완료 ✅", PillGreenBg, PillGreenFg) else StatusPill("미허용", PillRedBg, PillRedFg)
                }
                if (!notiGranted) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (notiDenied) "알림이 꺼져 있습니다. 아래 안내대로 설정에서 알림을 허용해 주세요."
                        else "[알림 허용하기]를 누르고 열리는 팝업에서 [허용]을 눌러 주세요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(6.dp))
                    Button(onClick = onRequestNoti, modifier = Modifier.fillMaxWidth()) { Text("알림 허용하기", fontWeight = FontWeight.Bold) }
                    if (notiDenied) AndroidPermissionGuideBlock(kind = "noti", onOpenSettings = onOpenSettings)
                }
            }
            Spacer(Modifier.height(10.dp))
            // 2) 위치(GPS) 권한 카드
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("📍 위치(GPS) 권한", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (locGranted) StatusPill("허용 완료 ✅", PillGreenBg, PillGreenFg) else StatusPill("미허용", PillRedBg, PillRedFg)
                }
                if (!locGranted) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (locDenied) "위치(GPS)가 꺼져 있습니다. 아래 안내대로 설정에서 위치를 허용해 주세요."
                        else "[위치 허용하기]를 누르고 열리는 팝업에서 [허용]을 눌러 주세요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(6.dp))
                    Button(onClick = onRequestLoc, modifier = Modifier.fillMaxWidth()) { Text("위치 허용하기", fontWeight = FontWeight.Bold) }
                    if (locDenied) AndroidPermissionGuideBlock(kind = "gps", onOpenSettings = onOpenSettings)
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onRecheck, modifier = Modifier.fillMaxWidth()) { Text("다시 확인", fontWeight = FontWeight.Bold) }
            Spacer(Modifier.height(16.dp))
        }
    }
}
