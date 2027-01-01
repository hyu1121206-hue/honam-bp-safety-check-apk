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

/**
 * 📋 기본 점검 항목 관리 (본부 / 지사팀장 / 마스터 모두 같은 화면 사용).
 * 추가·수정·비활성화(숨김) 가능. 모든 지사·차량에 공통 적용됩니다.
 * v1.2.2: 중복이던 [일괄 발송(예약)] 섹션 제거 — 날짜·시각·안전 문구 알림 예약은 [안전 점검스케줄] 하나로 통일.
 * v1.2.5: [알림 시간표] → [안전 점검스케줄] 이름 변경 · 소팀장 화면은 안전 점검스케줄 탭 하단에 통합되어
 *         embedded=true 로 그립니다(바깥 세로 스크롤 안에 들어가므로 자체 스크롤을 만들지 않음).
 */
@Composable
fun ChecklistTemplateEditor(repo: SafetyRepository, onlyBranchId: String? = null, embedded: Boolean = false) {
    var items by remember { mutableStateOf<List<ChecklistItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var showNew by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ChecklistItem?>(null) }
    // v1.2.21: 점검 관리 항목 [삭제] — 확인 다이얼로그 대상
    var deleteTarget by remember { mutableStateOf<ChecklistItem?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(reloadKey) {
        loading = true
        runCatchingCancellable { repo.listTemplates() }
            .onSuccess { items = it; message = null }
            .onFailure { message = it.message ?: "불러오기 실패" }
        loading = false
    }

    val scrollState = rememberScrollState()
    Column(
        Modifier
            .then(if (embedded) Modifier.fillMaxWidth().padding(vertical = 8.dp) else Modifier.fillMaxSize().verticalScroll(scrollState).padding(16.dp))
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (embedded) "점검 항목 관리" else "안전 점검스케줄 · 점검 항목 관리",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "차량이 매일 체크하는 체크리스트 문항을 추가·수정·삭제·비활성화(숨김)합니다. 모든 지사·차량에 공통 적용됩니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(onClick = { showNew = true }) { Text("＋ 항목") }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            if (embedded) "위 [안전 점검스케줄]에서 날짜·시각·안전 문구를 설정하고, 여기서는 차량 공통 체크리스트 문항을 관리합니다."
            else "소팀장이 자기 지사 [안전 점검스케줄] 탭에서 날짜·시각·안전 문구를 정해 알림을 발송합니다. 여기서는 모든 지사·차량에 공통 적용되는 체크리스트 문항을 관리합니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        MessageBanner(message)
        MessageBanner(info, isError = false)
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())

        if (!loading && items.isEmpty()) {
            EmptyHint("점검 항목이 없습니다. 기본 체크리스트를 불러오거나 [＋ 항목]으로 추가하세요.")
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
                    // v1.2.21: 점검 관리 항목 [삭제] — 확인 다이얼로그 후 완전 삭제(과거 제출 기록은 스냅샷이라 영향 없음)
                    TextButton(onClick = { deleteTarget = item }) { Text("삭제", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    // v1.2.21: 점검 항목 삭제 확인 팝업
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("점검 항목 삭제") },
            text = { Text("'${target.order}. ${target.text}' 항목을 삭제할까요?\n삭제해도 이미 제출된 과거 점검 기록은 그대로 남습니다.") },
            confirmButton = {
                Button(onClick = {
                    val t = target
                    deleteTarget = null
                    scope.launch {
                        repo.deleteTemplate(t.id)
                            .onSuccess { message = null; info = "점검 항목을 삭제했습니다."; reloadKey++ }
                            .onFailure { message = it.message ?: "삭제 실패"; info = null }
                    }
                }) { Text("삭제", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("취소") } },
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

    SafeDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = if (item == null) "점검 항목 추가" else "점검 항목 수정",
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
                            val order = orderText.toIntOrNull() ?: defaultOrder
                            repo.saveTemplate(item?.id, text, order, active)
                                .onSuccess { onSaved() }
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
}
