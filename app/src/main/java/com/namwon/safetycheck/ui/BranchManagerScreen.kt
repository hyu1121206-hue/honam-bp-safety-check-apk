package com.namwon.safetycheck.ui

import com.namwon.safetycheck.BuildConfig
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.SelectableDates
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namwon.safetycheck.data.Branch
import com.namwon.safetycheck.data.BUILT_IN_SAFETY_TEMPLATES
import com.namwon.safetycheck.data.CheckSubmission
import com.namwon.safetycheck.data.DailySchedule
import com.namwon.safetycheck.data.DEFAULT_SAFETY_MESSAGES
import com.namwon.safetycheck.data.JoinMessages
import com.namwon.safetycheck.data.MAX_SAFETY_MESSAGE_LENGTH
import com.namwon.safetycheck.data.MAX_SAFETY_MESSAGES
import com.namwon.safetycheck.data.NewsView
import com.namwon.safetycheck.data.MonthlyInspection
import com.namwon.safetycheck.data.INSPECTION_TYPES
import com.namwon.safetycheck.data.inCurrentPeriod
import com.namwon.safetycheck.data.inspectionStatusOf
import com.namwon.safetycheck.data.QueryCache
import com.namwon.safetycheck.data.PhoneUtils
import com.namwon.safetycheck.data.PushReceipt
import com.namwon.safetycheck.data.Role
import com.namwon.safetycheck.data.SafetyPledge
import com.namwon.safetycheck.data.SafetyPledgeRules
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.SafetyRound
import com.namwon.safetycheck.data.SafetyTemplate
import com.namwon.safetycheck.data.Session
import com.namwon.safetycheck.data.TimeUtils
import com.namwon.safetycheck.data.Vehicle
import com.namwon.safetycheck.data.seasonalSafetyTemplate
import com.namwon.safetycheck.util.CsvExporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * 지사팀장(소팀장) 화면.
 * - 마스터 승인(APPROVED) 전에는 대기 화면만 보이고, 승인 즉시 실시간으로 설정 화면이 열립니다.
 * - 탭: 오늘 현황 / 안전 점검스케줄(알림 예약 + 안전 문구 최대 7개 + 하단 📋 기본 점검 항목 관리) / 요청 리스트(예정·발송 완료·놓침) / 차량 관리(사전 등록·가입 링크) / 정기점검 3종 / 보안 잠금
 */
@Composable
fun BranchManagerScreen(
    repo: SafetyRepository,
    session: Session,
    onLogout: () -> Unit,
    logoutLabel: String = "로그아웃",
    // v1.2.25: 중대재해 알림 푸시 클릭(go=disaster) → [중대재해] 탭(10번) 직행
    openDisasterOnStart: Boolean = false,
    onConsumedDisaster: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val branchId = session.branchId
    var branch by remember { mutableStateOf<Branch?>(null) }
    // v1.2.27: 하단 내비 5탭(현황·알림·점검·뉴스·관리) + 상단 세부 탭 — 세부 탭은 문자열 key 로 관리
    var sub by remember { mutableStateOf(if (openDisasterOnStart) "disaster" else "summary") }
    // v1.2.36: 알림 > 발송 내역 2탭 ("requests" 스케줄 발송 | "urgent" 긴급 발송)
    var historyFilter by remember { mutableStateOf("requests") }
    // v1.2.36: 현황 > 안전체크 필터 칩 ("all" 전체 | "unsubmitted" 미제출 | "done" 완료)
    var checkFilter by remember { mutableStateOf("all") }
    var lastSub by remember {
        mutableStateOf(mapOf("status" to "summary", "alert" to "schedule", "inspect" to "ladder", "news" to if (openDisasterOnStart) "disaster" else "news", "manage" to "security"))
    }
    var showGuide by remember { mutableStateOf(false) }
    // v1.0.6: 내 PIN 변경 다이얼로그 / 재승인 팝업 닫기 상태
    var showPinDialog by remember { mutableStateOf(false) }
    var reapprovalDismissedKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(branchId) {
        val id = branchId ?: return@LaunchedEffect
        runCatching {
            repo.observeBranch(id).collect { b -> branch = b }
        }
    }

    // v1.2.25: 중대재해 알림 푸시 클릭으로 진입하면 [중대재해] 탭을 연다
    LaunchedEffect(openDisasterOnStart) {
        if (openDisasterOnStart) {
            sub = "disaster"
            lastSub = lastSub + ("news" to "disaster")
            onConsumedDisaster()
        }
    }

    if (branchId == null) {
        Column(Modifier.fillMaxSize()) {
            AppTopBar(title = "호남안전ON · 지사팀장", subtitle = session.name, onLogout = onLogout, logoutLabel = logoutLabel)
            Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("지사 정보가 연결되어 있지 않습니다.\n마스터에게 지사팀장 권한을 다시 요청하세요.")
                Spacer(Modifier.height(12.dp))
                Button(onClick = onLogout) { Text(logoutLabel) }
            }
        }
        return
    }

    val b = branch
    if (b == null) {
        Column(Modifier.fillMaxSize()) {
            AppTopBar(title = "호남안전ON · 지사팀장", subtitle = session.name, onLogout = onLogout, logoutLabel = logoutLabel)
            LoadingBox()
        }
        return
    }

    // ---- 마스터 승인 대기 / 거절 화면 ----
    if (!b.isApproved) {
        Column(Modifier.fillMaxSize()) {
            AppTopBar(
                title = "${b.displayTeamName} · " + if (b.isRejected) "재승인 필요" else "승인 대기",
                subtitle = joinDistinct(b.managerDisplayTitle, PhoneUtils.pretty(session.phone)),
                onLogout = onLogout,
                logoutLabel = logoutLabel,
            )
            PendingApprovalView(
                branch = b,
                session = session,
                onRefresh = { scope.launch { repo.syncFcmToken(session) } },
                onRequestReapproval = {
                    scope.launch {
                        repo.requestBranchApproval(b.id, session.phone)
                    }
                },
            )
        }
        // v1.0.6: 승인이 해제/거절/대기 상태이면 진입 즉시 [마스터 재승인이 필요합니다] 팝업을 띄웁니다.
        // (상태가 바뀌면 키가 달라져 다시 팝업이 뜹니다)
        val reKey = "${b.approvalStatus}|${b.requestedAt}|${b.approvedAt}"
        if (reapprovalDismissedKey != reKey) {
            ReapprovalDialog(
                branch = b,
                session = session,
                repo = repo,
                onDismiss = { reapprovalDismissedKey = reKey },
            )
        }
        return
    }

    // v1.2.27: 하단 내비 5개 고정 탭 + 상단 세부 탭 (현황 / 알림 / 점검 / 뉴스 / 관리)
    // v1.2.35: 메뉴 정리 — 현황(오늘 현황·오늘안전다짐) / 알림(스케줄·긴급 발송·발송 내역) / 관리(차량 관리·보안 잠금)
    val navGroups = listOf(
        NavGroup("status", "현황", Icons.Default.Home, listOf(SubTabItem("summary", "요약"), SubTabItem("check", "안전체크"), SubTabItem("pledges", "오늘안전다짐"))),
        NavGroup("alert", "알림", Icons.Default.Notifications, listOf(SubTabItem("schedule", "안전 점검스케줄"), SubTabItem("urgentSend", "🚨 긴급 발송"), SubTabItem("history", "발송 내역"))),
        NavGroup("inspect", "점검", Icons.Default.CheckCircle, listOf(SubTabItem("ladder", "사다리 점검"), SubTabItem("blackbox", "블랙박스 점검"), SubTabItem("extinguisher", "차량용 소화기 점검"))),
        NavGroup("news", "뉴스", Icons.Default.List, listOf(SubTabItem("news", "안전뉴스"), SubTabItem("disaster", "중대재해"))),
        NavGroup("manage", "관리", Icons.Default.Settings, listOf(SubTabItem("vehicles", "차량 관리"), SubTabItem("security", "보안 잠금"))),
    )
    val groupKey = navGroups.firstOrNull { g -> g.subs.any { it.key == sub } }?.key ?: "status"
    val currentGroup = navGroups.first { it.key == groupKey }
    Scaffold(
        topBar = {
            Column {
                AppTopBar(
                    title = "${b.displayTeamName} · 안전체크",
                    subtitle = joinDistinct(b.managerDisplayTitle, session.name),
                    onLogout = onLogout,
                    logoutLabel = logoutLabel,
                    onHelp = { showGuide = true },
                    actionLabel = "PIN 변경",
                    onAction = { showPinDialog = true },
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
        // v1.2.31: 세부 탭 좌우 스와이프 전환 (현황 오늘 현황↔차량 관리 · 알림 · 점검 · 뉴스)
        SubTabSwipeBox(
            subs = currentGroup.subs,
            selectedKey = sub,
            onSelect = { k -> sub = k; lastSub = lastSub + (groupKey to k) },
            modifier = Modifier.fillMaxSize().padding(inner),
        ) {
            when (sub) {
                "summary" -> BranchTodayTab(
                    repo, branchId, b, session, mode = "summary",
                    onOpenCheck = { checkFilter = "unsubmitted"; sub = "check"; lastSub = lastSub + ("status" to "check") },
                    onOpenPledges = { sub = "pledges"; lastSub = lastSub + ("status" to "pledges") },
                    onOpenNews = { sub = "news"; lastSub = lastSub + ("news" to "news") },
                    onOpenInspect = { sub = "ladder"; lastSub = lastSub + ("inspect" to "ladder") },
                )
                "check" -> BranchTodayTab(
                    repo, branchId, b, session, mode = "check", checkFilter = checkFilter,
                    onFilterChange = { checkFilter = it },
                    onOpenNews = { sub = "news"; lastSub = lastSub + ("news" to "news") },
                )
                "pledges" -> PledgeAdminTab(repo = repo, onlyBranchId = branchId, branch = b)
                "schedule" -> BranchScheduleTab(repo, branchId, onGoRequests = { historyFilter = "requests"; sub = "history"; lastSub = lastSub + ("alert" to "history") })
                "requests" -> BranchRequestListTab(repo, branchId, branchName = b.displayTeamName)
                "urgentSend" -> UrgentSendTab(repo, session, onlyBranchId = branchId)
                "urgentResults" -> UrgentResultsTab(repo, session, onlyBranchId = branchId)
                "history" -> DispatchHistoryTab(repo, session, branchId, b.displayTeamName, historyFilter) { historyFilter = it }
                "vehicles" -> BranchVehiclesTab(repo, branchId)
                "blackbox" -> InspectionAdminTab(repo = repo, type = "blackbox", onlyBranchId = branchId, session = session)
                "ladder" -> InspectionAdminTab(repo = repo, type = "ladder", onlyBranchId = branchId, session = session)
                "extinguisher" -> InspectionAdminTab(repo = repo, type = "extinguisher", onlyBranchId = branchId, session = session)
                "news" -> NewsPreviewTab(repo)
                "disaster" -> MajorDisasterTab(repo) // v1.2.25: ⚠️ 중대재해 알림
                else -> SecurityBlocksTab(repo, session)
            }
        }
    }
    if (showGuide) {
        UserGuideDialog(role = Role.BRANCH_MANAGER, onDismiss = { showGuide = false })
    }
    if (showPinDialog) {
        ManagerPinChangeDialog(repo = repo, branch = b, onDismiss = { showPinDialog = false })
    }
}

@Composable
private fun PendingApprovalView(
    branch: Branch,
    session: Session,
    onRefresh: () -> Unit,
    onRequestReapproval: () -> Unit = {},
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (branch.isRejected) "권한 신청이 거절되었습니다" else "마스터 승인 대기 중입니다",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.height(8.dp))
            if (branch.isRejected) {
                Text(
                    "지사·소팀장 정보가 변경되었거나 마스터 승인이 해제되었습니다.\n아래 [재승인 요청하기] 버튼을 눌러 마스터 승인을 받아 주세요.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                Text(
                    if (branch.isApprovalWaiting)
                        "재승인 요청이 접수되어 마스터 승인 대기 중입니다.\n마스터가 승인하면 바로 설정 기능(차량 등록, 알림 시간·안전 문구 설정)을 사용할 수 있습니다."
                    else
                        "아직 마스터 승인 전입니다.\n아래 [재승인 요청하기] 버튼을 눌러 마스터 승인을 받아 주세요.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Spacer(Modifier.height(10.dp))
            InfoLine("소팀장 이름", branch.managerDisplayTitle)
            InfoLine("사전 등록 번호", PhoneUtils.pretty(branch.managerPhone ?: "-"))
            InfoLine("신청한 번호", PhoneUtils.pretty(branch.requestedPhone ?: session.phone))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("번호 일치 여부", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(96.dp))
                if (branch.requestPhoneMatches) StatusPill("일치", PillGreenBg, PillGreenFg)
                else StatusPill("불일치", PillRedBg, PillRedFg)
            }
            branch.requestedAt?.let { ts ->
                Spacer(Modifier.height(4.dp))
                InfoLine("신청 시각", TimeUtils.formatStamp(ts))
            }
            if (!branch.requestPhoneMatches && !branch.isRejected) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "신청한 번호가 마스터가 등록한 번호와 다릅니다. 마스터가 승인할 수 없으니 번호를 확인해 주세요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "이 화면은 실시간으로 갱신됩니다. 마스터가 승인하면 바로 설정 화면으로 바뀝니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = onRequestReapproval, modifier = Modifier.fillMaxWidth()) {
                Text(if (branch.isApprovalWaiting) "재승인 요청 다시 보내기" else "재승인 요청하기", fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onRefresh, modifier = Modifier.fillMaxWidth()) { Text("다시 확인 (알림 연결 갱신)") }
        }
    }
}

/** v1.0.6: 승인이 해제/거절/대기 상태인 소팀장에게 띄우는 [마스터 재승인이 필요합니다] 팝업 */
@Composable
private fun ReapprovalDialog(
    branch: Branch,
    session: Session,
    repo: SafetyRepository,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    val waiting = branch.isApprovalWaiting
    SafeDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = "마스터 재승인이 필요합니다",
        dismissable = !busy,
        buttons = {
            if (!waiting) {
                Button(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        message = null
                        scope.launch {
                            repo.requestBranchApproval(branch.id, session.phone)
                                .onSuccess {
                                    messageIsError = false
                                    message = "재승인 요청을 보냈습니다. 마스터 승인을 기다려 주세요."
                                }
                                .onFailure {
                                    messageIsError = true
                                    message = it.message ?: "재승인 요청에 실패했습니다."
                                }
                            busy = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (busy) "요청 중…" else "재승인 요청하기", fontWeight = FontWeight.Bold) }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("닫기") }
            } else {
                Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("확인") }
            }
        },
    ) {
        Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(branch.displayTeamName, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    when {
                        branch.isRejected -> StatusPill("거절됨", PillRedBg, PillRedFg)
                        waiting -> StatusPill("승인 대기(신청함)", PillAmberBg, PillAmberFg)
                        else -> StatusPill("승인 대기(신청 전)", PillAmberBg, PillAmberFg)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    when {
                        branch.isRejected -> "지사·소팀장 정보가 변경되었거나 마스터 승인이 해제되었습니다.\n아래 [재승인 요청하기] 버튼을 눌러 마스터 승인을 받아 주세요."
                        waiting -> "재승인 요청이 접수되어 마스터 승인 대기 중입니다.\n마스터가 승인하면 화면이 바로 열립니다."
                        else -> "아직 마스터 승인 전입니다.\n아래 [재승인 요청하기] 버튼을 눌러 마스터 승인을 받아 주세요."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (!waiting) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "마스터가 [지사·소팀장] 화면에서 승인하면 바로 사용할 수 있습니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (message != null) {
                    Spacer(Modifier.height(8.dp))
                    MessageBanner(message, isError = messageIsError)
                }
        }
    }
}

/** v1.0.6: 소팀장 본인 PIN 변경 (기존 PIN 해시 비교 → 새 PIN SHA-256 해시로 저장) */
@Composable
private fun ManagerPinChangeDialog(repo: SafetyRepository, branch: Branch, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val hasPin = !branch.managerPinHash.isNullOrBlank()
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    SafeDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = "내 PIN 변경",
        dismissable = !busy,
        buttons = {
            if (done) {
                Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("확인") }
            } else {
                Button(
                    enabled = !busy,
                    onClick = {
                        val cur = currentPin.trim()
                        val np = newPin.trim()
                        val cp = confirmPin.trim()
                        when {
                            hasPin && !cur.matches(Regex("^\\d{4}$")) -> error = "현재 PIN 4자리를 입력하세요."
                            !np.matches(Regex("^\\d{4}$")) -> error = "새 PIN은 숫자 4자리로 입력하세요."
                            np != cp -> error = "새 PIN과 새 PIN 확인이 일치하지 않습니다."
                            hasPin && np == cur -> error = "현재 PIN과 다른 새 PIN을 입력하세요."
                            else -> {
                                busy = true
                                error = null
                                scope.launch {
                                    repo.changeManagerPin(branch.id, cur, np)
                                        .onSuccess { busy = false; done = true }
                                        .onFailure { busy = false; error = it.message ?: "PIN 변경에 실패했습니다." }
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (busy) "저장 중…" else "저장", fontWeight = FontWeight.Bold) }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("취소") }
            }
        },
    ) {
            if (done) {
                Text("PIN을 변경했습니다.\n다음 로그인부터 새 PIN을 입력하세요.", style = MaterialTheme.typography.bodyMedium)
            } else {
                Column {
                    Text(
                        if (hasPin) "현재 PIN을 확인한 뒤 새 PIN으로 변경합니다.\nPIN은 SHA-256 해시로만 저장되며 평문은 저장되지 않습니다."
                        else "아직 PIN이 설정되지 않았습니다. 새 PIN만 입력하면 바로 설정됩니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (hasPin) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = currentPin,
                            onValueChange = { currentPin = it.filter { ch -> ch.isDigit() }.take(4) },
                            label = { Text("현재 PIN 4자리") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { newPin = it.filter { ch -> ch.isDigit() }.take(4) },
                        label = { Text("새 PIN 4자리") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = confirmPin,
                        onValueChange = { confirmPin = it.filter { ch -> ch.isDigit() }.take(4) },
                        label = { Text("새 PIN 확인") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    MessageBanner(error)
                }
            }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.padding(vertical = 2.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(96.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

// =====================================================================
// 탭 1: 오늘 현황 (가입 완료 차량 우선 + 문구별 체크 진행도 + 원터치 전화)
// =====================================================================
private data class BranchTodayLoad(
    val vehicles: List<Vehicle>,
    val submissions: List<CheckSubmission>,
    val schedules: List<DailySchedule>,
    val newsViews: List<NewsView>,
    val inspections: List<MonthlyInspection> = emptyList(),
    // v1.2.8: 확인(앱 열기)/수신 시각을 안전메시지 체크 구역 서브 정보로 표시
    val receipts: List<PushReceipt> = emptyList(),
)

@Composable
private fun BranchTodayTab(
    repo: SafetyRepository,
    branchId: String,
    branch: Branch,
    session: Session,
    mode: String = "check", // v1.2.36: "summary" 요약 | "check" 안전체크
    checkFilter: String = "all", // "all" 전체 | "unsubmitted" 미제출 | "done" 완료
    onFilterChange: (String) -> Unit = {},
    onOpenCheck: () -> Unit = {},
    onOpenPledges: () -> Unit = {},
    onOpenNews: () -> Unit = {},
    onOpenInspect: () -> Unit = {},
) {
    val context = LocalContext.current
    val today = TimeUtils.today()
    // v1.2.29: 날짜 선택기(◀ 이전날 · 날짜 · 다음날 ▶)에서 고른 날짜 — 상단 제출 현황·알림·차량 카드·엑셀(CSV) 이 모두 이 날짜 기준
    var viewDate by remember { mutableStateOf(today) }
    var vehicles by remember { mutableStateOf<List<Vehicle>>(emptyList()) }
    var submissions by remember { mutableStateOf<List<CheckSubmission>>(emptyList()) }
    // v1.0.8: 하루에 주간·야간 여러 예약이 있을 수 있어 목록으로 불러온다
    var schedules by remember { mutableStateOf<List<DailySchedule>>(emptyList()) }
    // v1.1.1: 오늘 차량별 안전 뉴스 시청 기록
    var newsViews by remember { mutableStateOf<List<NewsView>>(emptyList()) }
    // v1.2.0: 이번 달(소화기는 이번 분기) 3종 정기점검 기록 — 차량 카드 배지 + 상세 모달
    var inspections by remember { mutableStateOf<List<MonthlyInspection>>(emptyList()) }
    // v1.2.8: 푸시 수신 기록 — 예정/발송/확인(앱 열기) 시각 서브 정보
    var receipts by remember { mutableStateOf<List<PushReceipt>>(emptyList()) }
    // v1.2.33: 그 날짜 오늘안전다짐(주간·야간) — 접힘 차량 카드 칩
    var pledges by remember { mutableStateOf<List<SafetyPledge>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    // v1.2.21: 컴팩트 아코디언 — 펼친 차량 ID 집합(기본 모두 접힘) + 안내 배너(재로그인 알림 예약 등)
    var expandedVehicleIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var info by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var zoomPhoto by remember { mutableStateOf<String?>(null) }
    // v1.2.2: [로그인 기록] 팝업 대상 차량
    var logTarget by remember { mutableStateOf<Vehicle?>(null) }
    // v1.2.31: 구버전 전체 업데이트 알림 확인 다이얼로그 + 최신 버전명
    var showUpdateConfirm by remember { mutableStateOf(false) }
    var latestVersionName by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { latestVersionName = runCatching { repo.getAppRelease()?.latestVersionName }.getOrNull().orEmpty() }
    val scope = rememberCoroutineScope()
    var csvMode by remember { mutableStateOf("daily") } // "daily" | "monthly"
    var csvBusy by remember { mutableStateOf(false) }
    var csvError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(reloadKey, viewDate) {
        loading = true
        try {
            val v = repo.listVehicles(branchId).filter { it.active }
            val s = repo.listSubmissionsOfBranchOnDate(branchId, viewDate)
            val scs = repo.listSchedulesOnDate(branchId, viewDate)
            val nvs = runCatching { repo.listNewsViewsOnDate(viewDate, onlyBranchId = branchId) }.getOrDefault(emptyList())
            val insps = runCatching { repo.listInspectionsForOverview(branchId) }.getOrDefault(emptyList())
            val rcs = runCatching { repo.listPushReceiptsOfBranchOnDate(branchId, viewDate) }.getOrDefault(emptyList())
            // v1.2.33: 오늘안전다짐(그 날짜 주간·야간) — 접힘 차량 카드 칩
            val pls = runCatching { repo.listPledgesOfBranchOnDate(branchId, viewDate) }.getOrDefault(emptyList())
            vehicles = v
            submissions = s
            schedules = scs
            newsViews = nvs
            inspections = insps
            receipts = rcs
            pledges = pls
            message = null
        } catch (e: CancellationException) {
            throw e // 화면 이탈·재조회로 인한 정상 취소 — 에러 배너로 표시하지 않음
        } catch (e: Exception) {
            message = e.message ?: "불러오기 실패"
        }
        loading = false
    }

    // v1.2.2: 차량 목록 실시간 구독 — 차량이 로그인/로그아웃하면 새로고침 없이 배지가 바로 바뀝니다.
    LaunchedEffect(Unit) {
        runCatching { repo.observeVehicles(branchId).collect { list -> vehicles = list.filter { it.active } } }
    }

    // v1.2.6: 선택한 날짜(viewDate)의 알림 일정·제출 실시간 구독 — 관리자가 발송 알림을 [삭제]하거나 차량이 제출하면
    //  차량 카드의 X / N회 완료·회차 배지가 새로고침 없이 즉시 갱신됩니다(현재 존재하는 daily_schedules 회차 기준·시간순).
    LaunchedEffect(viewDate) {
        runCatching {
            repo.observeSchedulesOfBranchOnDate(branchId, viewDate).collect { list ->
                schedules = list.sortedBy { it.time }
            }
        }
    }
    LaunchedEffect(viewDate) {
        runCatching {
            repo.observeSubmissionsOfBranchOnDate(branchId, viewDate).collect { list ->
                submissions = list
            }
        }
    }
    // v1.2.8: 푸시 수신 기록 실시간 구독 — 확인(앱 열기)·수신 시각 즉시 갱신 (지사 범위)
    LaunchedEffect(viewDate) {
        runCatching {
            repo.observePushReceiptsOfBranchOnDate(branchId, viewDate).collect { list ->
                receipts = list
            }
        }
    }
    // v1.2.26: 정기점검 3종 실시간 구독 — 점검 기록 삭제/제출/수정 즉시 차량 카드 정기점검 배지 갱신
    LaunchedEffect(Unit) {
        runCatching {
            repo.observeInspectionsForOverview(branchId).collect { list ->
                inspections = list
            }
        }
    }
    // v1.2.33: 오늘안전다짐 실시간 구독 — 차량이 다짐을 제출하면 접힘 카드 칩(주간 ✓ / 지각 / 미작성) 즉시 갱신
    LaunchedEffect(viewDate) {
        runCatching {
            repo.observePledgesOfBranchOnDate(branchId, viewDate).collect { list ->
                pledges = list
            }
        }
    }

    val subsByVehicle = submissions.groupBy { it.vehicleId }
    val receiptByVehicle = receipts.associateBy { it.vehicleId }
    val newsViewByVehicle = newsViews.associateBy { it.vehicleId }
    // v1.2.8: 회차 기준 — 실제 미제출 회차가 있는 차량은 제출로 세지 않는다
    // v1.2.10: 오늘 대상 스케줄이 0건인 차량은 미제출이 아니라 '발송 알림 없음'(회색)으로 따로 집계
    val roundsByVehicle = vehicles.associate { v ->
        v.id to vehicleRoundsOf(repo, branchId, viewDate, v.id, schedules, subsByVehicle[v.id] ?: emptyList())
    }
    val noAlarm = vehicles.count { (roundsByVehicle[it.id] ?: emptyList()).isEmpty() }
    val targetTotal = vehicles.size - noAlarm
    val done = vehicles.count { v ->
        val vSubs = subsByVehicle[v.id] ?: emptyList()
        val vRounds = roundsByVehicle[v.id] ?: emptyList()
        val vst = roundStatusSummary(vRounds)
        vRounds.isNotEmpty() && vst.unsubmitted == 0 && vst.submittedAny > 0
    }
    val scs = schedules
    val sc = schedules.firstOrNull { it.status == "scheduled" } ?: schedules.lastOrNull()
    // v1.2.31: 구버전 차량 식별(최신 버전 기준) + 수동 업데이트 알림 요청자
    val effectiveLatest = latestVersionName.ifBlank { BuildConfig.VERSION_NAME }
    val outdatedVehicles = vehicles.filter { it.isAppVersionOutdated(effectiveLatest) }
    val requestedBy = (branch.displayTeamName + " 소팀장 " + branch.managerDisplayTitle.ifBlank { branch.managerName }).trim()
    // 가입 완료(앱 연결됨) 차량 우선, 그 다음 호출부호 순
    val sortedVehicles = vehicles.sortedWith(compareBy({ !it.joinCompleted }, { it.callsign }))
    // v1.2.33: 접힘 차량 카드 주간/야간 오늘안전다짐 칩
    val pledgeMap = SafetyPledgeRules.mapPledges(pledges)
    // v1.2.36: 이달 정기점검(3종) 완료 차량 수 — 이미 불러온 inspections 재사용(추가 읽기 0)
    val inspectionDoneCount = vehicles.count { v ->
        val mine = inspections.filter { it.vehicleId == v.id }
        INSPECTION_TYPES.all { t -> inspectionStatusOf(mine.inCurrentPeriod(t.key)) == "done" }
    }
    val unsubmittedVehicleCount = vehicles.count { v -> roundStatusSummary(roundsByVehicle[v.id] ?: emptyList()).unsubmitted > 0 }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                TimeUtils.dayLabel(viewDate) + (if (mode == "summary") " 요약" else " 안전체크"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { QueryCache.clear(); reloadKey++ }) { Icon(Icons.Default.Refresh, contentDescription = "새로고침") }
        }
        MessageBanner(message)
        MessageBanner(info, isError = false)
        if (loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
        }

        if (mode == "summary") {
            // ---- v1.2.36: 현황 > 요약 — KPI 3칸(안전체크 · 안전다짐 · 정기점검) + 날씨 1줄 + 오늘의 알림 + 오늘의 안전문화 ----
            val nowRound = SafetyPledgeRules.roundAt(System.currentTimeMillis())
            val shifts = if (viewDate == today && nowRound.shiftDate == viewDate) listOf(nowRound.shift) else listOf("day", "night")
            var pDone = 0
            var pTotal = 0
            for (v in vehicles) for (sh in shifts) {
                pTotal += 1
                if (pledgeMap["${branchId}_${v.id}_${viewDate}_${sh}"] != null) pDone += 1
            }
            ManagerKpiRow(
                checkDone = done, checkTotal = targetTotal, pledgeDone = pDone, pledgeTotal = pTotal,
                inspectDone = inspectionDoneCount, inspectTotal = vehicles.size,
                onCheck = onOpenCheck,
                onPledge = onOpenPledges,
                onInspect = onOpenInspect,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            // 구버전 N대 — 1대 이상 있을 때만 얇은 1줄 배너 (0대면 완전히 숨김)
            OutdatedOneLineBanner(
                count = outdatedVehicles.size,
                onSend = { showUpdateConfirm = true },
                modifier = Modifier.padding(bottom = 8.dp),
            )
            // v1.2.36(추가): 오늘 날씨 1줄 카드 — 대원 홈과 동일한 기존 GPS 날씨 모듈 재사용
            val weather = rememberWeatherState()
            var showWeatherDetail by remember { mutableStateOf(false) }
            WeatherOneLineCard(state = weather, onOpenDetail = { showWeatherDetail = true }, modifier = Modifier.padding(bottom = 8.dp))
            if (showWeatherDetail) WeatherDetailDialog(state = weather, onDismiss = { showWeatherDetail = false })
            Spacer(Modifier.height(2.dp))
            // 오늘의 알림 — 기본 1줄 접힘
            TodayNoticeAccordion(
                schedules = scs,
                vehicles = vehicles,
                title = if (viewDate == today) "오늘의 알림" else TimeUtils.dateTitle(viewDate) + "의 알림",
                isToday = viewDate == today,
                stateKey = "branch:$branchId:$viewDate",
            )
            Spacer(Modifier.height(8.dp))
            // 오늘의 안전문화 컴팩트 카드
            SafetyCultureCard(compact = true, onGoNews = onOpenNews)
        } else {
            // ---- v1.2.36: 현황 > 안전체크 — 날짜 · 엑셀(CSV) · 필터 칩(미제출/완료/전체) · 깔끔한 접힘 차량 카드 ----
            Spacer(Modifier.height(8.dp))
            SectionCard {
                Text(
                    (if (viewDate == today) "오늘 제출 현황" else TimeUtils.dateTitle(viewDate) + " 제출 현황") +
                        "  $done/$targetTotal" + (if (noAlarm > 0) " · 발송 알림 없음 ${noAlarm}대" else ""),
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { if (targetTotal == 0) 0f else done.toFloat() / targetTotal },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "가입 완료 ${vehicles.count { it.joinCompleted }}대 · 미가입 ${vehicles.count { !it.joinCompleted }}대",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WeatherChip(text = "일별 엑셀", selected = csvMode == "daily", onClick = { csvMode = "daily"; csvError = null })
                    WeatherChip(text = "월별 엑셀", selected = csvMode == "monthly", onClick = { csvMode = "monthly"; csvError = null })
                }
                Spacer(Modifier.height(6.dp))
                if (csvMode == "daily") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { viewDate = TimeUtils.minusDay(viewDate); csvError = null }) { Text("◀ 이전날") }
                        Text(
                            TimeUtils.dayLabel(viewDate),
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Center,
                            fontWeight = FontWeight.Bold,
                        )
                        OutlinedButton(onClick = { if (viewDate < today) viewDate = TimeUtils.plusDays(viewDate, 1); csvError = null }, enabled = viewDate < today) { Text("다음날 ▶") }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { viewDate = TimeUtils.plusMonths(viewDate, -1); csvError = null }) { Text("◀ 이전 달") }
                        Text(
                            TimeUtils.monthLabel(viewDate),
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Center,
                            fontWeight = FontWeight.Bold,
                        )
                        OutlinedButton(
                            onClick = { if (TimeUtils.monthKey(viewDate) < TimeUtils.monthKey(today)) viewDate = TimeUtils.plusMonths(viewDate, 1); csvError = null },
                            enabled = TimeUtils.monthKey(viewDate) < TimeUtils.monthKey(today),
                        ) { Text("다음 달 ▶") }
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    enabled = !csvBusy,
                    onClick = {
                        val monthly = csvMode == "monthly"
                        val dates = if (monthly) {
                            TimeUtils.daysOfMonth(viewDate).filter { it <= today }
                        } else listOf(viewDate)
                        if (dates.isEmpty()) {
                            csvError = "아직 데이터가 없는 달입니다. [이전 달]을 눌러 지난달을 선택하세요."
                            return@OutlinedButton
                        }
                        csvBusy = true
                        csvError = null
                        scope.launch {
                            runCatching {
                                val bList = listOf(branch)
                                val data = coroutineScope {
                                    dates.map { d -> async { d to repo.loadCsvDayData(d, bList, onlyBranchId = branchId) } }.awaitAll().toMap()
                                }
                                val csv = CsvExporter.buildPeriodCsv(dates, bList, vehicles, data)
                                val key = if (monthly) TimeUtils.monthKey(viewDate) else viewDate
                                CsvExporter.shareCsv(context, CsvExporter.periodFileName(branch, key), csv)
                            }.onFailure { csvError = it.message ?: "CSV를 만들지 못했습니다." }
                            csvBusy = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        when {
                            csvBusy -> "엑셀(CSV) 만드는 중…"
                            csvMode == "monthly" -> "${TimeUtils.monthLabel(viewDate)} 월별 엑셀(CSV) 다운로드"
                            else -> "$viewDate 일별 엑셀(CSV) 다운로드"
                        } + " · " + CsvExporter.branchDisplayName(branch)
                    )
                }
                MessageBanner(csvError)
            }

            Spacer(Modifier.height(8.dp))
            // 필터 칩: 미제출 N · 완료 N · 전체 N
            val filterList = listOf("unsubmitted" to "미제출 $unsubmittedVehicleCount", "done" to "완료 $done", "all" to "전체 ${vehicles.size}")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                filterList.forEach { (k, label) ->
                    WeatherChip(text = label, selected = checkFilter == k, onClick = { onFilterChange(k) })
                }
            }

            if (!loading && vehicles.isEmpty()) {
                EmptyHint("등록된 차량이 없습니다. [차량 관리] 탭에서 호출부호(예: 592호)와 담당지역(예: 무주), 블루넷(로그인) 번호로 차량을 먼저 등록하세요.")
            }
            val checkVehicles = sortedVehicles.filter { v ->
                val rr = roundsByVehicle[v.id] ?: emptyList()
                val st = roundStatusSummary(rr)
                when (checkFilter) {
                    "unsubmitted" -> st.unsubmitted > 0
                    "done" -> rr.isNotEmpty() && st.unsubmitted == 0 && st.submittedAny > 0
                    else -> true
                }
            }
            if (checkVehicles.isNotEmpty()) {
                val allExpanded = checkVehicles.all { it.id in expandedVehicleIds }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    Text(
                        "차량 카드 — 접힌 요약 · ▼ 누르면 상세",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(onClick = {
                        expandedVehicleIds = if (allExpanded) emptySet() else checkVehicles.map { it.id }.toSet()
                    }) { Text(if (allExpanded) "전체 접기" else "전체 펼치기") }
                }
            } else if (!loading && vehicles.isNotEmpty()) {
                EmptyHint(if (checkFilter == "unsubmitted") "미제출 차량이 없습니다." else "완료된 차량이 없습니다.")
            }
            checkVehicles.forEach { v ->
                Spacer(Modifier.height(8.dp))
                SectionCard {
                    VehicleCardSections(
                        repo = repo,
                        branchId = branchId,
                        date = viewDate,
                        branchName = branch.displayTeamName,
                        vehicle = v,
                        schedules = scs,
                        submissions = subsByVehicle[v.id] ?: emptyList(),
                        receipt = receiptByVehicle[v.id],
                        newsView = newsViewByVehicle[v.id],
                        inspections = inspections.filter { it.vehicleId == v.id },
                        onLoginLog = { logTarget = v },
                        onPhotoZoom = { zoomPhoto = it },
                        expanded = v.id in expandedVehicleIds,
                        onToggle = {
                            expandedVehicleIds = if (v.id in expandedVehicleIds) expandedVehicleIds - v.id else expandedVehicleIds + v.id
                        },
                        onReloginNotice = { ok, text -> info = text; message = null },
                        requestedBy = requestedBy,
                        pledges = SafetyPledgeRules.pledgesForVehicleDay(pledgeMap, branchId, v.id, viewDate),
                        session = session,
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    logTarget?.let { v -> VehicleLoginLogDialog(repo, v) { logTarget = null } }
    // v1.2.31: 구버전 전체 업데이트 알림 확인 다이얼로그
    if (showUpdateConfirm && outdatedVehicles.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showUpdateConfirm = false },
            title = { Text("구버전 전체 업데이트 알림") },
            text = { Text("구버전 차량 ${outdatedVehicles.size}대(${outdatedVehicles.joinToString(", ") { it.displayCallSign }})에 최신 버전 업데이트 알림을 보냅니다. 다음 스케줄러 실행(1분 이내)에 1회 발송됩니다.") },
            confirmButton = {
                Button(onClick = {
                    showUpdateConfirm = false
                    scope.launch {
                        repo.requestManualUpdateNotice(outdatedVehicles.map { it.id }, requestedBy)
                            .onSuccess { info = "구버전 ${it}대에 업데이트 알림을 요청했습니다. 다음 실행(1분 이내)에 1회 발송됩니다."; message = null }
                            .onFailure { message = it.message ?: "업데이트 알림을 요청하지 못했습니다."; info = null }
                    }
                }) { Text("업데이트 알림 보내기", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showUpdateConfirm = false }) { Text("취소") } },
        )
    }
    zoomPhoto?.let { b64 ->
        PhotoZoomDialog(photoBase64 = b64, onDismiss = { zoomPhoto = null })
    }
}

@Composable
private fun DayNightPill(isDay: Boolean) {
    if (isDay) StatusPill("☀ 주간", PillAmberBg, PillAmberFg) else StatusPill("🌙 야간", PillBlueBg, PillBlueFg)
}

/** 날짜(yyyy-MM-dd) → DatePicker 가 쓰는 UTC 자정 밀리초 */
private fun dateToUtcMillis(date: String): Long =
    // v1.2.35: 잘못된 날짜 문자열에도 크래시하지 않도록 방어 — 파싱 실패 시 오늘(KST) 날짜
    runCatching { LocalDate.parse(date) }.getOrElse { LocalDate.now(java.time.ZoneId.of("Asia/Seoul")) }
        .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

/** DatePicker 의 UTC 밀리초 → 날짜(yyyy-MM-dd) */
private fun utcMillisToDate(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()

// =====================================================================
// 탭 2: 안전 점검스케줄 (v1.0.8)
//   - 위: [스케줄 시작] 예약 폼 (날짜 선택 · 과거 불가 / 주간·야간 제한 없는 시각 + 주간·야간 배지 / 안전 문구 최대 7개)
//   - 보조: 7일치 랜덤 자동 생성(접기/펴기)
//   - 하단: 📋 기본 점검 항목 관리 (v1.2.5: 기존 [점검 항목 관리] 탭 통합 · 접기/펴기)
//   - v1.2.6: 요청 리스트는 별도 [요청 리스트] 탭으로 분리 (등록 성공 시 토스트 + 자동 이동)
// =====================================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BranchScheduleTab(repo: SafetyRepository, branchId: String, onGoRequests: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val today = TimeUtils.today()
    val initialTemplate = remember { seasonalSafetyTemplate(today, "", 0) }
    var selectedDate by remember { mutableStateOf(today) }
    var time by remember { mutableStateOf("") }
    var messages by remember { mutableStateOf(initialTemplate.messages) }
    // v1.2.3: 계절×주야 자동 템플릿 — 사용자가 문구를 직접 수정하기 전에는 날짜/시각 변경 시 자동으로 다시 채운다
    var autoFilled by remember { mutableStateOf(true) }
    var appliedTemplateKey by remember { mutableStateOf(initialTemplate.key) }
    var templateNote by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var schedules by remember { mutableStateOf<List<DailySchedule>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var showDatePicker by remember { mutableStateOf(false) }
    // 보조: 7일치 랜덤 자동 생성
    var showRandom by remember { mutableStateOf(false) }
    var rangeStart by remember { mutableStateOf("04:00") }
    var rangeEnd by remember { mutableStateOf("06:00") }
    var generating by remember { mutableStateOf(false) }
    // v1.2.5: 🔄 자동 문구 채우기 변주 인덱스 (누를 때마다 (idx + 1) % 변주 수 로 순환) + 하단 점검 항목 관리 펼침
    var variantIndex by remember { mutableIntStateOf(0) }
    var showChecklist by remember { mutableStateOf(false) }
    // v1.2.7: 발송 대상 차량 — 활성 차량 체크박스 (기본 미선택 0대 · 직접 체크 · 1대 이상 필수)
    var branchVehicles by remember { mutableStateOf<List<Vehicle>>(emptyList()) }
    var selectedVehicleIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(reloadKey) {
        loading = true
        // v1.2.28: 화면 이탈·재조회로 인한 코루틴 정상 취소(CancellationException)는 에러 배너로 표시하지 않음
        runCatchingCancellable { repo.listSchedules(branchId) }
            .onSuccess { schedules = it }
            .onFailure { message = it.message ?: "불러오기 실패" }
        runCatchingCancellable { repo.listVehicles(branchId) }
            .onSuccess { list ->
                branchVehicles = list.filter { it.active }.sortedBy { it.callsign }
                // 삭제·비활성된 차량은 선택에서 자동 제외 (기본은 미선택 0대 유지)
                val activeIds = branchVehicles.map { it.id }.toSet()
                selectedVehicleIds = selectedVehicleIds.filter { it in activeIds }.toSet()
            }
            .onFailure { branchVehicles = emptyList() }
        loading = false
    }

    // 자정이 지나 오늘 날짜가 바뀌면 선택 날짜가 과거가 되지 않도록 오늘로 되돌림
    LaunchedEffect(today) { if (selectedDate < today) selectedDate = today }

    val daytime = repo.isDaytime(time)
    // v1.2.7: 발송 대상 차량 계산 — 체크된 활성 차량만(1대 이상 필수 · 기본 0대 미선택)
    val selectedVehicles = branchVehicles.filter { it.id in selectedVehicleIds }
    val targetCount = selectedVehicles.size
    val targetIds = selectedVehicles.map { it.id }
    val allChecked = branchVehicles.isNotEmpty() && targetCount == branchVehicles.size
    val targetOk = targetCount > 0
    // v1.2.3: 선택한 날짜(계절) × 발송 시각(주간/야간) 자동 문구 템플릿
    val currentTemplate = seasonalSafetyTemplate(selectedDate, time, variantIndex)
    val templateOutdated = !autoFilled && currentTemplate.key != appliedTemplateKey
    LaunchedEffect(currentTemplate.key) {
        if (autoFilled && currentTemplate.key != appliedTemplateKey) {
            // v1.2.5: 계절·주야가 바뀌면 변주 인덱스를 처음(0)으로 되돌리고 다시 채웁니다.
            variantIndex = 0
            val t0 = seasonalSafetyTemplate(selectedDate, time, 0)
            messages = t0.messages
            appliedTemplateKey = t0.key
            templateNote = "계절·주야가 바뀌어 안전 문구를 '${t0.title}' 템플릿으로 자동으로 채웠습니다."
        }
    }
    val timePassedToday = time.isNotEmpty() && selectedDate == today &&
        (TimeUtils.parseMinutes(time) ?: 0) <= TimeUtils.nowMinutes()
    val duplicateTime = time.isNotEmpty() && schedules.any { it.date == selectedDate && it.time == time }
    val messagesBlank = messages.none { it.trim().isNotEmpty() }
    val canStart = selectedDate >= today && time.isNotEmpty() && !timePassedToday && !duplicateTime && !messagesBlank && targetOk && !saving

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text("안전 점검스케줄 · 스케줄 시작", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(
            "날짜와 시각(주간·야간 모두 가능), 안전 문구(최대 ${MAX_SAFETY_MESSAGES}개)를 정하고 [스케줄 시작]을 누르면 그 날짜·시각에 안전점검 알림이 발송됩니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        MessageBanner(message)
        MessageBanner(info, isError = false)

        // ---- 스케줄 시작 예약 폼 ----
        SectionCard {
            // ---- ① v1.2.7: 발송 대상 차량 선택 (맨 위 상단 · 기본 미선택 0대 · 직접 체크 · 1대 이상 필수) ----
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "① 발송 대상 차량 선택 (직접 체크)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = { selectedVehicleIds = if (allChecked) emptySet() else branchVehicles.map { it.id }.toSet() },
                    enabled = branchVehicles.isNotEmpty(),
                ) { Text(if (allChecked) "전체 해제" else "전체 선택") }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "체크한 차량에게만 알림이 발송됩니다. 기본은 미선택(0대)이며, 1대 이상 체크해야 [스케줄 시작]을 누를 수 있습니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (branchVehicles.isEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "사용 중인 차량이 없습니다. [차량 관리] 탭에서 차량을 먼저 등록하세요.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                Spacer(Modifier.height(4.dp))
                // v1.2.23(추가): 발송 차량 체크박스 2열 그리드
                branchVehicles.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pair.forEach { v ->
                            val checked = v.id in selectedVehicleIds
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f).clickable {
                                    selectedVehicleIds = if (checked) selectedVehicleIds - v.id else selectedVehicleIds + v.id
                                },
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { on ->
                                        selectedVehicleIds = if (on) selectedVehicleIds + v.id else selectedVehicleIds - v.id
                                    },
                                )
                                Text(v.displayTitle, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                if (targetOk) "발송 대상: 선택 ${targetCount}대" + (if (allChecked) " (전체)" else "") else "발송할 차량을 1대 이상 선택하세요.",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Bold,
                color = if (targetOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )

            // ② 날짜 선택 (오늘부터, 과거 날짜 불가)
            Spacer(Modifier.height(12.dp))
            Text("② 날짜 선택", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = { if (selectedDate > today) selectedDate = TimeUtils.minusDay(selectedDate) },
                    enabled = selectedDate > today,
                ) { Text("◀ 이전 날") }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(TimeUtils.dayLabel(selectedDate), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Text(selectedDate, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(onClick = { selectedDate = TimeUtils.plusDays(selectedDate, 1) }) { Text("다음 날 ▶") }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { showDatePicker = true }, modifier = Modifier.fillMaxWidth()) {
                Text("📅 달력에서 날짜 선택")
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "오늘($today)부터 선택할 수 있습니다. 과거 날짜는 선택할 수 없습니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // ③ 시각 (주간·야간 제한 없음 + 자동 구분 배지)
            Spacer(Modifier.height(12.dp))
            Text("③ 발송 시각 선택 (주간·야간 모두 가능)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = { openTimePicker(context, time.ifEmpty { "06:00" }) { time = it } },
                    modifier = Modifier.weight(1f),
                ) { Text(if (time.isEmpty()) "발송 시각 선택" else "발송 시각 : $time") }
                if (time.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    DayNightPill(daytime)
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // v1.2.5: 빠른 시각 8개 (시간순 · 09:00 추가)
                listOf("02:00", "04:00", "06:00", "09:00", "12:00", "14:00", "18:00", "22:00").forEach { t ->
                    WeatherChip(text = t, selected = time == t, onClick = { time = t })
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "☀ 주간 = 07:00~18:59 · 🌙 야간 = 19:00~06:59 (배지는 자동 표시)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (timePassedToday) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "오늘은 이미 지난 시각입니다. 더 늦은 시각을 선택하세요.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (duplicateTime) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "이미 같은 날짜·시각(${selectedDate} ${time})에 예약이 있습니다. [요청 리스트] 탭에서 취소 후 다시 등록하세요.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            // 3) 안전 문구 (v1.2.5 최대 7개) + 계절×주야 자동 템플릿(v1.2.7 변주 5세트 · 40세트 순환) + 템플릿
            Spacer(Modifier.height(12.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(10.dp)) {
                    Text(
                        "계절·주야 자동 템플릿: ${currentTemplate.title}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "선택한 날짜의 계절과 발송 시각(☀ 주간 07:00~18:59 / 🌙 야간 19:00~06:59)에 맞춰 안전 문구 ${MAX_SAFETY_MESSAGES}칸을 채웁니다. 🔄 버튼을 누를 때마다 변주 세트(${currentTemplate.variantCount}종 · 계절×주야 40세트)가 바뀝니다. 실시간 기온·날씨는 넣지 않습니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            // v1.2.5: 누를 때마다 변주 세트를 순환((idx + 1) % 변주 수)
                            val next = seasonalSafetyTemplate(selectedDate, time, variantIndex + 1)
                            variantIndex = next.variantIndex
                            messages = next.messages
                            autoFilled = true
                            appliedTemplateKey = next.key
                            templateNote = "'${next.title}' 템플릿으로 안전 문구 ${MAX_SAFETY_MESSAGES}칸을 채웠습니다."
                            message = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("🔄 계절·주야 자동 문구 채우기") }
                    templateNote?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    }
                    if (templateOutdated) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "날짜·시각에 맞는 '${currentTemplate.title}' 템플릿이 있습니다. 이미 수정한 문구가 있어 자동으로 바꾸지 않았습니다 — [🔄 계절·주야 자동 문구 채우기]를 누르면 새 템플릿으로 채워집니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            SafetyMessageEditor(
                repo = repo,
                messages = messages,
                onChange = { messages = it; autoFilled = false; templateNote = null },
                label = "④ 안전 문구 (최대 ${MAX_SAFETY_MESSAGES}개)",
            )
            if (messagesBlank) {
                Spacer(Modifier.height(4.dp))
                Text("안전 문구를 최소 1개 입력하세요.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(12.dp))
            Button(
                enabled = canStart,
                onClick = {
                    if (targetIds.isEmpty()) { message = "발송할 차량을 1대 이상 선택하세요."; return@Button }
                    saving = true
                    message = null
                    info = null
                    scope.launch {
                        repo.requestSchedule(
                            branchId = branchId,
                            date = selectedDate,
                            time = time,
                            safetyMessages = messages,
                            targetVehicleIds = targetIds,
                        ).onSuccess {
                            val okMsg = "${TimeUtils.dayLabel(selectedDate)} ${time} (${if (daytime) "주간" else "야간"}) 스케줄을 등록했습니다."
                            info = okMsg
                            // v1.2.3: 등록 후에는 다시 오늘 날짜 기준 자동 템플릿으로 초기화 (v1.2.5: 변주 인덱스도 0으로)
                            time = ""
                            variantIndex = 0
                            selectedVehicleIds = emptySet() // v1.2.7: 등록 후 발송 대상은 다시 미선택(0대)으로 초기화
                            autoFilled = true
                            templateNote = null
                            reloadKey++
                            Toast.makeText(context, "$okMsg [요청 리스트]에서 확인하세요.", Toast.LENGTH_SHORT).show()
                            // v1.2.6: 스케줄 등록 성공 → 성공 토스트와 함께 [요청 리스트] 탭으로 자동 이동
                            onGoRequests()
                        }.onFailure { message = it.message ?: "등록 실패" }
                        saving = false
                    }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text(if (saving) "등록 중…" else "스케줄 시작", fontWeight = FontWeight.Bold) }
            if (!canStart && !saving) {
                Spacer(Modifier.height(4.dp))
                Text(
                    when {
                        !targetOk -> "발송할 차량을 1대 이상 선택하세요."
                        time.isEmpty() -> "발송 시각을 선택하면 [스케줄 시작]을 누를 수 있습니다."
                        messagesBlank -> "안전 문구를 입력하면 [스케줄 시작]을 누를 수 있습니다."
                        timePassedToday -> "오늘 지난 시각은 등록할 수 없습니다."
                        duplicateTime -> "이미 같은 날짜·시각 예약이 있습니다."
                        else -> ""
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // ---- 보조: 7일치 랜덤 자동 생성 (접기/펴기) ----
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = { showRandom = !showRandom }, modifier = Modifier.fillMaxWidth()) {
            Text(if (showRandom) "보조 · 7일치 랜덤 자동 생성 닫기" else "보조 · 7일치 랜덤 자동 생성")
        }
        if (showRandom) {
            Spacer(Modifier.height(8.dp))
            SectionCard {
                Text("범위 내 랜덤 자동 생성 (오늘부터 7일)", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "①에서 체크한 발송 대상 차량(${targetCount}대)에게만 발송됩니다. ④에 입력한 안전 문구로 오늘부터 7일치 시각을 무작위로 만듭니다. 이미 예약이 있는 날은 기존 예약을 덮지 않고 추가됩니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { openTimePicker(context, rangeStart) { rangeStart = it } }) { Text("시작 $rangeStart") }
                    Text("  ~  ", fontWeight = FontWeight.Bold)
                    OutlinedButton(onClick = { openTimePicker(context, rangeEnd) { rangeEnd = it } }) { Text("종료 $rangeEnd") }
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    enabled = !generating,
                    onClick = {
                        val s = TimeUtils.parseMinutes(rangeStart)
                        val e = TimeUtils.parseMinutes(rangeEnd)
                        if (s == null || e == null || s > e) {
                            message = "시간 범위를 확인하세요. 시작이 종료보다 늦을 수 없습니다."
                            return@Button
                        }
                        if (e - s < 1) {
                            message = "랜덤으로 만들려면 범위를 2분 이상으로 넓혀 주세요."
                            return@Button
                        }
                        if (targetIds.isEmpty()) {
                            message = "발송할 차량을 1대 이상 선택하세요."
                            return@Button
                        }
                        generating = true
                        message = null
                        info = null
                        scope.launch {
                            repo.generateRandomSchedules(branchId, rangeStart, rangeEnd, TimeUtils.today(), 7, messages, targetVehicleIds = targetIds)
                                .onSuccess { created ->
                                    info = "7일치 시각을 만들었습니다: " + created.joinToString(", ") { "${it.date.substring(5)} ${it.time}" }
                                    reloadKey++
                                }
                                .onFailure { message = it.message ?: "생성 실패" }
                            generating = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (generating) "생성 중…" else "7일치 랜덤 시각 생성") }
            }
        }

        // ---- v1.2.6: 요청 리스트는 별도 [요청 리스트] 탭으로 분리 (이 탭에는 스케줄 등록 + 하단 📋 기본 점검 항목 관리만) ----

        // ---- v1.2.5: 📋 기본 점검 항목 관리 (기존 [점검 항목 관리] 탭을 이 하단으로 통합 · 접기/펼치기) ----
        Spacer(Modifier.height(18.dp))
        Text("📋 기본 점검 항목 관리", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text(
            "차량이 매일 체크하는 공통 체크리스트 문항입니다. [펼치기]를 누르면 항목을 추가·수정·숨김할 수 있습니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        OutlinedButton(onClick = { showChecklist = !showChecklist }, modifier = Modifier.fillMaxWidth()) {
            Text(if (showChecklist) "점검 항목 관리 접기 ▲" else "점검 항목 관리 펼치기 ▼")
        }
        if (showChecklist) {
            Spacer(Modifier.height(4.dp))
            // 바깥 세로 스크롤 안에 들어가므로 embedded 모드(자체 스크롤 없음)로 그립니다.
            ChecklistTemplateEditor(repo = repo, onlyBranchId = branchId, embedded = true)
        }
        Spacer(Modifier.height(24.dp))
    }

    // ---- 달력 선택 다이얼로그 (오늘 이전 날짜는 선택 불가) ----
    if (showDatePicker) {
        val todayUtc = dateToUtcMillis(today)
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = dateToUtcMillis(selectedDate),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= todayUtc
                override fun isSelectableYear(year: Int): Boolean = year >= LocalDate.now().year
            },
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { ms ->
                        val picked = utcMillisToDate(ms)
                        selectedDate = if (picked < today) today else picked
                    }
                    showDatePicker = false
                }) { Text("선택", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("취소") } },
        ) {
            DatePicker(state = pickerState)
        }
    }

    // v1.2.6: 예약 취소·알림 삭제 확인 팝업은 별도 [요청 리스트] 탭(BranchRequestListTab)에서 처리합니다.
}

// =====================================================================
// 탭 2-2: 요청 리스트 (v1.2.6 — 안전 점검스케줄에서 별도 탭으로 분리 · 실시간 구독)
//   - v1.2.15: 상단 날짜 선택기(◀ 이전날 · 날짜(달력) · 다음날 ▶ · 오늘) — 기본 오늘 · 선택한 날짜만 실시간 구독
//   - 예정 / 발송 완료 / 놓침 전체 요청 목록 (날짜순 · 상태 배지 · 주/야 배지 · 문구 요약)
//   - 발송 전(예정) 예약은 [취소], 발송 완료·놓침 알림은 [삭제] (확인 팝업)
//   - daily_schedules 실시간 구독(addSnapshotListener)으로 등록·취소·삭제 즉시 반영
// =====================================================================
/** v1.2.36: 알림 > 발송 내역 — [스케줄 발송] | [긴급 발송] 2탭(세그먼트) + 긴급 발송 미확인 숫자 배지 */
@Composable
private fun DispatchHistoryTab(
    repo: SafetyRepository,
    session: Session,
    branchId: String,
    branchName: String,
    filter: String,
    onFilterChange: (String) -> Unit,
) {
    var pendingUrgent by remember { mutableIntStateOf(0) }
    LaunchedEffect(branchId) {
        runCatching {
            repo.observeUrgentMessagesForManager(TimeUtils.today(), branchId).collect { list ->
                pendingUrgent = list.filter { !it.deleted }.sumOf { maxOf(0, it.totalCount - it.ackedCount) }
            }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFFEEF2F7)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("requests" to "스케줄 발송", "urgent" to "긴급 발송").forEach { (k, label) ->
                val sel = filter == k
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                        .background(if (sel) Color.White else Color.Transparent)
                        .clickable { onFilterChange(k) }
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.SemiBold, color = if (sel) Color(0xFF1D4ED8) else Color(0xFF64748B), fontSize = 13.sp)
                    if (k == "urgent" && pendingUrgent > 0) {
                        Spacer(Modifier.width(5.dp))
                        Surface(color = Color(0xFFDC2626), contentColor = Color.White, shape = RoundedCornerShape(999.dp)) {
                            Text("$pendingUrgent", modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp), fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (filter == "requests") {
            BranchRequestListTab(repo, branchId, branchName = branchName, embedded = true)
        } else {
            UrgentResultsTab(repo, session, onlyBranchId = branchId, embedded = true)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BranchRequestListTab(repo: SafetyRepository, branchId: String, branchName: String = "", embedded: Boolean = false) {
    val scope = rememberCoroutineScope()
    var schedules by remember { mutableStateOf<List<DailySchedule>>(emptyList()) }
    // v1.2.29: 그 날짜의 submissions 실시간 구독 — 회차별 제출/미제출 현황 표시
    var submissions by remember { mutableStateOf<List<CheckSubmission>>(emptyList()) }
    // v1.2.7: 발송 대상 배지("대상: 전체" / "대상: 선택 N대 (999호, 998호)")의 호출부호 표시용
    var vehicles by remember { mutableStateOf<List<Vehicle>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var cancelTarget by remember { mutableStateOf<DailySchedule?>(null) }
    // v1.2.15: 날짜 선택기 — 기본값 오늘(KST) · 과거/다음 날짜의 요청도 조회
    val todayStr = TimeUtils.today()
    var selectedDate by remember { mutableStateOf(todayStr) }
    var showDatePicker by remember { mutableStateOf(false) }
    // v1.2.11: 요청 리스트 카드 아코디언 — 카드별 펼침 상태(기본: 예정=펼침, 발송 완료·놓침=접힘)
    var expandedById by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    val isExpanded: (DailySchedule) -> Boolean = { s -> expandedById[s.id] ?: (s.status == "scheduled") }

    LaunchedEffect(branchId) {
        runCatchingCancellable { repo.observeVehicles(branchId).collect { list -> vehicles = list.filter { it.active } } }
    }

    // v1.2.6 · v1.2.15: 선택한 날짜의 daily_schedules만 실시간 구독 — 다른 기기·다른 화면에서 등록·취소·삭제해도 새로고침 없이 즉시 반영
    // v1.2.18: 날짜 변경·화면 이탈로 구독이 정상 취소(CancellationException)될 때 그 메시지가
    //   빨간 에러 배너("The coroutine scope left the composition")로 뜨지 않도록 CancellationException 은 다시 덒집니다.
    LaunchedEffect(branchId, selectedDate) {
        loading = true
        schedules = emptyList()
        message = null
        try {
            repo.observeSchedulesOfBranchOnDate(branchId, selectedDate).collect { list ->
                schedules = list.filter { it.id.isNotBlank() }
                loading = false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loading = false
            val msg = e.message.orEmpty()
            message = if (msg.contains("coroutine scope left the composition", ignoreCase = true) || msg.contains("LeftCompositionCancellation", ignoreCase = true)) null
                else (msg.ifBlank { "불러오기 실패" })
        }
    }

    // v1.2.29: 같은 날짜의 submissions 도 실시간 구독 — 대원이 제출·삭제하면 새로고침 없이 즉시 반영
    LaunchedEffect(branchId, selectedDate) {
        submissions = emptyList()
        try {
            repo.observeSubmissionsOfBranchOnDate(branchId, selectedDate).collect { list -> submissions = list }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) { }
    }

    val timeKey = { t: String -> TimeUtils.parseMinutes(t) ?: Int.MAX_VALUE }
    val byDateTimeAsc = compareBy<DailySchedule>({ it.date }, { timeKey(it.time) })
    val byDateTimeDesc = compareByDescending<DailySchedule> { it.date }.thenByDescending { timeKey(it.time) }
    val upcoming = schedules.filter { it.status == "scheduled" }.sortedWith(byDateTimeAsc)
    val sent = schedules.filter { it.status == "sent" }.sortedWith(byDateTimeDesc)
    val missed = schedules.filter { it.status != "scheduled" && it.status != "sent" }.sortedWith(byDateTimeDesc)

    Column(
        if (embedded) Modifier.fillMaxWidth()
        else Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text("요청 리스트", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text(
            "선택한 날짜의 스케줄 발송 내역입니다. 예정은 [취소], 발송·놓침은 [삭제]할 수 있습니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        // ---- v1.2.15: 날짜 선택기 (◀ 이전날 · 날짜(달력) · 다음날 ▶ · 오늘) ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { selectedDate = TimeUtils.minusDay(selectedDate) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            ) { Text("◀ 이전날") }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showDatePicker = true }
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    selectedDate,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    TimeUtils.dayLabel(selectedDate) + " · 📅 달력",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            OutlinedButton(
                onClick = { selectedDate = TimeUtils.plusDays(selectedDate, 1) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            ) { Text("다음날 ▶") }
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { selectedDate = TimeUtils.today() },
                enabled = selectedDate != todayStr,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            ) { Text("오늘") }
            Spacer(Modifier.width(8.dp))
            Text(
                if (selectedDate == todayStr) "오늘 요청을 보고 있습니다." else "[오늘]을 누르면 오늘($todayStr)로 돌아옵니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(8.dp))
        MessageBanner(message)
        MessageBanner(info, isError = false)
        if (schedules.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = { expandedById = schedules.associate { it.id to true } },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) { Text("전체 펼치기") }
                OutlinedButton(
                    onClick = { expandedById = schedules.associate { it.id to false } },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) { Text("전체 접기") }
            }
        }
        if (loading) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (!loading && schedules.isEmpty()) {
            Spacer(Modifier.height(6.dp))
            EmptyHint("이 날짜에 등록된 안전 알림 요청이 없습니다.")
        }
        if (upcoming.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text("예정 (${upcoming.size}건)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            upcoming.forEach { item ->
                Spacer(Modifier.height(8.dp))
                ScheduleRequestCard(repo = repo, schedule = item, vehicles = vehicles, submissions = submissions, branchId = branchId, branchName = branchName, expanded = isExpanded(item), onToggle = { expandedById = expandedById + (item.id to !isExpanded(item)) }, onCancel = { cancelTarget = it })
            }
        }
        if (sent.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text("발송 완료 (${sent.size}건)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            sent.forEach { item ->
                Spacer(Modifier.height(8.dp))
                ScheduleRequestCard(repo = repo, schedule = item, vehicles = vehicles, submissions = submissions, branchId = branchId, branchName = branchName, expanded = isExpanded(item), onToggle = { expandedById = expandedById + (item.id to !isExpanded(item)) }, onCancel = { cancelTarget = it })
            }
        }
        if (missed.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text("놓침 (${missed.size}건)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            missed.forEach { item ->
                Spacer(Modifier.height(8.dp))
                ScheduleRequestCard(repo = repo, schedule = item, vehicles = vehicles, submissions = submissions, branchId = branchId, branchName = branchName, expanded = isExpanded(item), onToggle = { expandedById = expandedById + (item.id to !isExpanded(item)) }, onCancel = { cancelTarget = it })
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    // ---- 예약 취소(예정) / 알림 삭제(발송 완료·놓침) 확인 (v1.2.4) ----
    cancelTarget?.let { target ->
        val isPlanned = target.status == "scheduled"
        val confirmLabel = if (isPlanned) "예약 취소" else "삭제"
        AlertDialog(
            onDismissRequest = { cancelTarget = null },
            title = { Text(if (isPlanned) "예약 취소" else "알림 삭제") },
            text = {
                Text(
                    if (isPlanned) {
                        "${TimeUtils.dayLabel(target.date)} ${target.time} (${if (repo.isDaytime(target.time)) "주간" else "야간"}) 예약을 취소할까요?\n" +
                            "취소하면 그 시각에 알림이 발송되지 않습니다.\n" +
                            "취소하면 해당 회차의 대원 제출 기록도 함께 숨겨집니다(삭제)."
                    } else {
                        "${TimeUtils.dayLabel(target.date)} ${target.time} (${if (repo.isDaytime(target.time)) "주간" else "야간"}) " +
                            "${if (target.isSent) "발송 완료" else "놓침"} 알림을 삭제할까요?\n삭제한 알림은 다시 복구할 수 없습니다.\n" +
                            "삭제하면 해당 회차의 대원 제출 기록도 함께 숨겨집니다(삭제)."
                    }
                )
            },
            confirmButton = {
                Button(
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    onClick = {
                        val item = target
                        cancelTarget = null
                        scope.launch {
                            repo.deleteSchedule(item)
                                .onSuccess {
                                    message = null
                                    info = if (isPlanned) "${TimeUtils.dayLabel(item.date)} ${item.time} 예약을 취소했습니다."
                                        else "${TimeUtils.dayLabel(item.date)} ${item.time} 알림을 삭제했습니다."
                                }
                                .onFailure { message = it.message ?: if (isPlanned) "취소 실패" else "삭제 실패" }
                        }
                    },
                ) { Text(confirmLabel, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { cancelTarget = null }) { Text("닫기") } },
        )
    }

    // ---- v1.2.15: 날짜 선택 다이얼로그 (달력 · 과거 날짜 포함 자유롭게 선택) ----
    if (showDatePicker) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = dateToUtcMillis(selectedDate))
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { ms -> selectedDate = utcMillisToDate(ms) }
                    showDatePicker = false
                }) { Text("선택", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("취소") } },
        ) {
            DatePicker(state = pickerState)
        }
    }
}

/** 요청 리스트 카드 하나 — v1.2.11: 아코디언
 *  헤더 한 줄(날짜 · 시각 · 주간/야간 · 상태 배지 · 대상 대수 · 제출 현황 요약 · ▼/▲)을 누르면
 *  본문(안전 문구 전체 · 발송 대상 · 대상 차량별 제출/미제출 · 취소/삭제 버튼)이 접혔다 펼쳐집니다.
 *  v1.2.29: 접힌 헤더에 제출 현황 요약 배지(제출 N/M · 미제출 N · 발송 전) · 펼친 본문에 대상 차량(대원)별
 *           ✅ 제출(MM-DD HH:MM · 탭 → 제출 상세) / ⏳ 미제출 1줄 목록 — 웹 manager.js 요청 리스트와 동일 규칙. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleRequestCard(
    repo: SafetyRepository,
    schedule: DailySchedule,
    vehicles: List<Vehicle> = emptyList(),
    submissions: List<CheckSubmission> = emptyList(),
    branchId: String = schedule.branchId,
    branchName: String = "",
    expanded: Boolean,
    onToggle: () -> Unit,
    onCancel: (DailySchedule) -> Unit,
) {
    // v1.2.29: 제출은 scheduleId 엄격 매칭(repo.submissionMatchesSchedule)만 인정 — 삭제 후 같은 ID 로 다시 만든 회차의 예전 제출 제외
    val matchedSubs = submissions.filter { repo.submissionMatchesSchedule(it, schedule) }
    val targets: List<Vehicle> = if (schedule.targetsAllVehicles) vehicles else schedule.targetVehicleIds.map { id ->
        vehicles.firstOrNull { it.id == id } ?: Vehicle(id = id, branchId = branchId, callsign = id)
    }
    val targetIds = targets.map { it.id }.toSet()
    val subByVehicle = matchedSubs.filter { it.vehicleId in targetIds }.associateBy { it.vehicleId }
    val extras = matchedSubs.filter { it.vehicleId !in targetIds }
    val total = targets.size
    val done = subByVehicle.size
    var detailTarget by remember(schedule.id) { mutableStateOf<Pair<SafetyRound, Vehicle>?>(null) }

    SectionCard {
        Column(
            Modifier
                .fillMaxWidth()
                .clickable { onToggle() }
                .padding(vertical = 2.dp)
        ) {
            Text(
                "${TimeUtils.dayLabel(schedule.date)} (${schedule.date})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        schedule.time,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    DayNightPill(repo.isDaytime(schedule.time))
                    when {
                        schedule.isSent -> StatusPill("발송 완료" + (schedule.sentAt?.let { " " + TimeUtils.formatClock(it) } ?: ""), PillGreenBg, PillGreenFg)
                        schedule.isMissed -> StatusPill("놓침", PillRedBg, PillRedFg)
                        else -> StatusPill("예정", PillBlueBg, PillBlueFg)
                    }
                    if (schedule.targetsAllVehicles) StatusPill("대상: 전체", PillGrayBg, PillGrayFg)
                    else StatusPill("대상: ${schedule.targetVehicleIds.size}대", PillBlueBg, PillBlueFg)
                    RequestSubmitSummaryPill(schedule, total, done)
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    if (expanded) "▲" else "▼",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (expanded) {
            Spacer(Modifier.height(8.dp))
            // v1.2.11: 펼친 본문 — 안전 문구 전체 + 발송 대상 + 취소/삭제 버튼
            schedule.safetyMessages.forEachIndexed { i, m ->
                Text("${i + 1}. $m", style = MaterialTheme.typography.bodySmall)
            }
            if (schedule.safetyMessages.isEmpty()) {
                Text("안전 문구가 없습니다.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            if (schedule.targetsAllVehicles) {
                StatusPill("대상: 전체", PillGrayBg, PillGrayFg)
            } else {
                StatusPill("대상: ${schedule.targetLabel(vehicles)}", PillBlueBg, PillBlueFg)
            }
            // v1.2.29: 대상 차량(대원)별 확인/미확인 목록 — ✅ 제출 + MM-DD HH:MM(탭 → 제출 상세) / ⏳ 미제출 / ⏰ 발송 전 / ⚠ 발송 놓침
            if (total > 0 || extras.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                val infoLabel = when {
                    schedule.status == "scheduled" -> "대원 확인 현황 (발송 전)"
                    schedule.isMissed && done == 0 -> "대원 확인 현황 (발송 놓침)"
                    else -> "대원 확인 현황 (제출 $done/$total)"
                }
                Text(infoLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                targets.forEach { v ->
                    val sub = subByVehicle[v.id]
                    RequestTargetRow(schedule, v, sub) {
                        val s0 = sub ?: return@RequestTargetRow
                        detailTarget = SafetyRound(
                            schedule = schedule, submission = s0, docId = s0.id,
                            messages = schedule.safetyMessages.takeIf { it.isNotEmpty() } ?: s0.safetyMessages,
                            isLegacySlot = false,
                        ) to v
                    }
                }
                extras.forEach { s0 ->
                    val v = Vehicle(id = s0.vehicleId, branchId = branchId, callsign = s0.callsign.ifBlank { s0.vehicleId }, driverName = s0.driverName)
                    RequestTargetRow(schedule, v, s0) {
                        detailTarget = SafetyRound(
                            schedule = schedule, submission = s0, docId = s0.id,
                            messages = schedule.safetyMessages.takeIf { it.isNotEmpty() } ?: s0.safetyMessages,
                            isLegacySlot = false,
                        ) to v
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (schedule.status == "scheduled") {
                    OutlinedButton(onClick = { onCancel(schedule) }) { Text("취소") }
                } else {
                    // v1.2.4: 발송 완료·놓침 알림도 관리자가 [삭제] 가능
                    OutlinedButton(onClick = { onCancel(schedule) }) { Text("삭제") }
                }
            }
        }
    }
    detailTarget?.let { pair ->
        RoundSubmissionDetailDialog(
            round = pair.first, vehicle = pair.second,
            date = schedule.date, branchName = branchName,
            onDismiss = { detailTarget = null },
        )
    }
}

/** v1.2.29: 요청 리스트 헤더 제출 현황 요약 배지 — 발송 전 / 미제출 N / 제출 N/M (전원 완료 초록 · 일부 주황 · 전원 미제출 빨강) */
@Composable
private fun RequestSubmitSummaryPill(schedule: DailySchedule, total: Int, done: Int) {
    when {
        schedule.status == "scheduled" -> StatusPill("발송 전", PillGrayBg, PillGrayFg)
        schedule.isMissed && done == 0 -> StatusPill("발송 놓침", PillRedBg, PillRedFg)
        total <= 0 -> Unit
        done == 0 -> StatusPill("미제출 $total", PillRedBg, PillRedFg)
        done >= total -> StatusPill("제출 $done/$total", PillGreenBg, PillGreenFg)
        else -> StatusPill("제출 $done/$total", PillAmberBg, PillAmberFg)
    }
}

/** v1.2.29: 요청 리스트 대상 차량 1줄 — ✅ 호출부호 [지역] · 제출 + MM-DD HH:MM (탭 → 제출 상세) / ⏳ 미제출 / ⏰ 발송 전 / ⚠ 발송 놓침 */
@Composable
private fun RequestTargetRow(
    schedule: DailySchedule,
    vehicle: Vehicle,
    sub: CheckSubmission?,
    onOpenDetail: () -> Unit,
) {
    val isWaiting = schedule.status == "scheduled"
    val isMissedRow = sub == null && !isWaiting && schedule.isMissed
    val stateText = when {
        sub != null -> "제출"
        isWaiting -> "발송 전"
        isMissedRow -> "발송 놓침"
        else -> "미제출"
    }
    val bg = when {
        sub != null -> Color(0xFFF0FDF4)
        isWaiting -> PillGrayBg
        else -> Color(0xFFFFFBEB)
    }
    val stateColor = when {
        sub != null -> Color(0xFF15803D)
        isWaiting -> PillGrayFg
        else -> Color(0xFFB45309)
    }
    val rowModifier = Modifier.fillMaxWidth().then(if (sub != null) Modifier.clickable { onOpenDetail() } else Modifier)
    Surface(color = bg, shape = RoundedCornerShape(10.dp), modifier = rowModifier) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (sub != null) "✅" else if (isWaiting) "⏰" else if (isMissedRow) "⚠" else "⏳",
                style = MaterialTheme.typography.labelMedium,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                vehicle.displayTitle,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Text(" · $stateText", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = stateColor)
            Spacer(Modifier.weight(1f))
            if (sub != null) {
                StatusPill(TimeUtils.formatStamp(sub.submittedAt), PillBlueBg, PillBlueFg)
                Spacer(Modifier.width(4.dp))
                Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
            }
        }
    }
}


/** 안전 문구 편집기: v1.2.5 최대 7개, 멀티라인 넉넉한 칸(minLines 3 / maxLines 8 / 높이 최소 100dp) + 글자 수 표시 */
@Composable
fun SafetyMessageEditor(
    repo: SafetyRepository,
    messages: List<String>,
    onChange: (List<String>) -> Unit,
    label: String = "안전 문구 (최대 ${MAX_SAFETY_MESSAGES}개)",
) {
    val scope = rememberCoroutineScope()
    var showTemplates by remember { mutableStateOf(false) }
    var showSaveTemplate by remember { mutableStateOf(false) }
    var templates by remember { mutableStateOf(BUILT_IN_SAFETY_TEMPLATES) }
    var templateTitle by remember { mutableStateOf("") }
    var editorMessage by remember { mutableStateOf<String?>(null) }
    var editorInfo by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(showTemplates) {
        if (showTemplates) {
            templates = runCatching { repo.listSafetyTemplates() }.getOrDefault(BUILT_IN_SAFETY_TEMPLATES)
        }
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Text(
                    "길게 써도 됩니다 · 줄바꿈(Enter) 가능 · 최대 ${MAX_SAFETY_MESSAGE_LENGTH}자",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "${messages.size}/$MAX_SAFETY_MESSAGES",
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(6.dp))
        messages.forEachIndexed { index, msg ->
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("문구 ${index + 1}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(
                    "${msg.length}/$MAX_SAFETY_MESSAGE_LENGTH 자",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (messages.size > 1) {
                    TextButton(onClick = {
                        onChange(messages.toMutableList().also { it.removeAt(index) })
                    }) { Text("삭제", color = MaterialTheme.colorScheme.error) }
                }
            }
            OutlinedTextField(
                value = msg,
                onValueChange = { new ->
                    val limited = new.take(MAX_SAFETY_MESSAGE_LENGTH)
                    onChange(messages.toMutableList().also { it[index] = limited })
                },
                singleLine = false,
                minLines = 3,
                maxLines = 8,
                placeholder = { Text("예: 심야 지연출발 금지 · 출발 전 차량 점검 후 안전운행 하세요.") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        if (messages.size < MAX_SAFETY_MESSAGES) {
            OutlinedButton(
                onClick = { onChange(messages + "") },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("＋ 문구 추가 (${messages.size}/$MAX_SAFETY_MESSAGES)") }
        } else {
            Text(
                "최대 ${MAX_SAFETY_MESSAGES}개까지 입력할 수 있습니다. 바꾸려면 기존 문구를 수정하거나 삭제하세요.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // ---- 안전 문구 템플릿 (내장 5종 + 내가 저장한 템플릿) ----
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { showTemplates = !showTemplates; showSaveTemplate = false },
                modifier = Modifier.weight(1f),
            ) { Text(if (showTemplates) "템플릿 닫기" else "템플릿 불러오기") }
            OutlinedButton(
                onClick = { showSaveTemplate = !showSaveTemplate; showTemplates = false },
                modifier = Modifier.weight(1f),
            ) { Text(if (showSaveTemplate) "저장 닫기" else "템플릿으로 저장") }
        }
        Spacer(Modifier.height(6.dp))
        MessageBanner(editorMessage)
        MessageBanner(editorInfo, isError = false)

        if (showTemplates) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            ) {
                Column(Modifier.padding(10.dp)) {
                    Text(
                        "자주 쓰는 안전 문구 템플릿 — [불러오기]를 누르면 위 문구 칸(최대 ${MAX_SAFETY_MESSAGES}개)에 바로 채워집니다.",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    templates.forEach { t ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    t.title + if (t.builtIn) "  (기본)" else "  (내 템플릿)",
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "문구 ${t.messages.size}개 · ${t.messages.first().take(26)}…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                            Button(onClick = {
                                onChange(t.messages.take(MAX_SAFETY_MESSAGES).toMutableList())
                                editorMessage = null
                                editorInfo = "'${t.title}' 템플릿을 불러왔습니다."
                            }) { Text("불러오기") }
                            if (!t.builtIn) {
                                TextButton(onClick = {
                                    scope.launch {
                                        repo.deleteSafetyTemplate(t.id)
                                            .onSuccess {
                                                templates = runCatching { repo.listSafetyTemplates() }.getOrDefault(BUILT_IN_SAFETY_TEMPLATES)
                                                editorMessage = null
                                                editorInfo = "템플릿을 삭제했습니다."
                                            }
                                            .onFailure { editorMessage = it.message ?: "삭제 실패" }
                                    }
                                }) { Text("삭제", color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                }
            }
        }

        if (showSaveTemplate) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            ) {
                Column(Modifier.padding(10.dp)) {
                    Text("지금 쓴 문구를 템플릿으로 저장", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = templateTitle,
                        onValueChange = { templateTitle = it.take(30) },
                        label = { Text("템플릿 이름") },
                        placeholder = { Text("예: 폭설, 한파, 주말 야간") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "저장될 문구: ${messages.count { it.trim().isNotEmpty() }}개",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    Button(onClick = {
                        scope.launch {
                            repo.saveSafetyTemplate(templateTitle, messages)
                                .onSuccess {
                                    templateTitle = ""
                                    showSaveTemplate = false
                                    editorMessage = null
                                    editorInfo = "템플릿으로 저장했습니다. 다음부터 [템플릿 불러오기]에서 쓸 수 있습니다."
                                    templates = runCatching { repo.listSafetyTemplates() }.getOrDefault(BUILT_IN_SAFETY_TEMPLATES)
                                }
                                .onFailure { editorMessage = it.message ?: "저장 실패" }
                        }
                    }) { Text("템플릿 저장") }
                }
            }
        }
    }
}

// =====================================================================
// 탭 3: 차량 관리 (사전 등록 + 가입 링크 보내기 + 가입 완료 상태)
// =====================================================================
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BranchVehiclesTab(repo: SafetyRepository, branchId: String) {
    val scope = rememberCoroutineScope()
    var vehicles by remember { mutableStateOf<List<Vehicle>>(emptyList()) }
    var branchName by remember { mutableStateOf("") }
    var apkUrl by remember { mutableStateOf(SafetyRepository.DEFAULT_APK_DOWNLOAD_URL) }
    var loading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var showNew by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Vehicle?>(null) }
    var deleteTarget by remember { mutableStateOf<Vehicle?>(null) }
    // v1.2.20: 1차량 = 1기기 잠금 — [기기 초기화] 확인 다이얼로그 대상 차량
    var resetTarget by remember { mutableStateOf<Vehicle?>(null) }
    var linkTarget by remember { mutableStateOf<Vehicle?>(null) }
    // v1.2.14: 소팀장이 차량 등록/수정에서 **방금 지정한** PIN 4자리(메모리 평문) — 차량 id → PIN.
    //  Firestore 에는 pinHash(SHA-256)만 저장되어 복원할 수 없으므로, 이 화면이 살아 있는 동안(= 직후)에만
    //  가입 안내 문자에 `· PIN 번호: ...` 줄을 넣습니다. 화면을 벗어나거나 앱을 다시 열면 사라집니다.
    var recentPins by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    // v1.2.2: [로그인 기록] 팝업 대상 차량
    var logTarget by remember { mutableStateOf<Vehicle?>(null) }

    LaunchedEffect(reloadKey) {
        loading = true
        runCatchingCancellable {
            Triple(repo.listVehicles(branchId), repo.getBranch(branchId), repo.getApkDownloadUrl())
        }.onSuccess { (v, b, url) ->
            vehicles = v
            branchName = b?.displayTeamName ?: "BP소팀"
            apkUrl = url
            message = null
        }.onFailure { message = it.message ?: "불러오기 실패" }
        loading = false
    }

    // v1.2.2: 차량 목록 실시간 구독(onSnapshot) — 차량 로그인/로그아웃 즉시 배지 자동 전환
    LaunchedEffect(Unit) {
        runCatchingCancellable { repo.observeVehicles(branchId).collect { vehicles = it } }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("차량 등록 (사전 등록)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "호출부호(예: 592호) + 담당지역(예: 무주) + 블루넷(로그인) 번호로 미리 등록해야 해당 차량이 가입할 수 있습니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(onClick = { showNew = true }) { Text("＋ 차량") }
        }
        Spacer(Modifier.height(8.dp))
        MessageBanner(message)
        MessageBanner(info, isError = false)
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (!loading && vehicles.isEmpty()) {
            EmptyHint("등록된 차량이 없습니다. [＋ 차량]을 눌러 호출부호와 담당지역, 블루넷(로그인) 번호를 등록하세요.")
        }

        val sorted = vehicles.sortedWith(compareBy({ !it.joinCompleted }, { it.callsign }))
        sorted.forEach { v ->
            Spacer(Modifier.height(8.dp))
            SectionCard {
                Column {
                    Text(
                        v.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text("블루넷(로그인): " + PhoneUtils.pretty(v.phone), style = MaterialTheme.typography.bodyMedium)
                    // v1.2.18: 통화 가능 번호(contactPhone)가 있으면 구분 표시 — 📞 전화 버튼은 이 번호로 연결
                    if (v.contactPhone.isNotBlank()) {
                        Text(
                            "통화: " + PhoneUtils.pretty(v.contactPhone),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    // v1.2.11: 배지가 많아 좁아지면 배지 단위로 다음 줄에 이어서 배치(세로 글자 찌그러짐 방지)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        VehicleJoinPill(v)
                        VehicleLoginPill(v.isLoggedIn)
                        VehicleDevicePill(v)
                        if (v.pinHash != null) StatusPill("PIN 있음", PillGrayBg, PillGrayFg) else StatusPill("PIN 없음", PillGrayBg, PillGrayFg)
                        if (!v.active) StatusPill("사용 안 함", PillGrayBg, PillGrayFg)
                    }
                    val loginMeta = vehicleLoginMeta(v)
                    if (loginMeta.isNotEmpty()) {
                        Text(loginMeta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    v.registeredAt?.let { ts ->
                        Text("가입일 ${TimeUtils.formatStamp(ts)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { logTarget = v }, modifier = Modifier.weight(1f)) { Text("로그인 기록") }
                    Spacer(Modifier.width(6.dp))
                    // v1.2.20: 1차량 = 1기기 잠금 — 기기를 바꿄을 때 소팀장이 고정을 해제(다음 로그인 기기 1대로 재고정)
                    OutlinedButton(
                        onClick = { resetTarget = v },
                        enabled = v.boundDeviceId.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) { Text("기기 초기화") }
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { linkTarget = v }, modifier = Modifier.weight(1f)) { Text("가입 링크 보내기") }
                    Spacer(Modifier.width(6.dp))
                    OutlinedButton(onClick = { editing = v }) { Text("수정") }
                    Spacer(Modifier.width(4.dp))
                    TextButton(onClick = { deleteTarget = v }) {
                        Text("삭제", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    logTarget?.let { v -> VehicleLoginLogDialog(repo, v) { logTarget = null } }

    linkTarget?.let { v ->
        // v1.2.14: 차량 가입 안내는 웹앱 전용 링크(?mode=vehicle) 하나만 안내 — 링크 종류 칩 없음.
        //  PIN 은 방금 지정한 직후(메모리 recentPins)에만 포함되고, 저장된 차량에서 나중에 다시 보낼 때는
        //  Firestore 에 해시만 있어 알 수 없으므로 그 줄을 생략합니다.
        SendLinkDialog(
            title = "${v.displayCallSign} 가입 링크 보내기",
            phone = v.phone,
            message = JoinMessages.forVehicle(
                branchName,
                v.callsign,
                v.area,
                v.phone,
                pin = recentPins[v.id],
            ),
            onDismiss = { linkTarget = null },
        )
    }
    if (showNew) {
        VehicleEditDialog(
            repo = repo,
            branchId = branchId,
            vehicle = null,
            onDismiss = { showNew = false },
            onSaved = { saved, justPin ->
                if (justPin != null) {
                    recentPins = if (justPin.isEmpty()) recentPins - saved.id else recentPins + (saved.id to justPin)
                }
                showNew = false
                message = null
                info = "${saved.displayCallSign} 차량을 등록했습니다. [가입 링크 보내기]로 대상자에게 안내를 보내세요."
                reloadKey++
            },
        )
    }
    editing?.let { v ->
        VehicleEditDialog(
            repo = repo,
            branchId = branchId,
            vehicle = v,
            onDismiss = { editing = null },
            onSaved = { saved, justPin ->
                if (justPin != null) {
                    recentPins = if (justPin.isEmpty()) recentPins - saved.id else recentPins + (saved.id to justPin)
                }
                editing = null
                message = null
                info = "차량 정보를 수정했습니다."
                reloadKey++
            },
        )
    }
    resetTarget?.let { v ->
        AlertDialog(
            onDismissRequest = { resetTarget = null },
            title = { Text("기기 초기화") },
            text = { Text("이 차량의 기기 연결을 초기화합니다. 다음 로그인하는 기기 1대로 다시 고정됩니다.") },
            confirmButton = {
                Button(
                    onClick = {
                        val target = v
                        resetTarget = null
                        scope.launch {
                            repo.resetVehicleDevice(target.id)
                                .onSuccess {
                                    info = "기기 연결을 초기화했습니다. 다음 로그인하는 기기 1대로 다시 고정됩니다."
                                    message = null
                                    reloadKey++
                                }
                                .onFailure { message = it.message ?: "기기 초기화 실패" }
                        }
                    },
                ) { Text("기기 초기화", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { resetTarget = null }) { Text("취소") } },
        )
    }
    deleteTarget?.let { v ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("차량 삭제") },
            text = { Text("'${v.displayCallSign}' 차량을 삭제할까요?\n지금까지의 제출 기록은 남지만, 이 차량은 더 이상 로그인·알림을 받을 수 없습니다.") },
            confirmButton = {
                Button(
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    onClick = {
                        val target = v
                        deleteTarget = null
                        scope.launch {
                            repo.deleteVehicle(target.id)
                                .onSuccess { info = "차량을 삭제했습니다."; message = null; recentPins = recentPins - target.id; reloadKey++ }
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
private fun VehicleEditDialog(
    repo: SafetyRepository,
    branchId: String,
    vehicle: Vehicle?,
    onDismiss: () -> Unit,
    // v1.2.14: justPin = 방금 입력한 PIN 평문(4자리) · "" = PIN 해제 · null = 변경 안 함(기존 PIN 유지)
    onSaved: (Vehicle, String?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var callsign by remember { mutableStateOf(vehicle?.callsign ?: "") }
    var area by remember { mutableStateOf(vehicle?.area ?: "") }
    var driverName by remember { mutableStateOf(vehicle?.driverName ?: "") }
    var phone by remember { mutableStateOf(vehicle?.phone?.let { PhoneUtils.pretty(it) } ?: "") }
    // v1.2.18: 통화 가능 번호(선택 · 📞 전화 연결 전용) — 로그인(블루넷) 번호와 별개, 비어 있으면 미등록
    var contactPhone by remember { mutableStateOf(vehicle?.contactPhone?.let { PhoneUtils.pretty(it) } ?: "") }
    var pin by remember { mutableStateOf("") }
    var clearPin by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf(vehicle?.active ?: true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    // v1.2.11: [📇 주소록에서 불러오기] — ACTION_PICK 은 시스템 연락처 선택 화면이 고른 연락처의 읽기 권한을
    //   넘겨주므로 READ_CONTACTS 권한 요청이 필요 없습니다. 고른 번호의 +82→0·하이픈 정리 후 이름·번호를 채웁니다.
    // v1.2.18: 블루넷(로그인) 번호 칸과 통화 가능 번호 칸이 각자 주소록 버튼을 씁니다(아래 두 선택기).
    fun readPickedContact(uri: Uri): Pair<String?, String?> {
        var pickedName: String? = null
        var pickedNumber: String? = null
        try {
            context.contentResolver.query(
                uri,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                ),
                null, null, null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                    val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    if (nameIdx >= 0 && !c.isNull(nameIdx)) pickedName = c.getString(nameIdx)
                    if (numIdx >= 0 && !c.isNull(numIdx)) pickedNumber = c.getString(numIdx)
                }
            }
        } catch (_: Exception) {
            // 읽기 실패 시 아래에서 안내만 하고 직접 입력을 유도합니다.
        }
        return pickedName to pickedNumber
    }
    val contactPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        val (pickedName, pickedNumber) = readPickedContact(uri)
        val normalized = pickedNumber?.let { PhoneUtils.normalize(it) } ?: ""
        if (normalized.isBlank()) {
            Toast.makeText(context, "연락처에서 전화번호를 읽지 못했습니다. 번호를 직접 입력해 주세요.", Toast.LENGTH_SHORT).show()
        } else {
            phone = PhoneUtils.pretty(normalized)
            val name = pickedName?.trim().orEmpty()
            if (name.isNotEmpty()) driverName = name.take(30)
            Toast.makeText(context, "주소록에서 불러왔습니다.", Toast.LENGTH_SHORT).show()
        }
    }
    // v1.2.18: 통화 가능 번호 칸 전용 주소록 선택 — 번호만 채우고 이름·블루넷(로그인) 번호는 건드리지 않습니다.
    val callContactPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        val (_, pickedNumber) = readPickedContact(uri)
        val normalized = pickedNumber?.let { PhoneUtils.normalize(it) } ?: ""
        if (normalized.isBlank()) {
            Toast.makeText(context, "연락처에서 전화번호를 읽지 못했습니다. 번호를 직접 입력해 주세요.", Toast.LENGTH_SHORT).show()
        } else {
            contactPhone = PhoneUtils.pretty(normalized)
            Toast.makeText(context, "주소록에서 통화 가능 번호를 불러왔습니다.", Toast.LENGTH_SHORT).show()
        }
    }

    // v1.2.18: SafeDialog — 맨 위 제목·맨 아래 [취소]/[저장] 버튼은 고정, 입력 칸만 스크롤(상태바·내비게이션 바에 가려지지 않음)
    SafeDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = if (vehicle == null) "차량 등록 (사전 등록)" else "차량 수정",
        dismissable = !saving,
        buttons = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDismiss, enabled = !saving, modifier = Modifier.weight(1f)) { Text("취소") }
                Button(
                    enabled = !saving,
                    onClick = {
                        val pinParam: String? = when {
                            vehicle == null -> if (pin.isBlank()) null else pin
                            clearPin -> ""
                            pin.isNotBlank() -> pin
                            else -> null
                        }
                        saving = true
                        error = null
                        scope.launch {
                            repo.saveVehicle(branchId, vehicle?.id, callsign, area, driverName, phone, contactPhone, pinParam, active)
                                .onSuccess { saved ->
                                    val justPin: String? = when {
                                        pinParam == null -> null      // 기존 PIN 유지 — 평문은 알 수 없음(해시만 저장)
                                        pinParam.isEmpty() -> ""      // PIN 해제
                                        else -> pinParam             // 방금 지정한 PIN 4자리(평문) — 가입 문자에만 사용
                                    }
                                    onSaved(saved, justPin)
                                }
                                .onFailure { error = it.message ?: "저장 실패" }
                            saving = false
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("저장") }
            }
        },
    ) {
                // 호출부호 + 담당지역 나란히 — v1.2.11: 좁은 다이얼로그에서도 호출부호 라벨이 한 줄에 들어가게 비율·라벨 정리
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = callsign,
                        onValueChange = { callsign = it },
                        label = { Text("호출부호 *", maxLines = 1, softWrap = false) },
                        placeholder = { Text("예: 592호") },
                        singleLine = true,
                        modifier = Modifier.weight(1.1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(
                        value = area,
                        onValueChange = { area = it },
                        label = { Text("담당지역", maxLines = 1, softWrap = false) },
                        placeholder = { Text("예: 무주") },
                        singleLine = true,
                        modifier = Modifier.weight(0.9f),
                    )
                }
                Text(
                    "표시 예: " + JoinMessages.displayTarget(callsign.ifBlank { "592호" }, area.ifBlank { "무주" }),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = driverName,
                    onValueChange = { driverName = it },
                    label = { Text("대상자 이름 (선택)") },
                    placeholder = { Text("예: 홍길동") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                // v1.2.11: 주소록에서 전화번호 불러오기
                OutlinedButton(
                    onClick = {
                        try {
                            contactPicker.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
                        } catch (_: Exception) {
                            Toast.makeText(context, "주소록 앱을 열 수 없습니다. 번호를 직접 입력해 주세요.", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("📇 주소록에서 불러오기") }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("블루넷(로그인) 번호 (필수 · 가입 인증 기준)") },
                    placeholder = { Text("010-1234-5678") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                // v1.2.18: 통화 가능 번호(선택 · 📞 전화 연결용) — 로그인 인증과 무관, 📞 전화 버튼이 이 번호로 연결
                OutlinedTextField(
                    value = contactPhone,
                    onValueChange = { contactPhone = it },
                    label = { Text("통화 가능 번호 (선택 · 📞 전화 연결용)") },
                    placeholder = { Text("비우면 블루넷(로그인) 번호로 연결") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = {
                        try {
                            callContactPicker.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
                        } catch (_: Exception) {
                            Toast.makeText(context, "주소록 앱을 열 수 없습니다. 번호를 직접 입력해 주세요.", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("📇 주소록에서 불러오기 (통화 가능 번호)") }
                Text(
                    "통화 가능 번호를 넣으면 📞 전화 버튼이 이 번호로 연결됩니다. 비워 두면 블루넷(로그인) 번호로 연결됩니다. (로그인 인증과 무관)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp, bottom = 2.dp),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it.filter { ch -> ch.isDigit() }.take(4) },
                    label = { Text(if (vehicle == null) "PIN 4자리 (선택)" else "새 PIN 4자리 (변경 시에만)") },
                    singleLine = true,
                    enabled = !clearPin,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (vehicle != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { clearPin = !clearPin },
                    ) {
                        Checkbox(checked = clearPin, onCheckedChange = { clearPin = it })
                        Text("PIN 사용 안 함")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = active, onCheckedChange = { active = it })
                    Spacer(Modifier.width(8.dp))
                    Text("사용 중 (끄면 로그인·알림 대상에서 제외)")
                }
                Text(
                    if (vehicle == null) "등록 후 [가입 링크 보내기]로 대상자에게 가입 안내를 보내세요."
                    else "블루넷(로그인) 번호를 바꾸면 기존 가입이 해제되므로 새 번호로 [가입 링크 보내기]를 다시 보내야 합니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                MessageBanner(error)
    }
}
