package com.namwon.safetycheck.ui

import androidx.compose.material3.Surface
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.namwon.safetycheck.BuildConfig
import com.namwon.safetycheck.data.Branch
import com.namwon.safetycheck.data.CheckSubmission
import com.namwon.safetycheck.data.DailySchedule
import com.namwon.safetycheck.data.HqAdmin
import com.namwon.safetycheck.data.JoinMessages
import com.namwon.safetycheck.data.NewsView
import com.namwon.safetycheck.data.PhoneUtils
import com.namwon.safetycheck.data.PushReceipt
import com.namwon.safetycheck.data.Role
import com.namwon.safetycheck.data.SafetyPledge
import com.namwon.safetycheck.data.SafetyPledgeRules
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.Session
import com.namwon.safetycheck.data.TimeUtils
import com.namwon.safetycheck.data.Vehicle
import com.namwon.safetycheck.data.MonthlyInspection
import com.namwon.safetycheck.data.INSPECTION_TYPES
import com.namwon.safetycheck.data.inCurrentPeriod
import com.namwon.safetycheck.data.inspectionStatusOf
import com.namwon.safetycheck.util.CsvExporter
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * 본부 관리자(HQ, 최대 3명) 화면.
 * 탭: 현황 / 지사·소팀장(권한·배포 링크) / 본부 관리자 / 체크리스트
 */
@Composable
fun HqDashboardScreen(
    repo: SafetyRepository,
    session: Session,
    onLogout: () -> Unit,
    logoutLabel: String = "로그아웃",
    // v1.2.25: 중대재해 알림 푸시 클릭(go=disaster) → [중대재해] 탭(7번) 직행
    openDisasterOnStart: Boolean = false,
    onConsumedDisaster: () -> Unit = {},
) {
    var sub by remember { mutableStateOf(if (openDisasterOnStart) "disaster" else "summary") }
    var lastSub by remember {
        mutableStateOf(mapOf("status" to "summary", "alert" to "schedule", "inspect" to "ladder", "news" to if (openDisasterOnStart) "disaster" else "news", "manage" to "branches"))
    }
    var showGuide by remember { mutableStateOf(false) }
    // v1.2.27: 하단 내비 5개 고정 탭 + 상단 세부 탭 (현황 / 알림 / 점검 / 뉴스 / 관리)
    //   · 중복이던 [안전 알림] 탭을 [안전 점검스케줄] 하나로 통일(발송 폼 + 하단 점검 항목 관리 접기/펼치기)
    val navGroups = listOf(
        NavGroup("status", "현황", Icons.Default.Home, listOf(SubTabItem("summary", "요약"), SubTabItem("check", "안전체크"), SubTabItem("pledges", "오늘안전다짐"))),
        NavGroup("alert", "알림", Icons.Default.Notifications, listOf(SubTabItem("schedule", "안전 점검스케줄"), SubTabItem("urgentSend", "🚨 긴급 발송"), SubTabItem("history", "발송 내역"))),
        NavGroup("inspect", "점검", Icons.Default.CheckCircle, listOf(SubTabItem("ladder", "사다리 점검"), SubTabItem("blackbox", "블랙박스 점검"), SubTabItem("extinguisher", "차량용 소화기 점검"))),
        NavGroup("news", "뉴스", Icons.Default.List, listOf(SubTabItem("news", "안전뉴스"), SubTabItem("disaster", "중대재해"))),
        NavGroup("manage", "관리", Icons.Default.Settings, listOf(SubTabItem("branches", "지사·소팀장"), SubTabItem("hqAdmins", "본부 관리자"), SubTabItem("security", "보안 잠금"))),
    )
    val groupKey = navGroups.firstOrNull { g -> g.subs.any { it.key == sub } }?.key ?: "status"
    val currentGroup = navGroups.first { it.key == groupKey }

    Scaffold(
        topBar = {
            Column {
                AppTopBar(
                    title = "호남안전ON · 본부",
                    subtitle = joinDistinct(session.name, "본부 관리자(최종관리자)"),
                    onLogout = onLogout,
                    logoutLabel = logoutLabel,
                    onHelp = { showGuide = true },
                )
                AppSubTabRow(currentGroup.subs, sub) { k -> sub = k; lastSub = lastSub + (groupKey to k) }
            }
        },
        bottomBar = {
            AppBottomNav(navGroups, groupKey) { k ->
                if (k != groupKey) {
                    val g = navGroups.first { it.key == k }
                    sub = lastSub[k] ?: g.subs.first().key
                }
            }
        },
    ) { inner ->
        // v1.2.31: 세부 탭 좌우 스와이프 전환 (알림 3 · 점검 3 · 뉴스 2 · 관리 2개 이상 세부 탭)
        SubTabSwipeBox(
            subs = currentGroup.subs,
            selectedKey = sub,
            onSelect = { k -> sub = k; lastSub = lastSub + (groupKey to k) },
            modifier = Modifier.fillMaxSize().padding(inner),
        ) {
            when (sub) {
                "summary" -> HqOverviewTab(
                    repo, "본부 관리자 ${session.name}".trim(), mode = "summary", session = session,
                    onOpenPledges = { sub = "pledges"; lastSub = lastSub + ("status" to "pledges") },
                    onOpenCheck = { sub = "check"; lastSub = lastSub + ("status" to "check") },
                    onOpenInspect = { sub = "ladder"; lastSub = lastSub + ("inspect" to "ladder") },
                )
                "check" -> HqOverviewTab(repo, "본부 관리자 ${session.name}".trim(), mode = "check", onOpenPledges = { sub = "pledges"; lastSub = lastSub + ("status" to "pledges") }, session = session)
                "pledges" -> PledgeAdminTab(repo = repo, onlyBranchId = null, branch = null)
                "branches" -> HqBranchesTab(repo)
                "hqAdmins" -> HqAdminsTab(repo, session, canManage = false)
                "schedule" -> AdminScheduleTab(repo, session) // v1.2.27: 발송 폼 + 점검 항목 관리 통합
                "urgentSend" -> UrgentSendTab(repo, session, onlyBranchId = null)
                "urgentResults", "history" -> UrgentResultsTab(repo, session, onlyBranchId = null)
                "news" -> NewsPreviewTab(repo)
                "disaster" -> MajorDisasterTab(repo) // v1.2.25: ⚠️ 중대재해 알림
                "blackbox" -> InspectionAdminTab(repo = repo, type = "blackbox", onlyBranchId = null, session = session)
                "ladder" -> InspectionAdminTab(repo = repo, type = "ladder", onlyBranchId = null, session = session)
                "extinguisher" -> InspectionAdminTab(repo = repo, type = "extinguisher", onlyBranchId = null, session = session)
                else -> SecurityBlocksTab(repo, session)
            }
        }
    }
    if (showGuide) {
        UserGuideDialog(role = Role.HQ, onDismiss = { showGuide = false })
    }

    // v1.2.25: 중대재해 알림 푸시 클릭으로 진입하면 [중대재해] 탭을 연다
    LaunchedEffect(openDisasterOnStart) {
        if (openDisasterOnStart) {
            sub = "disaster"
            lastSub = lastSub + ("news" to "disaster")
            onConsumedDisaster()
        }
    }
}

// =====================================================================
// 탭 1: 전체 지사 현황 (오늘 / 일별 결과 + 일자별 차량 푸시 수신 현황)
// =====================================================================
private data class OverviewLoad(
    val branches: List<Branch>,
    val vehiclesByBranch: Map<String, List<Vehicle>>,
    val submissions: List<CheckSubmission>,
    val schedules: Map<String, List<DailySchedule>>,
    val receipts: List<PushReceipt>,
    val newsViews: List<NewsView> = emptyList(),
    val inspections: List<MonthlyInspection> = emptyList(),
    // v1.2.33: 오늘안전다짐 — 접힘 차량 카드 주간/야간 다짐 칩
    val pledges: List<SafetyPledge> = emptyList(),
)

@Composable
fun HqOverviewTab(
    repo: SafetyRepository,
    requesterLabel: String = "본부 관리자",
    onOpenPledges: () -> Unit = {},
    mode: String = "check", // v1.2.36: "summary" 요약 | "check" 안전체크
    onOpenCheck: () -> Unit = {},
    onOpenInspect: () -> Unit = {},
    session: Session? = null,
) {
    val context = LocalContext.current
    var date by remember { mutableStateOf(TimeUtils.today()) }
    var branches by remember { mutableStateOf<List<Branch>>(emptyList()) }
    var vehiclesByBranch by remember { mutableStateOf<Map<String, List<Vehicle>>>(emptyMap()) }
    var submissions by remember { mutableStateOf<List<CheckSubmission>>(emptyList()) }
    var schedules by remember { mutableStateOf<Map<String, List<DailySchedule>>>(emptyMap()) }
    var receipts by remember { mutableStateOf<List<PushReceipt>>(emptyList()) }
    // v1.1.1: 날짜별 차량 안전 뉴스 시청 기록
    var newsViews by remember { mutableStateOf<List<NewsView>>(emptyList()) }
    // v1.2.0: 3종 정기점검 기록 + 소팀 필터(전체/각 소팀명)
    var inspections by remember { mutableStateOf<List<MonthlyInspection>>(emptyList()) }
    // v1.2.33: 오늘안전다짐(그 날짜 주간·야간) — 접힘 차량 카드 칩
    var pledges by remember { mutableStateOf<List<SafetyPledge>>(emptyList()) }
    var branchFilter by remember { mutableStateOf("all") }
    var loading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    // v1.2.20: [기기 초기화] 완료 안내 (초록 배너)
    var info by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var zoomPhoto by remember { mutableStateOf<String?>(null) }
    // v1.2.2: [로그인 기록] 팝업 대상 차량
    var logTarget by remember { mutableStateOf<Vehicle?>(null) }
    // v1.2.20: 1차량 = 1기기 잠금 — 본부/마스터 [기기 초기화] 확인 다이얼로그 대상 차량
    var resetTarget by remember { mutableStateOf<Vehicle?>(null) }
    val scope = rememberCoroutineScope()
    var csvMode by remember { mutableStateOf("daily") } // "daily" | "monthly"
    var csvBusy by remember { mutableStateOf(false) }
    var csvError by remember { mutableStateOf<String?>(null) }
    // v1.2.8: 소팀 카드 접기/펼치기(아코디언) — 소팀이 2곳 이상이면 첫 소팀만 펼치고 나머지는 접힘
    var collapsedBranches by remember { mutableStateOf<Set<String>>(emptySet()) }
    var accordionInit by remember { mutableStateOf(false) }
    // v1.2.9: 실시간 조회 절약 모드 (system_config/security_policy.economyMode · 없으면 기본 ON)
    var economyMode by remember { mutableStateOf(true) }
    // v1.2.21: 컴팩트 아코디언 — 펼친 차량 ID 집합 (기본 모두 접힘 · 요약 2줄)
    var expandedVehicleIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    // v1.2.31: 수동 [🔄 업데이트 알림 보내기] — 최신 버전명 · 확인 다이얼로그
    var latestVersionName by remember { mutableStateOf("") }
    var showUpdateConfirm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { latestVersionName = runCatching { repo.getAppRelease()?.latestVersionName }.getOrNull().orEmpty() }

    LaunchedEffect(Unit) {
        runCatching {
            repo.observeSecurityPolicy().collect { p -> economyMode = p?.economyMode ?: true }
        }
    }

    // v1.2.26: 정기점검 3종 실시간 구독 — 관리자·차량 점검 기록 삭제/제출/수정 즉시 현황 배지·소팀 요약 갱신
    //  (점검 현황은 접힌 소팀 요약에도 표시되므로 절약 모드와 무관하게 이번 달·분기 결과만 구독)
    LaunchedEffect(Unit) {
        runCatching {
            repo.observeInspectionsForOverview(null).collect { list -> inspections = list }
        }
    }

    LaunchedEffect(date, reloadKey) {
        loading = true
        message = null
        // v1.2.28: 날짜 변경·탭 전환으로 인한 코루틴 정상 취소(CancellationException)는 에러 배너로 표시하지 않음
        runCatchingCancellable {
            val bs = repo.listBranches()
            val vMap = bs.associate { b -> b.id to repo.listVehicles(b.id) }
            val subs = repo.listSubmissionsOnDate(date)
            // v1.2.4: 그날 알림 회차 전체(주간·야간 등 여러 건) — 차량별 X / N회 완료 배지에 사용
            val schedMap = bs.filter { it.active }.associate { b ->
                b.id to runCatching { repo.listSchedulesOnDate(b.id, date) }.getOrDefault(emptyList())
            }
            val recs = runCatching { repo.listPushReceiptsOnDate(date) }.getOrDefault(emptyList())
            val nvs = runCatching { repo.listNewsViewsOnDate(date) }.getOrDefault(emptyList())
            val insps = runCatching { repo.listInspectionsForOverview(null) }.getOrDefault(emptyList())
            // v1.2.33: 오늘안전다짐(그 날짜 주간·야간) — 접힘 차량 카드 칩
            val pls = runCatching { repo.listPledgesOnDate(date) }.getOrDefault(emptyList())
            OverviewLoad(bs, vMap, subs, schedMap, recs, nvs, insps, pls)
        }.onSuccess { load ->
            branches = load.branches
            vehiclesByBranch = load.vehiclesByBranch
            submissions = load.submissions
            schedules = load.schedules
            receipts = load.receipts
            newsViews = load.newsViews
            inspections = load.inspections
            pledges = load.pledges
            // v1.2.8: 첫 로드 시 아코디언 기본 상태 — 2곳 이상이면 첫 소팀만 펼치고 나머지는 접힘
            if (!accordionInit) {
                val activeIds = load.branches.filter { it.active }.map { it.id }
                collapsedBranches = if (activeIds.size > 1) activeIds.drop(1).toSet() else emptySet()
                accordionInit = true
            }
        }.onFailure { message = it.message ?: "데이터를 불러오지 못했습니다." }
        loading = false
    }

    val allActiveBranches = branches.filter { it.active }
    // v1.2.9: 절약 모드에서 실시간 구독할 "펼쳐진 소팀" 목록 (필터 선택 시 그 소팀만, 전체 보기면 접히지 않은 소팀만)
    val expandedBranchIds = if (branchFilter != "all") allActiveBranches.filter { it.id == branchFilter }.map { it.id }
        else allActiveBranches.filter { it.id !in collapsedBranches }.map { it.id }
    val expandedKey = expandedBranchIds.joinToString(",")

    // v1.2.9: 절약 모드 ON → 접혀 있는 소팀의 차량·일정·제출·수신 기록 실시간 구독을 끄고, 펼친 소팀만 구독
    //          OFF → v1.2.8과 같은 전체 지사 실시간 구독
    LaunchedEffect(economyMode, date, expandedKey) {
        if (!economyMode) {
            // v1.2.2: 전체 차량 실시간 구독 — 차량 로그인/로그아웃 즉시 로그인 상태 배지 자동 반영
            launch { runCatching { repo.observeAllVehicles().collect { list -> vehiclesByBranch = list.groupBy { it.branchId } } } }
            // v1.2.6: 그날 알림 일정·제출·푸시 수신 실시간 구독 — 관리자 [삭제]·차량 제출·수신 즉시 X / N회·회차 배지·수신 현황이 새로고침 없이 갱신
            launch { runCatching { repo.observeSchedulesOnDate(date).collect { list -> schedules = list.groupBy { it.branchId } } } }
            launch { runCatching { repo.observeSubmissionsOnDate(date).collect { list -> submissions = list } } }
            launch { runCatching { repo.observePushReceiptsOnDate(date).collect { list -> receipts = list } } }
            // v1.2.33: 오늘안전다짐 실시간 구독 (전체) — 접힘 카드 다짐 칩 즉시 갱신
            launch { runCatching { repo.observePledgesOnDate(date).collect { list -> pledges = list } } }
        } else {
            expandedBranchIds.forEach { bid ->
                launch { runCatching { repo.observeVehicles(bid).collect { list -> vehiclesByBranch = vehiclesByBranch + (bid to list) } } }
                launch { runCatching { repo.observeSchedulesOfBranchOnDate(bid, date).collect { list -> schedules = schedules + (bid to list) } } }
                launch { runCatching { repo.observeSubmissionsOfBranchOnDate(bid, date).collect { list -> submissions = submissions.filter { it.branchId != bid } + list } } }
                launch { runCatching { repo.observePushReceiptsOfBranchOnDate(bid, date).collect { list -> receipts = receipts.filter { it.branchId != bid } + list } } }
                // v1.2.33: 오늘안전다짐 실시간 구독(펼친 소팀만) — 접힌 소팀은 구독 안 함(무료 한도 절약)
                launch { runCatching { repo.observePledgesOfBranchOnDate(bid, date).collect { list -> pledges = pledges.filter { it.branchId != bid } + list } } }
            }
        }
    }

    val activeBranches = if (branchFilter == "all") allActiveBranches else allActiveBranches.filter { it.id == branchFilter }
    val activeVehicles = activeBranches.flatMap { vehiclesByBranch[it.id] ?: emptyList() }.filter { it.active }
    // v1.2.31: 구버전 차량 식별(최신 버전 기준) — 현재 선택 범위/소팀별 집계
    val effectiveLatest = latestVersionName.ifBlank { BuildConfig.VERSION_NAME }
    val outdatedInScope = activeVehicles.filter { it.isAppVersionOutdated(effectiveLatest) }
    val outdatedBranchCounts = allActiveBranches.map { b ->
        b to (vehiclesByBranch[b.id] ?: emptyList()).filter { it.active && it.isAppVersionOutdated(effectiveLatest) }.size
    }.filter { it.second > 0 }
    val activeVehicleIds = activeVehicles.map { it.id }.toSet()
    val receiptByVehicle = receipts.associateBy { it.vehicleId }
    // v1.1.1: 차량별 안전 뉴스 시청 기록 (안전뉴스 X/4건 (Y회) 배지 · v1.2.16)
    val newsViewByVehicle = newsViews.associateBy { it.vehicleId }
    // v1.2.33: 접힘 차량 카드 주간/야간 안전다짐 칩 — 현재 선택(소팀 필터) 범위
    val pledgeMap = SafetyPledgeRules.mapPledges(pledges.filter { p -> activeBranches.any { it.id == p.branchId } })
    val submissionsByVehicle = submissions.groupBy { it.vehicleId }
    val total = activeVehicles.size
    // v1.2.8: 상단 전체 제출 현황도 회차 기준 — 실제 미제출 회차가 있는 차량은 제출로 세지 않는다(모순 수정)
    // v1.2.10: 그날 이 차량 대상 스케줄이 0건이면 '미제출'이 아니라 '발송 알림 없음'(회색)으로 따로 집계
    val roundsByVehicle = activeVehicles.associate { v ->
        v.id to vehicleRoundsOf(repo, v.branchId, date, v.id, schedules[v.branchId] ?: emptyList(), submissionsByVehicle[v.id] ?: emptyList())
    }
    val noAlarm = activeVehicles.count { (roundsByVehicle[it.id] ?: emptyList()).isEmpty() }
    val targetTotal = total - noAlarm
    val done = activeVehicles.count { v ->
        val vRounds = roundsByVehicle[v.id] ?: emptyList()
        val vst = roundStatusSummary(vRounds)
        vRounds.isNotEmpty() && vst.unsubmitted == 0 && vst.submittedAny > 0
    }
    // v1.2.18: 수신(제출) 판정도 현재 살아 있는 회차에 짝지어진 제출만 인정(삭제된 회차의 예전 제출 제외)
    val submittedIds = roundsByVehicle.filterValues { rounds -> rounds.any { it.submission != null } }.keys
        .filter { it in activeVehicleIds }.toSet()
    val receivedCount = activeVehicles.count { it.id in receiptByVehicle }
    val sentVehicleIds = activeVehicles.filter { v -> (schedules[v.branchId] ?: emptyList()).any { it.isSent } }.map { it.id }.toSet()
    val notReceivedCount = sentVehicleIds.count { it !in receiptByVehicle && it !in submittedIds }
    val rate = if (targetTotal == 0) 0f else done.toFloat() / targetTotal

    // ---- v1.2.36: 현황 > 요약 — KPI 3칸(안전체크 · 안전다짐 · 정기점검) + 구버전 배너 + 날씨 1줄 + 오늘의 안전문화 + 소팀 요약 ----
    if (mode == "summary") {
        val nowRoundS = SafetyPledgeRules.roundAt(System.currentTimeMillis())
        val shiftsS = if (date == TimeUtils.today() && nowRoundS.shiftDate == date) listOf(nowRoundS.shift) else listOf("day", "night")
        var pDoneS = 0
        var pTotalS = 0
        for (v in activeVehicles) for (sh in shiftsS) {
            pTotalS += 1
            if (pledgeMap["${v.branchId}_${v.id}_${date}_${sh}"] != null) pDoneS += 1
        }
        val inspDoneS = activeVehicles.count { v ->
            val mine = inspections.filter { it.vehicleId == v.id }
            INSPECTION_TYPES.all { t -> inspectionStatusOf(mine.inCurrentPeriod(t.key)) == "done" }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(TimeUtils.dayLabel(date) + " 요약", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = { com.namwon.safetycheck.data.QueryCache.clear(); reloadKey++ }) { Icon(Icons.Default.Refresh, contentDescription = "새로고침") }
            }
            MessageBanner(message)
            if (loading) { LinearProgressIndicator(Modifier.fillMaxWidth()); Spacer(Modifier.height(6.dp)) }
            ManagerKpiRow(
                checkDone = done, checkTotal = targetTotal, pledgeDone = pDoneS, pledgeTotal = pTotalS,
                inspectDone = inspDoneS, inspectTotal = activeVehicles.size,
                onCheck = onOpenCheck, onPledge = onOpenPledges, onInspect = onOpenInspect,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            // 구버전 N대 — 1대 이상 있을 때만 얇은 1줄 배너 (0대면 완전히 숨김)
            OutdatedOneLineBanner(
                count = outdatedInScope.size,
                onSend = { if (outdatedInScope.isNotEmpty()) showUpdateConfirm = true },
                modifier = Modifier.padding(bottom = 8.dp),
            )
            // v1.2.36(추가): 오늘 날씨 1줄 카드 — 대원 홈과 동일한 기존 GPS 날씨 모듈 재사용
            val weather = rememberWeatherState()
            var showWeatherDetail by remember { mutableStateOf(false) }
            WeatherOneLineCard(state = weather, onOpenDetail = { showWeatherDetail = true }, modifier = Modifier.padding(bottom = 8.dp))
            if (showWeatherDetail) WeatherDetailDialog(state = weather, onDismiss = { showWeatherDetail = false })
            Spacer(Modifier.height(2.dp))
            SafetyCultureCard(compact = true, onGoNews = null)
            Spacer(Modifier.height(8.dp))
            if (!allActiveBranches.isEmpty() && activeBranches.isEmpty()) EmptyHint("등록된 지사가 없습니다. [지사·소팀장] 탭에서 먼저 등록하세요.")
            allActiveBranches.forEach { branch ->
                val vehicles = (vehiclesByBranch[branch.id] ?: emptyList()).filter { it.active }
                val branchSubs = submissions.filter { it.branchId == branch.id }
                val subsByVehicle = branchSubs.groupBy { it.vehicleId }
                val dayScheds = schedules[branch.id] ?: emptyList()
                val brSum = branchRoundSummary(repo, branch.id, date, vehicles, dayScheds, subsByVehicle)
                val brBadge = branchStatusBadge(brSum, hasSchedule = dayScheds.isNotEmpty())
                Spacer(Modifier.height(8.dp))
                SectionCard(Modifier.clickable { onOpenCheck() }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(branch.displayTeamName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("${vehicles.size}대 · 안전메시지 체크 ${brSum.doneSlots}/${brSum.sentSlots}회 완료 · 미제출 ${brSum.unsubmittedVehicles}대", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusPill(brBadge.text, brBadge.bg, brBadge.fg)
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = onOpenCheck, modifier = Modifier.fillMaxWidth()) { Text("안전체크에서 보기 →") }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
        if (showUpdateConfirm && outdatedInScope.isNotEmpty()) {
            AlertDialog(
                onDismissRequest = { showUpdateConfirm = false },
                title = { Text("구버전 전체 업데이트 알림") },
                text = { Text("구버전 차량 ${outdatedInScope.size}대(${outdatedInScope.joinToString(", ") { it.displayCallSign }})에 최신 버전 업데이트 알림을 보냅니다. 다음 스케줄러 실행(1분 이내)에 1회 발송됩니다.") },
                confirmButton = {
                    Button(onClick = {
                        showUpdateConfirm = false
                        scope.launch {
                            repo.requestManualUpdateNotice(outdatedInScope.map { it.id }, requesterLabel)
                                .onSuccess { info = "구버전 ${it}대에 업데이트 알림을 요청했습니다. 다음 실행(1분 이내)에 1회 발송됩니다."; message = null }
                                .onFailure { message = it.message ?: "업데이트 알림을 요청하지 못했습니다."; info = null }
                        }
                    }) { Text("업데이트 알림 보내기", fontWeight = FontWeight.Bold) }
                },
                dismissButton = { TextButton(onClick = { showUpdateConfirm = false }) { Text("취소") } },
            )
        }
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { date = TimeUtils.minusDay(date) }) { Text("◀ 이전날") }
            Text(
                TimeUtils.dayLabel(date),
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                fontWeight = FontWeight.Bold,
            )
            OutlinedButton(onClick = { date = TimeUtils.plusDays(date, 1) }) { Text("다음날 ▶") }
        }
        // v1.2.9: 절약 모드 상태 표시 — 접힌 소팀은 실시간 구독을 하지 않습니다 (탭해서 펼치면 그 소팀만 구독)
        if (allActiveBranches.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                if (economyMode) "⚡ 절약 모드 ON — 펼친 소팀 ${expandedBranchIds.size}/${allActiveBranches.size}곳만 실시간 구독 (접힌 소팀 ${allActiveBranches.size - expandedBranchIds.size}곳 구독 안 함)"
                else "● 실시간 전체 구독 — 절약 모드 OFF (소팀 ${allActiveBranches.size}곳 모두 구독)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (economyMode) PillGreenFg else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // v1.2.0: 소팀 필터 칩 (전체 + 각 소팀명) — 전체 선택 시에도 소팀별 섹션으로 구분
        if (allActiveBranches.size > 1) {
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HqFilterChip("전체", branchFilter == "all") { branchFilter = "all" }
                allActiveBranches.forEach { b -> HqFilterChip(b.displayTeamName, branchFilter == b.id) { branchFilter = b.id } }
            }
        }
        // v1.2.8: 전체 펼치기 / 전체 접기 토글 (소팀이 2곳 이상이고 '전체' 볼 때)
        if (allActiveBranches.size > 1 && branchFilter == "all") {
            val allCollapsed = allActiveBranches.all { it.id in collapsedBranches }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "소팀 ${allActiveBranches.size}곳 · 소팀 머리글을 눌러 접기/펼치기",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = {
                    collapsedBranches = if (allCollapsed) emptySet() else allActiveBranches.map { it.id }.toSet()
                }) { Text(if (allCollapsed) "전체 펼치기" else "전체 접기") }
            }
        }
        // v1.2.21: 차량 카드 컴팩트 아코디언 — 기본 접힘 요약 · [전체 펼치기]/[전체 접기]
        if (activeVehicles.isNotEmpty()) {
            val allVehiclesExpanded = activeVehicles.all { it.id in expandedVehicleIds }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "차량 카드 — 접힌 요약 · ▼ 누르면 상세",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = {
                    expandedVehicleIds = if (allVehiclesExpanded) emptySet() else activeVehicles.map { it.id }.toSet()
                }) { Text(if (allVehiclesExpanded) "전체 접기" else "전체 펼치기") }
            }
        }
        Spacer(Modifier.height(8.dp))
        MessageBanner(message)
        MessageBanner(info, isError = false)
        // v1.2.33: 오늘안전다짐 상단 간략 안내 박스 + [내역 보기 →] 바로가기
        Spacer(Modifier.height(8.dp))
        PledgeNoticeCard(onOpen = onOpenPledges)
        Spacer(Modifier.height(8.dp))
        if (loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
        }

        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("전체 제출 현황", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = { reloadKey++ }) { Icon(Icons.Default.Refresh, contentDescription = "새로고침") }
            }
            Text(
                "${date} · 등록 차량 ${total}대 · 발송 대상 ${targetTotal}대 중 ${done}대 제출 (${(rate * 100).toInt()}%)",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(progress = { rate }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
            Text(
                "미제출 ${targetTotal - done}대 · 발송 알림 없음 ${noAlarm}대 · 지사 ${activeBranches.size}곳",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "대상 ${total}대 · 수신 ${receivedCount}대 · 제출 ${done}대 · 미수신 ${notReceivedCount}대",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                "가입 완료 ${activeVehicles.count { it.joinCompleted }}대 · 미가입 ${activeVehicles.count { !it.joinCompleted }}대 · 로그인 중 ${activeVehicles.count { it.isLoggedIn }}대",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "수신 = 푸시 수신·알림 열람·체크리스트 화면 열기 기록 있음 / 미수신 = 발송 완료 후 수신 기록 없음(발송 전 소팀 제외) · 날짜를 바꿔가며 그날 차량 수신 현황을 확인하세요",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WeatherChip(text = "일별 엑셀", selected = csvMode == "daily", onClick = { csvMode = "daily"; csvError = null })
                WeatherChip(text = "월별 엑셀", selected = csvMode == "monthly", onClick = { csvMode = "monthly"; csvError = null })
            }
            if (csvMode == "monthly") {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { date = TimeUtils.plusMonths(date, -1); csvError = null }) { Text("◀ 이전 달") }
                    Text(
                        TimeUtils.monthLabel(date),
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        fontWeight = FontWeight.Bold,
                    )
                    OutlinedButton(onClick = { date = TimeUtils.plusMonths(date, 1); csvError = null }) { Text("다음 달 ▶") }
                }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                enabled = !csvBusy,
                onClick = {
                    val monthly = csvMode == "monthly"
                    val dates = if (monthly) {
                        TimeUtils.daysOfMonth(date).filter { it <= TimeUtils.today() }
                    } else listOf(date)
                    if (dates.isEmpty()) {
                        csvError = "아직 데이터가 없는 달입니다. [이전 달]을 눌러 지난달을 선택하세요."
                        return@OutlinedButton
                    }
                    csvBusy = true
                    csvError = null
                    scope.launch {
                        runCatching {
                            val bs = activeBranches
                            val vs = activeVehicles
                            val data = coroutineScope {
                                dates.map { d -> async { d to repo.loadCsvDayData(d, bs) } }.awaitAll().toMap()
                            }
                            val csv = CsvExporter.buildPeriodCsv(dates, bs, vs, data)
                            val key = if (monthly) TimeUtils.monthKey(date) else date
                            CsvExporter.shareCsv(context, CsvExporter.periodFileName(null, key), csv)
                        }.onFailure { csvError = it.message ?: "CSV를 만들지 못했습니다." }
                        csvBusy = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    when {
                        csvBusy -> "엑셀(CSV) 만드는 중…"
                        csvMode == "monthly" -> "${TimeUtils.monthLabel(date)} 월별 엑셀(CSV) 다운로드"
                        else -> "$date 일별 엑셀(CSV) 다운로드"
                    } + if (activeBranches.size > 1) " · 전체 지사" else ""
                )
            }
            MessageBanner(csvError)
        }

        if (!loading && activeBranches.isEmpty()) {
            EmptyHint("등록된 지사가 없습니다. [지사·소팀장] 탭에서 먼저 등록하세요.")
        }

        // v1.2.31: 마스터·본부 수동 [🔄 업데이트 알림 보내기] — 현재 선택(소팀 필터 칩) 범위의 구버전 차량 전체에 일괄 요청
        if (activeBranches.isNotEmpty()) {
            val scopeName = if (branchFilter == "all") "전체" else (activeBranches.firstOrNull()?.displayTeamName ?: "선택 소팀")
            Spacer(Modifier.height(8.dp))
            SectionCard {
                Text(
                    if (outdatedInScope.isNotEmpty()) "구버전 차량 ${outdatedInScope.size}대 · 소팀 ${outdatedBranchCounts.size}곳" else "구버전 차량 없음 (모두 최신 버전)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (outdatedInScope.isNotEmpty()) PillAmberFg else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (outdatedBranchCounts.isNotEmpty()) {
                    Text(
                        "구버전 보유 소팀: " + outdatedBranchCounts.joinToString(" · ") { "${it.first.displayTeamName} ${it.second}대" } + " — 위 소팀 필터 칩으로 소팀별 선택",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { if (outdatedInScope.isNotEmpty()) showUpdateConfirm = true },
                    enabled = outdatedInScope.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("🔄 " + (if (branchFilter == "all") "" else "$scopeName ") + "구버전 전체 업데이트 알림 (${outdatedInScope.size}대)", fontWeight = FontWeight.Bold)
                }
            }
        }

        activeBranches.forEach { branch ->
            val vehicles = (vehiclesByBranch[branch.id] ?: emptyList()).filter { it.active }
            val branchSubs = submissions.filter { it.branchId == branch.id }
            val subsByVehicle = branchSubs.groupBy { it.vehicleId }
            val dayScheds = schedules[branch.id] ?: emptyList()
            val branchSchedule = repo.pickScheduleOnDate(dayScheds) ?: dayScheds.firstOrNull()
            // v1.2.8: 실제 회차 기준 상태 배지 — '전원 제출'과 '미제출 1' 모순 수정
            val brSum = branchRoundSummary(repo, branch.id, date, vehicles, dayScheds, subsByVehicle)
            val brBadge = branchStatusBadge(brSum, hasSchedule = dayScheds.isNotEmpty())
            val collapsed = branchFilter == "all" && branch.id in collapsedBranches
            val (iDone, iIssue, iNone) = inspectionStatusCounts(vehicles, inspections)
            Spacer(Modifier.height(10.dp))
            SectionCard {
                // ---- 소팀 카드 헤더 (누르면 접기/펼치기) ----
                Row(
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable {
                        collapsedBranches = if (branch.id in collapsedBranches) collapsedBranches - branch.id else collapsedBranches + branch.id
                    },
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(branch.displayTeamName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            if (branch.hasManager) "소팀장 ${branch.managerDisplayTitle} · ${PhoneUtils.pretty(branch.managerPhone ?: "")}"
                            else "소팀장 미지정",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        // v1.2.0/v1.2.8: 소팀별 정기점검 요약 배지 — 대상 N대 · 완료 X · 불량 Y · 미제출 Z
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(50),
                        ) {
                            Text(
                                "정기점검 · 대상 ${vehicles.size}대 · 완료 $iDone · 불량 $iIssue · 미제출 $iNone",
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            when {
                                branchSchedule == null -> "알림 일정 없음 (미발송)"
                                branchSchedule.isSent -> "알림 ${branchSchedule.time} 발송 완료" + (branchSchedule.sentAt?.let { " " + TimeUtils.formatClock(it) } ?: "")
                                branchSchedule.isMissed -> "알림 ${branchSchedule.time} 놓침"
                                else -> "알림 ${branchSchedule.time} 예정 (아직 발송 전)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = when {
                                branchSchedule?.isSent == true -> PillGreenFg
                                branchSchedule?.isMissed == true -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (collapsed) {
                            Text(
                                "안전메시지 체크 ${brSum.doneSlots} / ${brSum.sentSlots}회 완료 · 미제출 ${brSum.unsubmittedVehicles}대 · 예정 ${brSum.pendingSlots}회" +
                                    (if (vehicles.size - brSum.targetVehicles > 0) " · 발송 알림 없음 ${vehicles.size - brSum.targetVehicles}대" else ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        StatusPill(brBadge.text, brBadge.bg, brBadge.fg)
                        Spacer(Modifier.height(4.dp))
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(8.dp)) {
                            Text(
                                if (collapsed) "▼" else "▲",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                if (!collapsed) {
                    Text(
                        "정기점검(블랙박스·사다리 이번 달 · 소화기 이번 분기) 3종 모두 제출 시 '완료', 불량 1건 이상은 '불량'",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { if (brSum.targetVehicles == 0) 0f else brSum.submittedVehicles.toFloat() / brSum.targetVehicles },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    // v1.2.31: 소팀별 오늘의 알림 카드 — 기본 접힘 아코디언(본부·마스터도 동일)
                    TodayNoticeAccordion(
                        schedules = dayScheds,
                        vehicles = vehicles,
                        title = if (date == TimeUtils.today()) "오늘의 알림" else TimeUtils.dateTitle(date) + "의 알림",
                        isToday = date == TimeUtils.today(),
                        stateKey = "hq:${branch.id}:$date",
                    )
                    Spacer(Modifier.height(10.dp))
                    if (vehicles.isEmpty()) {
                        EmptyHint("등록된 차량이 없습니다.")
                    }
                    vehicles.sortedBy { it.callsign }.forEachIndexed { idx, v ->
                        if (idx > 0) {
                            Spacer(Modifier.height(10.dp))
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                            Spacer(Modifier.height(10.dp))
                        }
                        // v1.2.8: 항목별 구역 분리 카드(헤더 · 안전메시지 체크 · 정기점검 · 안전뉴스 · 마지막 제출)
                        VehicleCardSections(
                            repo = repo,
                            branchId = branch.id,
                            date = date,
                            branchName = branch.displayTeamName,
                            vehicle = v,
                            schedules = dayScheds,
                            submissions = subsByVehicle[v.id] ?: emptyList(),
                            receipt = receiptByVehicle[v.id],
                            newsView = newsViewByVehicle[v.id],
                            inspections = inspections.filter { it.vehicleId == v.id },
                            onLoginLog = { logTarget = v },
                            onPhotoZoom = { zoomPhoto = it },
                            // v1.2.20: 현황 차량 카드에서 본부/마스터도 [기기 초기화] 가능
                            onResetDevice = { resetTarget = v },
                            // v1.2.21: 컴팩트 아코디언(기본 접힘) · [재로그인 알림] 결과 안내
                            expanded = v.id in expandedVehicleIds,
                            onToggle = {
                                expandedVehicleIds = if (v.id in expandedVehicleIds) expandedVehicleIds - v.id else expandedVehicleIds + v.id
                            },
                            onReloginNotice = { ok, text -> if (ok) { info = text; message = null } else { message = text; info = null } },
                            // v1.2.31: 개별 카드 [🔄 업데이트 알림 보내기] — 본부/마스터 요청자 표시
                            requestedBy = requesterLabel,
                            // v1.2.33: 접힘 카드 주간/야간 다짐 칩
                            pledges = SafetyPledgeRules.pledgesForVehicleDay(pledgeMap, branch.id, v.id, date),
                            session = session,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    zoomPhoto?.let { b64 ->
        PhotoZoomDialog(photoBase64 = b64, onDismiss = { zoomPhoto = null })
    }
    logTarget?.let { v -> VehicleLoginLogDialog(repo, v) { logTarget = null } }
    // v1.2.31: 구버전 전체 업데이트 알림 확인 다이얼로그
    if (showUpdateConfirm && outdatedInScope.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showUpdateConfirm = false },
            title = { Text("구버전 전체 업데이트 알림") },
            text = { Text("선택 범위의 구버전 차량 ${outdatedInScope.size}대(${outdatedInScope.joinToString(", ") { it.displayCallSign }})에 최신 버전 업데이트 알림을 보냅니다. 다음 스케줄러 실행(1분 이내)에 1회 발송됩니다.") },
            confirmButton = {
                Button(onClick = {
                    showUpdateConfirm = false
                    scope.launch {
                        repo.requestManualUpdateNotice(outdatedInScope.map { it.id }, requesterLabel)
                            .onSuccess { info = "구버전 ${it}대에 업데이트 알림을 요청했습니다. 다음 실행(1분 이내)에 1회 발송됩니다."; message = null }
                            .onFailure { message = it.message ?: "업데이트 알림을 요청하지 못했습니다."; info = null }
                    }
                }) { Text("업데이트 알림 보내기", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showUpdateConfirm = false }) { Text("취소") } },
        )
    }
    // v1.2.20: [기기 초기화] — 기기 고정을 해제해 다음 로그인하는 기기 1대로 다시 고정
    resetTarget?.let { v ->
        AlertDialog(
            onDismissRequest = { resetTarget = null },
            title = { Text("기기 초기화") },
            text = { Text("이 차량의 기기 연결을 초기화합니다. 다음 로그인하는 기기 1대로 다시 고정됩니다.") },
            confirmButton = {
                Button(onClick = {
                    val target = v
                    resetTarget = null
                    scope.launch {
                        repo.resetVehicleDevice(target.id)
                            .onSuccess { info = "기기 연결을 초기화했습니다. 다음 로그인하는 기기 1대로 다시 고정됩니다."; message = null }
                            .onFailure { message = it.message ?: "기기 초기화 실패"; info = null }
                    }
                }) { Text("기기 초기화", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { resetTarget = null }) { Text("취소") } },
        )
    }
}

// =====================================================================
// 탭 2: 지사 / 소팀장 권한 + APK 배포 링크
// =====================================================================
@Composable
fun HqBranchesTab(repo: SafetyRepository) {
    val scope = rememberCoroutineScope()
    var branches by remember { mutableStateOf<List<Branch>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var showNew by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Branch?>(null) }
    var revokeTarget by remember { mutableStateOf<Branch?>(null) }
    var deleteTarget by remember { mutableStateOf<Branch?>(null) }
    var linkTarget by remember { mutableStateOf<Branch?>(null) }
    // v1.2.16: 마스터/본부가 소팀장 PIN 4자리를 **방금 지정·저장한 직후** 초대 문자에 넣기 위한 메모리 평문 PIN (branchId → PIN).
    //  Firestore branches 에는 managerPinHash(SHA-256)만 저장되어 복원할 수 없으므로 이 화면이 살아 있는 동안(직후)에만 포함합니다.
    var recentPins by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var apkUrl by remember { mutableStateOf(SafetyRepository.DEFAULT_APK_DOWNLOAD_URL) }
    var apkSaving by remember { mutableStateOf(false) }

    // 실시간 목록 (승인 요청/변경 즉시 반영)
    LaunchedEffect(Unit) {
        runCatching {
            repo.observeBranches().collect { branches = it }
        }
    }
    LaunchedEffect(reloadKey) {
        apkUrl = runCatching { repo.getApkDownloadUrl() }
            .getOrDefault(SafetyRepository.DEFAULT_APK_DOWNLOAD_URL)
    }
    // 배포 링크 창을 열 때마다 최신 링크를 다시 확인 (방금 권한을 넣은 직후에도 빈 링크로 열리지 않도록)
    LaunchedEffect(linkTarget) {
        if (linkTarget != null) {
            apkUrl = runCatching { repo.getApkDownloadUrl() }
                .getOrDefault(SafetyRepository.DEFAULT_APK_DOWNLOAD_URL)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        MessageBanner(message)
        MessageBanner(info, isError = false)

        // ---- APK 배포 링크 설정 ----
        SectionCard {
            Text("APK 배포 링크 (가입·배포 문자에 자동 포함)", fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                "GitHub Releases 에 업로드한 APK 다운로드 주소를 붙여넣으세요. (예: https://github.com/<계정>/<저장소>/releases/download/v1.0/app-debug.apk)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = apkUrl,
                onValueChange = { apkUrl = it },
                label = { Text("APK 다운로드 URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Button(
                enabled = !apkSaving,
                onClick = {
                    apkSaving = true
                    message = null
                    scope.launch {
                        repo.saveApkDownloadUrl(apkUrl)
                            .onSuccess { info = "APK 다운로드 링크를 저장했습니다."; reloadKey++ }
                            .onFailure { message = it.message ?: "저장 실패" }
                        apkSaving = false
                    }
                },
            ) { Text("배포 링크 저장") }
        }

        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("지사 · 소팀장 권한", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "소팀명 · 소팀장 이름 · 핸드폰번호를 등록하면 소팀장이 앱에서 '소팀명+이름+핸드폰번호'로 신청 → 마스터 승인 후 권한이 켜집니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(onClick = { showNew = true }) { Text("＋ 지사") }
        }
        Spacer(Modifier.height(6.dp))

        if (branches.isEmpty()) EmptyHint("등록된 지사가 없습니다. [＋ 지사]를 눌러 소팀명과 소팀장 이름·핸드폰번호를 등록하세요.")

        branches.forEach { branch ->
            Spacer(Modifier.height(8.dp))
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(branch.displayTeamName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        if (branch.hasManager) {
                            Text(
                                "소팀장 ${branch.managerDisplayTitle} · ${PhoneUtils.pretty(branch.managerPhone ?: "")}",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        } else {
                            Text("소팀장 미지정", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    when {
                        !branch.hasManager -> StatusPill("미지정", PillGrayBg, PillGrayFg)
                        branch.isApproved -> StatusPill("승인됨", PillGreenBg, PillGreenFg)
                        branch.isRejected -> StatusPill("거절됨", PillRedBg, PillRedFg)
                        branch.isApprovalWaiting -> StatusPill("승인 대기(신청함)", PillAmberBg, PillAmberFg)
                        else -> StatusPill("승인 대기(신청 전)", PillAmberBg, PillAmberFg)
                    }
                }
                if (branch.isApprovalWaiting) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "신청 번호 ${PhoneUtils.pretty(branch.requestedPhone ?: "")} · " +
                            (if (branch.requestPhoneMatches) "사전 등록 번호와 일치" else "사전 등록 번호와 불일치") +
                            " · 신청 ${branch.requestedAt?.let { TimeUtils.formatStamp(it) } ?: ""}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (branch.requestPhoneMatches) PillGreenFg else MaterialTheme.colorScheme.error,
                    )
                }
                if (branch.isApproved && branch.approvedAt != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "승인 ${TimeUtils.formatStamp(branch.approvedAt)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedButton(onClick = { editing = branch }) { Text("수정") }
                    if (branch.hasManager) {
                        Button(onClick = { linkTarget = branch }) { Text("팀장 배포 링크") }
                        TextButton(onClick = { revokeTarget = branch }) {
                            Text("권한 회수", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                TextButton(onClick = { deleteTarget = branch }) {
                    Text("삭제", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showNew) {
        BranchEditDialog(
            repo = repo,
            branch = null,
            onDismiss = { showNew = false },
            onSaved = { saved, pinEntered ->
                showNew = false
                message = null
                if (pinEntered.isNotBlank() && saved.hasManager) recentPins = recentPins + (saved.id to pinEntered)
                info = "저장했습니다. 소팀장이 앱에서 신청하면 마스터 승인 대기로 올라옵니다."
                // 소팀장이 있으면 바로 배포 링크(문자/카톡)를 보낼 수 있게 연결
                if (saved.hasManager) linkTarget = saved
            },
        )
    }
    editing?.let { b ->
        BranchEditDialog(
            repo = repo,
            branch = b,
            onDismiss = { editing = null },
            onSaved = { saved, pinEntered ->
                editing = null
                message = null
                recentPins = when {
                    !saved.hasManager -> recentPins - saved.id
                    pinEntered.isNotBlank() -> recentPins + (saved.id to pinEntered)
                    else -> recentPins
                }
                info = "수정했습니다."
                if (saved.hasManager && saved.managerPhone != b.managerPhone) linkTarget = saved
            },
        )
    }
    revokeTarget?.let { b ->
        AlertDialog(
            onDismissRequest = { revokeTarget = null },
            title = { Text("소팀장 권한 회수") },
            text = { Text("소팀장 ${b.managerDisplayTitle}(${PhoneUtils.pretty(b.managerPhone ?: "")}) 님의 지사팀장 권한을 회수할까요?\n회수하면 즉시 접근이 차단됩니다.") },
            confirmButton = {
                Button(onClick = {
                    val target = b
                    revokeTarget = null
                    scope.launch {
                        repo.saveBranch(target.id, target.name, "", "", "", target.active)
                            .onSuccess { recentPins = recentPins - target.id; info = "권한을 회수했습니다."; message = null }
                            .onFailure { message = it.message ?: "회수 실패" }
                    }
                }) { Text("회수") }
            },
            dismissButton = { TextButton(onClick = { revokeTarget = null }) { Text("취소") } },
        )
    }
    linkTarget?.let { b ->
        // v1.2.16: 소팀장 초대 문자는 안드로이드·아이폰 방법을 한 번에 안내 — 링크 종류 칩 없음.
        //  PIN 은 방금 지정한 직후(메모리 recentPins)에만 포함되고, 나중에 다시 보낼 때는 생략합니다.
        SendLinkDialog(
            title = "${b.displayTeamName} 소팀장 배포 링크 보내기",
            phone = b.managerPhone ?: "",
            message = JoinMessages.forManager(
                b.displayTeamName,
                b.managerDisplayTitle,
                b.managerPhone ?: "",
                pin = recentPins[b.id],
            ),
            onDismiss = { linkTarget = null },
        )
    }
    deleteTarget?.let { b ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("지사 삭제") },
            text = { Text("'${b.displayTeamName}' 지사를 삭제할까요?\n등록된 소팀장 권한도 함께 해제됩니다.") },
            confirmButton = {
                Button(
                    onClick = {
                        val target = b
                        deleteTarget = null
                        scope.launch {
                            repo.deleteBranch(target.id)
                                .onSuccess {
                                    message = null
                                    info = "'${target.displayTeamName}' 지사를 삭제했습니다."
                                }
                                .onFailure { message = it.message ?: "삭제 실패" }
                        }
                    },
                ) { Text("삭제", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("취소") } },
        )
    }
}

@Composable
private fun BranchEditDialog(
    repo: SafetyRepository,
    branch: Branch?,
    onDismiss: () -> Unit,
    onSaved: (Branch, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(branch?.name ?: "") }
    var managerTitle by remember { mutableStateOf(branch?.managerDisplayTitle ?: "") }
    var managerPhone by remember { mutableStateOf(branch?.managerPhone?.let { PhoneUtils.pretty(it) } ?: "") }
    var managerPin by remember { mutableStateOf("") }
    var active by remember { mutableStateOf(branch?.active ?: true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    SafeDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = if (branch == null) "지사 · 소팀장 권한 등록" else "지사 · 소팀장 수정",
        dismissable = !saving,
        buttons = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDismiss, enabled = !saving, modifier = Modifier.weight(1f)) { Text("취소") }
                Button(
                    enabled = !saving,
                    onClick = {
                        saving = true
                        error = null
                        scope.launch {
                            repo.saveBranch(branch?.id, name, managerTitle, managerPhone, managerPin, active)
                                .onSuccess { onSaved(it, managerPin) } // v1.2.16: 방금 지정한 PIN 평문도 함께 전달
                                .onFailure { error = it.message ?: "저장 실패" }
                            saving = false
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("저장") }
            }
        },
    ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("소팀명 (필수)") },
                    placeholder = { Text("예: 광주BP소팀, 남원BP소팀") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = managerTitle,
                    onValueChange = { managerTitle = it },
                    label = { Text("소팀장 이름 (필수)") },
                    placeholder = { Text("예: 홍길동") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = managerPhone,
                    onValueChange = { managerPhone = it },
                    label = { Text("소팀장 핸드폰번호 (필수)") },
                    placeholder = { Text("010-1234-5678") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = managerPin,
                    onValueChange = { managerPin = it.filter { ch -> ch.isDigit() }.take(4) },
                    label = { Text(if (branch == null) "PIN 4자리 (선택)" else "PIN 변경 (변경 시에만 입력)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = active, onCheckedChange = { active = it })
                    Spacer(Modifier.width(8.dp))
                    Text("지사 사용")
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "· 소팀명·소팀장 이름·핸드폰번호는 소팀장이 앱 로그인 화면에서 그대로 입력합니다.\n" +
                        "· 소팀장 번호를 비우고 저장하면 권한이 회수됩니다.\n" +
                        "· 등록 후 소팀장이 앱에서 '소팀명+이름+핸드폰번호'로 신청하면 마스터 승인 대기로 올라오며, 승인 후 권한이 켜집니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                MessageBanner(error)
    }
}

// =====================================================================
// 탭 3: 본부 관리자 (최대 3명)
// =====================================================================
@Composable
fun HqAdminsTab(repo: SafetyRepository, session: Session, canManage: Boolean) {
    val scope = rememberCoroutineScope()
    var admins by remember { mutableStateOf<List<HqAdmin>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var showNew by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<HqAdmin?>(null) }
    var deleteTarget by remember { mutableStateOf<HqAdmin?>(null) }
    var inviteTarget by remember { mutableStateOf<HqAdmin?>(null) }
    var apkUrl by remember { mutableStateOf(SafetyRepository.DEFAULT_APK_DOWNLOAD_URL) }

    // 실시간 목록: 초대받은 사람이 앱에서 로그인(가입 신청)하면 승인 대기로 바로 올라옴
    LaunchedEffect(Unit) {
        runCatching {
            repo.observeHqAdmins().collect { list ->
                admins = list
                loading = false
            }
        }
    }
    LaunchedEffect(reloadKey) {
        apkUrl = runCatching { repo.getApkDownloadUrl() }
            .getOrDefault(SafetyRepository.DEFAULT_APK_DOWNLOAD_URL)
    }
    // 초대 링크 창을 열 때마다 최신 링크를 다시 확인 (방금 등록한 직후에도 빈 링크로 열리지 않도록)
    LaunchedEffect(inviteTarget) {
        if (inviteTarget != null) {
            apkUrl = runCatching { repo.getApkDownloadUrl() }
                .getOrDefault(SafetyRepository.DEFAULT_APK_DOWNLOAD_URL)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("본부 관리자 (최대 3명)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "현재 ${admins.size}/3명 · 전체 지사·통계·체크리스트 관리 권한" +
                        if (canManage) " · 마스터가 이름+번호로 사전 등록 → 초대 → 가입 신청 → 승인" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (canManage) {
                Button(onClick = { showNew = true }, enabled = admins.size < 3) { Text("＋ 추가") }
            }
        }
        Spacer(Modifier.height(8.dp))
        MessageBanner(message)
        MessageBanner(info, isError = false)
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())

        admins.forEach { admin ->
            Spacer(Modifier.height(8.dp))
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(admin.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                            if (session.role == Role.HQ && admin.phone == session.phone) {
                                Spacer(Modifier.width(6.dp))
                                StatusPill("나", PillBlueBg, PillBlueFg)
                            }
                        }
                        Text(
                            PhoneUtils.pretty(admin.phone) + " · PIN " + (if (admin.pinHash != null) "설정됨" else "없음"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    when {
                        admin.isApproved -> StatusPill("승인됨", PillGreenBg, PillGreenFg)
                        admin.isRejected -> StatusPill("거절됨", PillRedBg, PillRedFg)
                        admin.isApprovalWaiting -> StatusPill("승인 대기(신청함)", PillAmberBg, PillAmberFg)
                        else -> StatusPill("승인 대기(신청 전)", PillAmberBg, PillAmberFg)
                    }
                }
                if (admin.isApprovalWaiting) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "신청 번호 ${PhoneUtils.pretty(admin.requestedPhone ?: "")} · 사전 등록 번호와 " +
                            (if (admin.requestPhoneMatches) "일치" else "불일치") +
                            " · 신청 ${admin.requestedAt?.let { TimeUtils.formatStamp(it) } ?: ""}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (admin.requestPhoneMatches) PillGreenFg else MaterialTheme.colorScheme.error,
                    )
                }
                if (admin.isApproved && admin.approvedAt != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "승인 ${TimeUtils.formatStamp(admin.approvedAt)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (canManage) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { editing = admin }) { Text("수정") }
                        Button(onClick = { inviteTarget = admin }) { Text("초대 링크 보내기") }
                        TextButton(onClick = { deleteTarget = admin }) {
                            Text("삭제", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            if (canManage) "개발자 마스터 계정은 Firebase 콘솔의 system_config/master_admin 문서에서 관리합니다."
            else "본부 관리자 등록·초대·승인은 마스터만 할 수 있습니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
    }

    if (showNew) {
        HqAdminDialog(
            admin = null,
            onDismiss = { showNew = false },
            onSave = { name, phone, pin ->
                repo.addHqAdmin(name, phone, pin)
                    .onSuccess {
                        showNew = false
                        message = null
                        info = "본부 관리자를 사전 등록했습니다. 바로 초대 링크를 보내세요."
                        inviteTarget = HqAdmin(
                            phone = PhoneUtils.normalize(phone),
                            name = name.trim(),
                            pinHash = null,
                            fcmToken = null,
                        )
                        reloadKey++
                    }
                    .onFailure { message = it.message ?: "본부 관리자 등록 실패" }
            },
        )
    }
    editing?.let { admin ->
        HqAdminDialog(
            admin = admin,
            onDismiss = { editing = null },
            onSave = { name, _, pin ->
                repo.updateHqAdmin(admin.phone, name, pin)
                    .onSuccess {
                        editing = null
                        message = null
                        info = "본부 관리자 정보를 수정했습니다."
                        reloadKey++
                    }
                    .onFailure { message = it.message ?: "본부 관리자 수정 실패" }
            },
        )
    }
    deleteTarget?.let { admin ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("본부 관리자 삭제") },
            text = { Text("${admin.name}(${PhoneUtils.pretty(admin.phone)}) 님을 본부 관리자에서 삭제할까요?") },
            confirmButton = {
                Button(onClick = {
                    val target = admin
                    deleteTarget = null
                    val selfPhone = if (session.role == Role.HQ) session.phone else ""
                    scope.launch {
                        repo.removeHqAdmin(target.phone, selfPhone)
                            .onSuccess { info = "삭제했습니다."; message = null; reloadKey++ }
                            .onFailure { message = it.message ?: "삭제 실패" }
                    }
                }) { Text("삭제") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("취소") } },
        )
    }
    inviteTarget?.let { admin ->
        val url = apkUrl.ifBlank { SafetyRepository.DEFAULT_APK_DOWNLOAD_URL }
        SendLinkDialog(
            title = "${admin.name} 님께 본부 관리자 초대 링크 보내기",
            phone = admin.phone,
            message = JoinMessages.forHqInvite(
                admin.name,
                admin.phone,
                url,
            ),
            onDismiss = { inviteTarget = null },
            kindOptions = JoinMessages.ADMIN_LINK_KINDS,
            initialKind = JoinMessages.LinkKind.ALL,
            messageFor = { kind ->
                JoinMessages.forHqInvite(admin.name, admin.phone, url, kind)
            },
        )
    }
}

@Composable
private fun HqAdminDialog(
    admin: HqAdmin?,
    onDismiss: () -> Unit,
    onSave: suspend (name: String, phone: String, pin: String) -> Result<Unit>,
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(admin?.name ?: "") }
    var phone by remember { mutableStateOf(admin?.phone?.let { PhoneUtils.pretty(it) } ?: "") }
    var pin by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    SafeDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = if (admin == null) "본부 관리자 추가" else "본부 관리자 수정",
        dismissable = !saving,
        buttons = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDismiss, enabled = !saving, modifier = Modifier.weight(1f)) { Text("취소") }
                Button(
                    enabled = !saving,
                    onClick = {
                        saving = true
                        error = null
                        scope.launch {
                            onSave(name, phone, pin).onFailure { error = it.message ?: "저장 실패" }
                            saving = false
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("저장") }
            }
        },
    ) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("이름") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("핸드폰 번호") },
                    placeholder = { Text("010-1234-5678") },
                    singleLine = true,
                    enabled = admin == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it.filter { ch -> ch.isDigit() }.take(4) },
                    label = { Text(if (admin == null) "PIN 4자리 (선택)" else "새 PIN (변경 시에만 입력)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "등록 후 [초대 링크 보내기]로 초대하세요. 상대가 앱에서 이름+번호로 로그인하면 승인 대기로 올라오고, 승인해야 본부 권한이 켜집니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                MessageBanner(error)
    }
}

/** v1.2.0: 소팀별 3종 정기점검 상태 요약 (완료 = 3종 모두 제출·이상 없음 / 불량 = 1건 이상 불량 / 그 외 미제출) */
private fun inspectionStatusCounts(vehicles: List<Vehicle>, inspections: List<MonthlyInspection>): Triple<Int, Int, Int> {
    var done = 0; var issue = 0; var none = 0
    vehicles.forEach { v ->
        val list = inspections.filter { it.vehicleId == v.id }
        val statuses = INSPECTION_TYPES.map { t -> inspectionStatusOf(list.inCurrentPeriod(t.key)) }
        when {
            statuses.any { it == "issue" } -> issue++
            statuses.all { it == "done" } -> done++
            else -> none++
        }
    }
    return Triple(done, issue, none)
}

@Composable
private fun HqFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        shape = RoundedCornerShape(50),
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable { onClick() },
    ) { Text(label, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) }
}
