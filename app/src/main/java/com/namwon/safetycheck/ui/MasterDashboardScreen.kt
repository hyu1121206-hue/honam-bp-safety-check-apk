package com.namwon.safetycheck.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.namwon.safetycheck.data.Branch
import com.namwon.safetycheck.data.HqAdmin
import com.namwon.safetycheck.data.PhoneUtils
import com.namwon.safetycheck.data.PushLog
import com.namwon.safetycheck.data.Role
import com.namwon.safetycheck.data.SecurityAuditLog
import com.namwon.safetycheck.data.SecurityPolicy
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.Session
import com.namwon.safetycheck.data.TimeUtils
import com.namwon.safetycheck.data.Vehicle
import kotlinx.coroutines.launch

private enum class PreviewKind { HQ, MANAGER, VEHICLE }

private data class PreviewTarget(
    val kind: PreviewKind,
    val label: String,
    val session: Session,
)

private data class PendingRequest(
    val kind: String,          // "hq" | "branch"
    val id: String,            // hq: 핸드폰번호(문서 ID), branch: 지사 문서 ID
    val name: String,
    val registeredPhone: String,
    val requestedPhone: String,
    val phoneMatched: Boolean,
    val requestedAt: Long,
)

/**
 * 개발자 마스터 (MASTER, 1명) 화면.
 * - 맨 위: 승인 대기 요청(본부 관리자 + 지사팀장 신청 통합) → [승인] / [거절]
 * - 탭: 현황 / 지사·소팀장 / 본부 관리자 / 체크리스트 / 발송 로그 / 미리보기
 */
@Composable
fun MasterDashboardScreen(
    repo: SafetyRepository,
    session: Session,
    onLogout: () -> Unit,
    // v1.2.25: 중대재해 알림 푸시 클릭(go=disaster) → [중대재해] 탭(8번) 직행
    openDisasterOnStart: Boolean = false,
    onConsumedDisaster: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var sub by remember { mutableStateOf(if (openDisasterOnStart) "disaster" else "summary") }
    var lastSub by remember {
        mutableStateOf(mapOf("status" to "summary", "alert" to "schedule", "inspect" to "ladder", "news" to if (openDisasterOnStart) "disaster" else "news", "manage" to "branches"))
    }
    var preview by remember { mutableStateOf<PreviewTarget?>(null) }
    var showGuide by remember { mutableStateOf(false) }
    var actionMessage by remember { mutableStateOf<String?>(null) }
    var actionInfo by remember { mutableStateOf<String?>(null) }
    var busyKey by remember { mutableStateOf<String?>(null) }
    var rejectTarget by remember { mutableStateOf<PendingRequest?>(null) }

    var branches by remember { mutableStateOf<List<Branch>>(emptyList()) }
    var hqAdmins by remember { mutableStateOf<List<HqAdmin>>(emptyList()) }
    // 보안 알림(감사 로그·점검 모드·차단 UID) 실시간 상태
    var securityLogs by remember { mutableStateOf<List<SecurityAuditLog>>(emptyList()) }
    var securityPolicy by remember { mutableStateOf<SecurityPolicy?>(null) }
    var securityBlockedCount by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        runCatching { repo.observeBranches().collect { branches = it } }
    }
    LaunchedEffect(Unit) {
        runCatching { repo.observeHqAdmins().collect { hqAdmins = it } }
    }
    LaunchedEffect(Unit) {
        runCatching { repo.observeSecurityAuditLogs(20).collect { securityLogs = it } }
    }
    LaunchedEffect(Unit) {
        runCatching { repo.observeSecurityPolicy().collect { securityPolicy = it } }
    }
    LaunchedEffect(Unit) {
        securityBlockedCount = runCatching { repo.listSecurityBlocks(session).count { it.isCurrentlyBlocking } }.getOrDefault(0)
    }

    // 미리보기 모드: 선택한 역할 화면을 실제 데이터로 렌더링 (상단 오른쪽 '미리보기 종료'로 복귀)
    val pv = preview
    if (pv != null) {
        when (pv.kind) {
            PreviewKind.HQ -> HqDashboardScreen(
                repo = repo,
                session = pv.session,
                onLogout = { preview = null },
                logoutLabel = "미리보기 종료",
            )
            PreviewKind.MANAGER -> BranchManagerScreen(
                repo = repo,
                session = pv.session,
                onLogout = { preview = null },
                logoutLabel = "미리보기 종료",
            )
            PreviewKind.VEHICLE -> VehicleChecklistScreen(
                repo = repo,
                session = pv.session,
                openTodayOnStart = false,
                onConsumedDeepLink = {},
                onLogout = { preview = null },
                logoutLabel = "미리보기 종료",
            )
        }
        return
    }

    val pending = buildList {
        hqAdmins.filter { it.isApprovalWaiting }.forEach { a ->
            add(
                PendingRequest(
                    kind = "hq",
                    id = a.phone,
                    name = a.name,
                    registeredPhone = a.phone,
                    requestedPhone = a.requestedPhone ?: "",
                    phoneMatched = a.requestPhoneMatches,
                    requestedAt = a.requestedAt ?: 0L,
                )
            )
        }
        branches.filter { it.isApprovalWaiting }.forEach { b ->
            add(
                PendingRequest(
                    kind = "branch",
                    id = b.id,
                    name = "${b.displayTeamName} · 소팀장 ${b.managerDisplayTitle}",
                    registeredPhone = b.managerPhone ?: "",
                    requestedPhone = b.requestedPhone ?: "",
                    phoneMatched = b.requestPhoneMatches,
                    requestedAt = b.requestedAt ?: 0L,
                )
            )
        }
    }.sortedBy { it.requestedAt }

    fun approve(req: PendingRequest) {
        busyKey = "${req.kind}_${req.id}"
        scope.launch {
            val result = if (req.kind == "hq") repo.approveHqAdmin(req.id) else repo.approveManager(req.id)
            result.onSuccess {
                actionMessage = null
                actionInfo = "${req.name} 님의 가입을 승인했습니다. 권한이 바로 켜집니다."
            }.onFailure { actionMessage = it.message ?: "승인 실패" }
            busyKey = null
        }
    }

    // 보안 관리 탭 이동 (알림 배지에서 바로 이동) — v1.2.27: 하단 내비 관리 > [보안 관리]
    val unreadSecurityCount = securityLogs.count { it.createdAt > (securityPolicy?.lastReadAt ?: 0L) }
    val maintenanceOn = securityPolicy?.maintenanceMode == true
    // v1.2.27: 하단 내비 5개 고정 탭 + 상단 세부 탭 (현황 / 알림 / 점검 / 뉴스 / 관리)
    //   · 중복이던 [안전 알림] 탭을 [안전 점검스케줄] 하나로 통일(발송 폼 + 하단 점검 항목 관리 접기/펼치기)
    //   · 마스터 전용 탭(발송 로그·배포 관리·보안 관리·미리보기) 빠짐없이 포함
    val navGroups = listOf(
        NavGroup("status", "현황", Icons.Default.Home, listOf(SubTabItem("summary", "요약"), SubTabItem("check", "안전체크"), SubTabItem("pledges", "오늘안전다짐"))),
        NavGroup("alert", "알림", Icons.Default.Notifications, listOf(SubTabItem("schedule", "안전 점검스케줄"), SubTabItem("urgentSend", "🚨 긴급 발송"), SubTabItem("history", "발송 내역"))),
        NavGroup("inspect", "점검", Icons.Default.CheckCircle, listOf(SubTabItem("ladder", "사다리 점검"), SubTabItem("blackbox", "블랙박스 점검"), SubTabItem("extinguisher", "차량용 소화기 점검"))),
        NavGroup("news", "뉴스", Icons.Default.List, listOf(SubTabItem("news", "안전뉴스"), SubTabItem("disaster", "중대재해"))),
        NavGroup("manage", "관리", Icons.Default.Settings, listOf(SubTabItem("branches", "지사·소팀장"), SubTabItem("hqAdmins", "본부 관리자"), SubTabItem("release", "배포 관리"), SubTabItem("security", "보안 관리"), SubTabItem("preview", "미리보기"))),
    )
    val groupKey = navGroups.firstOrNull { g -> g.subs.any { it.key == sub } }?.key ?: "status"
    val currentGroup = navGroups.first { it.key == groupKey }

    Scaffold(
        topBar = {
            Column {
                AppTopBar(
                    title = "호남안전ON · 마스터",
                    subtitle = joinDistinct(session.name, "개발자 마스터 (최고 권한)"),
                    onLogout = onLogout,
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
        Column(Modifier.fillMaxSize().padding(inner)) {
            // ⚠ 레이아웃 주의(로그인 직후 앱 꺼짐의 원인):
            //   아래 탭 화면들(HqOverviewTab·HqBranchesTab·HqAdminsTab·PushLogsTab·AppReleaseTab·
            //   SecurityAdminTab·MasterPreviewTab·ChecklistTemplateEditor)은 각자 세로 스크롤
            //   (Modifier.verticalScroll)을 가지고 있습니다. 세로 스크롤 안에 세로 스크롤을 또 넣으면
            //   높이 제약이 무한대(Infinity)가 되어 Compose 가 예외를 던지고 앱이 즉시 종료됩니다.
            //   그래서 상단 알림 영역만 자체 스크롤(최대 300dp)로 따로 두고, 탭 내용은 남은 높이
            //   (weight 1f)를 그대로 받는 Box 안에서 자기 스크롤을 쓰도록 분리합니다.
            val hasHeader = unreadSecurityCount > 0 || securityBlockedCount > 0 || maintenanceOn ||
                pending.isNotEmpty() || actionMessage != null || actionInfo != null
            if (hasHeader) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                // ---- 보안 알림 배지 (미확인 보안 기록 / 차단 중 UID / 잠금 모드) ----
                if (unreadSecurityCount > 0 || securityBlockedCount > 0 || maintenanceOn) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Surface(
                            color = if (unreadSecurityCount > 0 || securityBlockedCount > 0) PillRedBg else PillAmberBg,
                            contentColor = if (unreadSecurityCount > 0 || securityBlockedCount > 0) PillRedFg else PillAmberFg,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().clickable { sub = "security"; lastSub = lastSub + ("manage" to "security") },
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(
                                    "🔔 보안 알림 — 미확인 ${unreadSecurityCount}건 · 차단 중 UID ${securityBlockedCount}건" +
                                        if (maintenanceOn) " · 잠금 모드 ON" else "",
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    "눌러서 [보안 관리] 탭에서 기록·차단 해제·잠금 모드를 확인하세요.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }

                // ---- 승인 대기 요청 (본부 관리자 + 지사팀장 통합) ----
                if (pending.isNotEmpty() || actionMessage != null || actionInfo != null) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        MessageBanner(actionMessage)
                        MessageBanner(actionInfo, isError = false)
                        if (pending.isNotEmpty()) {
                            Surface(
                                color = PillAmberBg,
                                contentColor = Color(0xFF3D2E00),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(
                                        "승인 대기 요청 ${pending.size}건",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        "등록한 이름·번호와 일치하는지 확인 후 [승인]을 눌러야 권한이 켜집니다.",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    pending.forEach { req ->
                                        Spacer(Modifier.height(8.dp))
                                        Surface(
                                            color = Color.White,
                                            contentColor = Color(0xFF101828),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Column(Modifier.padding(10.dp)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    StatusPill(
                                                        if (req.kind == "hq") "본부 관리자" else "지사팀장(소팀장)",
                                                        if (req.kind == "hq") PillBlueBg else PillBlueBg,
                                                        PillBlueFg,
                                                    )
                                                    Spacer(Modifier.width(6.dp))
                                                    // v1.2.11: 이름이 길어도 양쪽 배지가 좁아지지 않게 이름 영역이 남는 폭을 차지
                                                    Text(
                                                        req.name,
                                                        fontWeight = FontWeight.Bold,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    if (req.phoneMatched) StatusPill("번호 일치", PillGreenBg, PillGreenFg)
                                                    else StatusPill("번호 불일치", PillRedBg, PillRedFg)
                                                }
                                                Spacer(Modifier.height(4.dp))
                                                Text(
                                                    "등록 번호 ${PhoneUtils.pretty(req.registeredPhone)} / 신청 번호 ${PhoneUtils.pretty(req.requestedPhone)}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                )
                                                Text(
                                                    "신청 시각 ${TimeUtils.formatStamp(req.requestedAt)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color(0xFF475467),
                                                )
                                                if (!req.phoneMatched) {
                                                    Text(
                                                        "등록한 번호와 달라 승인할 수 없습니다. 번호를 수정하거나 [거절]하세요.",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.error,
                                                    )
                                                }
                                                Spacer(Modifier.height(6.dp))
                                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Button(
                                                        onClick = { approve(req) },
                                                        enabled = req.phoneMatched && busyKey == null,
                                                    ) { Text("승인") }
                                                    OutlinedButton(
                                                        onClick = { rejectTarget = req },
                                                        enabled = busyKey == null,
                                                    ) { Text("거절", color = MaterialTheme.colorScheme.error) }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                }
            }

            Box(Modifier.fillMaxWidth().weight(1f)) {
                // v1.2.31: 세부 탭 좌우 스와이프 전환 (알림 4 · 점검 3 · 뉴스 2 · 관리 5개 세부 탭)
                SubTabSwipeBox(
                    subs = currentGroup.subs,
                    selectedKey = sub,
                    onSelect = { k -> sub = k; lastSub = lastSub + (groupKey to k) },
                ) {
                    when (sub) {
                        "summary" -> HqOverviewTab(
                            repo, "마스터 ${session.name}".trim(), mode = "summary", session = session,
                            onOpenPledges = { sub = "pledges"; lastSub = lastSub + ("status" to "pledges") },
                            onOpenCheck = { sub = "check"; lastSub = lastSub + ("status" to "check") },
                            onOpenInspect = { sub = "ladder"; lastSub = lastSub + ("inspect" to "ladder") },
                        )
                        "check" -> HqOverviewTab(repo, "마스터 ${session.name}".trim(), mode = "check", onOpenPledges = { sub = "pledges"; lastSub = lastSub + ("status" to "pledges") }, session = session)
                        "pledges" -> PledgeAdminTab(repo = repo, onlyBranchId = null, branch = null)
                        "branches" -> HqBranchesTab(repo)
                        "hqAdmins" -> HqAdminsTab(repo, session, canManage = true)
                        "schedule" -> AdminScheduleTab(repo, session) // v1.2.27: 발송 폼 + 점검 항목 관리 통합
                        "urgentSend" -> UrgentSendTab(repo, session, onlyBranchId = null)
                        "urgentResults" -> UrgentResultsTab(repo, session, onlyBranchId = null)
                        "history" -> androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
                            var histFilter by remember { mutableStateOf("urgent") }
                            androidx.compose.foundation.layout.Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                WeatherChip(text = "긴급 결과", selected = histFilter == "urgent", onClick = { histFilter = "urgent" })
                                WeatherChip(text = "발송 로그", selected = histFilter == "logs", onClick = { histFilter = "logs" })
                            }
                            if (histFilter == "logs") PushLogsTab(repo) else UrgentResultsTab(repo, session, onlyBranchId = null, embedded = true)
                        }
                        "news" -> NewsPreviewTab(repo)
                        "disaster" -> MajorDisasterTab(repo) // v1.2.25: ⚠️ 중대재해 알림
                        "blackbox" -> InspectionAdminTab(repo = repo, type = "blackbox", onlyBranchId = null, session = session)
                        "ladder" -> InspectionAdminTab(repo = repo, type = "ladder", onlyBranchId = null, session = session)
                        "extinguisher" -> InspectionAdminTab(repo = repo, type = "extinguisher", onlyBranchId = null, session = session)
                        "pushLogs" -> PushLogsTab(repo)
                        "release" -> AppReleaseTab(repo)
                        "security" -> SecurityAdminTab(repo, session)
                        "preview" -> MasterPreviewTab(repo, session, onStartPreview = { preview = it })
                        else -> HqOverviewTab(repo, "마스터 ${session.name}".trim(), mode = "check", session = session)
                    }
                }
            }
        }
    }

    rejectTarget?.let { req ->
        AlertDialog(
            onDismissRequest = { rejectTarget = null },
            title = { Text("가입 신청 거절") },
            text = { Text("${req.name} 님의 ${if (req.kind == "hq") "본부 관리자" else "지사팀장"} 가입 신청을 거절할까요?") },
            confirmButton = {
                Button(onClick = {
                    val target = req
                    rejectTarget = null
                    busyKey = "${target.kind}_${target.id}"
                    scope.launch {
                        val result = if (target.kind == "hq") repo.rejectHqAdmin(target.id) else repo.rejectManager(target.id)
                        result.onSuccess {
                            actionMessage = null
                            actionInfo = "${target.name} 님의 신청을 거절했습니다."
                        }.onFailure { actionMessage = it.message ?: "거절 실패" }
                        busyKey = null
                    }
                }) { Text("거절") }
            },
            dismissButton = { TextButton(onClick = { rejectTarget = null }) { Text("취소") } },
        )
    }

    if (showGuide) {
        UserGuideDialog(role = Role.MASTER, onDismiss = { showGuide = false })
    }
}

// =====================================================================
// 발송 로그 (push_logs)
// =====================================================================
@Composable
private fun PushLogsTab(repo: SafetyRepository) {
    var logs by remember { mutableStateOf<List<PushLog>>(emptyList()) }
    var branches by remember { mutableStateOf<List<Branch>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(reloadKey) {
        loading = true
        runCatchingCancellable { repo.listPushLogs(30) to repo.listBranches() }
            .onSuccess { (l, b) -> logs = l; branches = b; message = null }
            .onFailure { message = it.message ?: "발송 로그를 불러오지 못했습니다." }
        loading = false
    }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("최근 알림 발송 로그", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("GitHub Actions 스케줄러가 푸시를 보낸 기록 (최근 30건)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { reloadKey++ }) { Text("새로고침") }
        }
        MessageBanner(message)
        if (loading) Spacer(Modifier.height(8.dp))
        if (!loading && logs.isEmpty()) {
            EmptyHint("아직 발송 기록이 없습니다. 스케줄러(push-scheduler.yml)가 한 번 돌면 여기에 표시됩니다.")
        }
        logs.forEach { log ->
            val branchName = branches.firstOrNull { it.id == log.branchId }?.displayTeamName ?: log.branchId
            Spacer(Modifier.height(8.dp))
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${log.date} ${log.time}", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (log.status == "sent") StatusPill("발송", PillGreenBg, PillGreenFg)
                    else if (log.status == "repeat") StatusPill("재알림", PillBlueBg, PillBlueFg)
                    else if (log.status == "missed") StatusPill("놓침", PillRedBg, PillRedFg)
                    else StatusPill(log.status, PillGrayBg, PillGrayFg)
                }
                Spacer(Modifier.height(4.dp))
                Text("$branchName · 성공 ${log.sentCount} / 대상 ${log.targetCount} (실패 ${log.failedCount})", style = MaterialTheme.typography.bodyMedium)
                if (log.safetyMessage.isNotBlank()) {
                    val extra = log.messageCount - 1
                    Text(
                        "안전 문구: ${log.safetyMessage}" + (if (extra > 0) " 외 ${extra}건" else ""),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (log.note.isNotBlank()) Text("비고: ${log.note}", style = MaterialTheme.typography.bodySmall)
                Text("기록 시각 ${TimeUtils.formatStamp(log.sentAtMs)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

// =====================================================================
// 미리보기: 역할 화면 전환 (본부 / 지사팀장 / 차량 체크리스트)
// =====================================================================
@Composable
private fun MasterPreviewTab(
    repo: SafetyRepository,
    session: Session,
    onStartPreview: (PreviewTarget) -> Unit,
) {
    var branches by remember { mutableStateOf<List<Branch>>(emptyList()) }
    var vehicles by remember { mutableStateOf<List<Vehicle>>(emptyList()) }
    var selectedBranchId by remember { mutableStateOf<String?>(null) }
    var selectedVehicleId by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(reloadKey) {
        runCatchingCancellable { repo.listBranches() }
            .onSuccess { list ->
                branches = list
                if (selectedBranchId == null || list.none { it.id == selectedBranchId }) {
                    selectedBranchId = list.firstOrNull()?.id
                }
            }
            .onFailure { message = it.message ?: "불러오지 못했습니다." }
    }
    LaunchedEffect(selectedBranchId, reloadKey) {
        val bid = selectedBranchId
        if (bid == null) {
            vehicles = emptyList()
            selectedVehicleId = null
            return@LaunchedEffect
        }
        runCatchingCancellable { repo.listVehicles(bid).filter { it.active } }
            .onSuccess { list ->
                vehicles = list
                if (selectedVehicleId == null || list.none { it.id == selectedVehicleId }) {
                    selectedVehicleId = list.firstOrNull()?.id
                }
            }
            .onFailure { message = it.message ?: "차량 목록을 불러오지 못했습니다." }
    }

    val branch = branches.firstOrNull { it.id == selectedBranchId }
    val vehicle = vehicles.firstOrNull { it.id == selectedVehicleId }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text("역할 화면 미리보기", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            "실제 데이터로 본부 / 지사팀장 / 차량 체크리스트 화면이 어떻게 보이는지 확인합니다. 미리보기에서 입력한 값은 실제로 저장됩니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        MessageBanner(message)

        SectionCard {
            Text("① 지사 선택", fontWeight = FontWeight.Bold)
            if (branches.isEmpty()) EmptyHint("등록된 지사가 없습니다.")
            branches.forEach { b ->
                SelectableRow(
                    text = "${b.displayTeamName} · 소팀장 ${b.managerDisplayTitle.ifBlank { "미지정" }}",
                    selected = b.id == selectedBranchId,
                    onClick = { selectedBranchId = b.id; selectedVehicleId = null },
                )
            }
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = {
                    val s = Session(session.uid, Role.HQ, "미리보기 본부", session.phone)
                    onStartPreview(PreviewTarget(PreviewKind.HQ, "본부 화면", s))
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("본부 화면 미리보기") }
        }

        Spacer(Modifier.height(8.dp))
        SectionCard {
            Text("② 지사팀장 화면", fontWeight = FontWeight.Bold)
            val b = branch
            if (b == null) {
                EmptyHint("지사를 먼저 선택하세요.")
            } else {
                Text(
                    "소팀장 ${b.managerDisplayTitle} · ${PhoneUtils.pretty(b.managerPhone ?: "")} · 승인 상태 ${b.approvalStatus}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Button(
                    enabled = b.hasManager,
                    onClick = {
                        val s = Session(
                            uid = session.uid,
                            role = Role.BRANCH_MANAGER,
                            name = b.managerDisplayTitle,
                            phone = b.managerPhone ?: session.phone,
                            branchId = b.id,
                        )
                        onStartPreview(PreviewTarget(PreviewKind.MANAGER, "소팀장 화면 · ${b.displayTeamName}", s))
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("지사팀장 화면 미리보기") }
            }
        }

        Spacer(Modifier.height(8.dp))
        SectionCard {
            Text("③ 차량 체크리스트 화면", fontWeight = FontWeight.Bold)
            if (branch == null) {
                EmptyHint("지사를 먼저 선택하세요.")
            } else if (vehicles.isEmpty()) {
                EmptyHint("이 지사에 등록된 활성 차량이 없습니다.")
            } else {
                vehicles.forEach { v ->
                    SelectableRow(
                        text = v.displayTitle + (if (v.joinCompleted) " · 가입 완료" else " · 미가입") + (if (v.isLoggedIn) " · 로그인됨" else " · 미로그인"),
                        selected = v.id == selectedVehicleId,
                        onClick = { selectedVehicleId = v.id },
                    )
                }
                Spacer(Modifier.height(6.dp))
                Button(
                    enabled = vehicle != null && branch != null,
                    onClick = {
                        val v = vehicle ?: return@Button
                        val b = branch ?: return@Button
                        val s = Session(
                            uid = session.uid,
                            role = Role.VEHICLE,
                            name = v.callsign,
                            phone = v.phone,
                            branchId = b.id,
                            vehicleId = v.id,
                        )
                        onStartPreview(PreviewTarget(PreviewKind.VEHICLE, "차량 화면 · ${v.displayCallSign}", s))
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("차량 체크리스트 화면 미리보기") }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
