package com.namwon.safetycheck.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.namwon.safetycheck.data.Branch
import com.namwon.safetycheck.data.INSPECTION_BAD_VALUES
import com.namwon.safetycheck.data.INSPECTION_TYPES
import com.namwon.safetycheck.data.InspectionItemDef
import com.namwon.safetycheck.data.InspectionPeriod
import com.namwon.safetycheck.data.InspectionTypeDef
import com.namwon.safetycheck.data.MAX_INSPECTION_PHOTOS
import com.namwon.safetycheck.data.MonthlyInspection
import com.namwon.safetycheck.data.Role
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.Session
import com.namwon.safetycheck.data.TimeUtils
import com.namwon.safetycheck.data.Vehicle
import com.namwon.safetycheck.data.inCurrentPeriod
import com.namwon.safetycheck.data.inspectionStatusOf
import com.namwon.safetycheck.data.inspectionStatusLabel
import com.namwon.safetycheck.data.inspectionTypeOf
import com.namwon.safetycheck.util.CsvExporter
import com.namwon.safetycheck.util.PhotoUtils
import kotlinx.coroutines.launch

/* =====================================================================
 * v1.2.0 정기점검 — 블랙박스 점검 · 사다리 점검 · 차량용 소화기 점검 (차량 · 관리자 공용 UI)
 * ===================================================================== */

private fun inspectionPhotoFileName(insp: MonthlyInspection, index: Int): String {
    val raw = "${insp.callsign.ifBlank { "차량" }}_${insp.date.replace("-", "")}_${insp.type}_${index + 1}"
    return "정기점검_" + raw.replace(Regex("[\\\\/:*?\"<>|\\s]"), "_") + ".jpg"
}

private fun inspectionDisplayCallSign(vehicle: Vehicle?, insp: MonthlyInspection? = null): String {
    if (vehicle != null) return vehicle.displayCallSign
    if (insp != null) return insp.displayCallSign
    return ""
}

private fun inspectionCallsignLine(callsign: String, area: String): String {
    val base = if (callsign.endsWith("호") || callsign.isBlank()) callsign else callsign + "호"
    return if (area.isNotBlank()) "$base [$area]" else base
}

/** 점검 상태 배지 (완료 / 불량 / 미제출) */
@Composable
fun InspectionStatusPill(status: String) {
    when (status) {
        "done" -> StatusPill("완료", PillGreenBg, PillGreenFg)
        "issue" -> StatusPill("불량", PillRedBg, PillRedFg)
        else -> StatusPill("미제출", PillGrayBg, PillGrayFg)
    }
}

@Composable
private fun InspectionIssueBadge(insp: MonthlyInspection) {
    val issues = insp.issues.size
    if (issues > 0) StatusPill("이상 ${issues}건", PillRedBg, PillRedFg) else StatusPill("양호", PillGreenBg, PillGreenFg)
}

/* ======================= v1.2.36: 정기점검 관리자 답변(피드백) ======================= */
/** 답변이 있을 때만 깔끔한 말풍선 박스로 표시 (관리자·대원 공용) */
@Composable
fun InspectionReplyBubble(insp: MonthlyInspection, modifier: Modifier = Modifier) {
    if (insp.adminReply.isBlank()) return
    val meta = listOf(insp.adminReplyBy.ifBlank { "관리자" }, if (insp.adminReplyAtMs > 0L) TimeUtils.formatStamp(insp.adminReplyAtMs) else "").filter { it.isNotBlank() }.joinToString(" · ")
    Surface(
        color = Color(0xFFEEF6FF), shape = RoundedCornerShape(11.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFC9DCFA)),
        modifier = modifier.fillMaxWidth().padding(top = 6.dp),
    ) {
        Column(Modifier.padding(horizontal = 11.dp, vertical = 9.dp)) {
            Text("💬 관리자 답변 · $meta", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF1D4ED8))
            Spacer(Modifier.height(3.dp))
            Text(insp.adminReply, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0B1B3A), lineHeight = 19.sp)
        }
    }
}

/** 관리자 답변 작성·수정·삭제 다이얼로그 — 소팀장·본부·마스터만 저장 가능(규칙이 서버에서도 강제) */
@Composable
fun InspectionReplyDialog(
    repo: SafetyRepository,
    session: Session,
    insp: MonthlyInspection,
    branchName: String = "",
    onDismiss: () -> Unit,
    onDone: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember(insp.id) { mutableStateOf(insp.adminReply) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    SafeDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = if (insp.adminReply.isNotBlank()) "정기점검 답변 수정" else "정기점검 답변 작성",
        subtitle = listOf(branchName, inspectionCallsignLine(insp.callsign, insp.area), "${insp.date} ${insp.schema.menuLabel}").filter { it.isNotBlank() }.joinToString(" · "),
        dismissable = !busy,
        buttons = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (insp.adminReply.isNotBlank()) {
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            if (busy) return@OutlinedButton
                            busy = true; error = null
                            scope.launch {
                                val r = runCatching { repo.deleteInspectionReply(session, insp) }.getOrNull()
                                busy = false
                                if (r?.isSuccess == true) {
                                    Toast.makeText(context, "답변을 삭제했습니다.", Toast.LENGTH_SHORT).show()
                                    onDone?.invoke(); onDismiss()
                                } else {
                                    error = r?.exceptionOrNull()?.message ?: "답변을 삭제하지 못했습니다."
                                }
                            }
                        },
                    ) { Text("답변 삭제", color = PillRedFg, fontWeight = FontWeight.Bold) }
                }
                Spacer(Modifier.weight(1f))
                OutlinedButton(onClick = { if (!busy) onDismiss() }, enabled = !busy) { Text("취소") }
                Button(
                    enabled = !busy && text.isNotBlank(),
                    onClick = {
                        if (busy) return@Button
                        busy = true; error = null
                        scope.launch {
                            val r = runCatching { repo.saveInspectionReply(session, insp, text) }.getOrNull()
                            busy = false
                            if (r?.isSuccess == true) {
                                Toast.makeText(context, if (insp.adminReply.isNotBlank()) "답변을 수정했습니다." else "답변을 작성했습니다.", Toast.LENGTH_SHORT).show()
                                onDone?.invoke(); onDismiss()
                            } else {
                                error = r?.exceptionOrNull()?.message ?: "답변을 저장하지 못했습니다."
                            }
                        }
                    },
                ) { Text(if (busy) "저장 중…" else "저장", fontWeight = FontWeight.Bold) }
            }
        },
    ) {
        OutlinedTextField(
            value = text, onValueChange = { if (it.length <= 1000) text = it },
            label = { Text("관리자 답변 (1000자 이내)") },
            placeholder = { Text("점검 내용에 대한 답변·지시를 입력하세요") },
            modifier = Modifier.fillMaxWidth(), minLines = 4,
        )
        if (error != null) {
            Spacer(Modifier.height(6.dp))
            Text(error ?: "", color = PillRedFg, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** 점검 사진 확대 다이얼로그 — 다운로드(저장) · 공유 */
@Composable
fun InspectionPhotoDialog(insp: MonthlyInspection, index: Int, onDismiss: () -> Unit) {
    val b64 = insp.photos.getOrNull(index) ?: return
    val context = LocalContext.current
    val fileName = inspectionPhotoFileName(insp, index)
    val bmp = remember(b64) { PhotoUtils.decodeToImageBitmap(b64) }
    SafeDialog(
        onDismissRequest = onDismiss,
        title = "${insp.schema.menuLabel} 사진",
        buttons = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        val ok = PhotoUtils.savePhotoToGallery(context, b64, fileName)
                        Toast.makeText(context, if (ok) "사진을 저장했습니다. (Pictures/호남안전ON)" else "사진을 저장하지 못했습니다.", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("⬇ 사진 다운로드") }
                OutlinedButton(onClick = { PhotoUtils.sharePhoto(context, b64, fileName) }, modifier = Modifier.weight(1f)) { Text("📤 공유") }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("닫기") }
        },
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp, contentDescription = "점검 사진 확대", contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)),
            )
        } else {
            Text("사진을 불러올 수 없습니다.")
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "${inspectionCallsignLine(insp.callsign, insp.area)} · ${insp.date} · 사진 ${index + 1}/${insp.photos.size}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 점검 상세 다이얼로그 — 전체 항목별 결과 · 기타 메모 · 사진 확대/다운로드/공유 (+ 내용 수정 · 삭제) */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InspectionDetailDialog(
    branchName: String,
    callsign: String,
    area: String,
    inspections: List<MonthlyInspection>,
    type: String? = null,
    onDismiss: () -> Unit,
    onEdit: ((MonthlyInspection) -> Unit)? = null,
    onDelete: ((MonthlyInspection) -> Unit)? = null,
    // v1.2.36: 관리자 답변 — 관리자 세션이 있으면 작성/수정 버튼 표시(차량은 말풍선만)
    session: Session? = null,
    repo: SafetyRepository? = null,
) {
    var photoTarget by remember { mutableStateOf<Pair<MonthlyInspection, Int>?>(null) }
    var replyTarget by remember { mutableStateOf<MonthlyInspection?>(null) }
    val ctx = LocalContext.current
    val schemas = if (type != null) listOf(inspectionTypeOf(type)) else INSPECTION_TYPES
    // v1.2.18: SafeDialog — 제목·닫기 버튼 고정, 가운데 점검 상세만 스크롤
    SafeDialog(
        onDismissRequest = onDismiss,
        title = "${inspectionCallsignLine(callsign, area)} · 점검 상세",
        subtitle = (if (branchName.isNotBlank()) "$branchName · " else "") + inspectionCallsignLine(callsign, area),
        buttons = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("닫기") }
        },
    ) {
                schemas.forEach { schema ->
                    val allOfType = inspections.filter { it.type == schema.key }.sortedByDescending { it.createdAtMs }
                    val inPeriod = inspections.inCurrentPeriod(schema.key)
                    val list = if (inPeriod.isNotEmpty()) inPeriod else allOfType.take(1)
                    val periodText = if (schema.period == "quarter") InspectionPeriod.quarterLabel(InspectionPeriod.quarterKey())
                    else InspectionPeriod.monthLabel(InspectionPeriod.monthKey())
                    Spacer(Modifier.height(8.dp))
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${schema.icon} ${schema.menuLabel}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            when {
                                inPeriod.isEmpty() -> StatusPill("미제출", PillGrayBg, PillGrayFg)
                                inPeriod.any { it.issues.isNotEmpty() } -> StatusPill("불량", PillRedBg, PillRedFg)
                                else -> StatusPill("완료", PillGreenBg, PillGreenFg)
                            }
                        }
                        Text(
                            "$periodText 기준 · " + when {
                                inPeriod.isNotEmpty() -> "제출 ${inPeriod.size}건"
                                allOfType.isNotEmpty() -> "이번 기간 미제출 · 최근 기록 표시"
                                else -> "제출 기록 없음"
                            },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (list.isEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text("아직 점검 기록이 없습니다.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        list.forEach { insp ->
                            val issues = insp.issues
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${insp.date} ${TimeUtils.formatClock(insp.createdAtMs)}", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                InspectionIssueBadge(insp)
                            }
                            if (insp.type == "blackbox") {
                                Spacer(Modifier.height(4.dp))
                                // v1.2.11: 배지 2개가 한 줄에 안 들어가면 배지 단위로 줄바꿈(세로 글자 찌그러짐 방지)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    StatusPill("블랙박스 종류 ${insp.blackboxType.ifBlank { "-" }}", PillBlueBg, PillBlueFg)
                                    StatusPill("버전 일자 ${insp.versionDate.ifBlank { "-" }}", PillGrayBg, PillGrayFg)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(8.dp)) {
                                    schema.items.forEach { it ->
                                        val v = (insp.items[it.key] ?: "").ifBlank { "-" }
                                        val bad = v in INSPECTION_BAD_VALUES
                                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
                                            Text(it.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                            Spacer(Modifier.width(6.dp))
                                            Text(v, style = MaterialTheme.typography.bodySmall, fontWeight = if (bad) FontWeight.Bold else FontWeight.SemiBold, color = if (bad) PillRedFg else MaterialTheme.colorScheme.onSurface)
                                        }
                                    }
                                }
                            }
                            if (issues.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "이상 ${issues.size}건: " + issues.joinToString(" · ") { "${it.first.label}=${it.second}" },
                                    style = MaterialTheme.typography.bodySmall, color = PillRedFg, fontWeight = FontWeight.Bold,
                                )
                            }
                            if (insp.notes.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text("기타: ${insp.notes}", style = MaterialTheme.typography.bodySmall)
                            }
                            if (insp.photos.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Text("첨부 사진 ${insp.photos.size}장 (눌러서 확대)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(4.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    insp.photos.forEachIndexed { idx, b64 ->
                                        PhotoThumbnail(photoBase64 = b64, size = 96, onClick = { photoTarget = insp to idx })
                                    }
                                }
                                insp.photos.forEachIndexed { idx, b64 ->
                                    val fileName = inspectionPhotoFileName(insp, idx)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                                        Button(
                                            onClick = {
                                                val ok = PhotoUtils.savePhotoToGallery(ctx, b64, fileName)
                                                Toast.makeText(ctx, if (ok) "사진을 저장했습니다." else "사진을 저장하지 못했습니다.", Toast.LENGTH_SHORT).show()
                                            },
                                            modifier = Modifier.weight(1f),
                                        ) { Text("⬇ 사진${idx + 1} 다운로드") }
                                        OutlinedButton(onClick = { PhotoUtils.sharePhoto(ctx, b64, fileName) }, modifier = Modifier.weight(1f)) { Text("📤 공유") }
                                    }
                                }
                            }
                            // v1.2.36: 관리자 답변 말풍선 + (관리자면) 답변 작성/수정 버튼
                            InspectionReplyBubble(insp)
                            if (session != null && repo != null && session.role != Role.VEHICLE) {
                                Spacer(Modifier.height(6.dp))
                                OutlinedButton(onClick = { replyTarget = insp }, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (insp.adminReply.isNotBlank()) "💬 답변 수정" else "💬 답변 작성", fontWeight = FontWeight.Bold)
                                }
                            }
                            if (onEdit != null) {
                                Spacer(Modifier.height(8.dp))
                                Button(onClick = { onEdit(insp) }, modifier = Modifier.fillMaxWidth()) { Text("내용 수정") }
                            }
                            // v1.2.26: [삭제] — 오등록 점검 기록 삭제 (확인 팝업은 호출한 화면에서 표시)
                            if (onDelete != null) {
                                Spacer(Modifier.height(6.dp))
                                OutlinedButton(onClick = { onDelete(insp) }, modifier = Modifier.fillMaxWidth()) {
                                    Text("삭제", color = PillRedFg, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
    }
    photoTarget?.let { (insp, idx) -> InspectionPhotoDialog(insp, idx, onDismiss = { photoTarget = null }) }
    replyTarget?.let { insp ->
        if (session != null && repo != null) {
            InspectionReplyDialog(repo = repo, session = session, insp = insp, branchName = branchName, onDismiss = { replyTarget = null })
        }
    }
}

/** v1.2.26: 정기점검 기록 [삭제] 확인 팝업 — 관리자(vehicleDelete=false) · 차량(vehicleDelete=true) 공용 (SafeDialog 안전 영역 준수) */
@Composable
fun InspectionDeleteConfirmDialog(
    insp: MonthlyInspection,
    vehicleDelete: Boolean,
    deleting: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    SafeDialog(
        onDismissRequest = { if (!deleting) onDismiss() },
        title = "점검 기록 삭제",
        dismissable = !deleting,
        buttons = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { if (!deleting) onDismiss() }, enabled = !deleting, modifier = Modifier.weight(1f)) { Text("취소") }
                Button(
                    onClick = { if (!deleting) onConfirm() }, enabled = !deleting,
                    colors = ButtonDefaults.buttonColors(containerColor = PillRedFg, contentColor = Color.White),
                    modifier = Modifier.weight(1f),
                ) { Text(if (deleting) "삭제 중…" else "삭제", fontWeight = FontWeight.Bold) }
            }
        },
    ) {
        Text("${inspectionCallsignLine(insp.callsign, insp.area)} · ${insp.schema.menuLabel}", fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text("제출 일시: ${insp.date} ${TimeUtils.formatClock(insp.createdAtMs)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Text(
            if (vehicleDelete) "이 점검 기록을 삭제할까요? 삭제하면 관리자 현황·집계에서도 함께 삭제됩니다."
            else "삭제하면 관리자 집계와 차량 앱의 제출 기록에서도 함께 삭제됩니다. 계속할까요?",
            style = MaterialTheme.typography.bodySmall, color = PillRedFg, fontWeight = FontWeight.Bold,
        )
    }
}

/* ======================= 차량: 점검 작성/수정 다이얼로그 ======================= */
@Composable
fun InspectionFormDialog(
    repo: SafetyRepository,
    session: Session,
    vehicle: Vehicle?,
    branchName: String,
    type: String,
    existing: MonthlyInspection?,
    onDismiss: () -> Unit,
    onSaved: (MonthlyInspection) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val schema = inspectionTypeOf(type)
    val isEdit = existing != null
    val callsignText = inspectionCallsignLine(vehicle?.callsign ?: existing?.callsign ?: session.name, vehicle?.area ?: existing?.area ?: "")
    var items by remember(existing?.id) {
        mutableStateOf(
            schema.items.associate { it ->
                it.key to (if (isEdit) (existing?.items?.get(it.key) ?: "") else if (it.kind == "text") it.defaultValue else "")
            }
        )
    }
    var photos by remember(existing?.id) { mutableStateOf(existing?.photos ?: emptyList()) }
    var notes by remember(existing?.id) { mutableStateOf(existing?.notes ?: "") }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var zoomPhoto by remember { mutableStateOf<String?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    fun addPhoto(uri: Uri?) {
        if (uri == null) return
        if (photos.size >= MAX_INSPECTION_PHOTOS) { error = "사진은 최대 ${MAX_INSPECTION_PHOTOS}장까지 첨부할 수 있습니다."; return }
        val b64 = PhotoUtils.loadAndCompressInspection(context, uri)
        if (b64 != null) { photos = photos + b64; error = null }
        else error = "사진을 처리하지 못했습니다. 다른 사진을 선택해 주세요."
    }

    val takePictureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success) addPhoto(pendingCameraUri)
    }
    val pickImageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> addPhoto(uri) }

    // v1.2.18: SafeDialog — 제목·하단 버튼 고정, 입력 본문만 스크롤
    SafeDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        title = "${schema.icon} ${schema.menuLabel} ${if (isEdit) "수정" else "작성"}",
        subtitle = (if (isEdit) "제출한 기록을 다시 고칠 수 있습니다." else
            if (schema.period == "quarter") "분기 1회 정기점검 (1·4·7·10월 해당 월 중 작성 · 1~2일 미제출 알림 팝업)"
            else if (schema.key == "blackbox") "월 1회 정기점검 (매월 1~말일 작성 · 15일 이후 미제출 알림 팝업)"
            else "월 1회 정기점검"),
        dismissable = !submitting,
        buttons = {
            if (!submitting) {
                val missing = schema.items.count { (items[it.key] ?: "").isBlank() }
                val hintParts = buildList {
                    if (missing > 0) add("미입력 항목 ${missing}개")
                    if (photos.isEmpty()) add("사진 0장 (최소 1장 필수)")
                }
                if (hintParts.isNotEmpty()) {
                    Text("제출하려면: " + hintParts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = PillRedFg, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                }
            }
            Button(
                enabled = !submitting,
                onClick = {
                    val missingItem = schema.items.firstOrNull { (items[it.key] ?: "").isBlank() }
                    if (missingItem != null) { error = "'${missingItem.label}' 항목에 답해 주세요."; return@Button }
                    if (photos.isEmpty()) { error = "사진을 최소 1장 이상 첨부해 주세요"; return@Button }
                    submitting = true; error = null
                    scope.launch {
                        val result =
                            if (existing != null) repo.updateInspection(session, existing, items, notes, photos)
                            else repo.submitInspection(
                                session = session, type = type, date = InspectionPeriod.kstDateStr(),
                                callsign = vehicle?.callsign ?: session.name, area = vehicle?.area.orEmpty(),
                                branchName = branchName, itemsIn = items, notes = notes, photos = photos,
                            )
                        submitting = false
                        result.onSuccess { saved -> onSaved(saved) }
                            .onFailure { error = it.message ?: "저장하지 못했습니다." }
                    }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text(if (submitting) "저장 중…" else (if (isEdit) "수정 저장" else "제출하기"), fontWeight = FontWeight.Bold) }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = onDismiss, enabled = !submitting, modifier = Modifier.fillMaxWidth()) { Text("닫기") }
        },
    ) {
                MessageBanner(error)
                SectionCard {
                    Text("호출부 (로그인한 호출부 자동 입력)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = callsignText, onValueChange = {}, enabled = false, readOnly = true,
                        label = { Text("호출부") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    )
                }
                Spacer(Modifier.height(8.dp))
                SectionCard {
                    Text("점검 항목 (${schema.items.size}개)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    schema.items.forEachIndexed { idx, it ->
                        Spacer(Modifier.height(10.dp))
                        Text("${idx + 1}. ${it.label}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        if (it.kind == "text") {
                            OutlinedTextField(
                                value = items[it.key] ?: "",
                                onValueChange = { v -> items = items + (it.key to v.take(120)); error = null },
                                placeholder = { Text(it.placeholder.ifBlank { "직접 입력" }) },
                                singleLine = true, modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                it.options.forEach { opt ->
                                    val selected = (items[it.key] ?: "") == opt
                                    val bad = opt in INSPECTION_BAD_VALUES
                                    val bg = when {
                                        selected && bad -> PillRedFg
                                        selected -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.surfaceVariant
                                    }
                                    val fg = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                    Surface(
                                        color = bg, contentColor = fg, shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable {
                                            items = items + (it.key to if (selected) "" else opt)
                                            error = null
                                        },
                                    ) {
                                        Text(opt, modifier = Modifier.padding(vertical = 10.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                SectionCard {
                    Text("사진 첨부 (필수 · 최소 1장 · 최대 ${MAX_INSPECTION_PHOTOS}장)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "점검 대상이 잘 보이게 촬영해 주세요. 긴 변 800px·장당 280KB 이하 JPEG로 자동 압축됩니다.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (photos.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            photos.forEachIndexed { idx, b64 ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    PhotoThumbnail(photoBase64 = b64, size = 96, onClick = { zoomPhoto = b64 })
                                    TextButton(onClick = { photos = photos.filterIndexed { i, _ -> i != idx }; error = null }) {
                                        Text("삭제", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "첨부 사진 ${photos.size}/${MAX_INSPECTION_PHOTOS}장" + if (photos.isEmpty()) " · 사진은 필수입니다" else "",
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold,
                        color = if (photos.isEmpty()) PillRedFg else PillGreenFg,
                    )
                    if (photos.size < MAX_INSPECTION_PHOTOS) {
                        Spacer(Modifier.height(6.dp))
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
                                onClick = { pickImageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                modifier = Modifier.weight(1f),
                            ) { Text("갤러리 선택") }
                        }
                    } else {
                        Spacer(Modifier.height(4.dp))
                        Text("사진 2장 첨부됨 (최대). 바꾸려면 사진을 삭제 후 다시 첨부하세요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(8.dp))
                SectionCard {
                    Text("기타 (자유 작성 · 선택)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = notes, onValueChange = { notes = it.take(1000) },
                        placeholder = { Text("기타 의견·특이사항을 자유롭게 작성해 주세요") },
                        modifier = Modifier.fillMaxWidth(), minLines = 3,
                    )
                }
    }
    zoomPhoto?.let { b64 -> PhotoZoomDialog(photoBase64 = b64, onDismiss = { zoomPhoto = null }) }
}

/* ======================= 차량: 점검 탭 (아코디언 목록) ======================= */
@Composable
fun InspectionVehicleTab(
    repo: SafetyRepository,
    session: Session,
    vehicle: Vehicle?,
    branchName: String,
    allInspections: List<MonthlyInspection>,
    type: String,
    onChanged: () -> Unit,
    openCreateSignal: Int = 0,
) {
    val schema = inspectionTypeOf(type)
    val isExt = type == "extinguisher"
    val now = InspectionPeriod.kstNow()
    val isOpen = !isExt || InspectionPeriod.isExtinguisherOpen(now)
    val periodText = if (isExt) InspectionPeriod.quarterLabel(InspectionPeriod.quarterKey(now))
    else InspectionPeriod.monthLabel(InspectionPeriod.monthKey(now))
    val allOfType = allInspections.filter { it.type == type }.sortedByDescending { it.createdAtMs }
    val thisPeriod = allInspections.inCurrentPeriod(type)
    val hasPreviousIssue = allOfType.any { it.issues.isNotEmpty() }
    val canCreate = !isExt || isOpen || hasPreviousIssue

    var expandedIds by remember { mutableStateOf(setOf<String>()) }
    var formOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<MonthlyInspection?>(null) }
    var photoTarget by remember { mutableStateOf<Pair<MonthlyInspection, Int>?>(null) }
    // v1.2.26: 차량 본인 제출 기록 [삭제] — 확인 팝업 후 삭제, 관리자 현황·집계에도 실시간 반영
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var deleteTarget by remember { mutableStateOf<MonthlyInspection?>(null) }
    var deleting by remember { mutableStateOf(false) }

    LaunchedEffect(openCreateSignal) {
        if (openCreateSignal > 0) { editing = null; formOpen = true }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("${schema.icon} ${schema.menuLabel}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(
            if (isExt) "분기 점검 (1·4·7·10월) · ${com.namwon.safetycheck.data.SafetyCulture.INSPECTION_RULE_TEXT["extinguisher"]} · 미제출 알림 팝업 1~10일 · 차량용 소화기 점검표"
            else if (type == "blackbox") "월 1회 정기점검 · ${com.namwon.safetycheck.data.SafetyCulture.INSPECTION_RULE_TEXT["blackbox"]} · 15일 이후 미제출 알림 팝업 · ${schema.menuLabel} 점검표 (${schema.items.size}개 항목)"
            else "월 1회 정기점검 · ${com.namwon.safetycheck.data.SafetyCulture.INSPECTION_RULE_TEXT["ladder"]} · 1~2일 미제출 알림 팝업 · ${schema.menuLabel} 점검표 (${schema.items.size}개 항목)",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        if (isExt) {
            if (isOpen) {
                InspectionBanner("🧯 분기 소화기 점검 기간입니다! (1·4·7·10월 해당 월 내내 작성) — ${InspectionPeriod.quarterLabel(InspectionPeriod.quarterKey(now))} 점검을 ${now.monthValue}월 안에 작성해 주세요.", PillGreenBg, PillGreenFg)
            } else {
                InspectionBanner("지금은 소화기 점검 기간이 아닙니다. 다음 분기 점검 기간: ${InspectionPeriod.nextExtinguisherPeriodLabel(now)} — 1·4·7·10월 해당 월 내내 작성할 수 있습니다.", PillBlueBg, PillBlueFg)
            }
            Spacer(Modifier.height(8.dp))
        }

        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (isExt) "이번 분기 점검" else "이번 달 점검", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(periodText, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                when {
                    thisPeriod.isEmpty() -> StatusPill("미제출", PillGrayBg, PillGrayFg)
                    thisPeriod.any { it.issues.isNotEmpty() } -> StatusPill("불량 있음", PillRedBg, PillRedFg)
                    else -> StatusPill("점검 완료", PillGreenBg, PillGreenFg)
                }
            }
            if (thisPeriod.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "이번 기간 제출 ${thisPeriod.size}건 · 최근 ${TimeUtils.formatStamp(thisPeriod.first().createdAtMs)}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { editing = null; formOpen = true }, enabled = canCreate,
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) { Text("＋ 새 점검 생성", fontWeight = FontWeight.Bold) }
            if (!canCreate) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "소화기 점검은 1·4·7·10월 해당 월에만 작성할 수 있습니다. 이전 점검에 불량이 있으면 재점검(새 점검 생성)이 가능합니다.",
                    style = MaterialTheme.typography.bodySmall, color = PillAmberFg, fontWeight = FontWeight.Bold,
                )
            } else if (isExt && !isOpen) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "이전 점검에 불량이 있어 재점검(새 점검 생성)을 만들 수 있습니다.",
                    style = MaterialTheme.typography.bodySmall, color = PillAmberFg, fontWeight = FontWeight.Bold,
                )
            } else if (isExt) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "1·4·7·10월 해당 월 내내 점검·재점검을 만들 수 있습니다. 사진은 필수(최소 1장 · 최대 2장)입니다.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Spacer(Modifier.height(4.dp))
                Text(
                    "매월 1회 기본 점검 · 이상이 있으면 [＋ 새 점검 생성]으로 언제든 다시 점검할 수 있습니다. 사진은 필수(최소 1장 · 최대 2장)입니다.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(if (isExt) "이번 분기 / 최근 점검 내역" else "이번 달 / 최근 점검 내역", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("카드를 눌러 접기/펼치기 · 펼치면 전체 항목·사진·[내용 수정]", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        if (allOfType.isEmpty()) {
            EmptyHint("아직 ${schema.menuLabel} 기록이 없습니다. [＋ 새 점검 생성]을 눌러 작성해 주세요.")
        }
        allOfType.take(12).forEach { insp ->
            val expanded = insp.id in expandedIds
            val issues = insp.issues
            val summaryBits = buildList {
                if (insp.type == "blackbox") { add("종류 ${insp.blackboxType.ifBlank { "-" }}"); add("버전 일자 ${insp.versionDate.ifBlank { "-" }}") }
                if (insp.type == "extinguisher" && !insp.items["spares"].isNullOrBlank()) add("예비 소화기 ${insp.items["spares"]}대")
                add("사진 ${insp.photos.size}장")
            }
            SectionCard(Modifier.clickable {
                expandedIds = if (expanded) expandedIds - insp.id else expandedIds + insp.id
            }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(insp.date, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "제출 ${TimeUtils.formatStamp(insp.createdAtMs)} · " + summaryBits.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    InspectionIssueBadge(insp)
                    Spacer(Modifier.width(4.dp))
                    TextButton(onClick = { deleteTarget = insp }) { Text("삭제", color = PillRedFg, fontWeight = FontWeight.Bold) }
                    Text(if (expanded) "▲" else "▼", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(4.dp))
                if (!expanded) {
                    Text(
                        if (issues.isNotEmpty()) "불량 ${issues.size}건 · " + issues.joinToString(" / ") { "${it.first.label} → ${it.second}" }
                        else "${schema.items.size}개 항목 모두 양호 · 눌러서 전체 항목·사진·수정 보기",
                        style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold,
                        color = if (issues.isNotEmpty()) PillRedFg else PillGreenFg,
                    )
                    // v1.2.36: 관리자 답변이 있으면 접힘 카드에도 말풍선 표시 (실시간 구독으로 즉시 반영)
                    InspectionReplyBubble(insp)
                } else {
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(8.dp)) {
                            schema.items.forEach { it ->
                                val v = (insp.items[it.key] ?: "").ifBlank { "-" }
                                val bad = v in INSPECTION_BAD_VALUES
                                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
                                    Text(it.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                    Spacer(Modifier.width(6.dp))
                                    Text(v, style = MaterialTheme.typography.bodySmall, fontWeight = if (bad) FontWeight.Bold else FontWeight.SemiBold, color = if (bad) PillRedFg else MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                    }
                    if (insp.notes.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text("기타: ${insp.notes}", style = MaterialTheme.typography.bodySmall)
                    }
                    // v1.2.36: 관리자 답변 말풍선
                    InspectionReplyBubble(insp)
                    if (insp.photos.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            insp.photos.forEachIndexed { idx, b64 ->
                                PhotoThumbnail(photoBase64 = b64, size = 96, onClick = { photoTarget = insp to idx })
                            }
                        }
                        Text("사진 ${insp.photos.size}장 · 사진을 누르면 확대·다운로드(저장)·공유", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = { editing = insp; formOpen = true }, modifier = Modifier.weight(1f)) { Text("내용 수정") }
                        OutlinedButton(onClick = { deleteTarget = insp }, modifier = Modifier.weight(1f)) { Text("삭제", color = PillRedFg, fontWeight = FontWeight.Bold) }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Spacer(Modifier.height(24.dp))
    }

    photoTarget?.let { (insp, idx) -> InspectionPhotoDialog(insp, idx, onDismiss = { photoTarget = null }) }
    if (formOpen) {
        InspectionFormDialog(
            repo = repo, session = session, vehicle = vehicle, branchName = branchName, type = type, existing = editing,
            onDismiss = { formOpen = false; editing = null },
            onSaved = { _ ->
                formOpen = false; editing = null
                onChanged()
            },
        )
    }
    // v1.2.26: 삭제 확인 팝업
    deleteTarget?.let { target ->
        InspectionDeleteConfirmDialog(
            insp = target, vehicleDelete = true, deleting = deleting,
            onDismiss = { if (!deleting) deleteTarget = null },
            onConfirm = {
                if (!deleting) {
                    deleting = true
                    scope.launch {
                        val r = runCatching { repo.deleteInspection(session, target) }.getOrNull()
                        deleting = false
                        if (r?.isSuccess == true) {
                            deleteTarget = null
                            expandedIds = expandedIds - target.id
                            Toast.makeText(context, "점검 기록을 삭제했습니다.", Toast.LENGTH_SHORT).show()
                            onChanged()
                        } else {
                            Toast.makeText(context, r?.exceptionOrNull()?.message ?: "점검 기록을 삭제하지 못했습니다.", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun InspectionBanner(text: String, bg: Color, fg: Color) {
    Surface(color = bg, contentColor = fg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
        Text(text, modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
    }
}

/* ======================= 관리자: 점검 탭 (소팀장 · 본부 · 마스터 공용) ======================= */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InspectionAdminTab(repo: SafetyRepository, type: String, onlyBranchId: String? = null, session: Session? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val schema = inspectionTypeOf(type)
    val isQuarter = schema.period == "quarter"
    var branches by remember { mutableStateOf<List<Branch>>(emptyList()) }
    var vehiclesByBranch by remember { mutableStateOf<Map<String, List<Vehicle>>>(emptyMap()) }
    var period by remember { mutableStateOf(if (isQuarter) InspectionPeriod.quarterKey() else InspectionPeriod.monthKey()) }
    var branchFilter by remember { mutableStateOf(onlyBranchId ?: "all") }
    var inspections by remember { mutableStateOf<List<MonthlyInspection>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var detailTarget by remember { mutableStateOf<Triple<String, String, String>?>(null) } // branchName, callsign, area
    var detailVehicleId by remember { mutableStateOf<String?>(null) }
    var photoTarget by remember { mutableStateOf<Pair<MonthlyInspection, Int>?>(null) }
    // v1.2.26: [삭제] 확인 팝업 상태 — 삭제 성공 시 실시간 구독으로 목록·집계·차량 앱에 즉시 반영
    var deleteTarget by remember { mutableStateOf<MonthlyInspection?>(null) }
    var deleting by remember { mutableStateOf(false) }
    // v1.2.36: 관리자 답변 작성/수정 다이얼로그 대상
    var replyTarget by remember { mutableStateOf<MonthlyInspection?>(null) }

    LaunchedEffect(Unit) {
        runCatching {
            val bs = if (onlyBranchId != null) listOfNotNull(repo.getBranch(onlyBranchId)) else repo.listBranches().filter { it.active }
            val map = bs.associate { b -> b.id to repo.listVehicles(b.id).filter { it.active } }
            bs to map
        }.onSuccess { (bs, map) -> branches = bs; vehiclesByBranch = map }
    }
    LaunchedEffect(period, type) {
        loading = true
        runCatching {
            val flow = if (isQuarter) repo.observeInspectionsByQuarter(period, type, onlyBranchId) else repo.observeInspectionsByMonth(period, type, onlyBranchId)
            flow.collect { list -> inspections = list; loading = false }
        }
        loading = false
    }

    val filterId = onlyBranchId ?: branchFilter
    val scopeBranches = if (filterId == "all") branches else branches.filter { it.id == filterId }
    val scopeIds = scopeBranches.map { it.id }.toSet()
    val insps = inspections.filter { it.branchId in scopeIds }
    val branchNames = branches.associate { it.id to it.displayTeamName }
    val scopeName = if (filterId == "all") "전체" else branchNames[filterId].orEmpty()
    val periodText = if (isQuarter) InspectionPeriod.quarterLabel(period) else InspectionPeriod.monthLabel(period)
    val periodUnit = if (isQuarter) "분기" else "달"

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        // ---- 소팀 필터 칩 (본부·마스터) ----
        if (onlyBranchId == null && branches.size > 1) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                InspectionFilterChip("전체", branchFilter == "all") { branchFilter = "all" }
                branches.forEach { b -> InspectionFilterChip(b.displayTeamName, branchFilter == b.id) { branchFilter = b.id } }
            }
            Spacer(Modifier.height(8.dp))
        }
        // ---- 월/분기 선택 ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = {
                period = if (isQuarter) InspectionPeriod.plusQuarters(period, -1) else TimeUtils.monthKey(TimeUtils.plusMonths(period + "-01", -1))
            }) { Text("◀ 이전 $periodUnit") }
            Text("$periodText · ${schema.menuLabel}", modifier = Modifier.weight(1f).padding(horizontal = 6.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = {
                period = if (isQuarter) InspectionPeriod.plusQuarters(period, 1) else TimeUtils.monthKey(TimeUtils.plusMonths(period + "-01", 1))
            }) { Text("다음 $periodUnit ▶") }
        }
        Spacer(Modifier.height(8.dp))

        // ---- 요약 + CSV ----
        val inspByVehicle = insps.groupBy { it.vehicleId }
        var totalTarget = 0; var totalDone = 0; var totalIssue = 0; var totalNone = 0
        scopeBranches.forEach { b ->
            val vs = vehiclesByBranch[b.id] ?: emptyList()
            vs.forEach { v ->
                val list = inspByVehicle[v.id] ?: emptyList()
                val st = inspectionStatusOf(list)
                totalTarget++
                when (st) { "done" -> totalDone++; "issue" -> totalIssue++; else -> totalNone++ }
            }
        }
        SectionCard {
            Text(
                "${schema.icon} ${schema.menuLabel} 현황" + if (filterId == "all") "" else " · $scopeName",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "대상 ${totalTarget}대 · 완료 ${totalDone}대 · 불량 ${totalIssue}대 · 미제출 ${totalNone}대",
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
            )
            Text(
                if (isQuarter) "분기 점검 (1·4·7·10월) · ${com.namwon.safetycheck.data.SafetyCulture.INSPECTION_RULE_TEXT["extinguisher"]} · 미제출 알림 팝업 1~10일 · 제출은 이번 분기 점검을 1건 이상 올린 차량(재점검 포함)입니다."
                else if (type == "blackbox") "월 1회 정기점검 · ${com.namwon.safetycheck.data.SafetyCulture.INSPECTION_RULE_TEXT["blackbox"]} · 미제출 알림 팝업 15일~말일 · 제출은 이번 달 점검을 1건 이상 올린 차량(재점검 포함)입니다."
                else "월 1회 정기점검 · ${com.namwon.safetycheck.data.SafetyCulture.INSPECTION_RULE_TEXT["ladder"]} (매월 1~2일 미제출 알림 팝업) · 제출은 이번 달 점검을 1건 이상 올린 차량(재점검 포함)입니다.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    if (insps.isEmpty()) {
                        Toast.makeText(context, "$periodText 에 내려받을 정기점검 기록이 없습니다.", Toast.LENGTH_SHORT).show()
                    } else {
                        runCatching {
                            val csv = CsvExporter.buildInspectionCsv(insps, type, period, branchNames)
                            val branch = if (filterId == "all") null else scopeBranches.firstOrNull()
                            CsvExporter.shareCsv(context, CsvExporter.inspectionFileName(branch, period, type), csv)
                        }.onFailure { Toast.makeText(context, "CSV를 만들지 못했습니다.", Toast.LENGTH_SHORT).show() }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("$periodText ${schema.menuLabel} 엑셀(CSV) 다운로드 · $scopeName") }
        }
        if (loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
        }

        // ---- 소팀별 섹션 (전체 선택 시에도 소팀별로 구분) ----
        scopeBranches.forEach { b ->
            val vs = vehiclesByBranch[b.id] ?: emptyList()
            val bInsps = insps.filter { it.branchId == b.id }
                .sortedWith(compareBy({ it.callsign }, { -it.createdAtMs }))
            val bByVehicle = bInsps.groupBy { it.vehicleId }
            var done = 0; var issue = 0; var none = 0
            vs.forEach { v ->
                when (inspectionStatusOf(bByVehicle[v.id] ?: emptyList())) { "done" -> done++; "issue" -> issue++; else -> none++ }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "${b.displayTeamName} · 대상 ${vs.size}대 · 완료 $done · 불량 $issue · 미제출 $none",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
            )
            val unsubmitted = vs.filter { (bByVehicle[it.id] ?: emptyList()).isEmpty() }
            if (unsubmitted.isNotEmpty()) {
                Text(
                    (if (isQuarter) "이번 분기" else "이번 달") + " 미제출(${unsubmitted.size}대): " +
                        unsubmitted.take(12).joinToString(", ") { it.displayCallSign } + (if (unsubmitted.size > 12) " 외 ${unsubmitted.size - 12}대" else ""),
                    style = MaterialTheme.typography.bodySmall, color = PillRedFg, fontWeight = FontWeight.Bold,
                )
            }
            if (bInsps.isEmpty()) {
                EmptyHint("${b.displayTeamName}에 제출된 ${schema.menuLabel} 기록이 없습니다.")
            }
            bInsps.forEach { insp ->
                val issues = insp.issues
                val vehicleMatch = vs.firstOrNull { it.id == insp.vehicleId }
                val openDetail = {
                    detailVehicleId = insp.vehicleId
                    detailTarget = Triple(b.displayTeamName, insp.callsign, insp.area)
                }
                SectionCard(Modifier.clickable { openDetail() }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(inspectionCallsignLine(insp.callsign, insp.area), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${b.displayTeamName} · ${insp.date} ${TimeUtils.formatClock(insp.createdAtMs)}" + (if (vehicleMatch?.driverName?.isNotBlank() == true) " · ${vehicleMatch.driverName}" else ""),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        InspectionIssueBadge(insp)
                    }
                    if (insp.type == "blackbox") {
                        Spacer(Modifier.height(4.dp))
                        // v1.2.11: 배지 2개가 한 줄에 안 들어가면 배지 단위로 줄바꿈(세로 글자 찌그러짐 방지)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            StatusPill("종류 ${insp.blackboxType.ifBlank { "-" }}", PillBlueBg, PillBlueFg)
                            StatusPill("버전 일자 ${insp.versionDate.ifBlank { "-" }}", PillGrayBg, PillGrayFg)
                        }
                    }
                    if (insp.type == "extinguisher" && !insp.items["spares"].isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        StatusPill("예비 차량용 소화기 ${insp.items["spares"]}대", PillBlueBg, PillBlueFg)
                    }
                    if (issues.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("이상 항목", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = PillRedFg)
                        issues.forEach { (item, value) ->
                            Text("• ${item.label} → $value", style = MaterialTheme.typography.bodySmall, color = PillRedFg)
                        }
                    }
                    if (insp.notes.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text("기타: ${insp.notes}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (insp.photos.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            insp.photos.forEachIndexed { idx, b64 ->
                                PhotoThumbnail(photoBase64 = b64, size = 96, onClick = { photoTarget = insp to idx })
                            }
                        }
                        Text("사진 ${insp.photos.size}장 · 카드를 누르면 전체 항목·사진 다운로드/공유", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Text("카드를 누르면 전체 항목·상세 보기", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // v1.2.36: 관리자 답변 말풍선 + [답변 작성/수정] 버튼
                    InspectionReplyBubble(insp)
                    // v1.2.26: 카드 우측 하단 [삭제] — 확인 팝업 후 삭제 (실시간 구독으로 목록·집계 즉시 갱신)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        if (session != null && session.role != Role.VEHICLE) {
                            OutlinedButton(onClick = { replyTarget = insp }) {
                                Text(if (insp.adminReply.isNotBlank()) "💬 답변 수정" else "💬 답변 작성", fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.width(6.dp))
                        }
                        OutlinedButton(onClick = { deleteTarget = insp }) { Text("삭제", color = PillRedFg, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    photoTarget?.let { (insp, idx) -> InspectionPhotoDialog(insp, idx, onDismiss = { photoTarget = null }) }
    detailTarget?.let { (bName, cs, area) ->
        InspectionDetailDialog(
            branchName = bName, callsign = cs, area = area,
            inspections = inspections.filter { it.vehicleId == detailVehicleId },
            type = type,
            onDismiss = { detailTarget = null; detailVehicleId = null },
            onDelete = { insp -> detailTarget = null; detailVehicleId = null; deleteTarget = insp },
            session = session, repo = repo,
        )
    }
    // v1.2.36: 관리자 답변 작성/수정 다이얼로그
    replyTarget?.let { target ->
        if (session != null) {
            InspectionReplyDialog(
                repo = repo, session = session, insp = target,
                branchName = scopeBranches.firstOrNull { it.id == target.branchId }?.displayTeamName ?: "",
                onDismiss = { replyTarget = null },
            )
        }
    }
    // v1.2.26: 삭제 확인 팝업
    deleteTarget?.let { target ->
        InspectionDeleteConfirmDialog(
            insp = target, vehicleDelete = false, deleting = deleting,
            onDismiss = { if (!deleting) deleteTarget = null },
            onConfirm = {
                if (!deleting) {
                    deleting = true
                    scope.launch {
                        val r = runCatching { repo.deleteInspection(null, target) }.getOrNull()
                        deleting = false
                        if (r?.isSuccess == true) {
                            deleteTarget = null
                            Toast.makeText(context, "점검 기록을 삭제했습니다.", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, r?.exceptionOrNull()?.message ?: "점검 기록을 삭제하지 못했습니다.", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun InspectionFilterChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        shape = RoundedCornerShape(50),
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable { onClick() },
    ) {
        Text(text, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}

/* ======================= 관리자 현황 탭: 차량별 3종 점검 배지 + 상세 ======================= */
@Composable
fun VehicleInspectionBadges(
    vehicle: Vehicle,
    vehicleInspections: List<MonthlyInspection>,
    branchName: String,
    onOpenDetail: ((String) -> Unit)? = null,
    // v1.2.8: 현황 카드 정기점검 구역 — 3등분 그리드(가로 꽉 채움)
    fillWidth: Boolean = false,
    // v1.2.36: 관리자 답변 작성/수정 — 관리자 화면에서 세션을 넘기면 상세 모달에서 편집 가능
    session: Session? = null,
    repo: SafetyRepository? = null,
) {
    var detailType by remember { mutableStateOf<String?>(null) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = if (fillWidth) Modifier.fillMaxWidth().padding(top = 6.dp) else Modifier.padding(top = 4.dp),
    ) {
        INSPECTION_TYPES.forEach { t ->
            val list = vehicleInspections.inCurrentPeriod(t.key)
            val status = inspectionStatusOf(list)
            val bg = when (status) { "done" -> PillGreenBg; "issue" -> PillRedBg; else -> PillGrayBg }
            val fg = when (status) { "done" -> PillGreenFg; "issue" -> PillRedFg; else -> PillGrayFg }
            Surface(
                color = bg, contentColor = fg, shape = RoundedCornerShape(50),
                modifier = (if (fillWidth) Modifier.weight(1f) else Modifier).clip(RoundedCornerShape(50)).clickable {
                    if (onOpenDetail != null) onOpenDetail(t.key) else detailType = t.key
                },
            ) {
                Text(
                    "${t.label}: ${inspectionStatusLabel(status)}",
                    modifier = Modifier.padding(horizontal = if (fillWidth) 4.dp else 10.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    textAlign = if (fillWidth) TextAlign.Center else TextAlign.Start,
                )
            }
        }
    }
    detailType?.let { type ->
        InspectionDetailDialog(
            branchName = branchName, callsign = vehicle.callsign, area = vehicle.area,
            inspections = vehicleInspections, type = type,
            onDismiss = { detailType = null },
            session = session, repo = repo,
        )
    }
}
