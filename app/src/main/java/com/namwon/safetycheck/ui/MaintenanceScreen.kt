package com.namwon.safetycheck.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.Session

/**
 * 마스터 전용 잠금 모드(maintenanceMode == true)일 때 마스터 외 모든 역할에게 보여주는 안내 화면.
 * 서버 규칙도 maintenanceLocked() 로 모든 업무 데이터 접근을 차단합니다.
 */
@Composable
fun MaintenanceScreen(
    session: Session,
    onLogout: () -> Unit,
    repo: SafetyRepository? = null,
) {
    LaunchedEffect(Unit) {
        repo?.logSecurityEvent("maintenance_blocked", session.role.wire, "점검 모드 중 비마스터 화면 차단 (${session.role.label})")
    }
    Column(Modifier.fillMaxSize()) {
        AppTopBar(
            title = "호남안전ON · 점검 중",
            subtitle = joinDistinct(session.name, session.role.label),
            onLogout = onLogout,
        )
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "현재 마스터 관리자 점검 중이라\n접근이 제한됩니다.",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "점검이 끝나면 앱을 다시 열어 주세요. 긴급한 사항은 마스터에게 연락하세요.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))
            Button(onClick = onLogout) { Text("로그아웃") }
        }
    }
}
