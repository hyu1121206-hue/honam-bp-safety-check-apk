package com.namwon.safetycheck.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.namwon.safetycheck.data.Role
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.SecurityAuditLog
import com.namwon.safetycheck.data.SecurityBlock
import com.namwon.safetycheck.data.SecurityPolicy
import com.namwon.safetycheck.data.Session
import com.namwon.safetycheck.data.TimeUtils
import kotlinx.coroutines.launch

/**
 * 마스터 전용 "보안 관리" 탭.
 * ① 마스터 전용 잠금 모드(maintenanceMode) 토글
 * ② 차단된 UID 목록 + 차단 해제 (마스터는 모든 차단 해제 가능)
 * ③ 최근 비정상 접근·차단 감사 로그(최신 50건) + 모두 확인 처리
 */
@Composable
fun SecurityAdminTab(repo: SafetyRepository, session: Session) {
    val scope = rememberCoroutineScope()
    var policy by remember { mutableStateOf<SecurityPolicy?>(null) }
    var logs by remember { mutableStateOf<List<SecurityAuditLog>>(emptyList()) }
    var blocks by remember { mutableStateOf<List<SecurityBlock>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        runCatching { repo.observeSecurityPolicy().collect { policy = it } }
    }
    LaunchedEffect(Unit) {
        runCatching { repo.observeSecurityAuditLogs(50).collect { logs = it } }
    }
    LaunchedEffect(reloadKey) {
        runCatching { repo.listSecurityBlocks(session) }
            .onSuccess { blocks = it }
            .onFailure { message = it.message ?: "차단 목록을 불러오지 못했습니다." }
    }

    val maintenance = policy?.maintenanceMode == true
    val lastReadAt = policy?.lastReadAt ?: 0L
    val unread = logs.count { it.createdAt > lastReadAt }
    val activeBlocks = blocks.filter { it.active }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        MessageBanner(message)
        MessageBanner(info, isError = false)

        // ---- ① 마스터 전용 잠금 모드 ----
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("마스터 전용 잠금 모드", fontWeight = FontWeight.Bold)
                    Text(
                        "켜면 마스터를 제외한 모든 로그인·업무 데이터 접근이 서버 규칙에서 차단됩니다. " +
                            "(앱 화면에는 \"현재 마스터 관리자 점검 중이라 접근이 제한됩니다.\" 안내만 표시)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = maintenance,
                    enabled = !busy,
                    onCheckedChange = { checked ->
                        busy = true
                        message = null
                        info = null
                        scope.launch {
                            repo.setMaintenanceMode(checked)
                                .onSuccess { info = if (checked) "마스터 전용 잠금 모드를 켰습니다. 마스터 외 접근이 차단됩니다." else "마스터 전용 잠금 모드를 껐습니다." }
                                .onFailure { message = it.message ?: "잠금 모드 변경 실패" }
                            busy = false
                        }
                    },
                )
            }
            Spacer(Modifier.height(4.dp))
            StatusPill(
                if (maintenance) "잠금 모드 ON" else "잠금 모드 OFF",
                if (maintenance) PillAmberBg else PillGreenBg,
                if (maintenance) PillAmberFg else PillGreenFg,
            )
        }

        // ---- ② 차단된 UID 목록 / 자동 잠금 해제 ----
        Spacer(Modifier.height(10.dp))
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("차단된 UID · 자동 잠금 해제", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { reloadKey++ }) { Text("새로고침") }
            }
            Text(
                "로그인 연속 5회 실패 시 해당 기기(익명 UID)가 15분 자동 잠금됩니다. " +
                    "반복되면 영구 잠금 플래그가 붙습니다. 마스터는 모든 차단을 해제할 수 있습니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (activeBlocks.isEmpty()) {
                EmptyHint("현재 차단 중인 UID 가 없습니다.")
            }
            activeBlocks.forEach { block ->
                Spacer(Modifier.height(8.dp))
                BlockRow(
                    block = block,
                    canUnlock = true,
                    busy = busy,
                    onUnlock = {
                        busy = true
                        message = null
                        info = null
                        scope.launch {
                            repo.unlockSecurityBlock(block, session)
                                .onSuccess {
                                    info = "${block.roleLabel} 자동 잠금을 해제했습니다. (대상 UID ${block.uid.take(8)}…)"
                                    reloadKey++
                                }
                                .onFailure { message = it.message ?: "차단 해제 실패" }
                            busy = false
                        }
                    },
                )
            }
        }

        // ---- ③ 보안 감사 로그 ----
        Spacer(Modifier.height(10.dp))
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("보안 기록 (최근 ${logs.size}건)", fontWeight = FontWeight.Bold)
                    Text(
                        if (unread > 0) "미확인 보안 알림 ${unread}건" else "새 보안 알림 없음",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (unread > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (unread > 0) FontWeight.Bold else FontWeight.Normal,
                    )
                }
                OutlinedButton(
                    enabled = unread > 0,
                    onClick = {
                        scope.launch {
                            repo.markSecurityLogsRead()
                                .onSuccess { info = "보안 알림을 모두 확인 처리했습니다." }
                                .onFailure { message = it.message ?: "확인 처리 실패" }
                        }
                    },
                ) { Text("모두 확인") }
            }
            Text(
                "실패한 로그인·자동 잠금·비인가 접근 시도·관리자 잠금 해제 이력이 영구 보관됩니다. (비밀번호·전화번호는 기록하지 않음)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (logs.isEmpty()) {
                EmptyHint("아직 보안 기록이 없습니다.")
            }
            logs.forEach { log ->
                val isUnread = log.createdAt > lastReadAt
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = if (isUnread) PillAmberBg else MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = if (isUnread) Color(0xFF3D2E00) else MaterialTheme.colorScheme.onSurfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatusPill(
                                log.eventLabel,
                                when (log.eventType) {
                                    "auto_lock", "unauthorized_access" -> PillRedBg
                                    "unlocked_by_admin" -> PillGreenBg
                                    else -> PillBlueBg
                                },
                                when (log.eventType) {
                                    "auto_lock", "unauthorized_access" -> PillRedFg
                                    "unlocked_by_admin" -> PillGreenFg
                                    else -> PillBlueFg
                                },
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                roleLabelOf(log.targetRole),
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Spacer(Modifier.weight(1f))
                            if (isUnread) StatusPill("새 알림", PillAmberBg, PillAmberFg)
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(log.detail, style = MaterialTheme.typography.bodySmall)
                        Text(
                            "${TimeUtils.formatStamp(log.createdAt)} · UID ${log.uid.take(10)}…",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/**
 * 본부 관리자·지사팀장용 "보안 잠금" 탭.
 * - 본부: hq / branch_manager / vehicle 자동 잠금 해제 가능
 * - 지사팀장: 자기 지사 vehicle 자동 잠금 해제 가능
 * - master / unknown(무단 의심) 차단은 마스터만 해제 가능
 */
@Composable
fun SecurityBlocksTab(repo: SafetyRepository, session: Session) {
    val scope = rememberCoroutineScope()
    var blocks by remember { mutableStateOf<List<SecurityBlock>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(reloadKey) {
        runCatching { repo.listSecurityBlocks(session) }
            .onSuccess { blocks = it }
            .onFailure { message = it.message ?: "차단 목록을 불러오지 못했습니다." }
    }

    val visible = blocks.filter { it.active }.filter { b ->
        when (session.role) {
            Role.HQ -> b.targetRole in listOf("hq", "branch_manager", "vehicle")
            Role.BRANCH_MANAGER -> b.targetRole == "vehicle" && b.branchId.isNotEmpty() && b.branchId == session.branchId
            else -> false
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        MessageBanner(message)
        MessageBanner(info, isError = false)
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("자동 잠금 해제", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { reloadKey++ }) { Text("새로고침") }
            }
            Text(
                if (session.role == Role.HQ) {
                    "로그인 5회 연속 실패로 자동 잠긴 계정을 해제할 수 있습니다. (마스터·미상 UID 차단은 마스터만 해제)"
                } else {
                    "우리 지사 차량의 로그인 실패 자동 잠금을 해제할 수 있습니다. (본부·마스터·미상 차단은 해제 불가)"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (visible.isEmpty()) {
                EmptyHint("현재 해제할 자동 잠금이 없습니다.")
            }
            visible.forEach { block ->
                Spacer(Modifier.height(8.dp))
                BlockRow(
                    block = block,
                    canUnlock = true,
                    busy = busy,
                    onUnlock = {
                        busy = true
                        message = null
                        info = null
                        scope.launch {
                            repo.unlockSecurityBlock(block, session)
                                .onSuccess {
                                    info = "${block.roleLabel} 자동 잠금을 해제했습니다. (대상 UID ${block.uid.take(8)}…)"
                                    reloadKey++
                                }
                                .onFailure { message = it.message ?: "차단 해제 실패" }
                            busy = false
                        }
                    },
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun BlockRow(
    block: SecurityBlock,
    canUnlock: Boolean,
    busy: Boolean,
    onUnlock: () -> Unit,
) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusPill(
                if (block.isExpired) "기간 만료" else if (block.permanent) "영구 잠금" else "잠금 중",
                if (block.isExpired) PillGrayBg else PillRedBg,
                if (block.isExpired) PillGrayFg else PillRedFg,
            )
            Spacer(Modifier.width(6.dp))
            Text(block.roleLabel, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("UID ${block.uid.take(10)}…", style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(4.dp))
        Text("사유: ${block.reason}", style = MaterialTheme.typography.bodySmall)
        Text(
            "차단 시각 ${TimeUtils.formatStamp(block.blockedAt)}" +
                (block.lockedUntil?.let { " · 잠금 만료 ${TimeUtils.formatStamp(it)}" } ?: ""),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (block.branchId.isNotEmpty()) {
            Text("지사 ID: ${block.branchId}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(6.dp))
        Button(
            enabled = canUnlock && !busy && !block.isExpired,
            onClick = onUnlock,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (block.isExpired) "기간 만료(자동 해제됨)" else "차단 해제 (잠금 풀기)") }
    }
}

private fun roleLabelOf(wire: String): String = when (wire) {
    "master" -> "마스터"
    "hq" -> "본부 관리자"
    "branch_manager" -> "지사팀장"
    "vehicle" -> "차량"
    else -> "미상(무단 의심)"
}
