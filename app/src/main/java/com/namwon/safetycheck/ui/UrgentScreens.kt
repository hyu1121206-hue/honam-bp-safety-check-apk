package com.namwon.safetycheck.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.namwon.safetycheck.data.Branch
import com.namwon.safetycheck.data.Role
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.Session
import com.namwon.safetycheck.data.TimeUtils
import com.namwon.safetycheck.data.UrgentMessage
import com.namwon.safetycheck.data.Vehicle
import kotlinx.coroutines.launch

private val UrgentRed = Color(0xFFB42318)
private val UrgentBg = Color(0xFFFFF7F5)
private val UrgentFg = Color(0xFF7A1A12)

private fun urgentRoleText(role: String): String = when (role) {
    "master" -> "마스터"
    "hq" -> "본부 관리자"
    "branch_manager" -> "소팀장"
    else -> role.ifBlank { "-" }
}

/* ======================= v1.2.23: [🚨 긴급 발송] 탭 (소팀장 · 본부 · 마스터 공용) ======================= */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UrgentSendTab(repo: SafetyRepository, session: Session, onlyBranchId: String? = null) {
    val scope = rememberCoroutineScope()
    val isManagerOnly = session.role == Role.BRANCH_MANAGER
    var branches by remember { mutableStateOf<List<Branch>>(emptyList()) }
    var vehicles by remember { mutableStateOf<List<Vehicle>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var branchFilter by remember { mutableStateOf("all") }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    // v1.2.24: 확인 방식 — "button"(간편 확인: 버튼만) | "text"(문구 입력 확인 · 기본값)
    var ackMode by remember { mutableStateOf(UrgentMessage.ACK_MODE_TEXT) }
    var message by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmOpen by remember { mutableStateOf(false) }

    LaunchedEffect(onlyBranchId) {
        if (!isManagerOnly) {
            runCatchingCancellable { repo.listBranches() }.onSuccess { branches = it.filter { b -> b.active } }
        } else {
            runCatchingCancellable { repo.getBranch(onlyBranchId ?: "") }.onSuccess { b -> if (b != null) branches = listOf(b) }
        }
    }
    LaunchedEffect(onlyBranchId) {
        val flow = if (isManagerOnly && onlyBranchId != null) repo.observeVehicles(onlyBranchId) else repo.observeAllVehicles()
        runCatchingCancellable {
            flow.collect { list ->
                val vs = list.filter { it.active && (onlyBranchId == null || it.branchId == onlyBranchId) }
                    .sortedWith(compareBy({ it.branchId }, { it.callsign }))
                vehicles = vs
                selected = selected.filter { id -> vs.any { it.id == id } }.toSet()
            }
        }
    }

    fun branchNameOf(branchId: String): String =
        branches.firstOrNull { it.id == branchId }?.displayTeamName ?: branchId.ifBlank { "소팀 미지정" }

    val visible = if (branchFilter == "all") vehicles else vehicles.filter { it.branchId == branchFilter }
    val grouped = visible.groupBy { it.branchId }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)
    ) {
        Text("🚨 긴급 발송", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = UrgentRed)
        Text(
            "선택한 차량에게 지금 바로 긴급 안전 메시지를 보냅니다. 차량 앱에는 닫을 수 없는 긴급 팝업이 자동으로 뜨고, 차량이 [확인 완료]를 누를 때까지 3분 간격으로 최대 10회 반복 알림이 발송됩니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        MessageBanner(message)
        MessageBanner(info, isError = false)

        if (!isManagerOnly && branches.size > 1) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                WeatherChip("전체 소팀", branchFilter == "all") { branchFilter = "all" }
                branches.forEach { b -> WeatherChip(b.displayTeamName, branchFilter == b.id) { branchFilter = b.id } }
            }
            Spacer(Modifier.height(8.dp))
        }

        SectionCard {
            val visAllSelected = visible.isNotEmpty() && visible.all { it.id in selected }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("① 보낼 차량 선택 (다중 체크)", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("${selected.size}대 선택", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                TextButton(onClick = {
                    selected = if (visAllSelected) selected - visible.map { it.id }.toSet() else selected + visible.map { it.id }.toSet()
                }) { Text(if (visAllSelected) "전체 해제" else "전체 선택") }
            }
            if (vehicles.isEmpty()) {
                Text("사용 중인 차량이 없습니다.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            grouped.forEach { (bid, list) ->
                val gAll = list.isNotEmpty() && list.all { it.id in selected }
                val gCount = list.count { it.id in selected }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // v1.2.23(추가): 소팀장별 그룹 헤더 체크박스 — 한 번에 그룹 전체 선택/해제
                    Checkbox(
                        checked = gAll,
                        onCheckedChange = { on ->
                            val ids = list.map { it.id }.toSet()
                            selected = if (on) selected + ids else selected - ids
                        },
                    )
                    val mgrName = branches.firstOrNull { it.id == bid }?.managerDisplayTitle.orEmpty()
                    Text(
                        "${branchNameOf(bid)}${if (mgrName.isNotBlank()) " ($mgrName)" else ""} · $gCount/${list.size}대",
                        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                }
                // v1.2.23(추가): 발송 차량 체크박스 2열 그리드
                list.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pair.forEach { v ->
                            val checked = v.id in selected
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f).clickable {
                                    selected = if (checked) selected - v.id else selected + v.id
                                },
                            ) {
                                Checkbox(checked = checked, onCheckedChange = { checkedNow ->
                                    selected = if (checkedNow) selected + v.id else selected - v.id
                                })
                                Column(Modifier.weight(1f)) {
                                    Text(v.displayTitle, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val verTxt = if (v.appVersion.isBlank()) "버전 미확인" else "v${v.appVersion}"
                                    val loginTxt = if (v.isLoggedIn) "● 로그인됨" else "로그아웃됨"
                                    Text(
                                        "$verTxt · $loginTxt" + if (!v.hasFcmToken) " · 토큰 없음" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (selected.isNotEmpty()) "발송 대상: 선택 ${selected.size}대" else "발송할 차량을 1대 이상 선택하세요.",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (selected.isNotEmpty()) MaterialTheme.colorScheme.primary else UrgentRed,
            )
        }

        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = title, onValueChange = { if (it.length <= 80) title = it },
            label = { Text("② 제목 (선택 — 비우면 기본값)") },
            placeholder = { Text("🚨 긴급 안전 메시지") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = body, onValueChange = { if (it.length <= 500) body = it },
            label = { Text("③ 안전 문구 본문 (필수 · 최대 500자)") },
            placeholder = { Text("예: 폭우로 하천이 범람하고 있습니다. 교량·저지대 도로는 절대 통행하지 말고 우회하세요.") },
            minLines = 3, modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            if (ackMode == UrgentMessage.ACK_MODE_BUTTON) "푸시 알림에는 본문 요약과 함께 \"확인 완료 버튼을 눌러 주세요\" 안내가 표시됩니다."
            else "푸시 알림에는 본문 요약과 함께 \"확인했습니다 안전하게 근무하겠습니다 입력 필요\" 안내가 표시됩니다.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        // ---- ④ 차량 확인 방식 선택 (v1.2.24 · 2종 라디오 · 기본값 text) ----
        Text("④ 차량 확인 방식", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(4.dp))
        SectionCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable { ackMode = UrgentMessage.ACK_MODE_BUTTON },
            ) {
                RadioButton(selected = ackMode == UrgentMessage.ACK_MODE_BUTTON, onClick = { ackMode = UrgentMessage.ACK_MODE_BUTTON })
                Column(Modifier.weight(1f)) {
                    Text("간편 확인", fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    Text("(버튼만 눌러 확인)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable { ackMode = UrgentMessage.ACK_MODE_TEXT },
            ) {
                RadioButton(selected = ackMode == UrgentMessage.ACK_MODE_TEXT, onClick = { ackMode = UrgentMessage.ACK_MODE_TEXT })
                Column(Modifier.weight(1f)) {
                    Text("문구 입력 확인", fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    Text("(\"${UrgentMessage.ACK_TEXT}\" 입력)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "※ 로그아웃된 차량은 푸시 토큰이 남아 있으면 알림은 가지만, 로그인 후 팝업을 확인할 수 있습니다.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = { confirmOpen = true },
            enabled = selected.isNotEmpty() && body.isNotBlank() && !busy,
            colors = ButtonDefaults.buttonColors(containerColor = UrgentRed, contentColor = Color.White),
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text(if (busy) "발송 중…" else "🚨 즉시 발송", fontWeight = FontWeight.ExtraBold) }
        Spacer(Modifier.height(24.dp))
    }

    if (confirmOpen) {
        val targetVehicles = vehicles.filter { it.id in selected }
        val names = targetVehicles.take(8).joinToString(", ") { it.displayTitle } +
            if (targetVehicles.size > 8) " 외 ${targetVehicles.size - 8}대" else ""
        val titleText = title.trim().ifBlank { "🚨 긴급 안전 메시지" }
        val ackModeLabel = if (ackMode == UrgentMessage.ACK_MODE_BUTTON) "간편 확인 (버튼만 눌러 확인)"
            else "문구 입력 확인 (\"${UrgentMessage.ACK_TEXT}\" 입력)"
        AlertDialog(
            onDismissRequest = { if (!busy) confirmOpen = false },
            title = { Text("🚨 긴급 메시지 즉시 발송", fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("대상 차량 ${selected.size}대: $names", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text("제목: $titleText", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                    Text("확인 방식: $ackModeLabel", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(6.dp))
                    Surface(shape = RoundedCornerShape(10.dp), color = UrgentBg, modifier = Modifier.fillMaxWidth()) {
                        Text(body.trim(), color = UrgentFg, fontWeight = FontWeight.Bold, modifier = Modifier.padding(10.dp))
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "발송하면 차량 앱에 닫을 수 없는 긴급 팝업이 뜨고, 확인 전까지 3분 간격으로 최대 10회 반복 알림이 발송됩니다. 지금 발송할까요?",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = UrgentRed, contentColor = Color.White),
                    onClick = {
                        if (busy) return@Button
                        busy = true
                        scope.launch {
                            val pairs = vehicles.filter { it.id in selected }.map { it.id to it.branchId }
                            val r = runCatching { repo.createUrgentMessage(session, title, body, pairs, ackMode) }.getOrNull()
                            busy = false
                            confirmOpen = false
                            if (r?.isSuccess == true) {
                                selected = emptySet(); title = ""; body = ""; ackMode = UrgentMessage.ACK_MODE_TEXT
                                message = null
                                info = "긴급 안전 메시지를 발송했습니다. 곧 1회차 푸시가 발송되며, 확인 전까지 3분 간격 최대 10회 반복됩니다. 진행 상황은 [즉시발송처리 결과] 탭에서 확인하세요."
                            } else {
                                info = null
                                message = r?.exceptionOrNull()?.message ?: "긴급 메시지 발송에 실패했습니다."
                            }
                        }
                    },
                ) { Text(if (busy) "발송 중…" else "🚨 즉시 발송") }
            },
            dismissButton = { TextButton(onClick = { if (!busy) confirmOpen = false }) { Text("취소") } },
        )
    }
}

/* ======================= v1.2.23: [즉시발송처리 결과] 탭 (일별 조회 · 삭제) ======================= */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UrgentResultsTab(repo: SafetyRepository, session: Session, onlyBranchId: String? = null, embedded: Boolean = false) {
    val scope = rememberCoroutineScope()
    val isManagerOnly = session.role == Role.BRANCH_MANAGER
    val kstToday = TimeUtils.kstDateOfMs(System.currentTimeMillis())
    var date by remember { mutableStateOf(kstToday) }
    var messages by remember { mutableStateOf<List<UrgentMessage>>(emptyList()) }
    var vehicles by remember { mutableStateOf<List<Vehicle>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<UrgentMessage?>(null) }
    var deleting by remember { mutableStateOf(false) }

    LaunchedEffect(onlyBranchId) {
        val flow = if (isManagerOnly && onlyBranchId != null) repo.observeVehicles(onlyBranchId) else repo.observeAllVehicles()
        runCatchingCancellable { flow.collect { vehicles = it } }
    }
    // v1.2.28: 탭 전환·날짜 변경으로 구독이 정상 취소(CancellationException)될 때 그 메시지가
    //   빨간 에러 배너("The coroutine scope left the composition")로 뜨지 않도록 CancellationException 은 다시 던집니다.
    LaunchedEffect(date) {
        loading = true
        message = null
        val flow = if (isManagerOnly && onlyBranchId != null) repo.observeUrgentMessagesForManager(date, onlyBranchId)
        else repo.observeUrgentMessagesOnDate(date)
        runCatchingCancellable {
            flow.collect { list -> messages = list; loading = false }
        }.onFailure { loading = false; message = it.message ?: "긴급 메시지를 불러오지 못했습니다." }
    }

    Column(if (embedded) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("즉시발송처리 결과", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
        Text(
            "선택한 날짜에 발송한 긴급 안전 메시지와 차량별 확인 상태입니다. 차량이 [확인 완료]를 누르면 즉시 '✅ 확인 완료'로 바뀌고 반복 푸시가 중단됩니다. 카드의 [버튼 확인]/[문구 입력] 배지는 그 메시지의 확인 방식입니다. [삭제]는 확인 팝업 후 반복 푸시까지 즉시 중단합니다.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { date = TimeUtils.minusDay(date); message = null; info = null }) { Text("◀ 이전날") }
            Text(date, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            OutlinedButton(onClick = { date = TimeUtils.plusDays(date, 1); message = null; info = null }) { Text("다음날 ▶") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(TimeUtils.dayLabel(date), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(onClick = { date = kstToday; message = null; info = null }, enabled = date != kstToday) { Text("오늘") }
        }
        MessageBanner(message)
        MessageBanner(info, isError = false)

        if (loading) {
            Text("불러오는 중…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (messages.isEmpty()) {
            EmptyHint("이 날짜에 발송한 긴급 안전 메시지가 없습니다.")
        }
        messages.filter { !it.deleted }.forEach { m ->
            Spacer(Modifier.height(8.dp))
            SectionCard {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    StatusPill("🚨 긴급", PillRedBg, PillRedFg)
                    val done = m.totalCount > 0 && m.ackedCount >= m.totalCount
                    StatusPill("확인 ${m.ackedCount}/${m.totalCount}명", if (done) PillGreenBg else PillAmberBg, if (done) PillGreenFg else PillAmberFg)
                    if (done) StatusPill("전체 확인 완료", PillGreenBg, PillGreenFg) else StatusPill("확인 대기 중", PillAmberBg, PillAmberFg)
                    // v1.2.24: 발송 방식 배지 — 버튼 확인 / 문구 입력
                    StatusPill(if (m.isButtonAck) "버튼 확인" else "문구 입력", PillGrayBg, PillGrayFg)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "발송 ${TimeUtils.formatStampSec(m.createdAt)} · 보낸 사람: ${m.createdByName.ifBlank { "-" }} (${urgentRoleText(m.createdByRole)})",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(m.title.ifBlank { "🚨 긴급 안전 메시지" }, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp))
                Surface(shape = RoundedCornerShape(8.dp), color = UrgentBg, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Text(m.body, color = UrgentFg, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(10.dp))
                }
                Spacer(Modifier.height(6.dp))
                m.targetVehicleIds.forEach { vid ->
                    val t = m.targetFor(vid)
                    val name = vehicles.firstOrNull { it.id == vid }?.displayTitle ?: vid
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text(name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        if (t.isAcked) {
                            Text(
                                "✅ 확인 완료" + (t.ackedAt?.let { if (it > 0) " (${TimeUtils.formatStampSec(it)})" else "" } ?: ""),
                                style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold, color = PillGreenFg,
                            )
                        } else {
                            Text(
                                "⏳ 미확인 (${t.sendCount}/${m.maxSends}회 발송됨)",
                                style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold, color = UrgentRed,
                            )
                        }
                    }
                    if (t.isAcked && t.ackText.isNotBlank()) {
                        Text("입력: ${t.ackText}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(4.dp))
                OutlinedButton(onClick = { deleteTarget = m }) { Text("삭제", color = UrgentRed) }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    deleteTarget?.let { m ->
        AlertDialog(
            onDismissRequest = { if (!deleting) deleteTarget = null },
            title = { Text("긴급 메시지 삭제", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text("이 긴급 안전 메시지를 삭제할까요?", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(m.title, style = MaterialTheme.typography.bodySmall)
                    Text(m.body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    Text("삭제하면 진행 중인 반복 푸시가 즉시 중단되고 복구할 수 없습니다.", style = MaterialTheme.typography.bodySmall, color = UrgentRed)
                }
            },
            confirmButton = {
                Button(
                    enabled = !deleting,
                    colors = ButtonDefaults.buttonColors(containerColor = UrgentRed, contentColor = Color.White),
                    onClick = {
                        if (deleting) return@Button
                        deleting = true
                        scope.launch {
                            val r = runCatching { repo.deleteUrgentMessage(m.id) }.getOrNull()
                            deleting = false
                            deleteTarget = null
                            if (r?.isSuccess == true) { message = null; info = "긴급 메시지를 삭제했습니다. 반복 푸시가 중단됩니다." }
                            else { info = null; message = r?.exceptionOrNull()?.message ?: "삭제에 실패했습니다." }
                        }
                    },
                ) { Text(if (deleting) "삭제 중…" else "삭제") }
            },
            dismissButton = { TextButton(onClick = { if (!deleting) deleteTarget = null }) { Text("취소") } },
        )
    }
}

/* ======================= v1.2.23(추가): 본부·마스터 [안전 점검스케줄] 스케줄 발송 폼 ======================= */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdminScheduleFormTab(repo: SafetyRepository, session: Session, embedded: Boolean = false) {
    val scope = rememberCoroutineScope()
    val today = TimeUtils.today()
    var branches by remember { mutableStateOf<List<Branch>>(emptyList()) }
    var vehicles by remember { mutableStateOf<List<Vehicle>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedDate by remember { mutableStateOf(today) }
    var time by remember { mutableStateOf("") }
    var messageText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        runCatchingCancellable { repo.listBranches() }.onSuccess { branches = it.filter { b -> b.active } }
    }
    LaunchedEffect(Unit) {
        runCatchingCancellable {
            repo.observeAllVehicles().collect { list ->
                val vs = list.filter { it.active }.sortedWith(compareBy({ it.branchId }, { it.callsign }))
                vehicles = vs
                selected = selected.filter { id -> vs.any { it.id == id } }.toSet()
            }
        }
    }

    val grouped = vehicles.groupBy { it.branchId }
    val selectedVehicles = vehicles.filter { it.id in selected }
    val timePassedToday = time.isNotEmpty() && selectedDate == today && (TimeUtils.parseMinutes(time) ?: 0) <= TimeUtils.nowMinutes()
    val canSend = selected.isNotEmpty() && time.isNotEmpty() && !timePassedToday && messageText.isNotBlank() && !busy

    val outerModifier = if (embedded) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)
    Column(outerModifier) {
        Text("안전 점검스케줄 · 알림 발송 (본부·마스터)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            "소팀장 화면과 동일하게 날짜·시각·안전 문구·대상 차량을 정해 알림을 등록합니다. 소팀별로 차량을 체크하면 그 소팀의 일정(daily_schedules)에 각각 등록되어 차량 앱·요청 리스트·오늘 현황에 바로 반영됩니다.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        MessageBanner(message)
        MessageBanner(info, isError = false)

        SectionCard {
            // ---- ① 소팀장별 그룹 체크박스 + 2열 그리드 ----
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("① 발송 대상 차량 선택 (소팀장별 그룹 체크 · 2열)", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = {
                    selected = if (vehicles.isNotEmpty() && vehicles.all { it.id in selected }) emptySet() else vehicles.map { it.id }.toSet()
                }) { Text(if (vehicles.isNotEmpty() && vehicles.all { it.id in selected }) "전체 해제" else "전체 선택") }
            }
            if (vehicles.isEmpty()) {
                Text("등록된 차량이 없습니다.", color = UrgentRed, style = MaterialTheme.typography.bodySmall)
            }
            grouped.forEach { (bid, list) ->
                val gAll = list.isNotEmpty() && list.all { it.id in selected }
                val gCount = list.count { it.id in selected }
                val branch = branches.firstOrNull { it.id == bid }
                val bName = branch?.displayTeamName ?: bid
                val mgrName = branch?.managerDisplayTitle.orEmpty()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = gAll, onCheckedChange = { on ->
                        val ids = list.map { it.id }.toSet()
                        selected = if (on) selected + ids else selected - ids
                    })
                    Text(
                        "☑ $bName${if (mgrName.isNotBlank()) " ($mgrName)" else ""} · $gCount/${list.size}대",
                        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                    )
                }
                list.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pair.forEach { v ->
                            val checked = v.id in selected
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f).clickable { selected = if (checked) selected - v.id else selected + v.id },
                            ) {
                                Checkbox(checked = checked, onCheckedChange = { on -> selected = if (on) selected + v.id else selected - v.id })
                                Text(v.displayTitle, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                if (selected.isNotEmpty()) "발송 대상: 선택 ${selected.size}대" else "발송할 차량을 1대 이상 선택하세요.",
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                color = if (selected.isNotEmpty()) MaterialTheme.colorScheme.primary else UrgentRed,
            )

            // ---- ② 날짜 ----
            Spacer(Modifier.height(10.dp))
            Text("② 날짜 선택", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { if (selectedDate > today) selectedDate = TimeUtils.minusDay(selectedDate) }, enabled = selectedDate > today) { Text("◀ 이전 날") }
                Text(selectedDate, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                OutlinedButton(onClick = { selectedDate = TimeUtils.plusDays(selectedDate, 1) }) { Text("다음 날 ▶") }
            }
            Text("${TimeUtils.dayLabel(selectedDate)} · 오늘($today)부터 선택할 수 있습니다.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            // ---- ③ 발송 시각 ----
            Spacer(Modifier.height(10.dp))
            Text("③ 발송 시각 선택 (주간·야간 모두 가능)", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = time, onValueChange = { if (it.length <= 5) time = it },
                label = { Text("발송 시각 (HH:mm · 예: 04:30)") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("02:00", "04:00", "06:00", "09:00", "12:00", "14:00", "18:00", "22:00").forEach { t ->
                    WeatherChip(t, time == t) { time = t }
                }
            }
            if (timePassedToday) Text("오늘은 이미 지난 시각입니다. 더 늦은 시각을 선택하세요.", color = UrgentRed, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)

            // ---- ④ 안전 문구 ----
            Spacer(Modifier.height(10.dp))
            Text("④ 안전 문구 (필수)", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = messageText, onValueChange = { if (it.length <= 500) messageText = it },
                placeholder = { Text("예: 심야 지연출발 금지 · 출발 전 차량 점검 후 안전운행 하세요.") },
                minLines = 3, modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                if (busy || !canSend) return@Button
                busy = true; message = null; info = null
                scope.launch {
                    val byBranch = selectedVehicles.groupBy { it.branchId }
                    val okNames = mutableListOf<String>()
                    val failMsgs = mutableListOf<String>()
                    for ((bid, list) in byBranch) {
                        val r = runCatching {
                            repo.requestSchedule(bid, selectedDate, time, listOf(messageText.trim()), 5, 6, list.map { it.id })
                        }.getOrNull()
                        val bName = branches.firstOrNull { it.id == bid }?.displayTeamName ?: bid
                        if (r?.isSuccess == true) okNames += "$bName ${list.size}대"
                        else failMsgs += "$bName: ${r?.exceptionOrNull()?.message ?: "등록 실패"}"
                    }
                    busy = false
                    if (okNames.isNotEmpty()) {
                        info = "${TimeUtils.dayLabel(selectedDate)} $time 스케줄을 등록했습니다: ${okNames.joinToString(", ")}. 각 소팀의 [요청 리스트]와 차량 앱에 바로 반영됩니다."
                        time = ""; selected = emptySet(); messageText = ""
                    }
                    message = if (failMsgs.isNotEmpty()) "일부 등록 실패 — ${failMsgs.joinToString(" / ")}" else null
                }
            },
            enabled = canSend,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text(if (busy) "등록 중…" else "스케줄 시작", fontWeight = FontWeight.ExtraBold) }
        Spacer(Modifier.height(if (embedded) 8.dp else 24.dp))
    }
}

/** v1.2.27: 본부·마스터 통합 [안전 점검스케줄] 탭 — 소팀장 화면과 동일하게
 *  스케줄 발송 폼(소팀별 그룹 체크 2열 + 날짜 + 시각 + 문구 + [스케줄 시작]) 바로 아래에
 *  기존의 [점검 항목 관리]를 접기/펼치기로 빠짐없이 유지합니다. (중복 '안전 알림' 탭 제거) */
@Composable
fun AdminScheduleTab(repo: SafetyRepository, session: Session) {
    var showChecklist by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        AdminScheduleFormTab(repo = repo, session = session, embedded = true)
        Spacer(Modifier.height(18.dp))
        Text("📋 점검 항목 관리", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text(
            "모든 지사·차량에 공통 적용되는 체크리스트 문항입니다. [펼치기]를 누르면 항목을 추가·수정·숨김할 수 있습니다.",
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
            ChecklistTemplateEditor(repo = repo, onlyBranchId = null, embedded = true)
        }
        Spacer(Modifier.height(24.dp))
    }
}
