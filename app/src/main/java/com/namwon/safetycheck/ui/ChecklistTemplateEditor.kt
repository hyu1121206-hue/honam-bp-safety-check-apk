package com.namwon.safetycheck.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import com.namwon.safetycheck.data.Branch
import com.namwon.safetycheck.data.ChecklistItem
import com.namwon.safetycheck.data.MAX_SAFETY_MESSAGES
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.TimeUtils
import kotlinx.coroutines.launch

/** 빠른 선택용 자주 쓰는 발송 시각 */
private val QUICK_TIMES = listOf("04:00", "04:30", "05:00", "05:30", "06:00")

/**
 * 안전 문구는 daily_schedules.safetyMessages 최대 5개(규칙 · dispatch_pushes.py 와 동일)까지 저장됩니다.
 * 선택한 항목이 5개를 넘으면 앞 4개는 그대로, 나머지는 5번째 문구 하나로 합쳐 저장합니다.
 */
private fun packSafetyMessages(candidates: List<String>): List<String> {
    val cleaned = candidates.map { it.trim() }.filter { it.isNotEmpty() }
    if (cleaned.size <= MAX_SAFETY_MESSAGES) return cleaned
    val head = cleaned.take(MAX_SAFETY_MESSAGES - 1)
    val rest = cleaned.drop(MAX_SAFETY_MESSAGES - 1).joinToString(" / ")
    return head + rest
}

/**
 * 공통 체크리스트 항목 관리 (본부 / 지사팀장 / 마스터 모두 같은 화면 사용).
 * 추가·수정·비활성화(숨김) 가능. 모든 지사·차량에 공통 적용됩니다.
 *
 * v1.0.4 로 추가된 [일괄 발송(예약)] 섹션:
 *  - 발송 날짜·시각(HH:mm)을 고르고, 사용 중인 체크리스트 항목을 체크박스로 일괄 선택(기본 전체),
 *    발송 대상 소팀을 체크박스로 일괄 선택(기본 활성 소팀 전체)해 선택한 모든 소팀의
 *    daily_schedules 문서(status = "scheduled")를 한 번에 저장합니다.
 *  - 대상은 개별 차량 선택이 아니라 "선택 소팀이 관리하는 활성 호출부(차량) 전체"에 동일하게 발송됩니다.
 *  - onlyBranchId 를 넘기면(지사팀장 화면) 그 지사만 대상으로 표시됩니다.
 */
@Composable
fun ChecklistTemplateEditor(repo: SafetyRepository, onlyBranchId: String? = null) {
    val context = LocalContext.current
    var items by remember { mutableStateOf<List<ChecklistItem>>(emptyList()) }
    var branches by remember { mutableStateOf<List<Branch>>(emptyList()) }
    var vehicleCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var loading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var showNew by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ChecklistItem?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    // ---- 일괄 발송(예약) 상태 ----
    var date by remember { mutableStateOf(TimeUtils.today()) }
    var time by remember { mutableStateOf("04:00") }
    var notice by remember { mutableStateOf("") }
    var selectedItemIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedBranchIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showConfirm by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var batchError by remember { mutableStateOf<String?>(null) }
    var batchInfo by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(reloadKey) {
        loading = true
        runCatching {
            val t = repo.listTemplates()
            val bs = repo.listBranches().filter { it.active && (onlyBranchId == null || it.id == onlyBranchId) }
            val counts = bs.associate { b -> b.id to runCatching { repo.listVehicles(b.id).count { v -> v.active } }.getOrDefault(0) }
            Triple(t, bs, counts)
        }.onSuccess { (t, bs, counts) ->
            items = t
            branches = bs
            vehicleCounts = counts
            selectedItemIds = t.filter { it.active }.map { it.id }.toSet()
            selectedBranchIds = bs.map { it.id }.toSet()
        }.onFailure { message = it.message ?: "불러오기 실패" }
        loading = false
    }

    val activeItems = items.filter { it.active }.sortedBy { it.order }
    val chosenBranches = branches.filter { it.id in selectedBranchIds }
    val chosenVehicles = chosenBranches.sumOf { vehicleCounts[it.id] ?: 0 }
    val chosenItems = activeItems.filter { it.id in selectedItemIds }
    val candidates: List<String> = buildList {
        chosenItems.forEach { add(it.text) }
        if (notice.isNotBlank()) add(notice)
    }.map { it.trim() }.filter { it.isNotEmpty() }
    val finalMessages = packSafetyMessages(candidates)
    val mergedOverLimit = candidates.size > MAX_SAFETY_MESSAGES
    val timeValid = TimeUtils.isValidTime(time)
    val timePassed = date == TimeUtils.today() && (TimeUtils.parseMinutes(time) ?: 0) <= TimeUtils.nowMinutes()
    val canSend = timeValid && !timePassed && chosenBranches.isNotEmpty() && finalMessages.isNotEmpty() && !saving

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        // ============================================================
        // 일괄 발송(예약) 설정 — 상단에 눈에 띄게 배치
        // ============================================================
        SectionCard {
            Text("일괄 발송(예약) 설정", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "체크리스트 항목·발송 시각·대상 소팀을 한 번에 골라 예약 발송합니다. 대상은 선택한 소팀이 관리하는 활성 호출부(차량) 전체이며 모두 동일하게 발송됩니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))

            // ---- ① 발송 날짜 ----
            Text("① 발송 날짜", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { date = TimeUtils.minusDay(date); batchError = null }) { Text("◀ 이전") }
                Text(
                    TimeUtils.dayLabel(date),
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    fontWeight = FontWeight.Bold,
                )
                OutlinedButton(onClick = { date = TimeUtils.plusDays(date, 1); batchError = null }) { Text("다음날 ▶") }
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                val today = TimeUtils.today()
                WeatherChip(text = "오늘", selected = date == today, onClick = { date = today; batchError = null })
                WeatherChip(text = "내일", selected = date == TimeUtils.plusDays(today, 1), onClick = { date = TimeUtils.plusDays(today, 1); batchError = null })
                WeatherChip(text = "모레", selected = date == TimeUtils.plusDays(today, 2), onClick = { date = TimeUtils.plusDays(today, 2); batchError = null })
                Spacer(Modifier.weight(1f))
                Text(date, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(10.dp))

            // ---- ② 발송 시각 ----
            Text("② 발송 시각", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            OutlinedButton(
                onClick = { openTimePicker(context, time.ifEmpty { "04:00" }) { time = it; batchError = null } },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("발송 시각: $time  (눌러서 변경)") }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                QUICK_TIMES.forEach { t ->
                    WeatherChip(text = t, selected = time == t, onClick = { time = t; batchError = null })
                }
            }
            if (timePassed) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "오늘은 이미 지난 시각입니다. 더 늦은 시각을 고르거나 [내일]을 선택하세요.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.height(10.dp))

            // ---- ③ 체크리스트 항목 일괄 선택 ----
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "③ 체크리스트 항목 (선택 ${chosenItems.size}/${activeItems.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { selectedItemIds = activeItems.map { it.id }.toSet() }) { Text("전체 선택") }
                TextButton(onClick = { selectedItemIds = emptySet() }) { Text("전체 해제") }
            }
            if (activeItems.isEmpty()) {
                Text(
                    "사용 중인 체크리스트 항목이 없습니다. 아래에서 항목을 추가하거나 다시 사용으로 바꾸세요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            activeItems.forEach { item ->
                val checked = item.id in selectedItemIds
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selectedItemIds = if (checked) selectedItemIds - item.id else selectedItemIds + item.id }
                        .padding(vertical = 1.dp),
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { on -> selectedItemIds = if (on) selectedItemIds + item.id else selectedItemIds - item.id },
                    )
                    Text("${item.order}. ${item.text}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
            }

            // ---- ④ 추가 공지 (선택) ----
            Spacer(Modifier.height(8.dp))
            Text("④ 추가 공지 (선택)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = notice,
                onValueChange = { notice = it.take(300) },
                label = { Text("추가로 함께 보낼 안전 공지 (비워도 됨)") },
                placeholder = { Text("예: 폭설 대비 체인 확인 · 지연출발 금지") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 1,
                maxLines = 3,
            )
            Spacer(Modifier.height(10.dp))

            // ---- ⑤ 발송 대상 소팀 일괄 선택 ----
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "⑤ 발송 대상 소팀 (선택 ${chosenBranches.size}/${branches.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { selectedBranchIds = branches.map { it.id }.toSet() }) { Text("전체 선택") }
                TextButton(onClick = { selectedBranchIds = emptySet() }) { Text("전체 해제") }
            }
            if (branches.isEmpty()) {
                Text(
                    "등록된(활성) 소팀이 없습니다. [지사·소팀장] 탭에서 먼저 등록하세요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            branches.forEach { b ->
                val checked = b.id in selectedBranchIds
                val count = vehicleCounts[b.id] ?: 0
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selectedBranchIds = if (checked) selectedBranchIds - b.id else selectedBranchIds + b.id }
                        .padding(vertical = 1.dp),
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { on -> selectedBranchIds = if (on) selectedBranchIds + b.id else selectedBranchIds - b.id },
                    )
                    Column(Modifier.weight(1f)) {
                        Text(b.displayTeamName, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "관리 호출부 ${count}대",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (count == 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(10.dp)) {
                    Text(
                        "선택 소팀의 관리 호출부 전체에 동일하게 발송됩니다",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "선택: ${chosenBranches.size}개 소팀 · 관리 호출부 ${chosenVehicles}대 (소팀별 개별 차량 선택 없음)",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            // ---- 발송될 안전 문구 미리보기 ----
            Spacer(Modifier.height(8.dp))
            Text("발송될 안전 문구 ${finalMessages.size}개", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            if (finalMessages.isEmpty()) {
                Text(
                    "체크리스트 항목을 1개 이상 선택하거나 추가 공지를 입력하세요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                finalMessages.forEachIndexed { i, m ->
                    val oneLine = m.replace("\n", " ")
                    Text(
                        "${i + 1}. " + if (oneLine.length > 70) oneLine.take(70) + "…" else oneLine,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (mergedOverLimit) {
                    Text(
                        "선택한 항목이 ${MAX_SAFETY_MESSAGES}개를 넘어, 앞 ${MAX_SAFETY_MESSAGES - 1}개는 그대로 · 나머지는 ${MAX_SAFETY_MESSAGES}번째 문구 하나로 합쳐 저장됩니다. (안전 문구는 최대 ${MAX_SAFETY_MESSAGES}개)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Button(
                enabled = canSend,
                onClick = { showConfirm = true },
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) { Text(if (saving) "예약 저장 중…" else "선택 지사 일괄 발송(예약)") }
            Spacer(Modifier.height(6.dp))
            MessageBanner(batchError)
            MessageBanner(batchInfo, isError = false)
        }

        Spacer(Modifier.height(16.dp))

        // ============================================================
        // 기존: 체크리스트 항목 관리 (추가·수정·비활성화)
        // ============================================================
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("체크리스트 항목", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "추가·수정·비활성화한 항목이 모든 지사·차량의 오늘 체크리스트에 적용됩니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(onClick = { showNew = true }) { Text("＋ 항목") }
        }
        Spacer(Modifier.height(8.dp))
        MessageBanner(message)
        MessageBanner(info, isError = false)
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())

        if (!loading && items.isEmpty()) {
            EmptyHint("체크리스트 항목이 없습니다. 기본 체크리스트를 불러오거나 [＋ 항목]으로 추가하세요.")
            Button(
                onClick = {
                    scope.launch {
                        repo.seedDefaultTemplates()
                            .onSuccess {
                                info = "기본 체크리스트 항목을 불러왔습니다."
                                reloadKey++
                            }
                            .onFailure { message = it.message ?: "불러오기 실패" }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("기본 체크리스트 불러오기 (4개)") }
        }

        items.sortedBy { it.order }.forEach { item ->
            Spacer(Modifier.height(8.dp))
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${item.order}. ${item.text}",
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    if (item.active) StatusPill("사용 중", PillGreenBg, PillGreenFg)
                    else StatusPill("숨김", PillGrayBg, PillGrayFg)
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { editing = item }) { Text("수정") }
                    Spacer(Modifier.width(6.dp))
                    TextButton(onClick = {
                        scope.launch {
                            repo.saveTemplate(item.id, item.text, item.order, !item.active)
                                .onSuccess {
                                    info = if (!item.active) "항목을 다시 사용합니다." else "항목을 숨겼습니다."
                                    reloadKey++
                                }
                                .onFailure { message = it.message ?: "변경 실패" }
                        }
                    }) { Text(if (item.active) "비활성화" else "다시 사용") }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    // ---- 일괄 발송 예약 확인 다이얼로그 ----
    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { if (!saving) showConfirm = false },
            title = { Text("일괄 발송 예약 확인") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("날짜: $date (${TimeUtils.dayLabel(date)})", style = MaterialTheme.typography.bodyMedium)
                    Text("시각: $time", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "대상: 선택 소팀 ${chosenBranches.size}곳 · 관리 호출부 ${chosenVehicles}대",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        chosenBranches.joinToString(", ") { "${it.displayTeamName}(${vehicleCounts[it.id] ?: 0}대)" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "선택 소팀의 관리 호출부 전체에 동일하게 발송됩니다",
                            modifier = Modifier.padding(8.dp),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("안전 문구 ${finalMessages.size}개", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                    finalMessages.forEachIndexed { i, m ->
                        val oneLine = m.replace("\n", " ")
                        Text(
                            "${i + 1}. " + if (oneLine.length > 60) oneLine.take(60) + "…" else oneLine,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "미제출 차량 재알림: 5분 간격 · 최대 6회 (기본)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    MessageBanner(batchError)
                }
            },
            confirmButton = {
                Button(
                    enabled = !saving && canSend,
                    onClick = {
                        saving = true
                        batchError = null
                        batchInfo = null
                        val payloadBranches = chosenBranches
                        scope.launch {
                            repo.saveScheduleBatch(
                                branchIds = payloadBranches.map { it.id },
                                date = date,
                                time = time,
                                safetyMessages = finalMessages,
                            ).onSuccess { out ->
                                showConfirm = false
                                if (out.succeededBranchIds.isNotEmpty()) {
                                    val doneVehicles = out.succeededBranchIds.sumOf { vehicleCounts[it] ?: 0 }
                                    batchInfo = "${out.succeededBranchIds.size}개 소팀에 $date $time 발송 예약 완료 (관리 호출부 ${doneVehicles}대 대상)"
                                }
                                if (out.failures.isNotEmpty()) {
                                    batchError = "실패 ${out.failures.size}건 — " + out.failures.joinToString(" / ") { (id, reason) ->
                                        val nm = branches.firstOrNull { it.id == id }?.displayTeamName ?: id
                                        "$nm: $reason"
                                    }
                                }
                            }.onFailure {
                                batchError = it.message ?: "예약 저장 실패"
                            }
                            saving = false
                        }
                    },
                ) { Text(if (saving) "저장 중…" else "예약 저장") }
            },
            dismissButton = { TextButton(onClick = { showConfirm = false }, enabled = !saving) { Text("취소") } },
        )
    }

    if (showNew) {
        TemplateEditDialog(
            repo = repo,
            item = null,
            defaultOrder = (items.maxOfOrNull { it.order } ?: 0) + 1,
            onDismiss = { showNew = false },
            onSaved = {
                showNew = false
                message = null
                info = "항목을 추가했습니다."
                reloadKey++
            },
        )
    }
    editing?.let { item ->
        TemplateEditDialog(
            repo = repo,
            item = item,
            defaultOrder = item.order,
            onDismiss = { editing = null },
            onSaved = {
                editing = null
                message = null
                info = "항목을 수정했습니다."
                reloadKey++
            },
        )
    }
}

@Composable
private fun TemplateEditDialog(
    repo: SafetyRepository,
    item: ChecklistItem?,
    defaultOrder: Int,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf(item?.text ?: "") }
    var orderText by remember { mutableStateOf(defaultOrder.toString()) }
    var active by remember { mutableStateOf(item?.active ?: true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (item == null) "체크리스트 항목 추가" else "체크리스트 항목 수정") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("항목 내용") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = orderText,
                    onValueChange = { orderText = it.filter { ch -> ch.isDigit() }.take(3) },
                    label = { Text("순서 (숫자)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = active, onCheckedChange = { active = it })
                    Spacer(Modifier.width(8.dp))
                    Text("사용 (끄면 차량 체크리스트에서 숨김)")
                }
                Spacer(Modifier.height(6.dp))
                MessageBanner(error)
            }
        },
        confirmButton = {
            Button(
                enabled = !saving,
                onClick = {
                    saving = true
                    error = null
                    scope.launch {
                        val order = orderText.toIntOrNull() ?: defaultOrder
                        repo.saveTemplate(item?.id, text, order, active)
                            .onSuccess { onSaved() }
                            .onFailure { error = it.message ?: "저장 실패" }
                        saving = false
                    }
                },
            ) { Text("저장") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}
