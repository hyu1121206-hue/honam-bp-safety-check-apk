package com.namwon.safetycheck.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.namwon.safetycheck.data.Role

/**
 * 앱 내 사용설명서 (마스터 / 본부 / 지사팀장 대시보드 상단 [? 사용설명] 버튼).
 * 역할별 단계 카드 + 자주 묻는 문제(FAQ).
 */
@Composable
fun UserGuideDialog(role: Role, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                AppTopBar(
                    title = "사용설명 · 호남안전ON",
                    subtitle = when (role) {
                        Role.MASTER -> "개발자 마스터 가이드"
                        Role.HQ -> "본부 관리자 가이드"
                        Role.BRANCH_MANAGER -> "지사팀장(소팀장) 가이드"
                        Role.VEHICLE -> "차량(대원) 가이드"
                    },
                    onLogout = onDismiss,
                    logoutLabel = "닫기",
                )
                Column(
                    Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    when (role) {
                        Role.MASTER -> MasterGuide()
                        Role.HQ -> HqGuide()
                        Role.BRANCH_MANAGER -> BranchGuide()
                        Role.VEHICLE -> VehicleGuide()
                    }
                    Spacer(Modifier.height(18.dp))
                    Text("자주 묻는 문제 (FAQ)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    FaqList()
                    Spacer(Modifier.height(28.dp))
                }
            }
        }
    }
}

@Composable
private fun GuideCard(step: String, title: String, lines: List<String>) {
    Spacer(Modifier.height(8.dp))
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, shape = RoundedCornerShape(50)) {
                Text(
                    step,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        lines.forEach { line ->
            Text(
                "· $line",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun MasterGuide() {
    Text(
        "마스터는 개발자 최고 권한 1명입니다. 모든 등록·초대·승인을 여기서 합니다.",
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
    )
    GuideCard(
        "1", "본부 관리자 최대 3명 사전 등록",
        listOf(
            "[본부 관리자] 탭 → [＋ 추가] → 이름 + 핸드폰번호(+선택 PIN 4자리) 입력.",
            "등록 직후 뜨는 [초대 링크 보내기]로 문자(SMS) 또는 카카오톡/공유로 초대 링크를 보냅니다.",
            "초대 링크에는 honambpsafety://join-admin?role=hq&name=...&phone=... 가 들어 있어 상대가 링크만 누르면 입력칸이 자동으로 채워집니다.",
        ),
    )
    GuideCard(
        "2", "소팀장(지사팀장) 사전 등록",
        listOf(
            "[지사·소팀장] 탭 → [＋ 지사] → 소팀명(예: 남원BP소팀) · 소팀장 이름(예: 홍길동) · 핸드폰번호(+선택 PIN) 입력.",
            "저장하면 바로 [팀장 배포 링크] 창이 열립니다 → [문자] 또는 [카톡/공유]로 초대 링크(honambpsafety://join-admin?role=branch...)와 APK 다운로드 링크 전송.",
            "APK 다운로드 URL은 [지사·소팀장] 탭 맨 위 'APK 배포 링크'에 한 번 저장해 두면 모든 초대 문자에 자동으로 들어갑니다.",
        ),
    )
    GuideCard(
        "3", "가입 신청 확인 → 마스터 승인",
        listOf(
            "초대받은 사람이 앱에서 이름·핸드폰번호로 로그인하면 마스터 화면 맨 위 [승인 대기 요청]에 올라옵니다.",
            "역할 배지(본부 관리자 / 지사팀장), 등록한 번호 vs 신청한 번호 일치 여부를 확인합니다.",
            "번호가 일치하면 [승인] → 즉시 권한이 켜지고, 소팀장/본부 화면이 실시간으로 설정 화면으로 바뀝니다. 번호가 다르면 [거절]하거나 번호를 수정하세요.",
        ),
    )
    GuideCard(
        "4", "현황 · 발송 로그 · 화면 미리보기",
        listOf(
            "[현황] 탭: 날짜별 전체 지사 제출률과 차량별 제출/미제출(문구 체크 수 · 확인완료 · 메모) 확인.",
            "소팀 카드 헤더를 누르면 접기/펼치기(아코디언)되며, 접힌 상태에서도 소팀명·소팀장 이름·정기점검 요약 배지(대상 · 완료 · 불량 · 미제출)·상태 배지(전원 제출 / 미제출 N대 / 진행중)·▼▲ 화살표가 보입니다. 소팀이 2곳 이상이면 첫 소팀만 펼쳐지고 상단에 [전체 펼치기]/[전체 접기] 버튼이 있습니다.",
            "차량 카드는 ① 헤더 ② 안전메시지 체크(MM-DD HH:mm 회차 칩 · 제출 시각 초까지) ③ 정기점검 3종 ④ 안전뉴스 ⑤ 마지막 제출 구역으로 나뉘어 있습니다. 상태 배지는 실제 회차 기준이라 미제출 회차가 있으면 '미제출 N회'로 표시됩니다.",
            "[발송 로그] 탭: GitHub Actions 스케줄러가 푸시를 보낸 기록(성공/대상/실패, 안전 문구) 최근 30건.",
            "[미리보기] 탭: 지사를 고른 뒤 본부 화면 / 지사팀장 화면 / 차량 체크리스트 화면을 실제 데이터로 미리 봅니다(입력한 값은 실제 저장됨에 주의).",
        ),
    )
    GuideCard(
        "5", "마스터 계정 보안",
        listOf(
            "마스터 로그인은 이름 + 핸드폰번호 + 영문·숫자 비밀번호이며, 비밀번호는 SHA-256 해시로만 비교됩니다.",
            "system_config/master_admin 문서는 Firebase 콘솔에서만 수정됩니다(해시 만드는 방법은 README 참고).",
            "비밀번호를 바꾸면 기존 마스터 로그인 세션은 즉시 무효화됩니다.",
        ),
    )
}

@Composable
private fun HqGuide() {
    Text(
        "본부 관리자는 전체 지사 현황과 공통 기준을 점검하는 최종관리자(최대 3명)입니다.",
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
    )
    GuideCard(
        "1", "전체 지사 일별 체크 현황",
        listOf(
            "[현황] 탭에서 ◀ 이전날 / 다음날 ▶로 날짜를 바꿔 일별 결과를 봅니다.",
            "오늘 제출률(등록 차량 대비 제출), 지사별 제출 현황, 차량별 제출 시각(MM-DD HH:mm:ss)·안전 문구 체크 수·확인완료·특이사항 메모를 확인합니다.",
            "소팀 카드 헤더를 누르면 접기/펼치기되며, 오른쪽 상태 배지(전원 제출 / 미제출 N대 / 진행중)와 차량별 회차 칩(MM-DD HH:mm)이 실제 발송 회차 기준으로 표시됩니다.",
            "미제출 차량은 빨간색으로 표시되며 [전화] 아이콘(다이얼)으로 바로 전화할 수 있습니다.",
        ),
    )
    GuideCard(
        "2", "지사 · 소팀장 관리",
        listOf(
            "[지사·소팀장] 탭에서 지사/소팀장 정보를 등록·수정하고 APK 배포 링크를 관리합니다.",
            "소팀장 가입 신청의 [승인]은 마스터만 할 수 있습니다(본부는 승인 상태 변경 불가).",
        ),
    )
    GuideCard(
        "3", "공통 체크리스트 기준 점검",
        listOf(
            "[체크리스트] 탭에서 모든 차량에 공통으로 쓰는 기본 점검 항목을 추가·수정·비활성화합니다.",
            "예: 음주·숙취 없음 확인 / 차량 외관·타이어·등화·브레이크 점검 / 블랙박스·안전장비 / 지연출발 금지·안전운행 확인.",
        ),
    )
    GuideCard(
        "4", "본부 관리자 현황",
        listOf(
            "[본부 관리자] 탭에서 현재 본부 관리자(최대 3명)와 승인 상태를 확인합니다.",
            "본부 관리자 사전 등록·초대·승인·삭제는 마스터만 할 수 있습니다.",
        ),
    )
}

@Composable
private fun BranchGuide() {
    Text(
        "지사팀장(소팀장)은 소속 차량을 등록하고 매일 다른 알림 시각·안전 문구를 설정합니다.",
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
    )
    GuideCard(
        "1", "소속 차량 등록 (사전 등록)",
        listOf(
            "[차량 관리] 탭 → [＋ 차량]: 호출부호(예: 592호) + 담당지역(예: 무주) + 대상자 핸드폰번호(+선택 PIN 4자리).",
            "등록한 [호출부호 + 핸드폰번호]와 정확히 일치하는 사람만 가입할 수 있습니다(임의 가입 차단).",
            "목록에서 차량마다 가입 상태('가입 완료 · 앱 연결됨' / '가입 완료 · 웹앱 사용' / '미가입 · 설치 대기')와 로그인 상태 배지(초록 '● 로그인됨' / 빨강 '● 미로그인' · 새로고침 없이 실시간)를 확인합니다.",
            "[로그인 기록]을 누르면 그 차량의 최근 로그인·로그아웃 기록(일시 · 웹앱/안드로이드 앱)을 볼 수 있습니다.",
            "1차량 = 1기기 잠금: 차량은 처음 로그인한 기기 1대에만 연결됩니다(다른 기기 로그인은 차단). 차량 카드 배지 '기기 고정됨' / '기기 미연결'로 확인하고, 폰을 바꿨을 때는 [기기 초기화]를 누른 뒤 새 기기에서 다시 로그인합니다.",
        ),
    )
    GuideCard(
        "2", "가입 링크 보내기",
        listOf(
            "차량 카드의 [가입 링크 보내기]를 누르면 보낼 문구가 자동으로 만들어집니다.",
            "[문자(SMS)로 보내기] 또는 [카카오톡/공유로 보내기]를 선택하세요. 문구에는 앱 이름, 호출부호(592호 [무주]), APK 다운로드 링크, 자동 입력 딥링크(honambpsafety://join?...)가 들어갑니다.",
            "대원이 링크를 눌러 앱을 열면 호출부호·번호가 자동으로 채워지고 [가입/입장]만 누르면 가입 완료됩니다.",
        ),
    )
    GuideCard(
        "3", "매일 다른 알림 시간대 설정",
        listOf(
            "[안전 점검스케줄] 탭: 맨 위 [① 발송 대상 차량 선택]에서 알림을 받을 차량을 직접 체크합니다(기본 0대 미선택 · 1대 이상 필수 · [전체 선택]/[전체 해제] 버튼). 이어서 날짜와 발송 시각을 정하고 안전 문구(최대 7개 · 계절·주야 자동 문구 변주)를 넣은 뒤 [스케줄 시작]을 누르면 체크한 차량에게만 발송됩니다. 아래 보조 기능에서 시작~종료 범위(예: 04:00~06:00)를 정해 [7일치 랜덤 시각 생성]도 할 수 있습니다(체크한 대상 차량에만 적용).",
            "[요청 리스트] 탭: 등록한 예약을 예정 / 발송 완료 / 놓침으로 나눠 보여줍니다. 발송 전 예약은 [취소], 발송 완료·놓침 알림은 [삭제]로 지울 수 있습니다. 스케줄을 새로 등록하면 성공 안내와 함께 [요청 리스트] 탭으로 이동합니다.",
            "전날과 같은 시각이면 경고가 뜨고 저장 버튼이 꺼집니다. 랜덤 생성도 전날과 겹치지 않게 뽑습니다.",
            "오늘 날짜는 이미 지난 시각으로 설정할 수 없고, 이미 발송 완료된 날짜는 변경할 수 없습니다.",
        ),
    )
    GuideCard(
        "4", "안전 문구 최대 7개 작성",
        listOf(
            "알림 설정 화면에서 [+ 문구 추가]로 최대 7개까지 안전 문구를 넣을 수 있습니다(길게 써도 됨 · 최대 500자 · 줄바꿈 가능).",
            "[🔄 계절·주야 자동 문구 채우기]를 누를 때마다 계절(봄·여름·가을·겨울)×주간·야간 8종의 변주 5세트(총 40세트)가 차례로 바뀝니다 — 교차로·차량·사다리·현장·계절 안전과 야간 심야 지연출발 안내를 담았고 마지막 당부 문구도 세트마다 다릅니다.",
            "대원은 알림을 받으면 안전 문구를 하나씩 모두 체크하고, 체크리스트 항목도 체크한 뒤, '확인완료'를 정확히 입력해야 제출됩니다.",
            "문구는 매일 알림 설정에서 자유롭게 바꿀 수 있습니다.",
        ),
    )
    GuideCard(
        "5", "당일 제출 결과 확인 · 미확인 차량 전화",
        listOf(
            "[오늘 현황] 탭: 가입 완료 차량 우선으로 표시되며, 차량 카드는 ① 헤더 ② 안전메시지 체크 ③ 정기점검 3종 ④ 안전뉴스 ⑤ 마지막 제출 구역으로 나뉩니다.",
            "'안전메시지 체크: X / N회 완료'와 회차별 칩(MM-DD HH:mm)은 실시간으로 갱신되고, 제출 시각은 초까지(MM-DD HH:mm:ss) 표시됩니다. 발송 알림을 [삭제]하면 새로고침 없이 바로 줄어듭니다.",
            "미제출 회차가 있으면 상태 배지가 '미제출 N회'로 표시되며, [전화] 아이콘을 누르면 전화 다이얼 화면이 바로 열립니다.",
            "오늘의 알림 카드에서 발송 완료/예정/놓침 상태를 확인할 수 있습니다.",
        ),
    )
    GuideCard(
        "6", "기본 점검 항목 관리",
        listOf(
            "[안전 점검스케줄] 탭 맨 아래의 [점검 항목 관리 펼치기]를 누르면 공통 체크 항목을 추가·수정·비활성화(숨김)할 수 있습니다.",
            "모든 지사·차량에 공통 적용되므로 문구는 간결하게 유지하세요. 날짜·시각·안전 문구 알림 예약은 [안전 점검스케줄] 탭에서 설정합니다.",
        ),
    )
}

@Composable
private fun VehicleGuide() {
    Text(
        "대원(차량)은 알림을 받으면 오늘의 안전 문구와 체크리스트를 확인하고 제출합니다.",
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
    )
    GuideCard(
        "1", "가입",
        listOf(
            "지사팀장이 보낸 가입 링크를 누르거나 [차량 가입/입장] 탭에서 호출부호(예: 592호) + 핸드폰번호를 입력합니다.",
            "지사팀장이 등록한 정보와 일치할 때만 가입됩니다.",
        ),
    )
    GuideCard(
        "2", "매일 제출",
        listOf(
            "정해진 시간에 알림이 울리면 알림을 탭 → 오늘의 안전 메시지 화면이 바로 열립니다.",
            "안전 문구를 하나씩 모두 체크 → 체크리스트 항목 체크 → 특이사항 메모(선택) → 입력칸에 정확히 '확인완료' 입력 → [제출하기].",
            "제출 후에는 오늘의 제출 완료 화면과 최근 제출 기록을 볼 수 있습니다.",
        ),
    )
}

@Composable
private fun FaqList() {
    val items = listOf(
        "알림이 안 울릴 때" to listOf(
            "① 휴대폰 설정 > 애플리케이션 > 호남안전ON > 알림이 허용되어 있는지 확인하세요(첫 실행 때 '허용' 선택).",
            "② 같은 화면 > 배터리 > '제한 없음'(배터리 최적화 예외)으로 바꿔 주세요. 절전 모드에서 알림이 늦거나 막힐 수 있습니다.",
            "③ 앱을 한 번 열어 로그인 상태인지, 오늘 알림 시각이 설정되어 있는지 확인하세요.",
            "④ 문자(SMS)가 우선이고, 앱은 푸시가 늦거나 누락됐을 때를 대비해 로컬 백업 알람을 함께 울립니다.",
        ),
        "번호를 바꾸거나 폰을 교체했을 때" to listOf(
            "차량: 지사팀장이 [차량 관리] > 수정에서 새 번호로 저장 → 기존 가입과 기기 고정이 자동 해제되므로 새 번호로 [가입 링크 보내기]를 다시 보냅니다.",
            "차량 폰 교체(번호 그대로): 지사팀장이 [차량 관리] > [기기 초기화] → 다음 로그인하는 기기 1대로 다시 고정됩니다.",
            "소팀장: 마스터가 [지사·소팀장] > 수정에서 번호를 바꾸면 다시 승인 대기(PENDING)로 돌아가고, 새 번호로 초대 후 승인하면 됩니다.",
            "본부: 마스터가 [본부 관리자]에서 수정·재초대합니다. 폰을 바꾸면 새 폰에서 다시 로그인하면 됩니다.",
        ),
        "'확인완료' 오타로 제출 버튼이 안 눌릴 때" to listOf(
            "입력칸에 정확히 '확인완료' 네 글자를 입력하세요(앞뒤·중간 공백은 자동으로 무시됩니다).",
            "'정확히 '확인완료'를 입력해 주세요' 안내가 보이면 다시 입력하세요. 비슷한 글자(확인 완료, 확인완로 등)는 안 됩니다.",
            "제출 버튼이 꺼져 있으면 버튼 아래 빨간 글씨로 '체크리스트 N개 남음 · 안전 메시지 확인 체크 · 확인완료 입력' 중 무엇이 남았는지 표시됩니다.",
        ),
        "승인 대기 화면에서 넘어가지 않을 때" to listOf(
            "마스터가 앱 [승인 대기 요청]에서 [승인]을 눌러야 권한이 켜집니다.",
            "승인되면 대기 화면이 실시간으로 자동 전환됩니다. 잠시 후에도 안 바뀌면 [다시 확인]을 눌러 보세요.",
            "신청 번호가 마스터가 등록한 번호와 다르면 승인할 수 없으니 마스터에게 번호를 확인해 주세요.",
        ),
        "푸시가 조금 늦게 올 때" to listOf(
            "무료 GitHub Actions 스케줄러는 5분 간격으로 돌기 때문에 최대 몇 분 늦을 수 있습니다.",
            "차량 앱은 로컬 백업 알람을 함께 예약하므로, 앱을 한 번 열어 둔 폰에서는 정해진 시각에 알림이 울립니다.",
            "알림이 도착한 뒤 3시간이 지난 뒤에 스케줄러가 돌면 '놓침'으로 기록되고 다시 보내지 않습니다.",
        ),
    )
    items.forEach { (question, answers) ->
        Spacer(Modifier.height(8.dp))
        SectionCard {
            Text("Q. $question", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(4.dp))
            answers.forEach { a ->
                Text(a, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp))
            }
        }
    }
}
