# 호남안전ON (HonamBPSafetyCheck)

ADT캡스 호남BP팀용 **안드로이드 APK 설치형 앱** 프로젝트입니다.
Kotlin + Jetpack Compose + Material 3 + Firebase Cloud Messaging(푸시) + Cloud Firestore 로 만들었고,
**결제·자동결제 없이 100% 무료 범위(Firebase Spark 무료 플랜, GitHub Actions 무료 빌드/Cron)** 로만 동작하도록 설계했습니다.

> 앱 표시 이름: **호남안전ON** · 패키지명: `com.namwon.safetycheck` · 최소 Android 8.0(API 26) · 현재 **v1.2.34 (versionCode 47)**
>
> 📱 **설치·접속 페이지(무료 Firebase Hosting)**: <https://honam-safety-on.web.app/>
> 🍎 **아이폰·모바일키퍼 업무폰(차량) 웹앱(PWA)**: <https://honam-safety-on.web.app/app/> (`docs/app/`)
> 🤖 **APK 직다운**: <https://honam-safety-on.web.app/honam-safety-on.apk>
> — 웹앱은 안드로이드 앱과 **같은 Firestore 컬렉션·보안 규칙·해시 규칙(SHA-256)** 을 사용합니다. 아이폰/업무폰 웹푸시는 홈 화면 추가+기기 알림 허용이 필요하며 안드로이드 FCM 푸시와 완전히 같지는 않습니다(실시간 체크리스트 제출·관리 지원).

> 🔐 보안 구조·자동 차단·마스터 잠금 모드·감사 로그·인앱 업데이트는 **[SECURITY.md](SECURITY.md)** 를 참고하세요.

---

## 한눈에 보기

| 역할 | 하는 일 |
|---|---|
| **마스터 (MASTER)** — 개발자 1명 | 본부 관리자(최대 3명)·소팀장을 **이름+핸드폰번호**로 사전 등록 → 초대 링크 발송 → 가입 신청 확인 후 **승인/거절** → 전체 현황·발송 로그·화면 미리보기 |
| **본부 관리자 (HQ)** — 최대 3명 | 전체 지사(소팀) 일별 제출 현황·통계, 엑셀(CSV) 다운로드, 공통 체크리스트 기준 점검 |
| **지사팀장 (소팀장, BRANCH_MANAGER)** | 소속 차량 등록(`592호 [무주]` + 핸드폰번호) → 가입 링크 문자 발송 → **매일 다른 알림 시각** + **안전 문구(최대 7개)** 설정 → 당일 제출 현황 확인·미확인 차량 전화 연결 |
| **대상 차량 (VEHICLE)** | 가입(소팀명+호출부호+핸드폰번호 대조) → 정해진 시각에 **알림** → 그날의 **안전 문구 각각 체크** → 체크리스트 → **날씨·사진** → **BP근무자 이름** → 정확히 **`확인완료`** 입력 → 제출 |

### 핵심 기능
- **v1.2.34 · 🔴 홈 화면 아이콘 미확인 알림 배지 (웹앱 PWA Badging API + Android 알림 배지/도트 1:1 동시 반영 · 추가 서버비·Firestore 읽기 0원)**: ① 웹앱 `docs/app/js/badge.js` + `sw.js` — 푸시 수신 시 Cache Storage 로컬 카운트 +1 → `self.registration.setAppBadge(count)` (payload `badgeCount` 우선 · 미지원 브라우저는 조용히 no-op · 콘솔 에러 0) · 알림 클릭(`notificationclick`) 시 카운트 유지 후 앱에서 미확인 목록·오늘안전다짐 상태를 읽으면 정확한 개수로 재동기화(`syncAppBadge`, 0이면 `clearAppBadge`) · `visibilitychange`/`pageshow`/`focus` 복귀 시 재동기화 · 로그아웃 시 즉시 해제 · 배지 저장소는 서비스워커 캐시 교체에서 보존. ② 차량(BP) 배지 = 미확인 긴급 메시지 + 최근 24시간 발송된 미제출 회차 + (현재 교대 오늘안전다짐 미제출 시 +1) · 관리자(소팀장·본부·마스터) = 이미 불러온 오늘 데이터 기준 미제출 회차 + 현재 교대 다짐 미작성 + 중대재해 새 알림(localStorage `lastSeen` 이후, 이미 불러온 피드만) — **추가 Firestore 쿼리 0**. ③ Android `BadgeRules.kt`·`BadgeHelper.kt` — 알림 채널 `.setShowBadge(true)` · 알림 발행 시 `NotificationCompat.Builder.setNumber(+1 카운트)` · 긴급 메시지 확인·오늘안전다짐 제출·로그아웃 시 `cancelAll()` + 카운트 0(런처 도트/숫자 자동 해제) · 앱 복귀(`onResume`) 시 활성 알림 기준 재동기화. ④ 버전: 웹앱 `APP_VERSION="1.2.34"` · `sw.js` 캐시 `honam-safety-on-pwa-v1234-1` · Android `versionCode=47` · `versionName="1.2.34"`. 단위 테스트 `tools/test_v1234_badge.mjs` **76/76 PASS** · Kotlin `tools/test_v1234_badge.kt` PASS · 회귀 `test_v1232_pledge.mjs` 72/72 · `test_v1231_hotfix.mjs` 47/47. (※ 실기기 iOS/Android 런처 배지 렌더링은 기기·런처 정책에 따라 숫자 또는 점으로 달라 미검증) (2027-01-02)
- **v1.2.33 · 📱 Android 네이티브(Compose) 오늘안전다짐 구현**: 웹앱 v1.2.32와 100% 동일 동작을 Android 앱에도 구현했습니다 — ① 교대 판정·검증 공용 규칙 `SafetyPledgeRules.kt`(KST 고정: 주간 `07:00~18:59`·정시 `07:00~10:00` / 야간 `19:00~익일 06:59`·`00:00~06:59`는 전날 야간 · 정시 `19:00~21:00` · 시간 경과 시 `지각 제출` · 결정적 문서 ID `{branchId}_{vehicleId}_{shiftDate}_{shift}` · 이름 2자 이상 · 다짐 공백 제외 12자 이상 · 보기용 예시 5개) · ② 차량(BP): 권한 게이트 통과 후 현재 교대 회차 문서가 없으면 **닫기·뒤로가기(`BackHandler`)·하단 내비 불가 전체화면 필수 팝업**(30초마다 교대 경계·정시 마감 체크 · 예시 5개는 보기 전용 · 제출 성공 즉시 모달 해제 → 홈 이동 · 같은 회차 재접속 시 미노출 · 저장 필드 `appVersion="1.2.33"`) · ③ 관리자(소팀장·본부·마스터): 하단 내비 5탭 유지 · `현황` 안 세부 탭 **`오늘안전다짐`**(소팀장 `오늘 현황 · 오늘안전다짐 · 차량 관리` / 본부·마스터 `전체 현황 · 오늘안전다짐` · 좌우 스와이프 포함) · 날짜 선택기·소팀 필터·정시/지각/미작성 요약·주간/야간 차량 목록(정상=녹색·지각=주황·미작성=회색·근무자명·HH:MM·다짐 문구)·**일별/월별 CSV**(UTF-8 BOM · `날짜, 교대, 지사, 차량, 상태, 근무자명, 작성시각, 다짐문구` · 미작성 포함) · `오늘 현황`/`전체 현황` 상단 간략 안내 박스 + `[내역 보기 →]` · 접힘 차량 카드 `주간 ✓/주간 지각/주간 미작성 · 야간 …` 칩 · ④ 버전 동기화: 웹앱 `APP_VERSION="1.2.33"` · `sw.js` 캐시 `honam-safety-on-pwa-v1233-1` · Android `versionCode=46` · `versionName="1.2.33"`. Kotlin 단위 테스트 `tools/test_v1233_pledge.kt` 76/76 PASS · 웹 회귀 `test_v1232_pledge.mjs` 72/72 PASS · `test_v1231_hotfix.mjs` 47/47 PASS. (2027-01-02)
- **v1.2.32 · 📋 오늘안전다짐 (교대별 안전운전 다짐 · 지각 제출 · 관리자 현황 탭·CSV)**: 차량(BP)은 교대 회차마다 1회 **오늘 근무자 이름(1명, 앞뒤 공백 제거 후 2자 이상)** + **안전운전 다짐 문구(무조건 직접 타이핑 · 공백 제외 12자 이상 · 선택 칩/자동 채우기 없음)** 를 제출합니다 — 주간 `07:00~18:59`(정시 `07:00~10:00`, 이후 `지각 제출`), 야간 `19:00~익일 06:59`(`00:00~06:59`는 전날 야간 회차 · 정시 `19:00~21:00`, 이후 `지각 제출`). 현재 교대 회차 문서(`{branchId}_{vehicleId}_{shiftDate}_{shift}` · 결정적 ID · 차량 진입 시 `getDoc` 1 read)가 없으면 **권한 게이트 통과 후 전체화면 필수 팝업**(닫기·탭 이동·뒤로가기 차단, 예시 5개는 보기 전용)이 뜨고, 제출 즉시 Firestore(`safety_pledges`) 저장 → 팝업 해제 → 홈 이동(같은 회차 재접속 시 미노출). 관리자(소팀장·본부·마스터)는 기존 하단 내비 5탭을 유지한 채 **`현황` 탭 안 세부 탭 `오늘안전다짐`**(날짜 선택기·소팀 필터·정시/지각/미작성 요약·주간/야간 차량별 정상(녹색)/지각(주황)/미작성(회색) 배지 + 근무자·작성 시각·다짐 문구 · **일별/월별 CSV**(UTF-8 BOM · `날짜, 교대, 지사, 차량, 상태, 근무자명, 작성시각, 다짐문구` · 미작성 포함))을 쓰고, `오늘 현황`(본부·마스터는 `전체 현황`) 첫 화면 상단에 간략 안내 박스 + `[내역 보기 →]`, 접힘 차량 카드에 `주간 ✓ / 주간 지각 / 주간 미작성`·`야간 ...` 칩을 표시합니다. `firestore.rules` 에 `safety_pledges` 추가(차량 본인 지사·차량 문서 읽기/생성만 · 수정/삭제/타 차량 차단 · 소팀장 자기 지사 읽기 · 본부·마스터 전체 읽기). 웹앱 `APP_VERSION="1.2.32"` / `sw.js` 캐시 `honam-safety-on-pwa-v1232-1` · Android `versionCode=45` · `versionName="1.2.32"` (2027-01-02)
- **v1.2.31 핫픽스 (웹앱만 · 2027-01-02)**: `vehicles.fcmToken` 이 `null`/없는 차량이 한 대라도 있으면 소팀장·본부·마스터 `오늘 현황` 진입 시 `safeStr(null).trim()` TypeError 로 차량 카드가 0개 뜨던 버그를 수정했습니다(`docs/app/js/core.js` 의 `hasVehicleWebPush`·`hasVehiclePushChannel`·`hasGpsNoticeChannel`·`requestGpsNotice` 호출부를 `String(safeStr(d.fcmToken) || "").trim()` 으로 방어). `APP_VERSION="1.2.31"`·APK 변경 없음, `sw.js` 캐시만 `honam-safety-on-pwa-v1231-1-hotfix1` 로 올림 · 회귀 테스트 `tools/test_v1231_hotfix.mjs`.
- **v1.2.31 · 🔄 수동 업데이트 알림 버튼 · 🔔 재로그인/📍 GPS 웹 푸시 보완 · 📂 오늘의 알림 접힘 아코디언 · ↔️ 세부 탭 좌우 스와이프**: 관리자(소팀장·본부·마스터)가 구버전 차량에 **`[🔄 업데이트 알림 보내기]`** 를 직접 눌러 즉시(다음 스케줄러 실행 1분 이내) 1회 발송할 수 있습니다 — 소팀장은 자기 지사 차량 카드 개별 버튼 + 상단 `[🔄 구버전 전체 업데이트 알림 (N대)]`, 본부·마스터는 소팀 필터/전체 범위의 `[🔄 (소팀) 구버전 전체 업데이트 알림 (N대)]` + 개별 카드 버튼입니다. 요청 시 `vehicles/{id}` 에 `manualUpdateNoticePending=true · manualUpdateNoticeRequestedAtMs · manualUpdateNoticeRequestedBy` 를 기록하고(최신 버전 차량은 버튼 비활성·일괄 자동 제외), `dispatch_pushes.py` 가 매 실행(5분 경계 무관) 대기열을 1회 조회(대기 없으면 1 read)해 최신 `app_release.latestVersionName` 기준 **`새 버전(vX.X.X) 업데이트 요청`** 을 FCM + 웹 푸시로 즉시 1회 발송한 뒤 `manualUpdateNoticePending=false` 로 해제합니다(자동 1시간 간격 최대 5회 안내는 유지 · 수동 발송 시 `updateNoticeLastSentAt` 만 갱신해 중복 방지, 실패 시 최대 3회 재시도). `[🔔 재로그인 알림]`·`[📍 GPS 켜기 알림]` 버튼/대기열이 `fcmToken` 유무가 아니라 **FCM 토큰 또는 활성 웹 푸시 구독** 기준으로 동작하도록 보완했습니다 — 웹앱 차량이 구독 성공/해제·앱 실행 시 `vehicles/{id}.webPushActive` 요약 플래그를 기록(추가 읽기 0)하고, 기존 웹 푸시 차량은 알림 권한 `granted`(fcmToken 없음)로 안전하게 간주하며, 구독 없는 차량은 스케줄러가 건너뛰고 결과를 기록합니다. `오늘 현황`의 **`오늘의 알림` 카드를 기본 접힘 아코디언**으로 바꿔 접힘 상태에선 `오늘의 알림 · N건` 헤더 + 회차별 1줄 요약(`01:00 · 🌙 야간 · 대상 선택 2대 · 발송 완료 01:00`)만 보여 주고, 카드/회차 줄을 누르면 기존처럼 발송 대상·안전 문구 N개 전체·미제출 재알림이 펼쳐지며 다시 누르면 접힙니다(소팀장 오늘 현황 · 본부/마스터 소팀 카드 공용 · 웹 `buildTodayNoticeAccordion` / Android `TodayNoticeAccordion`). 세부 탭이 2개 이상인 모든 그룹에서 **좌우 스와이프로 이전/다음 세부 탭 전환** — 가로 이동 ≥ 60px 이고 `|dx| > |dy| × 1.5` 일 때만 동작하며 `input·textarea·select·table·.table-wrap·가로 스크롤 요소(scrollWidth>clientWidth)·모달·탭줄` 내부 터치와 첫/마지막 탭 경계는 무시합니다(웹 `nav.js attachSubTabSwipe` 를 manager·admin·vehicle 공통 적용 / Android `Components.kt SubTabSwipeBox` 를 소팀장·본부·마스터·차량 화면 공통 적용). `firestore.rules` 는 관리자 수동 업데이트 요청 필드 타입·길이 검증(소팀장 본인 branchId · 본부/마스터 전체 · 차량 계정은 쓰기 금지, 발송 결과 필드는 Admin SDK 전용)과 차량 본인의 `webPushActive` 기록만 추가했습니다. 웹앱 `APP_VERSION="1.2.31"` / `sw.js` 캐시 `honam-safety-on-pwa-v1231-1` · Android `versionCode=44` · `versionName="1.2.31"` (2027-01-02)
- **v1.2.30 · 🚏 대원(차량) 화면 하단 내비 5탭 + safe-area · ⚡ 푸시 스케줄러 Firestore 읽기 최적화(무료 한도 보호)**: 대원(차량) 화면도 관리자와 같은 **하단 고정 내비 5탭(홈 · 안전체크 · 뉴스 · 정기점검 · 제출기록)** + **상단 세부 탭** 구조로 바꿨습니다 — `뉴스` 안에 **안전뉴스 · 중대재해**, `정기점검` 안에 **블랙박스 점검 · 사다리 점검 · 차량용 소화기 점검**을 세부 탭으로 묶어 기존 기능을 모두 그대로 쓰고 가로 스크롤 탭 바를 없앴습니다(같은 `nav.js` 의 `buildBottomNav`/`buildSubTabs`, Android `Components.kt` 의 `AppBottomNav`/`AppSubTabRow` 재사용 — 선택 시 블루 `#2563EB` + 연파랑 `#EFF6FF` pill, 그룹별 마지막 세부 탭 기억). 폰 하단 시스템 내비바 겹침은 웹 `.bottom-nav` `padding-bottom: max(8px, env(safe-area-inset-bottom))` + 본문 `.page-with-bottomnav` `calc(84px + env(safe-area-inset-bottom) + 16px)`, Android 하단 바 `navigationBarsPadding()` 으로 막았습니다. 기존 차량 화면의 **필수 권한 게이트 · 정기점검 미제출 팝업 · 긴급 메시지 자동 팝업 · 업데이트 배너/딥링크(`?go=check` · `?push=1` · `?go=disaster`) · 회차별 안전체크**는 그대로 유지됩니다. 또한 2027-01-02 08:08 KST Firestore 무료(Spark) 읽기 50,000/day 소진(HTTP 429) 재발 방지를 위해 `scheduler/dispatch_pushes.py` 의 읽기를 크게 줄였습니다 — 재알림은 `daily_schedules` `status=sent` 전체를 매분 다시 읽지 않고 **`repeatDueMs <= now_ms`** 인 스케줄만 조회(1차 발송 때 기록 · 보낼 때마다 다음 시각 갱신 · 끝나면 해제), 구버전 업데이트 안내는 **5분 경계에서만** 확인하고 후보 차량이 없으면 웹 구독을 조회하지 않으며(후보 차량만 `active`·`vehicleId==` 조회), 안전뉴스·중대재해 문서 확인은 **30분 경계(매시 00·01·30·31분)** 에서만, 회차 제출 확인은 차량별 `get` 대신 `(branchId, date)` 쿼리 1번, 지사 웹 구독은 `branchId==` 필터로만 조회합니다. 실행 로그 마지막 줄에 **`📊 Firestore reads: estimated_reads=N (섹션별)`** 를 남겨 하루 총 reads 를 계산할 수 있습니다. 웹앱 `APP_VERSION="1.2.30"` / `sw.js` 캐시 `honam-safety-on-pwa-v1230-1` · Android `versionCode=43` · `versionName="1.2.30"` (2027-01-02)
- **v1.2.29 · 📋 요청 리스트 제출·미제출 표시 · 🌦 체크리스트 날씨 선택 필수 · 📅 오늘 현황 날짜 선택기 연동**: 소팀장 [요청 리스트]의 접힌 카드 헤더에 **제출 현황 요약 배지**(`제출 1/2`·전원 완료 `제출 2/2`·전원 미제출 `미제출 2`·발송 전 `발송 전`)를 대상 배지 옆에 추가하고, 펼친 카드 본문에 **대상 차량(대원)별 1줄 현황**(`✅ 991호 [검증1] · 제출` + `MM-DD HH:MM` — 누르면 기존 회차 제출 상세 팝업 / `⏳ 992호 · 미제출` / `⏰ 발송 전` / `⚠ 발송 놓침`)을 표시합니다. 제출은 기존 규칙 그대로 `submission.scheduleId === schedule.id` 엄격 매칭만 인정하며, 그 날짜의 `submissions` 를 실시간 구독해 대원이 제출·삭제하면 새로고침 없이 즉시 바뀝니다(웹 `manager.js` · Android `BranchManagerScreen.kt`). 차량(대원) 체크리스트의 **날씨 선택을 필수**로 바꿔 초기값은 미선택이고 라벨이 `③ 오늘의 날씨·환경 (날씨 * · 필수)` 이며, 날씨를 고르지 않고 `[제출]` 을 누르면 제출을 막고 **`날씨를 선택해 주세요.`** 문구를 띄우며 날씨 선택 영역으로 스크롤·포커스합니다(웹 `vehicle.js` · Android `VehicleChecklistScreen.kt`). 또한 오늘 현황의 날짜 선택기(`◀ 이전날 · 날짜 · 다음날 ▶`, 월별 엑셀 모드에서는 `◀ 이전 달 · 다음 달 ▶`)를 고른 날짜 하나로 통합해 **상단 제출 현황 제목·숫자·진행률 막대바**(오늘 `오늘 제출 현황 N/M`, 다른 날짜 `1월 1일 (금) 제출 현황 N/M · 발송 알림 없음 K대`)·알림 카드·차량 카드·**일별/월별 엑셀(CSV)** 이 모두 그 날짜 기준으로 함께 바뀝니다. CSV 는 그 날의 회차별로 한 줄씩(예정 발송 시각·제출 상태·제출시각·근무자·날씨·메모) 내려받고, 월별은 선택한 날짜가 속한 연·월 전체를 집계합니다(`loadCsvDayData` 가 그날 전체 회차 `scheduleLists` 를 함께 읽음). 웹앱 `APP_VERSION="1.2.29"` / `sw.js` 캐시 `honam-safety-on-pwa-v1229-2` · Android `versionCode=42` · `versionName="1.2.29"` (2027-01-02)
- **v1.2.28 · 웹 푸시(web_push_subscriptions) 전면 연결 · 새 버전 자동 업데이트 안내 강화 · Android 코루틴 취소 오류 배너 제거**: 스케줄러 `scheduler/dispatch_pushes.py` 가 **긴급 안전 메시지 · 구버전 차량 업데이트 안내 · 재로그인 안내 · GPS 켜기 알림**을 FCM(Android `fcmToken`)뿐 아니라 **웹 푸시 구독(`web_push_subscriptions`, role=`vehicle` 활성 구독)** 으로도 발송합니다(신규 `fetch_vehicle_web_push_subscriptions`·`send_vehicle_channels`, 기존 `send_web_pushes`·만료 구독 비활성화 재사용). 그래서 안드로이드 앱 토큰이 없는 **웹앱(PWA) 차량**도 긴급 메시지 3분 간격 반복·버전당 최대 5회(1시간 간격) 업데이트 안내·재로그인/GPS 알림을 정상 수신하고, 발송 성공 시 긴급 `sendCount` 가 0/10 → 1/10 로 올라갑니다. 발송 로그(`push_logs`)에는 `webSentCount`·`webFailedCount`·`webTargetCount` 를 함께 기록합니다. 웹앱 `docs/app/js/app.js` 는 새 서비스워커가 대기하면 **팝업 제목에 새 버전(`vX.X.X`)** 을 표시하고, 팝업에서 `[나중에]` 를 눌러도 상단에 **`🔄 새 버전(vX.X.X) 업데이트가 준비되었습니다. [지금 적용]`** 배너를 남겨 원터치로 새로고침(적용)할 수 있습니다(`index.html` `#updateBannerHost`, `styles.css` `.update-banner`, 앱 버전은 새 껍데기의 `js/config.js` 를 캐시 없이 읽어 확인). Android 는 `Components.kt` 에 **`runCatchingCancellable`**(코루틴 정상 취소 `CancellationException` 은 다시 던짐)을 두고 `UrgentScreens.kt` [즉시발송처리 결과] 탭을 포함한 관련 화면의 `LaunchedEffect` 구독·조회에 적용해, 탭 전환 시 빨간 **`The coroutine scope left the composition`** 오류 배너가 뜨지 않게 했습니다. 웹앱 `APP_VERSION="1.2.28"` / `sw.js` 캐시 `honam-safety-on-pwa-v1228-1` · Android `versionCode=41` · `versionName="1.2.28"` (2027-01-02)
 + 상단 세부 탭 · safe-area 겹침 방지 · 안전 점검스케줄 통일 · 보안 기록 호출부호 표시**: 소팀장·본부·마스터 화면 공통으로 **하단 고정 내비 5탭(현황 · 알림 · 점검 · 뉴스 · 관리)** + **상단 세부 탭** 구조로 재편했습니다(가로 스크롤 0 · 선택 시 블루 `#2563EB` + 연파랑 `#EFF6FF` pill). `현황`=오늘 현황/차량 관리(HQ·마스터 전체 현황), `알림`=안전 점검스케줄·요청 리스트·🚨 긴급 발송·즉시발송처리 결과(+마스터 발송 로그), `점검`=블랙박스·사다리·소화기, `뉴스`=안전뉴스·중대재해, `관리`=보안 잠금(소팀장)/지사·소팀장·본부 관리자·보안 잠금(HQ)/지사·소팀장·본부 관리자·배포 관리·보안 관리·미리보기(마스터)로 기존 탭을 빠짐없이 담았습니다. 본부·마스터에 중복으로 쪼개져 있던 **`안전 알림` 탭을 제거**하고 소팀장 화면과 같은 **`안전 점검스케줄` 탭 하나**로 통일(소팀별 그룹 체크 2열 + 날짜 + 시각 + 문구 + `[스케줄 시작]` + 하단 `점검 항목 관리` 접기/펼치기)했습니다. 폰 기종별 시스템 내비바 겹침은 Android Compose 하단 바 `navigationBarsPadding()` · 웹 `viewport-fit=cover` + `padding-bottom: max(8px, env(safe-area-inset-bottom))` + 본문 `calc(84px + env(safe-area-inset-bottom) + 16px)` 패딩으로 막았습니다(차량 화면도 `.page` 하단 safe-area 적용). `보안 잠금`·마스터 `보안 관리`의 차단/감사 로그에 로그인 시도 호출부호·지사(소팀)를 저장(`callsign`·`branchId`, Firestore 규칙 허용)하고, 기존 기록은 `vehicles.linkedUid` 보조 매칭으로 **`남원BP소팀 · 595호 [남원]`** 처럼 표시합니다(없으면 `차량 (번호 미확인)`). 차량 가입/입장 권한 오류 시 이전 바인딩 정리를 **1회 재시도**하고 `(오류 위치: list/binding/update · permission-denied)` 를 메시지에 작게 표시합니다. 웹앱 `APP_VERSION="1.2.27"` / `sw.js` 캐시 `honam-safety-on-pwa-v1227-1` · Android `versionCode=40` · `versionName="1.2.27"` (2027-01-01)
- **자동 로그인 체크박스**: 로그인 화면(관리자·차량·마스터 모두)의 `자동 로그인` 체크(기본 켜짐). 기기에는 체크값 Boolean 하나만 저장하고 비밀번호는 저장하지 않음 → 앱을 다시 열면 서버 `bindings/{uid}` 가 유효할 때만 로그인 화면을 건너뛰고 해당 대시보드로 바로 진입. 로그아웃하면 자동 로그인 해제·바인딩 삭제. 차단·잠금 모드·마스터 비밀번호 변경 시에는 서버 규칙이 세션을 거부
- **이전 오류 보고서 보기**: 예기치 못한 오류로 앱이 종료되면 스택 요약을 기기에 저장해 다음 실행 때 다이얼로그로 보여 줌(비밀번호·전화번호 미저장)
- **4단계 권한 + 마스터 최종 승인**: 마스터가 지정(이름+전화번호)한 사람만 초대→가입 신청 가능, 승인(`APPROVED`) 후에만 기능 활성화(규칙으로 서버측 강제)
- **매일 다른 알림 시간대**: 날짜별 직접 설정 또는 시작~종료 범위 내 랜덤 생성(7일치). 전날과 같은 시각은 경고 후 저장 불가
- **미확인 차량 5분 단위 자동 재알림**: 1차 알림 후 미제출 차량에게만 `[재알림 N차]` (기본 5분 간격·최대 6회, 제출 완료 차량 자동 제외)
- **안전 문구 최대 7개**: 날짜별 설정, 대원은 **문구 1~7개 각각 체크박스 + `확인완료` 직접 입력(공백 무시)** 해야 제출 버튼 활성화, 서버 규칙에서도 이중 확인 강제
- **v1.2.26 · 🗑️ 정기점검 3종(블랙박스·사다리·차량용 소화기) [삭제] + 실시간 동기화**: 관리자(소팀장·본부·마스터)의 `블랙박스 점검`·`사다리 점검`·`차량용 소화기 점검` 탭 **각 제출 카드 우측 하단과 상세 모달**에 빨간 **[삭제]** 버튼을 추가했습니다. 확인 팝업에 차량명·점검 종류·제출 일시와 `삭제하면 관리자 집계와 차량 앱의 제출 기록에서도 함께 삭제됩니다. 계속할까요?` 안내를 표시하고 [취소]/[삭제]를 고릅니다. **차량 앱(웹앱·Android)** 도 정기점검 탭의 본인 제출 카드와 `제출기록` 상세 모달에 **[삭제]** 버튼이 생겼고(본인 차량 기록만 · 확인 팝업 `이 점검 기록을 삭제할까요? 삭제하면 관리자 현황·집계에서도 함께 삭제됩니다.`), 삭제 즉시 **관리자 목록·상단 집계(대상/완료/불량/미제출)·`오늘 현황`/`현황` 정기점검 배지**와 **차량 홈 미제출 팝업·정기점검 탭·제출기록**이 실시간 구독(onSnapshot)으로 새로고침 없이 함께 바뀝니다. Firestore 규칙도 확장해 **차량은 본인 차량 문서만 · 소팀장은 본인 지사만 · 본부·마스터는 전체** 삭제 허용(다른 차량·다른 지사 차량 삭제 시도는 403)입니다. 사진은 문서 안 `photos`(base64) 필드라 문서와 함께 삭제됩니다.
- **v1.2.25 · ⚠️ 중대재해 알림 메뉴 + 공식 소스 자동 수집 + 새 건 1회 자동 푸시**: 차량·소팀장·본부·마스터 메뉴의 **[안전뉴스] 바로 옆**에 **`[중대재해]`** 탭을 추가했습니다. 카드에는 `발생일` · **사고 유형 배지**(추락/끼임/감전/질식/화재·폭발/기타 색상 구분) · `지역/업종` · **제목** · **1~2줄 요약** · **재발 방지 수칙 강조 박스** · **[공식 원문 보기 ↗]** 가 표시되고, 맨 위에 **최근 자동 갱신 시각**과 새로고침 버튼이 있습니다. `scheduler/update_major_disasters.py` 가 **Google News RSS**(최근 14일 산업현장 사고 보도 · 여러 언론사 중복은 같은 사고로 묶음)와 **고용노동부 보도자료**(특별감독·감독 결과 등 공식 발표 상세 요약)를 모아 Firestore **`system_config/major_disaster_alerts`**(최신 최대 15건: `id, title, date, region, industry, accidentType, summary, prevention, source, url, fetchedAt` + `latestAlertId, updatedAt, alertNotifiedIds, bootstrapDone`)에 저장합니다. 기존 5분 스케줄러(`dispatch_pushes.py`)가 **110분마다** 이 수집을 실행하고, **최초 적재분은 `alertNotifiedIds` 에 미리 채워 푸시하지 않으며**, 이후 **새 `id` 가 생겼을 때만 1회 자동 푸시**(제목 `⚠️ 중대재해 알림 · {사고유형}` · 본문 `{제목 요약} — 현장 안전 수칙을 꼭 확인해 주세요.` · 클릭 `…/app/?go=disaster`)를 활성 차량 중 알림 허용(`notificationPermission=granted`)+토큰 보유 차량 · 토큰 보유 관리자(소팀장·본부) · 활성 웹 푸시 구독자에게 보냅니다. 딥링크 `?go=disaster` / 푸시 클릭(`type=major_disaster`) 시 **`[중대재해]` 탭으로 바로 열립**니다. `firestore.rules`: `major_disaster_alerts` 는 로그인한 모든 차량·관리자 읽기만 허용(클라이언트 쓰기 차단 — GitHub Actions 서비스 계정만 기록). 웹앱 `APP_VERSION="1.2.25"` / `sw.js` 캐시 `honam-safety-on-pwa-v1225-1` · Android `versionCode=38` · `versionName="1.2.25"`
- **v1.2.24 · 긴급 발송 확인 방식 2종 선택(간편 확인/문구 입력)**: [🚨 긴급 발송] 폼 하단([🚨 즉시 발송] 버튼 바로 위)에 **확인 방식 2종 라디오**를 추가했습니다 — **간편 확인 (버튼만 눌러 확인)** = 차량 팝업에 입력창 없이 안내(`확인 후 아래 [확인 완료] 버튼을 눌러 주세요.`)와 바로 활성화된 **[확인 완료]** 버튼 → 누르면 `acked/ackedAt/ackText:"버튼 확인"` 저장 · 팝업 닫힘 · 반복 푸시 즉시 중단, **문구 입력 확인 ("확인했습니다 안전하게 근무하겠습니다" 입력)** = 기존과 동일하게 문구를 직접 입력(띄어쓰기 무관)해야 [확인 완료] 활성화(기본값). 선택값은 `urgent_messages/{msgId}.ackMode`(`button`|`text`, 필드 없는 기존 문서는 `text`로 간주)에 저장되고, 발송 화면에 `※ 로그아웃된 차량은 푸시 토큰이 남아 있으면 알림은 가지만, 로그인 후 팝업을 확인할 수 있습니다.` 안내 1줄을 추가했습니다. `즉시발송처리 결과` 카드에는 발송 방식 배지(`버튼 확인` / `문구 입력`)를 표시하고, `dispatch_pushes.py`는 `ackMode === "button"` 메시지의 푸시 본문 끝을 `확인 완료 버튼을 눌러 주세요`로, `text`(기본)는 `확인했습니다 안전하게 근무하겠습니다 입력 필요`로 보냅니다. 현황 차량 카드(소팀장·본부·마스터 공용) 접힘 요약에 알림이 허용된 차량은 `● 로그인됨`과 같은 초록 톤의 **`● 알림 켜짐`** 칩을 표시합니다(꺼짐은 기존 빨강 `⚠ 알림 꺼짐`, 권한 미보고 구버전은 표시 안 함 · GPS 칩 그대로). `firestore.rules`: `urgent_messages` 생성 시 `ackMode`를 `button`/`text`만 허용(없는 기존 클라이언트도 허용). 웹앱 `APP_VERSION="1.2.24"` / `sw.js` 캐시 `honam-safety-on-pwa-v1224-2` · Android `versionCode=37` · `versionName="1.2.24"`
- **v1.2.23 · 긴급 안전 메시지(타이핑 확인) · 구버전 업데이트 안내(최대 5회) · 현황 카드 버전·다중 회차 정리**: 소팀장·본부·마스터 메뉴에 **[🚨 긴급 발송]** 탭(대상 차량 다중 체크 · 소팀장별 그룹 체크박스 · 2열 그리드 · 제목 선택/본문 필수 → 확인 팝업 → `urgent_messages` 문서 생성)과 **[즉시발송처리 결과]** 탭(일별 날짜 선택기 · `확인 X/N명` · 차량별 `✅ 확인 완료 (MM-DD HH:mm:ss)` / `⏳ 미확인 (N/10회)` · [삭제] 확인 팝업)을 추가했습니다. 차량 앱(웹·Android)은 미확인 긴급 메시지가 있으면 **닫기 없는 자동 팝업**을 띄우고 `확인했습니다 안전하게 근무하겠습니다`를 공백 무관하게 직접 입력해야 **[확인 완료]**가 켜지며, 누르면 `targets[내 차량]`이 `acked`로 저장되어 팝업이 닫히고 반복 푸시가 즉시 중단됩니다. `dispatch_pushes.py`는 미확인 대상 차량에 3분 간격 최대 10회 `🚨 긴급 안전 메시지 (n/10회)` 푸시(`확인했습니다 안전하게 근무하겠습니다 입력 필요`)를 보내고, 차량이 접속한 버전(`appVersion`)이 `system_config/app_release.latestVersionName`과 다르면 **1시간 간격 최대 5회** `호남안전ON · 새 버전(vX.X.X) 업데이트 안내` 푸시를 보냅니다. 현황 차량 카드(접힘·펼침)에 `버전: v1.2.23` / `구버전 v1.2.21` / `버전 미확인(구버전)` + `(업데이트 알림 N/5회)`를 표시하고, 하루 2~4건 다중 체크리스트는 접힘 배지를 `완료 N/M`·`미제출 K (N/M)`·`예정 M건`으로 집계하고 펼침 회차를 `06:00 · ✅ 완료` 1줄 컴팩트 행으로 정리했습니다. 마스터·본부 **[안전 점검스케줄]** 탭에도 소팀장과 같은 알림 발송 폼(소팀장별 그룹 체크 · 2열 그리드)을 추가했습니다. `firestore.rules`: `urgent_messages` 생성/조회/삭제(소팀장=자기 지사, 본부·마스터=전체) · 차량 본인 `targets[myVehicleId]` pending→acked 만 허용 · `vehicles` 의 `appVersion`·`appVersionUpdatedAt` 허용. 웹앱 `APP_VERSION="1.2.23"` / `sw.js` 캐시 `honam-safety-on-pwa-v1223-1` · Android `versionCode=36`
- **v1.2.22 · 접힘 카드 정리 · GPS 켜기 알림 푸시 · 필수 권한 게이트**: 현황 차량 카드 접힘(요약 2줄)에서 **`뉴스 미시청` 칩을 숨기고**(시청한 차량만 `뉴스 X/4` 표시) **`● 로그인됨` / `로그아웃됨` 배지**를 바로 표시합니다. 위치(GPS)가 꺼진 차량(알림 허용 + 푸시 토큰 보유)에는 펼침 `권한 상태`에 **`[📍 GPS 켜기 알림]`** 버튼 — 누르면 `gpsNoticePending=true · gpsNoticeAt` 대기열에 넣고 `dispatch_pushes.py` 워커가 `호남안전ON · 위치(GPS) 허용 요청` / `현재 위치 날씨·안전 확인을 위해 [위치(GPS) 허용]을 켜 주세요.` 푸시를 **1회** 발송합니다(발송 후 · GPS 허용 시 자동 해제, 알림 꺼짐 차량은 `알림 권한이 꺼져 푸시를 보낼 수 없습니다` + `[권한 켜기 안내 복사]`·`📞 전화`, 권한 미보고 차량은 `구버전(미갱신)`으로 표시). 차량 앱은 로그인 후 **필수 권한 게이트 화면**(알림·GPS 둘 다 허용해야 홈 진입 · `[알림 허용하기]`·`[위치 허용하기]`·`[다시 확인]` · denied 시 단계별 안내, Android 는 `[⚙ 앱 설정 열기]`)을 띄우고, 홈 상단 `[🔔 알림 켜기]`/`[📍 GPS 켜기]` 배너를 누르면 OS 권한 팝업 → 계속 꺼져 있으면 어디서 켜는지 단계별 안내(안드로이드 크롬 / 아이폰 Safari)를 보여 줍니다. `firestore.rules` 에 `gpsNoticePending`·`gpsNoticeAt` 허용 추가 · 웹앱 `APP_VERSION="1.2.22"` / `sw.js` 캐시 `honam-safety-on-pwa-v1222-1` · Android `versionCode=35`
- **v1.2.21 · 현황 컴팩트 아코디언 · 점검 항목 [삭제] · 권한 상태/재로그인 알림**: 오늘 현황·현황의 차량 카드를 기본 **접힘(요약 2줄)** 으로 바꿔 1화면에 차량 여러 대가 한눈에 들어옵니다 — 1줄 `호출부호 + 핵심 상태 배지 + [🔔 재로그인] + 📞 + ▼`, 2줄 `정기점검 X/3 · 뉴스 X/4(미시청) (+ 알림 꺼짐 / GPS 꺼짐 경고 칩)`. ▼(▲) 를 누르면 기존 상세(가입·로그인·기기 배지, 최근 접속, 통화번호, 회차별 체크, 정기점검 3종, 안전뉴스, 마지막 제출, 권한 상태, [로그인 기록]·[기기 초기화]·[재로그인 알림])가 펼쳐지고, 상단 **[전체 펼치기]/[전체 접기]** 로 한 번에 열고 닫습니다(웹·Android 공통). 점검 관리 항목(체크리스트 문항)에 **[삭제]** 버튼 + 확인 팝업을 추가했습니다(과거 제출 기록은 스냅샷이라 영향 없음 · `firestore.rules` 소팀장까지 허용). 차량 앱이 **권한 상태**(`notificationPermission` · `locationPermission` · `permissionsUpdatedAt`)를 기록해 관리자 카드에 경고 칩/권한 상태 줄로 보여 주고, 로그아웃된 차량에는 **[재로그인 알림]** 버튼 — 로그아웃/[기기 초기화]/관리자 요청 시 `reloginNoticePending` 대기열에 넣으면 푸시 워커가 `호남안전ON · 재로그인 필요` 푸시를 **1회** 발송합니다(로그인 성공 시 즉시 해제, 새 기기로 바뀐 뒤에는 발송 안 함). 차량 가입 안내 문자에 `[알림 허용]` · `[위치(GPS) 허용]` 필수 안내를 추가하고, 안전뉴스 목록 맨 아래 중복이던 `5/5 🌤️ 날씨·기상 안전뉴스` 카드를 제거해 공식 방송사 영상 `1/4~4/4` 만 표시합니다(홈 맨 위 GPS 날씨 카드는 유지). 웹앱 `APP_VERSION="1.2.21"` / `sw.js` 캐시 `honam-safety-on-pwa-v1221-1` · Android `versionCode=34`
- **v1.2.20 · 1차량 = 1기기 잠금 + [기기 초기화]**: 차량이 처음 정상 로그인할 때 그 기기의 고유 `deviceId`(웹 `localStorage` UUID · Android `SharedPreferences` UUID)를 `vehicles/{id}.boundDeviceId`(및 `boundAt`)에 저장해 **딱 1대만 고정**합니다. 이후 이미 다른 기기에 연결된 차량이면 로그인 정보를 넣어도 즉시 차단하고 `이미 다른 기기에 연결된 차량입니다. 기기를 바꾸셨다면 소팀장에게 [기기 초기화]를 요청해 주세요.` 안내를 표시합니다. 자동 로그인 세션 복원 때도 확인해 `boundDeviceId`가 비어 있으면 현재 기기로 묶고, 다른 기기 값으로 바뀌었으면(소팀장 초기화 후 새 기기가 먼저 묶은 경우) 즉시 로그아웃 + 안내합니다. 소팀장 `차량 관리` 카드 · 본부/마스터 `현황` 차량 카드에 **`기기 고정됨` / `기기 미연결`** 배지와 **`[기기 초기화]`** 버튼을 추가 — 확인 팝업(`이 차량의 기기 연결을 초기화합니다. 다음 로그인하는 기기 1대로 다시 고정됩니다.`) 후 `boundDeviceId=null · boundAt=null · isLoggedIn=false` 로 초기화합니다. 차량 번호를 바꾸면 기기 고정도 함께 해제됩니다. `firestore.rules`: 차량 본인은 `boundDeviceId`가 비어 있을 때 **최초 1회만** 문자열 deviceId(8~64자) 설정 허용, 이후 다른 값 덮어쓰기·비우기는 DENY — 소팀장/본부/마스터는 초기화(null) 허용. 차량 초대 문자 문구 `[차량 기사님용 웹앱 열기]` → **`[차량 BP용 웹앱 열기]`** 통일. 웹앱 `APP_VERSION="1.2.20"` / `sw.js` 캐시 `honam-safety-on-pwa-v1220-1` · Android `versionCode=33`
- **v1.2.19 · 블랙박스 정기점검 미제출 자동 팝업을 매월 15일 이후로 변경**: 정기점검 통합 미제출 팝업의 날짜 기준을 항목별로 나눴습니다 — **블랙박스 (매월)** 는 **매월 15일~말일(KST)** 미제출 시에만 팝업에 포함하고(작성·업로드는 기존대로 **매월 1일~말일 언제든 가능**, 이상 발견 시 미리 등록 가능), **사다리 (매월)** 는 **1~2일** 그대로, **차량용 소화기 (1·4·7·10월)** 는 **1~2일** 그대로입니다. 즉 1~2일 팝업에는 사다리 + (1·4·7·10월) 소화기만, 15일~말일 팝업에는 블랙박스만 표시되고 3~14일에는 팝업이 없습니다. 팝업 내 블랙박스 항목에는 **`펌웨어 업데이트 확인 후 등록해 주세요 (이상 시 언제든 미리 등록 가능)`** 안내를 굵게 표시하며, 이미 해당 월 블랙박스를 제출했으면 팝업에서 제외됩니다(기존 동일). `[오늘 그만 보기]` · `[닫기]` · 항목별 바로가기 버튼 동작은 그대로 — 웹 `util.js isBlackboxPopupDay · isMonthlyInspectionPopupDay · pendingMonthlyInspectionTypes · BLACKBOX_POPUP_NOTICE` · `vehicle.js` / Android `Models.kt InspectionPeriod.isBlackboxPopupDay · pendingMonthlyInspectionTypes · BLACKBOX_POPUP_NOTICE` · `VehicleChecklistScreen.kt` · 웹앱 `APP_VERSION="1.2.19"` / `sw.js` 캐시 `honam-safety-on-pwa-v1219-1` · Android `versionCode=32`
- **v1.2.18 · 통화 가능 번호(선택) 추가 — 📞 전화 버튼 연결 번호 분리**: 차량 등록/수정에서 기존 `대상자 핸드폰번호` 라벨을 **`블루넷(로그인) 번호 (필수 · 가입 인증 기준)`** 로 명확히 하고(로그인·가입 인증 `phone` 필드·로직 그대로), 바로 아래에 **`통화 가능 번호 (선택 · 📞 전화 연결용)`**(`contactPhone` · 로그인 인증과 무관 · 빈 값 허용)를 추가했습니다. 두 칸 모두 **`[📇 주소록에서 불러오기]`** 로 주소록에서 번호를 불러올 수 있고(로그인 번호 칸은 이름+번호, 통화 가능 번호 칸은 번호만), 숫자만 정규화해 저장합니다(0으로 시작 8~11자리, 비우면 `null`). **📞 전화 아이콘(`tel:`)을 누르는 모든 곳**(소팀장 오늘 현황 · 본부/마스터 현황 · 차량 카드)은 `contactPhone`이 있으면 **그 번호로 연결**하고, 비어 있으면 기존대로 `phone`(블루넷 번호)으로 연결합니다. 현황 카드 · 차량 관리 카드에는 `통화: 010-XXXX-XXXX` 로 구분 표시합니다. 가입 안내 문자(`JoinMessages.kt` · `messages.js`)의 로그인 번호는 그대로 `phone`(블루넷 번호)입니다. 웹앱 `APP_VERSION="1.2.18"` / `sw.js` 캐시 `honam-safety-on-pwa-v1218-1`, Android `versionCode=31`
- **v1.2.18 · 모달/다이얼로그 맨 위·맨 아래 가려짐 수정**: Android 공통 `SafeDialog`(WindowInsets.safeDrawing + 위아래 24.dp 여백 · 제목/하단 버튼 고정 · 가운데 본문만 `weight(1f, fill=false)` + `verticalScroll`)로 `안전체크 제출 상세` · `회차 제출 상세` · `차량 등록/수정` · `안전체크 작성/보기` · 정기점검 상세/작성/사진 · 본부/지사 편집 · 가입 링크 · 로그인 기록 · 사용설명 · 업데이트 다이얼로그를 전환 — 상태바·내비게이션 바에 제목·`[내용 수정]`·`[저장]` 버튼이 가려지지 않습니다. 웹앱은 `.modal-overlay` safe-area 인셋 패딩 + `.modal` `100dvh` 기반 max-height + flex column + `.modal-body`만 스크롤(`.modal-title`·`.modal-actions` 고정)
- **v1.2.18 · 삭제된 회차의 제출 기록이 새 회차에 붙는 버그 수정**: 회차-제출 매칭을 **`submission.scheduleId === schedule.id` 엄격 일치**로 통일(웹 `core.js buildVehicleRounds` · Android `SafetyRepository.buildVehicleRounds`) — `scheduleId` 없는 구 제출·삭제된 회차의 제출은 회차 완료 배지·`마지막 제출`·대원 `안전체크` 카드·집계에서 제외. 하루 첫 예약 문서 ID(`{branchId}_{date}`)가 삭제 후 같은 날 재사용되어도 **스케줄 생성 시각(`createdAt`)보다 이전에 제출된 기록**은 예전 회차의 제출로 보고 제외합니다(`scheduledTime` 불일치도 제외). 요약 카운트도 원본 제출 목록이 아니라 **현재 살아 있는 회차에 짝지어진 제출(`submittedAny`)** 기준으로 변경. 요청 리스트 [삭제]/[취소] 확인 팝업에 `삭제하면 해당 회차의 대원 제출 기록도 함께 숨겨집니다(삭제).` 안내 추가(제출·수신 문서 삭제는 기존 규칙상 마스터·본부만 가능하므로 조회·집계에서 엄격 매칭으로 숨김 처리)
- **v1.2.18 · Android 요청 리스트 코루틴 오류 수정**: 날짜 변경·화면 이탈로 `daily_schedules` 구독이 취소될 때 `CancellationException`("The coroutine scope left the composition")을 에러 배너로 표시하지 않도록 `BranchRequestListTab`의 `LaunchedEffect(branchId, selectedDate)`를 `try/catch`로 바꾸고 `CancellationException`은 다시 던집니다(오늘 현황 초기 로드도 동일). 날짜를 바꾸면 이전 에러 배너도 지워집니다
- **v1.2.17 · ‘호남BP팀’ 문구 통일**: 고정 브랜드 표기 `ADT캡스 남원지사 안전관리` → **`ADT캡스 호남BP팀`** · `남원지사 안전관리` → **`호남BP팀`** 로 웹앱·Android 전체 통일 — 웹앱 로그인 화면 상단·하단(`app.js` · `styles.css`), 설치 페이지 상단·하단(`docs/index.html`), PWA 매니페스트 설명(`manifest.json`), Android 로그인 화면 하단(`LoginScreen.kt`). `남원BP소팀` 예시·소팀명 데이터, 날씨 기본 위치 `남원(기본)`, 패키지명 `com.namwon.safetycheck` 등 기술 식별자는 그대로 유지 · 웹앱 `APP_VERSION="1.2.17"` / `sw.js` 캐시 `honam-safety-on-pwa-v1217-1`
- **v1.2.16 · 소팀장 초대 문자 템플릿 개편**: 소팀장 초대 문자를 **① 기기별 설치·접속 방법(안드로이드 앱 설치 + `honambpsafety://join-admin?tab=admin` 딥링크 / 아이폰은 앱 설치 불가 · 웹앱 전용 `https://honam-safety-on.web.app/app/?mode=admin`) → ② 가입 정보(소팀명·소팀장 이름·핸드폰번호·PIN)** 순서의 새 템플릿으로 바꿨습니다. 마스터/본부가 소팀장 PIN 4자리를 **방금 지정·저장한 직후**에는 메모리의 평문 PIN 으로 `· PIN 번호: {PIN}` 줄이 자동 포함되고(Firestore `branches` 에는 `managerPinHash` 해시만 저장), 나중에 다시 보낼 때는 생략합니다. 소팀장 초대 문자 다이얼로그의 링크 종류 칩 제거 · Android `AndroidManifest.xml` 에 `honambpsafety://join-admin` 인텐트 필터 추가 · 웹앱 `?mode=admin` 접속 시 [관리자·소팀장 로그인] 탭 바로 열기 · 웹 `messages.js buildManagerMessage` / Android `JoinMessages.forManager`
- **v1.2.16 · 안전뉴스 영상 3개 → 4개 확대 (`안전뉴스 5건`)**: 공식 방송사 뉴스 영상을 **4건**까지 받아 + `🌤️ 날씨·기상 안전뉴스` 1건 = **총 5건**(`1/5`~`5/5`, 배지 `안전뉴스 5건`)으로 늘렸습니다. 웹앱 `parseSafetyNews` `slice(0,4)` · Android `SafetyNews` `.take(4)` · 하루 시청 목표 `NEWS_VIEW_TARGET=4` / `NewsView.TARGET_COUNT=4`(관리자 배지 `안전뉴스 X/4건 (Y회)` · 홈 `오늘 시청 n/4건`) · 자동 갱신 스크립트 `update_safety_news.py` `max_items=4` · Firestore 규칙 `validSafetyNews` `items.size() <= 4` · 가입 안내 문자 `오늘의 안전 영상 4개` · 웹앱 `APP_VERSION="1.2.16"` / `sw.js` 캐시 `honam-safety-on-pwa-v1216-1`
- **v1.2.15 · 안전뉴스 영상 상단 제목 잘림 수정**: Android 15+ edge-to-edge 강제 환경에서 `YoutubePlayerActivity` 상단 제목이 상태바 아래로 올라가 잘리던 문제를 `WindowCompat.setDecorFitsSystemWindows(window, false)` + 루트 컨테이너 `ViewCompat.setOnApplyWindowInsetsListener`(`systemBars() or displayCutout()` 인셋을 패딩으로 적용, `fitsSystemWindows` 미사용으로 이중 패딩 없음)로 수정했습니다. 세로로 긴 화면에서는 콘텐츠가 상단에 붙지 않고 **세로 중앙**에 오도록 배치(상·하 최소 20dp 여유, 작은 화면·가로 모드는 `ScrollView`)하고, WebView 전체화면(`onShowCustomView`) 중에는 인셋 패딩 없이 화면 가득(시스템 바 숨김) → 복귀(`onHideCustomView`) 시 원래 인셋 패딩을 복원합니다
- **v1.2.15 · 요청 리스트 날짜 선택(과거 요청 조회)**: 소팀장 [요청 리스트] 탭 상단에 날짜 선택기(`◀ 이전날` · 현재 날짜 `YYYY-MM-DD`(누르면 달력/date picker) · `다음날 ▶` · `오늘`)를 추가했습니다(기본값 오늘 KST). 선택한 날짜의 `daily_schedules`만 실시간 구독해 표시하고, 아코디언 접기/펼치기·전체 펼치기/접기·상태 배지·대상 차량·취소/삭제는 그대로입니다. 그 날짜에 요청이 없으면 "이 날짜에 등록된 안전 알림 요청이 없습니다."를 표시합니다 — 웹 `manager.js`(`observeSchedulesOfBranchOnDate`) · Android `BranchRequestListTab`(`observeSchedulesOfBranchOnDate`) · 웹앱 `APP_VERSION="1.2.15"`, `sw.js` 캐시 `honam-safety-on-pwa-v1215-1`
- **v1.2.14 · 차량 가입 안내 문자 템플릿 개편**: 안드로이드 APK·선택 페이지 줄을 없애고 **웹앱 전용 링크(`https://honam-safety-on.web.app/app/?mode=vehicle`) 하나만** 안내합니다(링크 종류 칩 제거). ③ 가입 정보에 소팀장이 차량 등록/수정에서 **방금 지정한 PIN 4자리**가 있으면 `· PIN 번호: {PIN}` 줄을 자동 포함하고, 없으면 생략합니다(`Firestore vehicles`에는 `pinHash`(SHA-256)만 저장되어 나중에는 복원할 수 없으므로 **방금 지정한 직후 메모리의 평문 PIN**만 사용 — 화면을 벗어나거나 앱을 다시 열면 그 줄 생략, 임의 값 넣지 않음). **`[주요 메뉴 안내]`** 절(홈·안전체크·안전뉴스·정기점검·제출기록)과 마지막 문구(`가입 후 알림 허용까지 눌러 주시면 정해진 시간에 {호출부호} [{담당지역}] 안전 문구 알림이 울립니다.`)를 추가했습니다 — 웹 `messages.js`·`manager.js`·`core.js`, Android `JoinMessages.kt`·`BranchManagerScreen.kt`
- **v1.2.14 · 안전뉴스 영상 검은 화면 수정(Compose Dialog → 전용 `YoutubePlayerActivity`)**: Android 실기기에서 `YoutubePlayerDialog`(Compose `Dialog` 서브윈도우) 안 `WebView` 의 하드웨어 가속 `<video>` 서피스가 **음성만 나오고 영상은 까맣게 가려지는(Surface/Z-order 충돌)** 문제를 없애기 위해 Dialog 재생을 완전히 제거하고 **순수 View 기반 `YoutubePlayerActivity`**(`android:hardwareAccelerated="true"` · `configChanges=orientation|screenSize|keyboardHidden` · `Theme.SafetyCheck.Player`)로 전환했습니다. 표준 `FrameLayout`+`WebView`(하드웨어 레이어) + 상단 제목/경고 + 하단 `[유튜브 앱·브라우저에서 열기]`·`[닫기]`, `onShowCustomView/onHideCustomView` 전체화면 콜백, `onPause/onResume`에서 `pauseTimers/resumeTimers`(소리 누수 방지), `onDestroy`에서 `about:blank → removeAllViews → destroy` 를 적용했습니다. 로드 URL·Referer·`AndroidPlayer` 브리지·`onReceivedError`·16초 워치독·썸네일 폴백 카드는 그대로입니다. 차량 `안전뉴스` 탭·관리자 `안전뉴스` 미리보기 모두 `YoutubePlayerActivity.start(...)` 를 탑니다
- **v1.2.14 · 상단 헤더 중복 표시 제거(`joinDistinct`)**: 소팀장 이름과 명칭이 같을 때 헤더에 `전휴성 · 전휴성` 처럼 두 번 찍히던 문제를 공통 헬퍼 `joinDistinct(...)`(앞뒤 공백 무시 · 같은 값/빈 값 제거)로 수정했습니다 — Android `BranchManagerScreen` · `HqDashboardScreen` · `MasterDashboardScreen` · `MaintenanceScreen` / 웹 `manager.js` · `admin.js`(util.js `joinDistinct`)
- **v1.2.13 · 안전뉴스 영상 재생 수정(까만 화면 → 재생/폴백)**: Android `YoutubePlayerDialog` 의 WebView 에 `WebChromeClient`·`loadWithOverviewMode`·`useWideViewPort`·`MIXED_CONTENT_COMPATIBILITY_MODE`·서드파티 쿠키를 추가하고, `loadDataWithBaseURL(youtube.com)` 대신 **실제 https origin 페이지 `https://honam-safety-on.web.app/app/player.html?id=…`** 를 Referer 헤더와 함께 로드해 YouTube IFrame API 로 재생합니다. 로딩 중 인디케이터(`영상 불러오는 중…`), IFrame `onError`(100/101/150/153 등)·API 로드 실패·타임아웃·`onReceivedError` 감지 시 **까만 화면 대신 썸네일(`hqdefault.jpg`) + `방송사 정책으로 앱 내 재생이 제한된 영상입니다` + `[▶ 유튜브 앱에서 바로 재생]` 폴백**으로 전환하고, 닫을 때 `onPause → stopLoading → about:blank → removeAllViews → destroy` 로 소리 누수를 막습니다(`android:hardwareAccelerated="true"`). 웹앱 `openNewsVideoModal` 도 `referrerpolicy="strict-origin-when-cross-origin"`·`allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share"`·`enablejsapi=1`·로딩 안내·9초 타임아웃/onError 폴백을 갖춰 같은 문제를 예방합니다
- **v1.2.13 · 정기점검 통합 미제출 팝업(매월 1~2일)**: 기존 소화기 단독 팝업을 확장해 **딱 1개의 통합 팝업 `📋 이번 달 미제출 정기점검 안내`**만 표시합니다 — 차량 로그인/홈 진입 시 **매월 1~2일(KST)** 에 미제출 항목이 1개 이상이면: **매월** 블랙박스 점검·사다리 점검(해당 월 미제출 시) + **1·4·7·10월만** 차량용 소화기 점검(해당 분기 미제출 시). 항목별 바로가기 `[블랙박스 점검하기]`·`[사다리 점검하기]`·`[소화기 점검하기]` · 이미 제출한 항목은 자동 제외 · 전부 제출했으면 팝업 없음 · 하단 **`[오늘 그만 보기]`**(KST 날짜 키로 로컬 저장) + `[닫기]`. 소화기 작성·업로드는 1·4·7·10월 해당 월 전체 개방 유지(팝업만 1~2일) — 웹앱(PWA)·Android 앱 공통
- **v1.2.12 · 홈 화면 GPS 날씨 카드(현재 기온·최저/최고·안전 한줄 팁)**: 차량 `홈` 탭 최상단(안전뉴스 탭·관리자 `안전뉴스` 탭 상단에도 동일) — 브라우저 `navigator.geolocation` / Android `LocationManager` 로 위치를 확인해 **Open-Meteo 무료·무인증 공개 API(API 키·결제 없음)** 로 오늘 날씨를 조회합니다: 날씨 이모지 + 한글 상태(WMO `weather_code` 28종 매핑: 맑음·구름 조금·흐림·안개·이슬비·비·눈·소나기·뇌우 등) · **현재 기온(크게)** · **오늘 최저/최고** · 체감온도 · 강수확률 · **도로 안전 한줄 팁**(눈·빙판/한파/비/안개/뇌우/폭염/강수확률/맑음별) · **`20분 로컬 캐시`**(웹 `localStorage` / Android `SharedPreferences`) + **`[↻]` 새로고침** · 위치 권한 거부·실패·위치 꺼짐 시 **남원(기본 `35.4164, 127.3904`) 배지로 솔직히 표시** · 좌표는 기기 밖 어디에도 저장하지 않음
- **v1.2.12 · 안전뉴스 3개 → 4개(4번째 `🌤️ 날씨·기상 안전뉴스`)**: 기존 공식 방송사 영상 뉴스 3건은 그대로 두고 **4번째 카드 `🌤️ 날씨·기상 안전뉴스`** 를 항상 추가 — 현재 GPS 날씨/기온·최저/최고 + 날씨에 맞는 운전·현장 안전 수칙 + **기상청 공식 안내 링크**(날씨누리 · 기상특보). 차량 `안전뉴스` 탭과 `홈`의 4번째 줄(영상 뉴스 3줄 + 날씨 뉴스 1줄 = 4건) 모두에서 **오늘의 날씨 안전뉴스 상세 팝업**(현재 기온·체감·최저/최고·강수확률·강수량·위치·관측 시각 + 핵심 운전·현장 안전 수칙 4줄 + 기상청 바로가기)이 열립니다. 뉴스 개수 제한(`slice(0,3)` / `.take(3)`)은 영상 3건 유지, 화면에는 `안전뉴스 4건`으로 표시
- **v1.2.12 · 소팀장·본부·마스터 메뉴에 [안전뉴스] 탭 추가**: 대원(차량)이 보는 것과 **같은 공용 컴포넌트**(GPS 날씨 카드 + 안전뉴스 4건)를 그대로 미리보기 — 웹 `news.js`(`renderAdminNewsTab`) · Android `NewsPreviewTab`(소팀장·본부·마스터 탭, `ScrollableTabRow` 가로 스크롤)
- **v1.2.12 · 로그인 직후 첫 화면은 항상 `홈` 탭**: 차량이 일반 로그인·새로고침·앱 실행으로 들어오면 GPS 날씨 카드 + 안전뉴스 4건이 있는 `홈` 탭이 먼저 열립니다. 푸시 알림을 눌러 들어온 경우(`?go=check` · 알림 딥링크)만 기존대로 `안전체크` 탭으로 직행
- **v1.2.11 · 요청 리스트·차량 안전체크 아코디언**: 소팀장 `요청 리스트`의 발송/예약 알림 카드와 차량 `안전체크` 탭의 회차 카드를 한 줄 요약 헤더(시각 · 주간/야간 · 상태 배지 · 대상 대수 · `▼/▲`)로 접고 펼침 — 발송 완료·놓침·제출 완료는 **접힘**, 알림 예정·미제출은 **펼침**이 기본값, 상단 `전체 펼치기 / 전체 접기` 버튼 · 펼치면 안전 문구 전체와 취소/삭제(또는 보기/수정·작성하기) 버튼 표시
- **v1.2.11 · 마지막 제출에 삭제된 회차 흔적 제거**: 관리자·소팀장 `오늘 현황`·`현황` 차량 카드의 `마지막 제출` 은 그날 **현재 살아 있는 스케줄(대상 차량 포함)** 에 짝지어진 제출만 표시 — 스케줄을 삭제하면 그 회차의 제출 정보(제출 시각·BP근무자·문구 체크·날씨·사진)가 `마지막 제출`에서도 사라지고, 남은 제출이 없으면 `발송 알림 없음`(또는 `미제출`)으로 표시 · 살아 있는 스케줄이 없으면 `알림 일정 없음 · 확인(앱 열기)` 같은 수신 기록 서브 줄도 숨김
- **v1.2.11 · 차량 등록 [📇 주소록에서 불러오기]**: Android `차량 등록/수정` 다이얼로그에 버튼 추가 — 시스템 연락처 선택(`ACTION_PICK`, 별도 권한 불필요)으로 이름·번호를 읽어 `+82→0`·`010-XXXX-XXXX` 정리 후 자동 입력 · `호출부호` 라벨이 두 줄로 꺾이지 않게 `호출부호 *` 한 줄로 정리 · 웹앱 `차량 등록/수정` 모달은 Contacts Picker API(`navigator.contacts.select`) 지원 브라우저에서 동작하고 미지원 브라우저에서는 안내 토스트
- **v1.2.11 · 배지 세로 줄바꿈 수정**: 회차 제출 상세 팝업의 `✅ 제출 완료` · `제출 MM-DD HH:mm:ss` · `BP근무자 이름` 배지가 좁은 화면에서 한 줄에 다 들어가지 못하면 마지막 배지가 세로로 한 글자씩(`B/P/근/무/자/…`) 찌그러지던 문제를 수정 — Android `StatusPill` 은 `maxLines=1·softWrap=false` 로 항상 가로 한 줄, 여러 배지가 있는 줄은 `FlowRow` 로 감싸 폭이 부족하면 배지 단위로 다음 줄에 배치(회차 제출 상세 · 차량 관리 · 정기점검 상세/관리 · 마스터 승인 카드) · 웹앱 `.pill` 은 `white-space: nowrap + flex-shrink: 0`, 배지 줄은 `row-wrap` 으로 줄바꿈 · 웹앱 캐시 `honam-safety-on-pwa-v1211-1`
- **v1.2.10 · 알림 없는 임의 안전체크 제거**: 차량 `홈`·`안전체크` 탭에서 소팀장이 등록한 오늘 스케줄(`daily_schedules`, 본인 차량이 발송 대상에 포함된 건)이 **0건이면** 기본/임의의 `오늘 안전체크` 카드·작성 버튼을 표시하지 않고 **`🔕 오늘 발송된 안전 알림이 없습니다.`** 빈 상태만 안내 · 알림 클릭 직행(`?go=check`)에서도 스케줄이 없으면 작성 모달을 열지 않음 · `제출기록` 탭의 지난 제출 열람·수정은 기존과 동일 · 관리자·소팀장 `오늘 현황`·`현황`에서도 그날 대상 스케줄 0건 차량은 `미제출` 대신 **`발송 알림 없음`(회색 배지)**으로 표시
- **v1.2.10 · 소화기 점검 해당 월 전체 개방**: 차량용 소화기 점검의 **작성·업로드 가능 기간**과 **미제출 자동 팝업 기간**을 분리 — ① **작성·업로드(새 점검 생성·제출)**는 분기 해당 월인 **1월·4월·7월·10월의 1일~말일 전체(KST)** 언제든 가능(3일~말일에도 새 점검 생성·재점검·제출) ② **미제출 자동 팝업**은 기존과 같이 **1·4·7·10월 1~2일(KST)** 미제출 차량에만 표시 ③ 그 외 월(2·3·5·6·8·9·11·12월)은 이전 점검 불량 재점검만 허용 · 안내 문구·버튼 활성 기준을 웹앱(PWA)·Android 앱 공통 적용
- **v1.2.9 · 마스터 원터치 DB 최적화 · 절약 모드**: 마스터 `[보안 관리]` 탭 최상단 **`⚡ DB 최적화 · 절약 모드`** 카드 — ① **실시간 조회 절약 모드 스위치(`economyMode`, `system_config/security_policy`, 기본 ON)** 를 켜면 마스터/본부 `현황` 탭에서 **접혀 있는 소팀의 차량·일정·제출·수신 기록 실시간 구독을 끄고 소팀을 펼칠 때만 구독**(ON/OFF는 모든 마스터·본부 기기에 실시간 반영) ② **`⚡ 지금 DB 최적화·정리` 원터치 버튼** — 확인 다이얼로그 후 **30일 지난 `vehicle_login_logs`·`push_receipts`만** 안전 삭제(운영·점검 원본은 절대 삭제 안 함) + 정리 건수 요약 ③ 상태 점검 리포트(등록 차량·소팀 수, 총 로그 수, 오늘 추정 쓰기/읽기 비중과 `무료 한도 여유 🟢 / 주의 🟡`, 만료 자동 잠금·고아 수신 기록·중복 문서 점검)
- **v1.2.8 · 현황 아코디언·항목별 구역 정리 · 상태 배지 모순 수정**: 마스터·본부 `현황` 탭 소팀 카드 **접기/펼치기(아코디언)** — 헤더를 누르면 접힘/펼침(소팀 2곳 이상이면 첫 소팀만 펼치고 나머지는 접힘 · 상단 `전체 펼치기/전체 접기` · `▼/▲`), 접힌 상태에서도 소팀명·소팀장 이름·정기점검 요약 배지(`대상 N대 · 완료 X · 불량 Y · 미제출 Z`)·우측 상태 배지 표시 · 차량 카드(**현황 + 소팀장 오늘 현황 공통**)를 ① 헤더 ② 안전메시지 체크 ③ 정기점검 3종 그리드 ④ 안전뉴스(한 줄 말줄임) ⑤ 마지막 제출 구역으로 분리 · 회차 칩 **날짜+시각(`MM-DD HH:mm`)**, 제출 시각 **초까지(`MM-DD HH:mm:ss`)** · 실제 회차별 미제출이 있으면 `전원 제출`/`제출 완료` 대신 **`미제출 N대`/`미제출 N회`/`진행중`**으로 일치 · 예정/발송/확인(앱 열기) 시각 한 줄 서브 정보
- **v1.2.7 · 스케줄 발송 대상 차량 직접 선택**: `안전 점검스케줄` 맨 위 **① 발송 대상 차량 선택** 체크박스(활성 차량 목록 · 기본 **0대 미선택** · **[전체 선택]/[전체 해제]** · **1대 이상 체크해야 [스케줄 시작] 가능**) → `daily_schedules.targetVehicleIds`에 체크된 차량 ID 배열 저장 · `scheduler/dispatch_pushes.py`가 그 차량에게만 **1차 발송 + 재알림**(필드 없음/빈 배열 = 기존 스케줄 호환 전체 대상) · 차량 화면은 내 차량이 대상인 스케줄만 표시 · 관리자 오늘 현황·요청 리스트 X/N회 카운트·회차 배지에 대상 차량만 반영 · 요청 리스트 카드에 **`대상: 전체` / `대상: 선택 N대 (999호, 998호)`** 배지 · 7일치 랜덤 생성도 체크한 대상 차량에만 적용 · `firestore.rules` targetVehicleIds 타입·크기 검증 추가 · 단위테스트(`scheduler/test_dispatch_pushes.py`) 추가
- **v1.2.7 · 안전관리 문구 통합본 40세트 반영**: 「안전관리 문구 통합본」 10개 대분류(출동·업무 운영 / 교차로 14항목 / 차량 운행 / 야간·졸음 / 사다리·고소작업 / 현장·시설물 / 계절별 기상 / 근무 기본수칙 / 핵심 운영 원칙 / 주간·야간 작성 기준)를 **계절(봄·여름·가을·겨울) × 주간·야간 8종 × 변주 5세트 = 총 40세트(각 7칸, 1칸 = 1핵심 항목)**로 전면 반영 · `🔄 계절·주야 자동 문구 채우기`를 누를 때마다 **변주 1/5 → 2/5 → 3/5 → 4/5 → 5/5** 순환 · 교차로 14항목을 5개 변주에 골고루 분산 · **야간 전 세트에 `01시 이후 심야 지연출발은 휴게시간 사용 외 소명 불가.` 포함**(관제 출동 보고 후 출발·졸음운전 예방·야생동물·보행자/장애물 확인) · 7번 칸은 40세트 모두 다른 마지막 당부 문구 · 확인되지 않은 기온·날씨는 임의로 단정하지 않음(실시간 기온·날씨 제외)
- **v1.2.6 · 요청 리스트 별도 메뉴 분리**: 소팀장 탭 `오늘 현황` · `안전 점검스케줄` · **`요청 리스트`** · `차량 관리` · 정기점검 3종 · `보안 잠금` — `안전 점검스케줄` 탭은 스케줄 등록 + 하단 `📋 기본 점검 항목 관리`만, `요청 리스트` 탭에서 **예정 / 발송 완료 / 놓침** 전체 목록·`[취소]`/`[삭제]`(확인 팝업)·실시간 구독(`onSnapshot`/`addSnapshotListener`) · 스케줄 등록 성공 시 토스트 + `요청 리스트` 탭 자동 이동 · **오늘 현황(소팀장)·현황(본부/마스터) 실시간 구독**(`daily_schedules`·`submissions`·`push_receipts`, 삭제된 스케줄의 제출 흔적 제외 → `X / N회`·회차 배지 즉시 갱신) · 회차 요약·칩을 **카드 하단 컴팩트 전체 폭 · 항상 `HH:mm` 오름차순**
- **v1.2.5 · 안전 점검스케줄 통합**: [알림 시간표] → **[안전 점검스케줄]** 이름 변경, [점검 항목 관리]를 이 탭 하단 `📋 기본 점검 항목 관리`(접기/펼치기)로 통합 · 빠른 발송 시각에 **09:00** 추가(8개) · 안전 문구 **7개** 확장 · `🔄 계절·주야 자동 문구 채우기` **변주 순환**(v1.2.7에서 5세트·40세트로 확대) · 관리자가 발송 알림을 [삭제]하면 차량 홈·안전체크에서 **실시간(새로고침 없이) 즉시 삭제**(열린 작성 모달은 안전 종료 안내)
- **안전 문구 템플릿**: 내장 5종(폭설/결빙·빙판/한파/비·미끄럼/야간·심야운행) + 직접 저장한 템플릿 불러오기/저장
- **v1.2.3 · 계절×주야 자동 문구 템플릿 (v1.2.7 변주 5세트 · 40세트)**: 안전 점검스케줄에서 날짜/시각을 바꾸면 안전 문구 7칸이 계절(겨울/봄/여름/가을)×주간·야간 템플릿으로 자동 입력(교차로·법규·제한속도·졸음운전·통신기기·현장 작업 상시 수칙 + 야간 01시 심야 지연출발·야생동물) · 실시간 기온·날씨 제외 · `🔄 계절·주야 자동 문구 채우기` 버튼으로 언제든 재적용
- **v1.2.3 · 재난문자급 긴급 알림**: Android 알림 채널 `honam_safety_urgent_v2`(알람 음량·강한 진동 `[0,500,150,500,150,500,150,800]`·PRIORITY_MAX·CATEGORY_ALARM), 웹 푸시 강한 진동·requireInteraction·renotify, 알림 클릭 시 차량 `안전체크` 탭 직행(`/app/?mode=vehicle&go=check`)
- **날씨·환경 + 현장 사진**: 맑음/흐림/비/폭설/결빙·빙판/한파/안개/강풍 선택, **폭설·결빙/빙판은 현장 사진 필수**(카메라/갤러리, 800px·JPEG 자동 압축)
- **BP근무자 이름**: 근무자가 매일 달라지므로 알림을 열 때마다 빈칸 → 그날 직접 입력해야 제출
- **엑셀(CSV) 다운로드**: UTF-8 BOM(한글 안 깨짐), 권한 범위대로(소팀장=내 소팀 / 본부·마스터=전체). 파일명 `호남안전ON_남원BP소팀_2026-12-31.csv` 또는 `호남안전ON_전체BP소팀_2026-12-31.csv`. 열: 날짜, **BP소팀**, 호출부호 [담당지역], 전화번호, 설정 알림시각, 제출시각, 확인상태, **BP근무자**, 안전문구 체크 수, 확인완료 입력, 날씨, 특이사항, 사진첨부
- **사용설명 내장**: 마스터/본부/소팀장 앱바의 `[? 사용설명]` (역할별 단계 카드 + FAQ)
- **화면 미리보기(마스터)**: 본부 / 소팀장 / 차량 체크리스트 화면을 실제 데이터로 미리보기
- **발송 로그(마스터/본부)**: 스케줄러 푸시 발송 기록(성공/대상/실패, 안전 문구, 재알림)
- **ADT캡스 브랜드 적용**: 공식 로고·브랜드 컬러(`#092049` 딥 네이비, `#003594` 로열 블루, `#99CBFA` 라이트 블루)를 로고·런처 아이콘·로그인 배경·테마에 적용

> ⚠ 상표 안내: 앱 로고·브랜드 컬러는 ADT캡스 공식 로고/브랜드 컬러를 사내 안전관리 목적으로 사용한 것입니다. 외부 배포 시 상표권·회사 내부 사용 범위를 확인하세요.

---

## 폴더 구조

```
android-safety-app/
├── README.md                     ← 이 문서 (처음 설정 가이드)
├── ARCHITECTURE.md               ← 구조·데이터 스키마·보안·무료 한도
├── firestore.rules               ← Firestore 보안 규칙 (콘솔에 게시)
├── settings.gradle.kts / build.gradle.kts / gradle.properties
├── app/
│   ├── build.gradle.kts
│   ├── proguard-rules.pro
│   ├── google-services.json.example   ← 자리표시자 예시 (실제 값 커밋 금지)
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── res/
│       │   ├── drawable/  adt_logo.png, adt_logo_white.png, login_bg.png, ic_notification.xml
│       │   ├── mipmap-{mdpi..xxxhdpi}/ ic_launcher.png, ic_launcher_round.png
│       │   ├── values/    strings.xml(app_name=호남안전ON), colors.xml, themes.xml
│       │   └── xml/       file_paths.xml (FileProvider)
│       └── java/com/namwon/safetycheck/
│           ├── MainActivity.kt                  ← 권한 요청, 역할별 라우팅, 딥링크/알림 처리
│           ├── data/
│           │   ├── Models.kt                    ← Role, Session, Branch, Vehicle, DailySchedule, CheckSubmission, SafetyTemplate 등
│           │   ├── SafetyRepository.kt          ← Firestore CRUD, 로그인/가입/승인, 스케줄, 제출, 템플릿
│           │   ├── SecurityUtils.kt             ← SHA-256 해시 유틸 (PIN/마스터 전화·비밀번호)
│           │   ├── PhoneOtpVerifier.kt          ← Phone Auth(SMS OTP) 선택 연동 훅 (무료 기본 모드 OFF)
│           │   ├── LocalAlarmScheduler.kt       ← FCM 지연/누락 대비 로컬 백업 알람
│           │   ├── JoinMessages.kt              ← 가입/초대/배포 문자 문구
│           │   └── TimeUtils.kt / PhoneUtils
│           ├── service/
│           │   ├── NotificationHelper.kt        ← 알림 채널·로컬 알림
│           │   ├── SafetyMessagingService.kt    ← FCM 수신
│           │   ├── SafetyAlarmReceiver.kt / BootReceiver.kt
│           ├── util/
│           │   ├── CsvExporter.kt               ← 엑셀(CSV) 내보내기 (UTF-8 BOM)
│           │   └── PhotoUtils.kt                ← 사진 리사이즈·압축·Base64
│           └── ui/
│               ├── theme/Theme.kt               ← ADT 브랜드 컬러 테마
│               ├── Components.kt                ← 공용 컴포넌트(앱바·카드·배지·사진 등)
│               ├── LoginScreen.kt               ← ① 관리자 로그인 ② 차량 가입/입장 ③ 마스터
│               ├── MasterDashboardScreen.kt     ← 마스터 (승인 대기 배너·현황·지사/소팀장·본부 3명·로그·미리보기)
│               ├── HqDashboardScreen.kt         ← 본부 (현황·CSV·지사/소팀장·본부 관리자·체크리스트)
│               ├── BranchManagerScreen.kt       ← 소팀장 (승인 대기·오늘 현황·알림 시간표·차량 관리·CSV)
│               ├── VehicleChecklistScreen.kt    ← 차량 (안전 문구 체크·체크리스트·날씨/사진·BP근무자·확인완료)
│               ├── ChecklistTemplateEditor.kt   ← 공통 체크리스트 항목 관리
│               └── UserGuideScreen.kt           ← 앱 내 사용설명 (역할별 + FAQ)
├── scheduler/
│   ├── dispatch_pushes.py        ← 오늘 예정 푸시 + 5분 단위 미제출 재알림 발송 스크립트
│   └── requirements.txt          ← firebase-admin
└── .github/
    ├── keepalive.txt             ← 60일 비활성 자동 중지 방지용
    └── workflows/
        ├── build-apk.yml         ← APK 빌드 (Artifact 이름: honam-bp-safety-check-apk) + 태그 시 Releases 첨부
        └── push-scheduler.yml    ← 5분마다 푸시 스케줄러 실행
```

---

## 무료로 동작하는 원리 (결제 0원)

| 기능 | 사용하는 무료 서비스 | 비고 |
|---|---|---|
| 앱 빌드 | **GitHub Actions** (공개 저장소 무제한 / 비공개 월 2,000분) | 저장소를 **Public**으로 만들면 무료 시간 제한이 없습니다 |
| 데이터 저장·로그인 | **Cloud Firestore + Firebase Anonymous Auth (Spark 무료)** | 50,000 읽기/일, 20,000 쓰기/일, 1GiB 저장 |
| 푸시 발송 | **FCM HTTP v1** (무료, firebase-admin) | 발송 수 제한 없음 |
| 예약 실행 | **GitHub Actions Cron 5분 간격** | 무료. 단, 최소 5분 주기이며 몇 분 지연될 수 있음 |
| 사진 저장 | Firestore 문서 안에 압축 Base64 | **Firebase Storage 미사용** (유료 Blaze/사용량 과금 회피) |
| 엑셀(CSV) | 기기 로컬 파일 → 공유/저장 시트 | 서버 비용 없음 |

- Firebase **Cloud Functions(예약 함수)는 유료 Blaze 플랜이 필요**하므로 쓰지 않습니다.
- 결제 수단 등록·자동결제·유료 전환은 전혀 하지 않습니다. (`Phone Auth SMS OTP` 확장 훅도 기본 OFF, 켜기 전 요금 안내 확인 필요 — [ARCHITECTURE.md](ARCHITECTURE.md) 참고)

---

## 준비물 (딱 2가지)

1. **Firebase 무료 프로젝트** (Google 계정)
2. **GitHub 저장소** (이 폴더를 올릴 곳)

아래 순서대로 하면 됩니다. (컴퓨터 없이 휴대폰 브라우저로도 가능하지만, PC 브라우저가 편합니다)

---

## 1단계. Firebase 무료 프로젝트 만들기

1. https://console.firebase.google.com → **프로젝트 추가** → 이름 자유(예: `honam-bp-safety`) → Google 애널리틱스는 꺼도 됩니다. → 만들기
2. 프로젝트 홈에서 **앱 추가 → Android**
   - Android 패키지 이름: `com.namwon.safetycheck` (정확히 이 값!)
   - 앱 닉네임: 호남안전ON
   - **google-services.json 다운로드** → 이 파일은 나중에 GitHub Secret에 넣습니다. (메신저/타인에게 공유 금지, GitHub에 커밋 금지)
3. 왼쪽 메뉴 **Build → Firestore Database → 데이터베이스 만들기**
   - 위치: `asia-northeast3 (서울)` 권장
   - 모드: **프로덕션 모드**로 시작 → 나중에 3단계에서 규칙을 붙여넣습니다
4. 왼쪽 메뉴 **Build → Authentication → 시작하기 → 로그인 방법 → 익명(Anonymous)** 사용 설정 ON
   - (전화/이메일 등 다른 로그인 방법은 켜지 마세요)
5. 왼쪽 **Build → Cloud Messaging** 은 기본 상태 그대로 두면 됩니다.

---

## 2단계. 마스터(개발자) 계정 등록 — Firebase 콘솔에서 직접

마스터는 앱에서 **이름 + 핸드폰번호 + 영문·숫자 비밀번호**로 로그인하며, 비밀번호는 SHA-256 해시로만 비교됩니다.
**실제 이름·전화번호·비밀번호를 코드·문서·저장소에 적지 마세요.** 콘솔에 해시값만 넣습니다.

### 해시 만드는 방법 (아무 도구나 가능)

형식 (대소문자·구분자 정확히):
- `phoneHash`    = SHA-256( `phone:honam-bp-safety-check-v1:<핸드폰번호숫자만>` )
- `passwordHash` = SHA-256( `pw:honam-bp-safety-check-v1:<비밀번호>` )

**A. 브라우저 개발자도구(F12) 콘솔에서** (PC 크롬/엣지):
```js
const SALT='honam-bp-safety-check-v1';
const sha=async s=>Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(s)))).map(b=>b.toString(16).padStart(2,'0')).join('');
const phone='010...';      // ← 본인 핸드폰번호 숫자만 (예: 01012345678)
const pw='내_비밀번호';    // ← 영문+숫자 포함 12자 이상 권장
console.log('phoneHash   =', await sha('phone:'+SALT+':'+phone));
console.log('passwordHash=', await sha('pw:'+SALT+':'+pw));
```

**B. 파이썬이 있다면** (`<값>` 자리에 직접 입력 — 실행 후 기록을 남기지 마세요):
```bash
python3 -c "import hashlib;print(hashlib.sha256(input('phone:honam-bp-safety-check-v1:').encode()).hexdigest())"
python3 -c "import hashlib;print(hashlib.sha256(input('pw:honam-bp-safety-check-v1:').encode()).hexdigest())"
```

**C. 온라인 SHA-256 계산기**에 위 문자열 전체를 붙여넣어도 됩니다. (개인정보를 외부 사이트에 넣는 게 찝찝하면 A/B 방법 사용)

### Firestore에 문서 만들기

Firestore Database → **컬렉션 시작** →
- 컬렉션 ID: `system_config`
- 문서 ID: `master_admin`
- 필드:
  | 필드 | 타입 | 값 |
  |---|---|---|
  | `name` | 문자열 | 마스터 이름(로그인할 때 입력할 이름) |
  | `phoneHash` | 문자열 | 위에서 만든 phoneHash |
  | `passwordHash` | 문자열 | 위에서 만든 passwordHash |

> 이 문서는 **클라이언트가 읽을 수 없게** 규칙으로 막아 두었습니다(로그인 시 규칙이 서버측에서 해시를 비교). 콘솔에서만 수정됩니다.
> 비밀번호를 바꾸면 기존 마스터 로그인 세션은 즉시 무효화됩니다.

---

## 3단계. 보안 규칙 게시

Firestore Database → **규칙** 탭 → 내용을 모두 지우고 이 저장소의 [`firestore.rules`](firestore.rules) 내용을 그대로 붙여넣기 → **게시**.

- 이 규칙이 ① 역할별 접근 제한(다른 소팀·다른 차량 데이터 차단) ② 본부 관리자 3명 상한 ③ 마스터 승인(`APPROVED`) 전 권한 차단 ④ 제출 이중 확인(`확인완료`·문구 전체 체크·사진 크기)을 서버에서 강제합니다.

---

## 4단계. GitHub 저장소에 올리기

1. GitHub에서 새 저장소 생성 (예: `honam-bp-safety-check`)
   - **Public** 권장 → GitHub Actions 무료 시간 무제한 (Secrets는 공개 저장소에서도 비공개로 유지됩니다)
   - 비공개(Private)면 무료 Actions 2,000분/월 제한이 있어 5분 Cron이 한도를 넘길 수 있습니다 → 이 경우 `.github/workflows/push-scheduler.yml`의 cron을 `*/15 * * * *`로 바꾸세요.
2. 이 폴더(`android-safety-app` 안의 내용)를 저장소 루트에 업로드/푸시
   - ⚠ `app/google-services.json`, `app/release.keystore` 는 `.gitignore`에 들어 있어 올라가지 않습니다. 절대 직접 커밋하지 마세요.
3. 저장소 **Settings → Secrets and variables → Actions → New repository secret** 에 등록:
   | Secret 이름 | 값 |
   |---|---|
   | `GOOGLE_SERVICES_JSON` | Firebase에서 받은 `google-services.json` **파일 내용 전체**를 복사해 붙여넣기 |
   | `FIREBASE_SERVICE_ACCOUNT` | Firebase 콘솔 → 프로젝트 설정(⚙) → **서비스 계정** → **새 비공개 키 생성** → 받은 JSON 파일 내용 전체 |
   | (선택) `KEYSTORE_BASE64` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD` | 릴리스 서명 키가 있을 때만. 없으면 디버그 키로 서명해 설치 가능한 APK가 나옵니다 |
4. 저장소 **Settings → Actions → General → Workflow permissions** 을 **Read and write permissions** 로 저장 (스케줄러가 25일마다 저장소 활동 유지 커밋을 하기 위함)

---

## 5단계. APK 만들기 + 다운로드 링크 만들기

1. 저장소 **Actions** 탭 → **호남안전ON APK 빌드** → **Run workflow** → `build_type` = `debug` → 실행
2. 3~5분 뒤 완료 → 실행 결과 화면 맨 아래 **Artifacts → `honam-bp-safety-check-apk`** 다운로드 (zip 안에 `app-debug.apk`)
3. **APK 다운로드 링크 만들기 (무료 호스팅: GitHub Releases)**
   - 방법 A(자동): 저장소에서 태그 `v1.0` 을 만들면(`git tag v1.0 && git push origin v1.0`) 같은 워크플로가 **Releases에 APK를 자동 첨부**합니다.
   - 방법 B(수동): 저장소 오른쪽 **Releases → Draft a new release** → 태그 `v1.0` → 방금 받은 `app-debug.apk` 업로드 → 게시
   - 게시된 APK 파일 우클릭 → **링크 주소 복사** → 앱의 **[지사·소팀장] 탭 맨 위 'APK 배포 링크'** 칸에 붙여넣고 저장
   - 이후 모든 가입/초대/배포 문자의 ①번 항목에 이 링크가 자동으로 들어갑니다.

---

## 6단계. 첫 사용 순서

1. **앱 설치**: 위 APK 링크를 폰 브라우저에서 열어 다운로드 → 설치 시 "출처를 알 수 없는 앱 설치 허용" 확인 → 첫 실행 때 **알림 권한 "허용"**
2. **마스터 로그인**: [마스터] 탭 → 이름 + 핸드폰번호 + 비밀번호
3. **본부 관리자(최대 3명) 등록·초대**: [본부 관리자] 탭 → [＋ 추가] → 이름+핸드폰번호(+선택 PIN 4자리) → 자동으로 뜨는 **[초대 링크 보내기]** → 문자(SMS) 또는 카카오톡/공유
4. **소팀장 등록·초대**: [지사·소팀장] 탭 → [＋ 지사] → 소팀장 명칭(`남원소팀장`) + 핸드폰번호(+선택 PIN) → 저장 직후 **[팀장 배포 링크]** 로 초대 문자 발송
5. **가입 신청 → 마스터 승인**:
   - 초대받은 사람이 링크 탭 → 앱의 해당 가입 탭이 열림(입력칸은 빈칸) → **직접 입력**:
     - 소팀장: 소팀명(`남원BP소팀`) + 이름/명칭(`남원소팀장`) + 핸드폰번호(+PIN)
     - 본부: 이름 + 핸드폰번호(+PIN)
   - 일치하면 승인 대기(PENDING)로 접수 → 마스터 화면 맨 위 **승인 대기 요청**에 표시 → 번호 일치 확인 후 **[승인]**
   - 소팀장은 승인 전까지 "마스터 승인 대기 중입니다" 화면만 보이고, **승인되는 즉시 실시간으로** 설정 화면으로 바뀝니다
6. **소팀장: 차량 등록 + 가입 링크** — [차량 관리] → [＋ 차량]:
   - 호출부호 `592호` + 담당지역 `무주` + 대상자 핸드폰번호(+선택 PIN) → 저장 → 카드의 **[가입 링크 보내기]** → 문자/카톡 발송
   - 차량 카드에 **가입 완료 · 앱 연결됨 / 미가입 · 설치 대기** 상태가 표시됩니다
7. **대원: 가입** — 문자 링크 탭 → [차량 가입/입장] 탭 → **직접 입력**: 소팀명(`남원BP소팀`) + 호출부호(`592호`) + 핸드폰번호(+PIN)
   - 지사팀장이 사전 등록한 `소팀명 + 호출부호 + 핸드폰번호`와 일치해야만 가입됩니다. (불일치 시 즉시 차단)
8. **소팀장: 매일 다른 알림 시각 + 안전 문구 설정** — [안전 점검스케줄]:
   - 범위(예: `04:00` ~ `06:00`) + 안전 문구 입력 → **[7일치 랜덤 시각 생성]** 또는 날짜별 [시각·안전 문구 설정]
   - 안전 문구는 **[＋ 문구 추가]** 로 **최대 7개**, 길게 써도 됩니다(최대 500자·줄바꿈 가능). 맨 아래 [점검 항목 관리 펼치기]에서 공통 체크리스트 항목을 관리합니다.
   - **[템플릿 불러오기]**(폭설/결빙·빙판/한파/비·미끄럼/야간·심야) 또는 **[템플릿으로 저장]**
   - 전날과 같은 시각은 경고가 뜨고 저장 버튼이 꺼집니다. 미제출 재알림 간격(기본 5분)·최대 횟수(기본 6회)도 여기서 조정
9. **대원: 매일 제출** — 정해진 시각에 알림 → 탭 → 오늘의 안전 메시지 화면:
   - **BP근무자 이름** 직접 입력 (매일 새로!)
   - **안전 문구 1~5개 각각 체크박스** 모두 체크
   - 체크리스트 항목 모두 체크 + 특이사항 메모(선택)
   - **날씨·환경** 선택 (폭설/결빙·빙판이면 **현장 사진 촬영/첨부 필수**)
   - 입력칸에 정확히 **`확인완료`** 입력 → [제출하기] 활성화 → 제출
   - 제출 완료 후에도 본인 기록만 보입니다(다른 차량 결과 비노출)

---

## 매일 자동 알림은 어떻게 도나요?

```
소팀장이 앱에서 날짜별 시각·안전 문구 저장 (Firestore daily_schedules)
        │
        ▼
GitHub Actions Cron (5분마다 push-scheduler.yml → scheduler/dispatch_pushes.py)
        │ 1) 오늘 status=scheduled 스케줄의 시각이 되면 → 지사 활성 차량 전원에게 푸시
        │ 2) 이후 5분마다: 오늘 아직 제출(submissions 문서 없음) 안 한 차량에게만 [재알림 N차] (최대 6회)
        ▼
FCM → 폰 알림(탭하면 앱 체크리스트 화면으로 바로 진입) + 로컬 백업 알람(AlarmManager)
        ▼
대원 제출 → 소팀장 [오늘 현황]에 즉시 표시(미제출 차량은 [전화] 버튼) → 본부/마스터 [현황]·[발송 로그]
```

- **정직한 한계**: GitHub Actions 무료 Cron은 **최소 5분 간격**이고 혼잡 시간에는 몇 분 지연될 수 있습니다.
  - 그래서 1차 발송에는 180분(3시간) 허용 창이 있고, 차량 앱은 앞으로 7일치 **로컬 백업 알람**을 함께 예약해 둡니다(앱을 한 번이라도 연 폰).
  - 정확한 5분 간격이 꼭 필요하면 무료 **Cloudflare Workers Cron** 대안이 있습니다 → [ARCHITECTURE.md](ARCHITECTURE.md)
  - GitHub은 **60일 동안 저장소 활동이 없으면 예약 워크플로를 자동 중지**합니다 → 스케줄러 워크플로가 25일마다 `keepalive.txt` 를 자동 커밋해 이를 막습니다. (그래도 Actions 탭에서 꺼졌으면 워크플로 우측 `Enable workflow` 클릭)

---

## 주의사항 (꼭 읽어주세요)

- **무료 한도**: Firestore Spark는 하루 **읽기 50,000 / 쓰기 20,000 / 삭제 20,000, 저장 1GiB, 네트워크 전송 10GiB/월**까지 무료입니다 — 차량 10대·사진 매일 첨부 기준으로도 한 달 사용량은 한도 안에 충분히 들어옵니다(계산은 ARCHITECTURE.md). 차량 수가 크게 늘면 사진 보관 기간을 줄이세요.
- **사진**: Firestore 문서 1MB 한도 때문에 긴 변 800px·JPEG 압축(약 60~150KB → Base64 약 8~20만 자)으로 저장합니다. 압축 후에도 600,000자를 넘으면 다시 촬영/선택하라는 안내가 뜹니다.
- **PIN은 '선택'**: PIN은 앱 화면에서의 잠금이며, 규칙 엔진은 해시 계산을 할 수 없어 PIN 입력을 서버에서 100% 강제하지는 못합니다(마스터 비밀번호는 규칙이 해시를 직접 비교해 강제). 소팀장/차량 PIN을 꼭 설정해 두는 것을 권장합니다. 외부 공개 전에는 Phone Auth(OTP) 전환을 권장합니다 → ARCHITECTURE.md.
- **본부 관리자 3명 상한**은 Firestore 카운터 문서(`meta/hq_counter`)로 규칙에서 강제됩니다. 콘솔에서 수동으로 `hq_admins`를 추가하면 카운터와 어긋나니 앱(마스터 화면)으로만 등록하세요.
- **초대 링크에는 개인정보가 없습니다**: `honambpsafety://join?tab=vehicle`, `honambpsafety://join-admin?tab=admin` — 링크는 해당 탭만 열고 입력칸은 빈칸입니다. 문자 본문에 적힌 소팀명·호출부호·번호를 받는 사람이 **직접 입력**합니다.
- **마스터 계정 해시**는 README·코드·저장소 어디에도 실제 값으로 적지 마세요. Firebase 콘솔에서만 관리합니다.
- **상표**: ADT캡스 공식 로고·브랜드 컬러는 사내 안전관리 목적으로 사용했습니다. 외부 배포 시 상표권·회사 내부 사용 범위를 확인하세요.

---

## 빌드 검증 상태 (솔직한 안내)

- 이 프로젝트는 **작성 환경에 Java/Android SDK가 없어 실제 Gradle 빌드를 실행하지 못했습니다.**
- 검증한 것: `scheduler/dispatch_pushes.py` 파이썬 문법(`ast.parse`·`--help` 실행), 모든 YAML/JSON/XML 파일 문법, Kotlin 파일 괄호·패키지·참조 일관성 검사, 리소스 PNG(ADT 로고·런처 아이콘·로그인 배경) 생성 확인.
- 검증 못 한 것: Kotlin 컴파일·리소스 병합·실제 APK 동작.
- 첫 GitHub Actions 빌드에서 오류가 나면 Actions 로그의 빨간 줄(오류 메시지)을 그대로 알려 주시면 바로 고칠 수 있습니다. (의존성 버전은 2025년 초 안정 버전 기준: AGP 8.7.3 / Gradle 8.9 / Kotlin 2.0.21 / Compose BOM 2024.12.01 / Firebase BOM 33.7.0 / JDK 17)

---

## 변경 이력
- **v1.2.23 (versionCode 36)** — 2027-01-01: 🚨 긴급 안전 메시지(즉시 발송 · 타이핑 확인 팝업 · 3분×10회 반복 푸시 · 즉시발송처리 결과 일별/삭제) · 구버전 업데이트 안내 푸시(1시간×최대 5회) · appVersion 기록/표시 · 다중 체크리스트 `완료 N/M`·1줄 컴팩트 행 · 마스터·본부 안전 점검스케줄 알림 발송 폼 · 소팀장별 그룹 체크 · 발송 차량 2열 그리드 · 웹앱 `APP_VERSION="1.2.23"` / `sw.js` 캐시 `honam-safety-on-pwa-v1223-1`
- **v1.2.22 (versionCode 35)** — 2027-01-01: 접힘 카드 정리(`뉴스 미시청` 숨김 · `● 로그인됨`/`로그아웃됨` 배지) · GPS 꺼짐 차량 `[📍 GPS 켜기 알림]` 푸시 1회(`gpsNoticePending` → `호남안전ON · 위치(GPS) 허용 요청`, `dispatch_pushes.py` 4단계 · GPS 허용 시 자동 해제) · 차량 **필수 권한 게이트**(알림·GPS 허용 전 홈 진입 차단 · [다시 확인] · denied 단계별 안내 + Android [앱 설정 열기]) · 홈 상단 [🔔 알림 켜기]/[📍 GPS 켜기] 배너 + 어디서 켜는지 단계별 안내 · 구버전(미갱신) 표시 통일 · 웹앱 `APP_VERSION="1.2.22"` / `sw.js` 캐시 `honam-safety-on-pwa-v1222-1`
- **v1.2.21 (versionCode 34)** — 2027-01-01: **현황 차량 카드 컴팩트 아코디언**(기본 접힘 요약 2줄 · ▼ 펼침 · [전체 펼치기]/[전체 접기], 웹·Android) · **점검 관리 항목 [삭제]** + 확인 팝업(`checklist_templates` delete 규칙: 마스터·본부·소팀장) · **차량 권한 상태**(알림·GPS) 기록·표시(접힘: `알림 꺼짐`/`GPS 꺼짐` 경고 칩 · 펼침: `권한 상태` 줄 + [권한 켜기 안내 복사]) · **[재로그인 알림]** 버튼 + 로그아웃/[기기 초기화] 시 `reloginNoticePending` 재로그인 안내 푸시 1회(`호남안전ON · 재로그인 필요`, `dispatch_pushes.py` 3단계) · 차량 가입 안내 문자에 `[알림 허용]`·`[위치(GPS) 허용]` 필수 안내 · 안전뉴스 목록 중복 `5/5 날씨·기상 안전뉴스` 카드 제거(영상 `1/4~4/4` 만 · 홈 맨 위 GPS 날씨 카드 유지) · 웹앱 `APP_VERSION="1.2.21"` / `sw.js` 캐시 `honam-safety-on-pwa-v1221-1`
- **v1.2.20 (versionCode 33)** — 2027-01-01: **1차량 = 1기기 잠금** — 처음 로그인한 기기 1대에 차량 고정(`boundDeviceId` · `boundAt`) · 다른 기기 로그인·세션 복원 즉시 차단 + 안내 · 차량 본인은 최초 1회만 기기 고정 가능(이후 덮어쓰기 DENY, `firestore.rules`) · 소팀장/본부/마스터 차량 카드 **`[기기 초기화]`** + `기기 고정됨`/`기기 미연결` 배지 · 차량 번호 변경 시 기기 고정 해제 · 차량 초대 문자 `[차량 BP용 웹앱 열기]` · 웹앱 `APP_VERSION="1.2.20"` / `sw.js` 캐시 `honam-safety-on-pwa-v1220-1`
- **v1.2.19 (versionCode 32)** — 2027-01-01: **블랙박스 정기점검 미제출 자동 팝업을 매월 15일~말일로 변경** — 작성·업로드는 매월 1일~말일 그대로 가능(이상 시 미리 등록 가능) · 매월 1~2일 팝업은 사다리(매월) + 차량용 소화기(1·4·7·10월)만 · 3~14일 팝업 없음 · 블랙박스 항목에 `펌웨어 업데이트 확인 후 등록해 주세요 (이상 시 언제든 미리 등록 가능)` 안내 표시 · 이미 제출한 항목은 제외 · 웹앱 `APP_VERSION="1.2.19"` / `sw.js` 캐시 `honam-safety-on-pwa-v1219-1`
- **v1.2.18 (versionCode 31)** — 2027-01-01: 차량 등록/수정에 **통화 가능 번호(선택 · 📞 전화 연결용 · `contactPhone`)** 추가 — 로그인 번호 라벨을 **`블루넷(로그인) 번호 (필수 · 가입 인증 기준)`** 로 명확히 하고(로그인 인증은 기존 `phone` 그대로), 별도 칸 + `[📇 주소록에서 불러오기]`(통화 가능 번호 전용) 제공 · 📞 전화 버튼은 `contactPhone`이 있으면 그 번호로, 없으면 `phone`으로 `tel:` 연결 · 현황/차량 관리 카드에 `통화: 010-XXXX-XXXX` 표시 · `firestore.rules` vehicles create/update 에 `contactPhone` 검증 추가(null/빈 문자열 또는 0으로 시작 8~11자리) · 가입 안내 문자 로그인 번호는 `phone` 유지 · 모달/다이얼로그 맨 위·맨 아래 가려짐 수정(Android `SafeDialog` + 웹 `.modal` safe-area/100dvh/flex 스크롤) · 삭제된 회차 제출이 새 회차에 붙던 버그 수정(`scheduleId` 엄격 매칭 + `createdAt` 이전 제출 제외) · Android 요청 리스트 `CancellationException` 에러 배너 제거 · 웹앱 `APP_VERSION="1.2.18"` / `sw.js` 캐시 `honam-safety-on-pwa-v1218-1`
- **v1.2.17 (versionCode 30)** — 2027-01-01: 고정 브랜드 표기 통일 — `ADT캡스 남원지사 안전관리` → **`ADT캡스 호남BP팀`** (웹앱 로그인 상·하단 · 설치 페이지 · PWA 매니페스트 설명 · Android 로그인 하단) · 소팀명 예시(`남원BP소팀`)·날씨 기본 위치(`남원(기본)`)·패키지명은 유지 · 웹앱 `APP_VERSION="1.2.17"` / `sw.js` 캐시 `honam-safety-on-pwa-v1217-1`
- **v1.2.16 (versionCode 29)** — 2027-01-01: 안전뉴스 공식 방송사 영상 3건 → **4건** 확대(+ 🌤️ 날씨·기상 안전뉴스 = **안전뉴스 5건** · `1/5`~`5/5`) · 하루 시청 목표 4건(`안전뉴스 X/4건 (Y회)` · `오늘 시청 n/4건`) · `update_safety_news.py` 최대 4건 · Firestore 규칙 `items.size() <= 4` · 신규 4번째 영상 YTN 「새해 첫날 한파 속 온수관 파열...눈길 교통사고도」 · 웹앱 `APP_VERSION="1.2.16"` / `sw.js` 캐시 `honam-safety-on-pwa-v1216-1`
- **v1.2.15 (versionCode 28)** — 2027-01-01: 안전뉴스 영상 상단 제목 잘림 수정(`YoutubePlayerActivity` 인셋 패딩 · 세로 중앙 배치 · 전체화면 시 인셋 해제) · 요청 리스트 날짜 선택기(◀ 이전날 · 날짜 달력 · 다음날 ▶ · 오늘 · 선택 날짜만 실시간 구독, 웹+Android) · 웹앱 `APP_VERSION="1.2.15"` / `sw.js` 캐시 `honam-safety-on-pwa-v1215-1`
- **v1.2.14 (versionCode 27)** — 2027-01-01: 안전뉴스 영상 검은 화면 수정(Compose Dialog 제거 → 순수 View `YoutubePlayerActivity`) · 상단 헤더 중복 표시 제거(`전휴성 · 전휴성` → `전휴성` · `joinDistinct` 공통 헬퍼 — Android·웹) · 차량 가입 안내 문자 템플릿 개편(웹앱 전용 링크 · 방금 지정한 PIN만 포함 · [주요 메뉴 안내])
- **v1.2.13 (versionCode 26)** — 2027-01-01: 안전뉴스 영상 재생 수정(`player.html`+IFrame API+오류 폴백+로딩 안내, 웹 모달 보강) · 정기점검 통합 미제출 팝업(매월 1~2일 · 블랙박스·사다리 매월 + 소화기 1·4·7·10월 · 오늘 그만 보기)
- **v1.1.1 (versionCode 12)** — 2026-12-31
    - **안전 뉴스 시청 횟수 기록·관리자 표시**: 차량이 `안전뉴스` 탭에서 **`▶ 공식 영상 재생`**을 눌러 실제 재생 모달/플레이어를 열 때마다 Firestore **`news_views/{date}_{branchId}_{vehicleId}`** 에 `viewCount` +1, `videoIds`(중복 제거), `lastViewedAtMs`(숫자), `lastVideoTitle` 을 기록합니다(재생 열람 횟수 기준 — UI에 작은 안내 문구 표시). 소팀장 **`오늘 현황`** 및 마스터·본부 **`현황`** 탭의 각 차량 카드에 **`안전뉴스 X/3건 (Y회)`** 배지(0회면 회색 `안전뉴스 미시청`, 1건 이상 파란/초록 배지)와 최근 시청 시각·제목을 표시하며, 일별·월별 엑셀(CSV)에 **`안전뉴스 시청(건/회)`** 열을 추가했습니다.
    - **주행 중 영상 시청 자동 차단(B안)**: `▶ 공식 영상 재생`을 누르면 2단계 안전 체크를 거칩니다. ① 웹 `navigator.geolocation.getCurrentPosition` + `coords.speed`(m/s→km/h) / Android `LocationManagerCompat.getCurrentLocation`(GPS→NETWORK, `ACCESS_COARSE_LOCATION`·`ACCESS_FINE_LOCATION`)로 속도를 측정해 **15km/h 이상이면 재생을 즉시 차단**하고 빨간 경고 팝업(현재 감지 속도 km/h 표시)을 띄웁니다. ② 실내·터널·위치 권한 거부·속도 `null` 등으로 확인할 수 없으면 **`현재 이동 속도를 확인할 수 없습니다. 안전한 곳에 정차 중인가요?`** 모달 + **`네, 정차 중입니다 (운전 중 아님)`** 체크를 해야만 `[영상 재생]` 버튼이 활성화됩니다. Android는 권한 거절·`SecurityException`·타임아웃 모두 크래시 없이 이 폴백으로 넘어갑니다.
    - **`firestore.rules`**: `news_views/{docId}` 규칙 추가 — 차량 본인만 자기 문서 get/create/update(`viewCount == 이전 + 1` 강제, 다른 차량·다른 지사·다른 문서 ID는 403), 마스터·본부는 전체 get/list/delete, 소팀장은 자기 지사 문서만 get/list.
    - **차량 재입장 버그 수정**: `자동 로그인` OFF 상태에서 기존 차량 바인딩(`bindings/{uid}` role=vehicle)이 남아 있을 때 `[가입/입장]`을 다시 누르면 `vehicles` 목록 조회가 규칙상 403(`PERMISSION_DENIED`)으로 막히던 문제를, 로그인/입장 시도 전 자기 바인딩을 먼저 삭제(`clearOwnBindingBeforeLogin` / `clearOwnBinding`)해 해결했습니다(웹앱·Android 공통). 차량 로그인 화면의 권한 오류 안내 문구도 원인을 알 수 있게 다듬었습니다.
    - 웹앱 `sw.js` 캐시 `honam-safety-on-pwa-v111-1`, `APP_VERSION = "1.1.1"`.
    - `system_config/app_release`: `latestVersionCode = 12`, `latestVersionName = "1.1.1"`, `updatedAt` 은 **숫자(epoch millis, integerValue)** 로 기록.
- **v1.1.0 (versionCode 11)** — 2026-12-31
    - **차량 화면 4개 탭 분리(관리자 메뉴 0%)**: **`홈`**(오늘 대표 알림 시각 · 🔔 알림 받기(끄기 불가) · 오늘의 안전 메시지 카드(탭하면 안전체크 탭으로 이동, 미제출 회차가 1건이면 바로 작성창) · 오늘 회차별 제출 현황 요약) / **`안전체크`**(오늘 받은 알림 회차별 카드 목록 — `☀ 주간`·`🌙 야간` 배지 · 발송 시각 · 문구 요약 · 상태 배지. 미제출 카드는 **[▶ 안전체크 작성하기]**, 제출 완료 카드는 **[보기 / 수정]** → 작성·보기·수정 모달) / **`안전뉴스`**(오늘의 안전 뉴스 공식 방송사 영상 2~3건 · `※ 출발 전·정차 중에만 시청해 주세요`) / **`제출기록`**(내 최근 제출 기록).
    - **알림 회차별 독립 제출**: 그날 첫 예약(`{branchId}_{date}`)은 기존 하루 1건 문서 `{branchId}_{date}_{vehicleId}` 그대로(호환 유지), 추가 예약(`{branchId}_{date}_{HH:mm}`)은 `{branchId}_{date}_{HHmm}_{vehicleId}` 에 제출합니다. 제출 문서에 `scheduleId`·`scheduledTime` 을 저장하며, 새 알림 회차가 오면 `안전체크` 탭에 새 카드가 생기고 `BP근무자`는 다시 빈칸으로 시작합니다.
    - **`firestore.rules`**: 차량 본인이 회차 문서(`{branchId}_{date}_{HHmm}_{vehicleId}`)를 생성·수정·조회할 수 있게 `validVehicleSubmissionId()` 추가(다른 차량·다른 지사·잘못된 문서 ID는 그대로 차단).
    - **`scheduler/dispatch_pushes.py`**: 5분 재알림 시 **그 회차**의 제출 문서 존재 여부로 미제출을 판정 — 오전에 제출해도 오후·야간 새 알림은 정상 발송·재알림됩니다. 회차별 `push_logs` ID 접미사(`_{HHmm}`)와 웹 푸시 `tag` 분리.
    - **현황·CSV**: 하루 여러 회차 제출이 있으면 차량별 최신 제출로 상태를 요약하고 `회차별 제출` 줄을 추가 표시(웹·Android), CSV 는 회차별 한 줄씩 내보내기(제출 1건이면 기존과 동일).
    - 웹앱 `sw.js` 캐시 `honam-safety-on-pwa-v110-1`, `APP_VERSION = "1.1.0"`.
    - `system_config/app_release`: `latestVersionCode = 11`, `latestVersionName = "1.1.0"`, `updatedAt` 은 **숫자(epoch millis, integerValue)** 로 기록.
- **v1.0.9 (versionCode 10)** — 2026-12-31
    - **`오늘의 안전 메시지 (N개)` 카드 클릭 → 체크리스트 이동**: 카드 전체를 클릭 가능하게(커서/리플 + `눌러서 체크리스트로 이동` 안내) 만들고, 누르면 아래 해야 할 체크리스트(`BP근무자` + `① 안전 문구 확인 체크` + `⑤ 확인완료`)로 부드럽게 스크롤하고 잠깐 테두리로 강조합니다(Android `animateScrollTo` / 웹 `scrollIntoView`). 제출 완료 화면에서는 제출 결과 카드로 이동합니다.
    - **소속 팀명 기반 소팀장 호칭**: 차량 화면의 `지사팀장` 문구를 로그인한 차량의 소속 팀명으로 자동 치환합니다. `managerRoleLabel(branchName)` — `남원BP소팀` → `남원BP소팀장`, `남원BP팀` → `남원BP팀장`, `남원` → `남원 소팀장`, 빈 값 → `소팀장` (조사 `이/가`도 받침에 맞게 자동). 예: `남원BP소팀장이 오늘 보낸 안전 문구입니다.`
    - **알림 끄기 버튼 제거(알림 고정)**: 웹 푸시 카드에서 `알림 끄기 (이 기기)` 버튼과 `disableWebPush` 를 삭제했습니다. 이미 구독된 기기에는 `✅ 알림 수신 중 (필수 안전 알림)` 배지와 `안전 확인 알림은 앱 안에서 끌 수 없습니다.` 안내만 표시합니다(안드로이드 차량 화면에는 원래 알림 끄기 버튼이 없어 그대로 유지).
    - **웹앱 새 버전 자동 업데이트 팝업**: 새 서비스워커가 설치·대기 상태가 되면(기존 서비스워커가 페이지를 제어 중일 때) `🔄 새 버전이 업데이트되었습니다` 팝업을 자동으로 띄웁니다. **[업데이트 적용]** → 대기 중인 서비스워커에 `SKIP_WAITING` 전송 → `controllerchange` 시 자동 새로고침(로그인 세션 유지, `reloading` 플래그로 1회만) / **[나중에]** → 팝업 닫음. 페이지 진입 시 + 앱으로 돌아올 때(`visibilitychange`) `reg.update()` 로 새 버전을 확인합니다. 새 서비스워커는 첫 설치일 때만 바로 활성화(`skipWaiting`)하고, 버전 교체 시에는 [업데이트 적용]을 기다립니다.
    - 웹앱 `sw.js` 캐시 `honam-safety-on-pwa-v109-2`, `APP_VERSION = "1.0.9"`.
    - `system_config/app_release`: `latestVersionCode = 10`, `latestVersionName = "1.0.9"`, `updatedAt` 은 **숫자(epoch millis, integerValue)** 로 기록.
- **v1.0.8 (versionCode 9)** — 2026-12-31
    - **소팀장 `알림 시간표` 개편**: 맨 위 **`스케줄 시작`** 예약 폼 — ① 날짜 선택(오늘부터, `이전 날` 버튼 비활성·달력은 과거 날짜 선택 불가) ② 발송 시각(주간·야간 제한 없이 자유 선택, `06:00~17:59 ☀ 주간` / `18:00~05:59 🌙 야간` 배지 자동 표시 + 빠른 시각 칩) ③ 안전 문구 최대 5개(템플릿 불러오기/저장 유지) → **[스케줄 시작]** 을 누르면 `daily_schedules` 에 `status = "scheduled"` 로 등록합니다. 하단 **`요청 리스트`** 는 등록한 예약을 날짜·주간/야간 배지·발송 시각·문구 요약·상태(예정/발송 완료/놓침) 카드로 보여 주며, 발송 전(`scheduled`) 예약은 **`취소`**(확인 팝업)로 삭제할 수 있습니다. 기존 `7일치 랜덤` 은 `보조 · 7일치 랜덤 자동 생성` 접기 버튼으로 유지합니다.
    - **같은 날 여러 건(주간·야간) 예약**: 그날 첫 예약은 기존 문서 ID `{branchId}_{YYYY-MM-DD}`, 추가 예약은 `{branchId}_{YYYY-MM-DD}_{HH:mm}` 로 저장합니다. `dispatch_pushes.py` 는 `date` + `status` 로 조회하므로 100% 호환되고 기존 문서 ID는 바뀌지 않습니다. 차량 화면(Android·웹앱)은 그날 목록에서 발송분 우선·가장 가까운 예정 순으로 대표 예약을 골라 문구를 보여 줍니다.
    - **`PERMISSION_DENIED` 오류 수정(Firestore 규칙 v1.0.8 게시)**: 일정이 아직 없는 날짜 문서를 `get` 하면 규칙이 `resource.data` 를 읽다 평가 오류를 내 403을 돌려주던 문제를 `resource == null` 허용으로 고쳐, 없는 문서는 404('미설정')로 정상 응답하게 했습니다. 추가로 같은 날 추가 슬롯 ID 생성, 소팀장의 발송 전(`status != "sent"`) 예약 삭제(취소), 차량의 같은 지사 일정 목록 조회를 허용했습니다(발송 완료 문서 수정·삭제, 다른 지사 문서 접근은 그대로 차단).
    - 웹앱 `sw.js` 캐시 `honam-safety-on-pwa-v108-2`, `APP_VERSION = "1.0.8"`.
    - `system_config/app_release`: `latestVersionCode = 9`, `latestVersionName = "1.0.8"`, `updatedAt` 은 **숫자(epoch millis, integerValue)** 로 기록.
- **v1.0.7 (versionCode 8)** — 2026-12-31
    - **차량 사진 = 특이사항 있을 때만(선택)**: 현장 사진 첨부는 평소 사진 없이도 제출되며 `특이사항·폭설/결빙 사진 (특이사항 있을 때만 첨부)`으로 표기합니다. 폭설·결빙을 고르거나 특이사항 메모를 적은 경우에만 안내 문구가 뜨고, 사진이 없어도 제출이 막히지 않습니다(`firestore.rules` 의 폭설/결빙 사진 강제 조건 제거).
    - **차량 사전 등록 즉시 사용**: 지사(소팀장)가 등록한 활성 차량(`vehicles`, `active == true`, 호출부호·핸드폰번호 일치)은 마스터·소팀장의 추가 승인 없이 바로 로그인·체크리스트를 사용합니다. 미등록 번호·호출부호 또는 비활성 차량은 그대로 차단됩니다(소팀명 입력은 선택).
    - **차량 화면 `오늘의 안전 뉴스` 추가(매일 자동 교체)**: Firestore `system_config/safety_news` 문서(`date`, `updatedAt`, `items[]` 최대 3건 — `title`, `source`, `youtubeUrl`, `videoId`, `summary`, `region`)를 **실시간 구독**해 차량 화면의 `오늘의 안전 뉴스` 카드 → **`▶ 오늘의 안전 뉴스 보기`** 다이얼로그에 출처·지역·제목·한 줄 요약 카드와 **`▶ 공식 영상 재생`**(공식 유튜브 임베드 WebView 재생 + `유튜브 앱·브라우저에서 열기` 폴백) 버튼을 표시합니다. 상단에 **`※ 출발 전·정차 중에만 시청해 주세요`** 안전 문구를 항상 표시하며, 관리자 메뉴는 노출되지 않습니다. 서버 문서만 매일 새 영상으로 바뀌면 앱 업데이트 없이 즉시 새 영상으로 교체됩니다.
    - **웹 푸시(Web Push · VAPID) 기반**: 웹앱(`docs/app/`)에 `알림 받기` (차량 화면 중심·소팀장 화면 포함) 버튼과 `sw.js` `push`/`notificationclick` 핸들러를 추가했습니다. 구독 정보는 `web_push_subscriptions/{uid}`에 저장하며, `scheduler/dispatch_pushes.py`가 기존 Android FCM과 같은 시각에 `pywebpush`로 웹 푸시도 발송합니다. `scheduler/update_safety_news.py`(스케줄러에 통합)가 매일 공식 방송사 유튜브 뉴스 2~3건을 골라 `system_config/safety_news`를 자동 갱신합니다.
    - **Firestore 규칙(v1.0.7 게시)**: `system_config/safety_news` 공개 읽기(쓰기는 마스터만, `updatedAt is int`), `web_push_subscriptions/{uid}` 본인 쓰기·본인/마스터 읽기. 제출 규칙에서 폭설/결빙 사진 강제 조건을 제거해 사진은 특이사항 있을 때만 선택 첨부합니다.
    - **웹 푸시 VAPID 공개키**: `BK4zvm2xkv9eUsf8M3rtKadiSl2HFIOW4hf0O4GJ_qvH0ULw32yQkNvAVUhX37V0n934yHWvbQO2Q6pzvlLbUAY` (`docs/app/js/config.js`). **개인키는 저장소에 없으며** GitHub Actions Secret `VAPID_PRIVATE_KEY`로만 등록합니다(활성화 순서는 `/workspace/android-safety-app-ci/GITHUB_ACTIONS_활성화_체크리스트.md`).
    - **이어지는 버전(v1.0.6)의 내용**: 아이폰·업무폰 웹앱(PWA) + 안드로이드/아이폰 선택 페이지, 소팀장 재승인 팝업·내 PIN 변경, `최초 본부 관리자 등록` 삭제, 첫 화면 버전 표시.
    - `system_config/app_release`: `latestVersionCode = 8`, `latestVersionName = "1.0.7"`, `updatedAt` 은 **숫자(epoch millis, integerValue)** 로 기록.
- **v1.0.6 (versionCode 7)** — 2026-12-31
    - **로그인 화면 정리(호잇님 요청)**: 관리자 로그인 탭 하단의 `최초 본부 관리자 등록` 안내·버튼과 다이얼로그를 완전히 제거했습니다(본부 관리자(HQ)는 마스터가 `[본부 관리자]` 탭에서 직접 초대·등록만 가능). 로그인 화면 맨 아래에 `호남안전ON v1.0.6` 버전을 작게 표시합니다(웹앱은 `호남안전ON 웹앱 v1.0.6`).
    - **Firebase Hosting 전환(무료 Spark · 0원)**: `https://honam-safety-on.web.app/` (선택 페이지) · `https://honam-safety-on.web.app/app/` (웹앱) · `https://honam-safety-on.web.app/honam-safety-on.apk` (APK 직다운 — Hosting Spark 플랜은 `.apk` 실행 파일 직접 호스팅이 금지되어 `firebase.json` redirects 로 공개 `dist/honam-safety-on.apk` raw 주소에 301 연결). GitHub 아이디가 보이던 `github.io` 주소 대신 깔끔한 호남안전ON 전용 주소로 통일했습니다(`firebase.json` hosting public=`docs`, `JoinMessages.kt`·`config.js`·`docs/index.html` 링크 교체).
    - **안드로이드/아이폰·업무폰 선택 다운로드 페이지 + 아이폰 PWA 웹앱 (`docs/`)**: 접속 기기 자동 감지 선택 페이지와 웹앱(`docs/app/`: manifest·service worker·순수 HTML/CSS/ES Module + Firebase Web SDK CDN)을 추가했습니다. 웹앱은 마스터/본부/소팀장(오늘 현황·알림 시간표·차량 관리·체크리스트 일괄 예약·보안 잠금·PIN 변경)/차량(체크리스트·날씨·사진 800px 압축·`확인완료`·최근 제출 기록·`push_receipts` 수신 기록)을 지원합니다.
    - **차량 배포 링크 = 웹앱 우선**: 모바일키퍼 등 보안 앱이 업무폰의 APK 설치를 막는 상황을 대응해 `JoinMessages.forVehicle()` 기본 문구를 웹앱(`/app/`) 직행으로 바꿨습니다(안드로이드 개인폰은 선택 페이지에서 APK 가능 안내 한 줄 포함). `SendLinkDialog`에 링크 종류 칩(`차량용 웹앱`/`선택 페이지(전체)`/`안드로이드 APK`, 관리자 초대는 `선택 페이지(전체)`/`안드로이드 APK`/`아이폰 웹앱`)을 추가해 탭하면 문자 본문이 즉시 바뀝니다.
    - **소팀장 재승인 팝업**: 승인이 해제·거절·대기 상태인 소팀장은 로그인/진입 시 **`마스터 재승인이 필요합니다`** 팝업을 보고 **`재승인 요청하기`** 버튼으로 `approvalStatus = PENDING` 재승인을 요청합니다(`SafetyRepository.requestBranchApproval`, `firestore.rules` v1.0.6 허용). 로그인 화면은 거절 상태도 팝업을 볼 수 있도록 통과시킵니다.
    - **소팀장 내 PIN 변경**: 소팀장 화면 상단 **`PIN 변경`** 버튼 → 현재 PIN(해시 비교) 확인 → 새 PIN 4자리·확인 일치 검증 → `branches/{branchId}.managerPinHash` 를 SHA-256 해시로만 갱신(`SafetyRepository.changeManagerPin`, `firestore.rules`에서 `managerPinHash`+`updatedAt`만 변경 허용). 평문 PIN 은 어디에도 저장하지 않습니다.
    - **Firestore 규칙(v1.0.6 게시)**: ① 소팀장 본인 재승인 요청(`approvalStatus → PENDING` + 신청 기록만) ② 승인된 소팀장 본인 `managerPinHash`(64자리 hex)만 변경 허용.
    - `system_config/app_release`: `latestVersionCode = 7`, `latestVersionName = "1.0.6"`, `updatedAt` 은 **숫자(epoch millis, integerValue)** 로 기록.
- **v1.0.5 (versionCode 6)** — 2026-12-31
  - 🚨 **앱 실행 직후 종료(켜자마자 꺼짐) 오류 수정**
    - 원인: v1.0.4 배포 때 Firestore `system_config/app_release` 문서의 `updatedAt` 필드가 숫자(epoch millis)가 아니라 **Timestamp** 로 저장되어, 앱 시작 시 실시간 리스너(`observeLatestRelease`)가 `AppReleaseInfo.fromDoc` 안에서 `doc.getLong("updatedAt")` 을 호출하다 `RuntimeException: Field 'updatedAt' is not a java.lang.Number` 를 던져 앱 프로세스가 종료됐습니다. 실행 직후(로그인 화면/대시보드 진입 전) `app_release` 첫 스냅샷이 도착하는 순간 터지므로 기존 설치본(v1.0.3·v1.0.4) 모두 같은 증상이 났습니다.
    - 코드 수정: `Models.kt` 에 타입 관대 읽기 헬퍼(`DocumentSnapshot.safeLong/safeString/safeBool/safeTimestampMillis`)를 추가해 `updatedAt` 이 Long·Number·Timestamp·Date 어느 형태여도 밀리초 Long 으로 읽습니다. `AppReleaseInfo.fromDoc`·`SecurityPolicy.fromDoc` 등 모든 `fromDoc` 파싱을 이 헬퍼 + `runCatching` 으로 보강했습니다.
    - 리스너 보강: `observeLatestRelease`·`observeSecurityPolicy`·`observeBranches`·`observeBranch`·`observeHqAdmins`·`observeSecurityAuditLogs` 스냅샷 콜백(메인 스레드)의 파싱을 전부 `runCatching` 으로 감싸 서버 문서 필드 타입이 달라도 앱이 절대 종료되지 않습니다.
    - `restoreSession()`(자동 로그인 복원) 전체를 `runCatching` 으로 감쌌고, `saveAppRelease()` 에 `updatedAt` 을 반드시 숫자(밀리초)로 저장하라는 주석을 남겼습니다.
    - 서버 데이터(`system_config/app_release.updatedAt`)도 **숫자(밀리초)**로 정정해, 새 버전(v1.0.5)을 설치하기 전에 기존 앱(v1.0.3·v1.0.4)을 열어도 더 이상 종료되지 않고 v1.0.5 강제 업데이트 안내가 뜹니다.
- **v1.0.4 (versionCode 5)** — 2026-12-31
  - ✨ **체크리스트 탭 → 일괄 발송(예약)**: 발송 날짜(오늘/내일/모레, 전날·다음날)와 시각(TimePicker + 빠른 선택 `04:00`~`06:00`), 사용 중인 체크리스트 항목을 체크박스로 일괄 선택(전체 선택/해제, 기본 전체), 추가 공지(선택)를 정해 **선택한 소팀(기본 활성 소팀 전체)에 한 번에 예약 발송**
  - 대상은 개별 차량 선택 없이 **선택 소팀이 관리하는 활성 호출부(차량) 전체에 동일하게 발송**(화면·확인 다이얼로그에 소팀별 호출부 수 N대·총 M대 표시). 저장 형식은 기존 `daily_schedules`(`status=scheduled`, `safetyMessages` 최대 5개)와 100% 호환 — 5개 초과 선택 시 앞 4개 + 나머지 1개 통합 문구로 저장
  - ✨ **일자별 차량 푸시 수신 현황**(마스터·본부 `현황` 탭): 날짜별 지사·호출부별로 `예정 시각 · 실제 수신/열람 시각 · 제출 여부`와 상태 배지(`제출 완료` / `수신됨(미제출)` / `발송됨(수신 대기)` / `미발송`), 상단 요약(`대상 N대 · 수신 X대 · 제출 Y대 · 미수신 Z대`)
  - ✨ **푸시 수신 기록 `push_receipts/{date}_{branchId}_{vehicleId}`**: 차량 앱이 FCM을 실제 수신(`onMessageReceived`, source=`fcm`) · 알림을 눌러 열었을 때(`notification_tap`, 열람 시각 `openedAtMs`) · 체크리스트 화면을 열었을 때(`app_open`) 기록. 백그라운드 시스템 알림은 `onMessageReceived`가 불리지 않으므로 수신 기록이 없으면 솔직하게 `발송됨(수신 대기)`로 표시
  - 🛡 **차량(호출부) 역할 격리 강화**: 차량 로그인은 본인 체크리스트·알림·제출 화면만 보이며(관리자 메뉴 없음), `firestore.rules`에서 차량 역할의 `branches`(자기 지사 1건만) · `vehicles`(본인 문서만) · `hq_admins` · `safety_templates` · `meta/hq_counter` 조회를 차단. `push_receipts` 규칙 추가(차량은 본인 문서만 생성·보강, 조회는 마스터·본부·같은 지사 소팀장)
  - 📊 **일별·월별 엑셀(CSV) 다운로드**(마스터·본부 `현황` 탭 · 지사팀장 `오늘 현황` 탭): `일별 엑셀`/`월별 엑셀` 선택 + 날짜(◀ 이전날 / 다음날 ▶) 또는 월(◀ 이전 달 / 다음 달 ▶) 선택. 파일명 `호남안전ON_안전점검_2026-12-31.csv` / `호남안전ON_안전점검_2026-12.csv` (지사팀장은 `호남안전ON_안전점검_남원BP소팀_…csv`). UTF-8 BOM · BP소팀 열 유지 + `예정 발송 시각` · `수신 시각` · `수신 확인 방법` · `제출 상태`(제출 완료/수신 대기/미수신/미발송) 열 추가. 차량(호출부) 계정에는 다운로드 메뉴가 없습니다
  - 🔐 **로그인 정보 자동 기억(핀·비밀번호 제외)**: 마스터=이름·핸드폰번호, 관리자=소팀명·이름(명칭)·핸드폰번호, 차량=소팀명·호출부호·핸드폰번호와 마지막 로그인 탭을 기기(`safety_login_prefs`)에만 저장해 다음 로그인 때 자동으로 채움. PIN 4자리·비밀번호는 절대 저장하지 않아 로그아웃 후에도 항상 빈칸으로 시작하며, 초대 링크로 열린 경우에는 입력칸을 비워 직접 입력하게 유지
  - 🏷️ **지사 등록 입력칸 순서·라벨 통일**: `[＋ 지사]`/`수정` 창을 ① `소팀명 (필수)`(예: 광주BP소팀, 남원BP소팀 → `branches.name`) ② `소팀장 이름 (필수)`(예: 홍길동 → `managerTitle`) ③ `소팀장 핸드폰번호 (필수)` 순서로 정리. 지사 카드·승인 대기 목록·초대 문자(`JoinMessages.forManager`)·로그인 화면 라벨도 `소팀명` / `소팀장 이름` / `핸드폰번호`로 통일
  - 🗑 **지사 삭제 버튼 추가**(마스터·본부 `지사·소팀장` 탭 카드의 빨간 `삭제` → 확인 다이얼로그 `'OO소팀' 지사를 삭제할까요? 등록된 소팀장 권한도 함께 해제됩니다.` → `branches/{branchId}` 삭제, `firestore.rules` `branches` delete를 마스터·본부에 허용). 호출부(차량) 관리 탭의 `수정`·빨간 `삭제`(확인 다이얼로그 `'OO호' 차량을 삭제할까요?`) 버튼 점검·정리 — 차량(호출부) 본인에게는 수정·삭제 화면이 없습니다
- **v1.0.3 (versionCode 4)** — 2026-12-31
  - 🐛 소팀장 권한을 넣은 뒤 뜨는 초대 링크 문구에 APK 다운로드 링크가 `"(APK 다운로드 링크는 마스터에게 문의하세요)"` 안내로 바뀌어 들어가던 문제 수정
  - `getApkDownloadUrl()` 이 `system_config/app_distribution` → 없으면 `system_config/app_release` → 그래도 없거나 읽지 못하면 공개 저장소 직다운 링크(`DEFAULT_APK_DOWNLOAD_URL`) 순으로 찾도록 변경
  - `saveAppRelease()` 저장 시 `system_config/app_distribution.apkDownloadUrl` 도 같이 동기화 저장
  - 지사·소팀장 배포 링크 / 본부 초대 링크 / 차량 가입 링크 창을 열 때마다 최신 링크를 다시 확인하고 빈 값이면 직다운 링크로 폴백
- **v1.0.2 (versionCode 3)** — 2026-12-31
  - 🐛 마스터 로그인 직후 앱이 종료되던 문제 수정: `MasterDashboardScreen` 의 세로 스크롤 중첩(스크롤 안의 탭 화면이 또 `verticalScroll` 을 가져 무한 높이 제약 예외) 제거 — 상단 알림 영역만 최대 300dp 자체 스크롤, 탭 내용은 남은 높이(`weight 1f`) Box 로 분리
  - ✨ 자동 로그인 체크박스 추가(관리자·차량·마스터 폼, 기본 켜짐, 평문 비밀번호 미저장) + 앱 시작 시 자동 세션 복원(차단·점검 중·마스터 해시 변경 시 로그인 화면 복귀)
  - 🛡 `SafetyApp` 전역 크래시 캐처 + 다음 실행 시 "이전 오류 보고서 보기" 다이얼로그
  - 릴리스 빌드는 안정성을 위해 R8 축소를 끔(`isMinifyEnabled = false`) · `proguard-rules.pro` 규칙은 보강해 둠 · `lint.checkReleaseBuilds = false`
- **v1.0.1 (versionCode 2)** — 보안 강화·자동 차단·마스터 잠금 모드·인앱 자동 업데이트(R8 적용, 로그인 직후 크래시로 v1.0.2 로 대체)
- **v1.0.0 (versionCode 1)** — 최초 실운영 연결 이전 버전
