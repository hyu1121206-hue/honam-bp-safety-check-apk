# 호남BP안전체크 — 구조·데이터·보안·무료 한도 설계서

이 문서는 앱 내부 구조와 Firestore 스키마, 권한/승인 흐름, 알림 발송 설계, 보안 한계, 무료 한도를 정리한 기술 문서입니다.
처음 설정하는 방법은 [README.md](README.md)를 보세요.

---

## 1. 전체 구성

```
┌────────────────────────── 안드로이드 앱 (Kotlin + Compose + Material 3) ───────────────────────────┐
│  MainActivity : 알림 권한 요청 · 세션 복원 · 역할별 화면 라우팅 · 딥링크/알림 인텐트 처리             │
│  LoginScreen  : ① 관리자(본부/소팀장)  ② 차량 가입/입장  ③ 마스터(개발자)                           │
│  MasterDashboardScreen  ── 승인 대기 배너(본부+소팀장 통합) · 현황 · 지사/소팀장 · 본부 3명 · 로그 · 미리보기 │
│  HqDashboardScreen      ── 현황(일별·CSV) · 지사/소팀장 · 본부 관리자 · 체크리스트                   │
│  BranchManagerScreen    ── 승인 대기(실시간) · 오늘 현황(전화·CSV) · 알림 시간표 · 차량 관리 · 체크리스트   │
│  VehicleChecklistScreen ── 안전 문구 개별 체크 · 체크리스트 · 날씨/사진 · BP근무자 · '확인완료' · 기록    │
│  UserGuideDialog        ── 역할별 사용설명 + FAQ (앱바 [? 사용설명])                                  │
│  SafetyMessagingService : FCM 수신 → 알림(탭 시 체크리스트 진입)                                     │
│  LocalAlarmScheduler/SafetyAlarmReceiver/BootReceiver : 로컬 백업 알람(AlarmManager)                │
└────────────────────────────────────────────────────────────────────────────────────────────┘
                 │ Firestore SDK (익명 인증 uid + 보안 규칙)          ▲ FCM (알림+data)
                 ▼                                                   │
┌──────────── Cloud Firestore (Spark 무료) ────────────┐   ┌──────────────────────────────────────┐
│ hq_admins · branches · vehicles · bindings           │   │ GitHub Actions Cron  */5 * * * *       │
│ checklist_templates · safety_templates              │   │  └ push-scheduler.yml                  │
│ daily_schedules · submissions · push_logs            │◀──│      └ scheduler/dispatch_pushes.py    │
│ meta/hq_counter · system_config/{master_admin,       │   │          (firebase-admin, 서비스 계정)  │
│                   app_distribution}                   │   └──────────────────────────────────────┘
└───────────────────────────────────────────────────────┘
```

---

## 2. 역할 4단계 · 권한 매트릭스

| 기능 | MASTER (개발자 1명) | HQ (본부, 최대 3명) | BRANCH_MANAGER (소팀장) | VEHICLE (차량/대원) |
|---|---|---|---|---|
| 전제 조건 | `system_config/master_admin` 해시 일치 | `hq_admins` 문서 + `approvalStatus=APPROVED` | `branches` 문서 `managerActive` + 등록 번호 일치 + **`APPROVED`** | `vehicles` 문서 `active` + 번호 일치 |
| 본부 관리자 등록·초대·수정·삭제·승인 | ✅ (유일) | ❌ (목록 조회만) | ❌ | ❌ |
| 지사(소팀) 등록·수정 | ✅ + 승인/거절 | ✅ (승인 상태 변경은 ❌) | ❌ | ❌ |
| 소팀장 승인·거절 | ✅ (유일) | ❌ | ❌ | ❌ |
| 차량 사전 등록·수정·삭제 | ✅ 전체 | ✅ 전체 | ✅ 자기 소팀만 | ❌ |
| 알림 시각·안전 문구 설정 | ✅ | ✅ | ✅ 자기 소팀만 | ❌ |
| 오늘 현황 보기 | ✅ 전체 | ✅ 전체 | ✅ 자기 소팀만 | ❌ (본인 제출만) |
| 제출 결과 조회 | ✅ 전체 | ✅ 전체 | ✅ 자기 소팀만 | ✅ 본인 것만 |
| 체크리스트 템플릿 추가·수정 | ✅ | ✅ | ✅ | ❌ |
| 안전 문구 템플릿 저장·불러오기 | ✅ | ✅ | ✅ | ❌ |
| 제출(오늘 체크리스트) | (미리보기 시) | (미리보기 시) | (미리보기 시) | ✅ (본인 차량) |
| 엑셀(CSV) | ✅ 전체 소팀 | ✅ 전체 소팀 | ✅ 자기 소팀 | ❌ |
| 발송 로그(push_logs) | ✅ | ✅ | ❌ | ❌ |
| 화면 미리보기(본부/소팀장/차량) | ✅ | ❌ | ❌ | ❌ |

- 역할은 **이름 + 핸드폰번호 (+선택 PIN)** 로 자동 판별되며, 모든 로그인은 Firebase **익명 인증** uid 에 `bindings/{uid}` 문서를 만들어 역할을 묶습니다.
- 지사팀장 권한 부여는 마스터가 **`OO소팀장` 명칭 + 핸드폰번호**를 적어 등록하면 생기고, 소팀장이 앱에서 **소팀명 + 명칭 + 핸드폰번호**를 직접 입력해 신청 → **마스터 승인** 후 활성화됩니다.

---

## 3. 로그인 · 가입 · 승인 흐름

### 3-1. 마스터 (MASTER)
1. [마스터] 탭에서 이름 + 핸드폰번호 + **영문·숫자 비밀번호** 입력
2. 앱이 `phoneHash = sha256("phone:honam-bp-safety-check-v1:"+번호)`, `passwordHash = sha256("pw:honam-bp-safety-check-v1:"+비밀번호)` 를 계산
3. `bindings/{uid}` 에 role=master + 해시를 써 넣음 → **Firestore 규칙이 `system_config/master_admin` 과 서버측에서 비교** → 일치할 때만 쓰기 성공
4. `master_admin` 문서는 클라이언트가 읽지 못합니다(`allow get` 은 활성 마스터만). 비밀번호를 바꾸면 `isActiveMaster()` 가 즉시 false → 기존 세션 무효화

### 3-2. 본부 관리자 (HQ, 최대 3명)
1. 마스터: [본부 관리자] 탭 → [＋ 추가] → 이름 + 핸드폰번호(+선택 PIN 4자리) → `hq_admins/{번호}` 문서 생성(`approvalStatus=PENDING`, `meta/hq_counter` +1, 최대 3명 규칙 강제) → **[초대 링크 보내기]**(문자/카톡, 링크 `honambpsafety://join-admin?tab=admin`)
2. 초대받은 사람: 링크 탭 → [관리자 로그인] 탭(입력칸 빈칸) → **직접 입력** — 소팀명은 비워두고 이름 + 핸드폰번호(+PIN)
3. 앱이 사전 등록 문서와 대조 → 일치 시 `bindings` 생성 + `requestedAt/requestedPhone/phoneMatched` 기록 (`PENDING` 유지)
4. 마스터 화면 맨 위 **승인 대기 요청**에 표시(역할 배지·등록 번호 vs 신청 번호 일치 여부) → **[승인]** → `approvalStatus=APPROVED` → 그때부터 `isActiveHq()` true
5. **[거절]** → `REJECTED` (로그인 시 거절 안내)

### 3-3. 지사팀장 (소팀장, BRANCH_MANAGER)
1. 마스터: [지사·소팀장] 탭 → [＋ 지사] → **소팀장 명칭(예: 남원소팀장) + 핸드폰번호**(+선택 PIN, 표시 이름 선택 — 비우면 명칭 사용) → 저장 직후 **[팀장 배포 링크]**(`honambpsafety://join-admin?tab=admin`)
2. 소팀장: 링크 탭 → [관리자 로그인] 탭 → **직접 입력**: 소팀명(`남원BP소팀`) + 명칭(`남원소팀장`) + 핸드폰번호(+PIN)
3. 앱 검증: `toTeamName(입력 소팀명) == branch.displayTeamName` && 명칭 일치 && (번호 일치 또는 PENDING이면 신청 기록) && PIN(설정 시)
4. `bindings` 생성 + `requestedAt/requestedPhone/phoneMatched` 기록 → 화면에 **"마스터 승인 대기 중입니다"** (승인 전 차량·일정·문구 설정 차단)
5. 대기 화면은 Firestore **스냅샷 리스너**(`observeBranch`)로 실시간 갱신 → 마스터 [승인] 즉시 설정 화면으로 전환
6. 번호 불일치: 신청은 기록되지만 `phoneMatched=false` → 마스터 화면에서 "번호 불일치" 표시, 승인 불가(번호 수정 또는 거절)

### 3-4. 대상 차량 (VEHICLE)
1. 소팀장: [차량 관리] → [＋ 차량] → **호출부호(예: 592호) + 담당지역(예: 무주) + 대상자 핸드폰번호**(+선택 PIN) → `vehicles` 문서(사전 등록 화이트리스트)
2. 소팀장: 카드 **[가입 링크 보내기]** → 문자(SMS)/카톡/공유 문구에 앱 이름, 소팀명(`남원BP소팀`), 호출부호(`592호 [무주]`), APK 다운로드 링크, 딥링크(`honambpsafety://join?tab=vehicle`) 포함
3. 대원: 링크 탭 → [차량 가입/입장] 탭(빈칸) → **직접 입력**: 소팀명 + 호출부호 + 핸드폰번호(+PIN)
4. 앱 검증 순서 (불일치 시 즉시 차단):
   - ① `vehicles where phone == 입력번호 && active == true` 에서 호출부호 일치(`592` == `592호` 허용) → 없으면 **"지사팀장이 등록한 호출부호·핸드폰번호와 일치하지 않습니다. 팀장님께 확인해 주세요."**
   - ② 소팀명 정규화 비교(`toTeamName(입력) == branches/{branchId}.displayTeamName`) → 불일치 시 차단
   - ③ PIN(설정된 차량만) 해시 비교
5. ④ 일치 시 `bindings` 생성 → `vehicles/{id}` 에 `registered=true, registeredAt, fcmToken` 저장 → 해당 소팀에 자동 연결
6. 소팀장 [차량 관리] 카드: **가입 완료 · 앱 연결됨** / **미가입 · 설치 대기** 표시

> 무료 기본 모드(Spark)에서는 위 "사전 등록 데이터 대조 + 선택 PIN" 으로 즉시 가입됩니다. SMS OTP 는 `PhoneOtpVerifier.kt` 훅이 준비되어 있으나 기본 OFF(=false) 입니다(6장 참고).

---

## 4. Firestore 컬렉션 스키마

문서 ID 규칙이 보안 규칙의 일부입니다(예: `daily_schedules/{branchId}_{date}`).

### `bindings/{authUid}`
| 필드 | 타입 | 설명 |
|---|---|---|
| role | string | `master` / `hq` / `branch_manager` / `vehicle` |
| name | string | HQ: 이름 · 소팀장: 명칭(OO소팀장) · 차량: 호출부호 · 마스터: 이름 |
| phone | string | 숫자만 (예: 01012345678) |
| branchId / vehicleId | string? | 소속(차량·소팀장) |
| pinHash | string? | PIN 해시(sha256("pin:SALT:pin")) — PIN 없는 계정은 null |
| phoneHash / passwordHash | string? | **마스터만** — 규칙이 `system_config/master_admin` 과 비교 |
| createdAt | timestamp | |

### `system_config/master_admin` (콘솔에서만 작성 — 클라이언트 쓰기 전면 차단)
| 필드 | 타입 | 설명 |
|---|---|---|
| name | string | 마스터 이름 |
| phoneHash | string | sha256("phone:honam-bp-safety-check-v1:" + 번호숫자) |
| passwordHash | string | sha256("pw:honam-bp-safety-check-v1:" + 비밀번호) |

### `system_config/app_distribution`
| 필드 | 설명 |
|---|---|
| apkDownloadUrl | APK 다운로드 링크(예: GitHub Releases 자산 주소). 가입/초대 문자에 자동 포함 |

### `meta/hq_counter`
| 필드 | 설명 |
|---|---|
| count | 본부 관리자 수(1~3). `hq_admins` 생성/삭제와 같은 배치에서 ±1, 규칙이 `getAfter` 로 상한 3명을 강제 |

### `hq_admins/{핸드폰번호숫자}`
| 필드 | 설명 |
|---|---|
| name, phone | 마스터가 사전 등록한 이름·번호 |
| pinHash | 선택 4자리 PIN 해시 |
| approvalStatus | `PENDING` / `APPROVED` / `REJECTED` |
| requestedAt, requestedPhone, phoneMatched | 가입 신청 기록 |
| approvedAt | 마스터 승인 시각 |
| fcmToken | 본부 관리자 기기 토큰 |

### `branches/{branchId}` (소팀 1개 = 문서 1개)
| 필드 | 설명 |
|---|---|
| name | 표시 이름(비우면 소팀장 명칭). `displayTeamName` → `{지역}BP소팀` 로 정규화 표시 |
| managerTitle / managerName | 소팀장 명칭(예: `남원소팀장`) — 로그인 매칭에 사용 |
| managerPhone | 사전 등록 핸드폰번호 |
| managerPinHash | 선택 PIN 해시 |
| managerActive | 소팀장 활성 여부 |
| approvalStatus | `NONE` / `PENDING` / `APPROVED` / `REJECTED` — **`APPROVED` 여야 소팀장 권한 활성** |
| requestedAt, requestedPhone, phoneMatched, approvedAt | 가입 신청·승인 기록 |
| managerFcmToken | 소팀장 기기 토큰 |
| active, createdAt, updatedAt | |

### `vehicles/{vehicleId}`
| 필드 | 설명 |
|---|---|
| branchId | 소속 소팀 |
| callsign | 호출부호(예: `592호`) |
| area | 담당지역(예: `무주`) — 표시는 `592호 [무주]` |
| driverName | 대상자 이름(선택) |
| phone | 대상자 핸드폰번호(숫자) — **가입 인증 기준** |
| pinHash | 선택 PIN 해시 |
| active | 사용 여부 |
| registered, registeredAt | 앱 가입 완료 여부·시각 |
| fcmToken | FCM 토큰(가입/앱 실행 시 갱신) |
| workerName | 마지막 제출 BP근무자 이름(참고용) |

### `daily_schedules/{branchId}_{YYYY-MM-DD}`
| 필드 | 설명 |
|---|---|
| branchId, date, time | 소팀 / 날짜 / 알림 시각 `HH:mm` |
| mode | `manual` / `random` |
| rangeStart, rangeEnd | 랜덤 생성 시 사용한 범위 |
| safetyMessages | **안전 문구 배열 1~5개**(각 최대 500자) |
| repeatIntervalMinutes | 미제출 재알림 간격(분, 기본 5, 최소 5) |
| maxRepeatCount | 최대 재알림 횟수(기본 6, 0이면 재알림 없음) |
| repeatCount | 지금까지 보낸 재알림 횟수 |
| status | `scheduled` → `sent` / `missed` |
| sentAt, sentCount, lastRepeatAt, lastRepeatSentCount | 발송 기록 |

### `submissions/{branchId}_{YYYY-MM-DD}_{vehicleId}`
| 필드 | 설명 |
|---|---|
| branchId, vehicleId, date | 위치·날짜 |
| callsign, driverName | 차량 스냅샷 |
| checkedItemIds, checkedItems | 체크한 체크리스트 항목(id·문구 스냅샷) |
| memo | 특이사항/건의 메모 |
| safetyMessages | 제출 당시 화면에 보여준 안전 문구 스냅샷 |
| checkedMessageIndices | 체크된 안전 문구 인덱스 목록 |
| safetyMessageChecked | 모든 문구 체크 완료 여부(규칙에서 `true` 강제) |
| confirmText | **`확인완료`** (규칙에서 정확히 `확인완료` 인지 검사) |
| weather | 날짜·환경(맑음/흐림/비/폭설/결빙·빙판/한파/안개/강풍) |
| photoBase64 | 현장 사진 Base64(없으면 null, 규칙에서 ≤600,000자) |
| workerName | 그날 제출한 **BP근무자 이름**(매일 직접 입력) |
| scheduledTime, submittedAt(ms) | 예정 시각·제출 시각 |

### `checklist_templates/{itemId}`
| 필드 | 설명 |
|---|---|
| text, order, active | 항목 문구 / 순서 / 사용 여부(끄면 숨김) |

### `safety_templates/{templateId}` (사용자 저장 안전 문구 템플릿)
| 필드 | 설명 |
|---|---|
| title | 템플릿 이름(예: 폭설) |
| messages | 문구 배열(최대 5) |
| order, createdAt, updatedAt | |

- **내장 템플릿 5종**(Firestore 저장 없이 앱에 포함): `폭설`, `결빙/빙판`, `한파`, `비·미끄럼`, `야간·심야운행` — [템플릿 불러오기] 목록은 `내 저장 템플릿 + 내장 5종` 순서로 보여줍니다.

### `push_logs/{date}_{branchId}` (1차) · `push_logs/{date}_{branchId}_r{N}` (재알림 N차)
| 필드 | 설명 |
|---|---|
| date, time, branchId | |
| safetyMessages, safetyMessage(첫 문구) | 그날의 안전 문구 |
| status | `sent` / `missed` / `repeat` |
| sentAtMs | 발송 시각 epoch ms (정렬용) |
| sentCount, failedCount, targetCount, note | 결과·비고 |

---

## 5. 일일 알림 · 재알림 · 제출 흐름

### 5-1. 1차 발송 (`scheduler/dispatch_pushes.py` ①)
1. 오늘(KST) `daily_schedules` 중 `status == "scheduled"` 조회
2. `time` 이 지금 시각 ~ (시각 + `--grace-minutes`, 기본 180분) 사이면 발송. 아직 전이면 건너뜀. 허용 창을 넘겼으면 `missed`
3. 대상: `vehicles where branchId == X && active == true && fcmToken != null`
4. 제목 `🚨 호남BP안전체크 — 오늘의 안전점검`, 본문 = **첫 안전 문구 (+ `외 N건`)** + "알림을 눌러 문구를 모두 확인 체크하고 '확인완료'를 입력해 주세요."
5. `data`: `type=daily_check, date, time, branchId` → 알림 탭 시 앱이 그 extras를 받아 차량 체크리스트 화면을 새로고침
6. 스케줄 `status=sent, sentAt, sentCount, repeatCount=0` + `push_logs/{date}_{branchId}` 저장. 만료 토큰(`UnregisteredError`)은 `fcmToken` 삭제

### 5-2. 미제출 재알림 — 5분 단위 (②)
매 실행마다 오늘 `status == "sent"` 스케줄을 다시 조회:
```
경과분 delta = now_min - scheduled_min
due_round = min(maxRepeatCount, floor(delta / repeatIntervalMinutes))
if due_round > repeatCount  →  지금 due_round 차 재알림 발송
```
- **제출 완료 차량은 즉시 제외**: `submissions/{branchId}_{date}_{vehicleId}` 문서가 **없는** 활성 차량에게만 발송
- `[재알림 N차]` 제목, 기본 5분 간격 · 최대 6회(30분). 미제출(토큰 보유) 차량이 없으면 `repeatCount = maxRepeatCount` 로 종료
- `push_logs/{date}_{branchId}_r{N}` 기록, `repeatCount = due_round`, `lastRepeatAt` 갱신
- 스팸 방지: 최대 횟수·간격은 날짜별 알림 설정 화면에서 조정(간격 최소 5분 = GitHub Cron 최소 주기)

### 5-3. 앱 내 로컬 백업 알람 (`LocalAlarmScheduler`)
- 차량 앱이 앞으로 7일치 일정을 받아 `AlarmManager.setAndAllowWhileIdle` 로 같은 시각에 로컬 알림 예약(별도 권한 불필요, Doze에서 몇 분 늦을 수 있음)
- 재부팅 후 `BootReceiver` 가 저장된 일정으로 재등록
- FCM 푸시와 같은 채널(`safety_daily_check`)·같은 알림 문구 → 둘 다 울려도 최신 알림으로 덮어씀

### 5-4. 제출 조건 (앱 + Firestore 규칙 이중 강제)
앱의 `isSubmitEnabled` 와 `firestore.rules`(submissions create/update)가 모두 확인:
1. `workerName` 비어 있지 않음 (**BP근무자 이름** — 알림/날짜/스케줄이 바뀌면 항상 빈칸에서 시작, 제출·수정 때 직접 입력)
2. 체크리스트 활성 항목 모두 체크 (`checkedItemIds`)
3. `safetyMessages` 1~5개 **각각 체크** (`checkedMessageIndices.size == safetyMessages.size`, 규칙에서 size 비교)
4. `safetyMessageChecked == true`
5. `confirmText == "확인완료"` (앱은 공백 제거 후 비교, 규칙은 정확히 `확인완료`)
6. `weather` 필수, `weather in ['폭설','결빙/빙판']` 이면 `photoBase64` 필수
7. `photoBase64 == null || size <= 600000`
- 문서 ID = `{branchId}_{date}_{vehicleId}` → 하루 1문서, 수정 제출은 같은 문서 덮어쓰기

### 5-5. 현장 사진 (`util/PhotoUtils.kt`)
- 촬영: `ActivityResultContracts.TakePicture` + FileProvider URI(`cache/photos`) / 갤러리: `PickVisualMedia`
- 처리: 샘플링 디코드 → EXIF 회전 보정 → 긴 변 800px 축소 → JPEG 품질 72→60→48→36 순으로 낮춰 Base64가 600,000자 이하가 되는 첫 결과 사용 (보통 8~20만 자, 문서 1MB 한도 안전)
- 저장: `submissions.photoBase64` (Firebase Storage 미사용). 향후 Storage 로 옮길 때는 같은 압축본을 업로드하고 `photoUrl` 로 교체하면 됨

### 5-6. 엑셀(CSV) 내보내기 (`util/CsvExporter.kt`)
- 호출 위치: 소팀장 [오늘 현황] (자기 소팀만), 본부·마스터 [현황] (전체 소팀)
- 파일명: `호남BP안전체크_{BP소팀}_{날짜}.csv` (예: `호남BP안전체크_남원BP소팀_2026-12-31.csv`) / 전체 `호남BP안전체크_전체BP소팀_{날짜}.csv`
- 소팀명은 `Branch.displayTeamName` 사용(`남원지사`/`남원소팀장` → `남원BP소팀`, 이미 `BP소팀`이면 그대로)
- 본문: 메타 행(`BP소팀`, `출력 기준일`) + 헤더(날짜, BP소팀, 호출부호 [담당지역], 전화번호, 설정 알림시각, 제출시각, 확인상태, BP근무자, 안전문구 체크 수, 확인완료 입력, 날씨, 특이사항, 사진첨부) + 미제출 차량까지 포함한 행
- UTF-8 BOM(`\uFEFF`)을 붙여 `cache/exports/` 에 저장 → FileProvider + `ACTION_SEND`(공유/저장 시트)

---

## 6. 보안 모델 · 한계 · Phone Auth 전환 가이드

### 6-1. 규칙이 강제하는 것 (`firestore.rules`)
- 모든 권한은 `bindings/{uid}` + **실제 디렉터리 문서의 현재 상태**를 함께 확인 → 소팀장 권한 회수, 차량 비활성, 마스터 비밀번호 변경, 승인 거절/대기 시 **즉시 차단**
- `hq_admins`·`branches`·`vehicles`·`submissions`·`daily_schedules`·`safety_templates`·`checklist_templates`·`push_logs`·`system_config`·`meta` 접근을 역할·소속 소팀·차량으로 제한
- 본부 3명 상한(`meta/hq_counter` + `getAfter`), HQ·소팀장 모두 `approvalStatus == "APPROVED"` 여야 활성
- 제출 문서의 이중 확인(`확인완료`, 모든 안전 문구 체크, 사진 크기)과 폭설/결빙 사진 필수
- 클라이언트의 `push_logs`·`system_config/master_admin` 쓰기 전면 차단(스케줄러/콘솔만)

### 6-2. 알려진 한계 (솔직하게)
1. **로그인 조회용 디렉터리 읽기**: 이름+핸드폰번호 로그인을 위해 로그인한(익명 인증) 사용자는 `hq_admins`·`branches`·`vehicles` 목록을 읽을 수 있습니다. 규칙 엔진은 해시 계산을 할 수 없어 **4자리 PIN 입력 자체를 서버에서 검증할 수 없습니다**(앱 화면에서만 검증). 마스터 비밀번호는 규칙이 해시를 **직접 비교**하므로 서버에서 강제됩니다.
2. 따라서 "앱을 설치하고 Firestore 프로젝트 ID를 아는 사람"이 소스/디렉터리를 조회해 사칭 바인딩을 시도할 수 있는 잔여 위험이 있습니다. 완화책: APK 비공개 배포(링크 미공개), 소팀장·차량 PIN 설정, 소팀장 승인제, 마스터 강력 비밀번호(16자 이상), 1차적으로는 사내 소규모 인원만 사용.
3. 명시적 해결책은 **Firebase Phone Auth(OTP)** 전환입니다(아래).

### 6-3. Phone Auth(SMS OTP) 전환 가이드 — 코드 훅은 준비됨
- `data/PhoneOtpVerifier.kt`: `startVerification(activity, "+82...", ...)` / `verifyCode(verificationId, code)` / `toE164Korean(digits)` 훅이 구현되어 있고 `ENABLED = false`(무료 기본 모드) 입니다.
- **무료/유료 경계**: Phone Auth SMS 는 Firebase Authentication > 전화(Phone) 로그인을 켠 프로젝트에서 동작하며, SMS 발송 한도·요금 정책은 Google이 바꿀 수 있습니다. 이 앱은 결제 수단 등록·유료(Blaze) 전환을 **자동으로 하지 않습니다**.
- 전환 순서(사용자가 직접 결정):
  1. Firebase 콘솔 요금·SMS 한도 확인 후 Authentication > 전화 로그인 사용 설정
  2. `PhoneOtpVerifier.ENABLED = true`
  3. LoginScreen 차량 가입 흐름에서 `joinVehicle` 1단계 대조(번호 일치) 통과 후에만 `startVerification(...)` 호출 → 코드 확인 → `joinVehicle`
  4. 규칙에서 차량 바인딩을 `request.auth.token.phone_number` 와 연결하도록 강화(`validateBinding` 을 OTP 인증 uid(`request.auth.token.firebase.sign_in_provider == 'phone'`) 일 때만 허용)

---

## 7. 무료 한도와 사용량 추정 (Spark)

| 항목 | 무료 한도 | 이 앱의 예상 사용량 (차량 10대 · 소팀 2개 · 월 30일) |
|---|---|---|
| Firestore 읽기 | 50,000/일 | 현황·차량 화면 열람 ~수백/일, 스케줄러 재알림 조회 ~6회×30분×소팀 ≈ 수백/일 → **한도 대비 여유** |
| Firestore 쓰기 | 20,000/일 | 제출 10건 + 스케줄 갱신 수십 건/일 → **여유** |
| Firestore 저장 | 1 GiB | 문서 ~2KB × (제출 10건/일 × 365) + 사진(평균 100KB × 10대 × 365 ≈ 0.36GB/년) → **1년 이상 여유**, 수년치 쌓이면 오래된 사진 삭제 권장 |
| 네트워크 전송 | 10 GiB/월 | 사진 조회 포함 ~수백 MB/월 |
| FCM | 무료 | 제한 없음 |
| GitHub Actions | 공개 저장소 무제한 / 비공개 2,000분/월 | 스케줄러 5분 주기 ≈ 30초/run × 288회/일 ≈ 144분/일 → 비공개 저장소는 초과! **공개 저장소 권장**(또는 cron `*/15`) |
| Firebase Storage | 유료 과금 영역 | **사용 안 함** |

---

## 8. GitHub Actions 운영 참고

- `build-apk.yml`: push(main, v* 태그) 또는 수동 실행(`workflow_dispatch`, build_type debug/release) → `gradle :app:assembleDebug|assembleRelease` → Artifact **`honam-bp-safety-check-apk`** → `v*` 태그면 **GitHub Releases에 APK 자동 첨부**(그 자산 링크를 `app_distribution.apkDownloadUrl` 에 등록)
- `push-scheduler.yml`: cron `*/5 * * * *` → `dispatch_pushes.py` → 25일마다 `.github/keepalive.txt` 자동 커밋(60일 비활성 자동 중지 방지)
- **정직한 한계**: GitHub Actions Cron은 최소 5분 간격이며 피크 시간에 수 분~십수 분 지연될 수 있고, 저장소 60일 무활동 시 자동 중지됩니다. 지연은 `--grace-minutes`(기본 180분)와 로컬 백업 알람이 완충합니다.
- **정확한 5분 간격이 꼭 필요하면 (완전 무료 대안)**: Cloudflare Workers 무료 플랜의 Cron Trigger(1분 단위 예약, 무료 10만 요청/일)에서 같은 로직을 구현할 수 있습니다.
  - Workers > Service Worker Cron → `scheduled()` 핸들러에서 Firestore REST API(`https://firestore.googleapis.com/v1/...`)로 오늘 스케줄 조회 → OAuth2(서비스 계정 JWT를 WebCrypto로 서명) → FCM HTTP v1 `.../messages:send` 호출
  - 설정: Cloudflare 대시보드에서 Cron `*/5 * * * *` 등록, 서비스 계정 JSON은 Workers Secret에 저장
  - 트레이드오프: 무료 Workers는 요청당 CPU 10ms 제한이 있어 JWT 서명·파싱을 WebCrypto로 해야 하고, Firestore REST 응답 구조 변환이 필요해 초기 개발 공수가 더 듭니다. 따라서 기본은 GitHub Actions로 두고, 지연이 실제로 문제가 될 때 전환을 권장합니다.

---

## 9. 딥링크 · 인텐트 정리

| 스킴 | 동작 |
|---|---|
| `honambpsafety://join?tab=vehicle` | LoginScreen 의 **차량 가입/입장 탭** 으로 이동 (입력칸 빈칸, 직접 입력) |
| `honambpsafety://join-admin?tab=admin` | LoginScreen 의 **관리자 로그인 탭** 으로 이동 (입력칸 빈칸, 직접 입력) |
| FCM 알림 `extras.type=daily_check` | 차량 화면이 오늘 체크리스트를 새로고침 (BP근무자 이름 초기화) |
| 로컬 백업 알람 (`SafetyAlarmReceiver`) | 같은 형태의 알림 표시 |

- 링크 파라미터에는 **개인정보(번호·호출부호·이름)를 넣지 않습니다**. 문자 본문에 안내 문구로만 적고, 가입자가 직접 입력합니다.

---

## 10. 앱 내 사용설명 (`UserGuideScreen.kt`)
- 마스터 / 본부 / 소팀장(대시보드 상단 앱바 `[? 사용설명]`) → 역할별 단계 카드 + FAQ(알림이 안 울릴 때: 알림 권한·배터리 최적화 `제한 없음`, 번호 변경/교체, `확인완료` 오타로 버튼이 안 눌릴 때, 승인 대기에서 안 넘어갈 때, 푸시가 늦게 올 때)

---

## 11. 트러블슈팅

| 증상 | 확인 |
|---|---|
| 빌드 실패 "google-services.json 이 없습니다" | Secret `GOOGLE_SERVICES_JSON` 등록 확인(파일 내용 전체) |
| 익명 로그인 실패 | Firebase Console > Authentication > 익명 사용 설정 확인 |
| 마스터 로그인 실패 | `system_config/master_admin` 의 name/phoneHash/passwordHash 형식·해시 문자열 다시 확인(형식: `phone:honam-bp-safety-check-v1:번호`, `pw:honam-bp-safety-check-v1:비밀번호`) |
| 소팀장이 승인 대기에서 안 넘어감 | 마스터 화면 맨 위 '승인 대기 요청'에서 [승인] 했는지, 신청 번호가 등록 번호와 같은지 확인 |
| 소팀장 로그인 "소팀명 불일치" | 입력한 소팀명을 `toTeamName` 으로 정규화한 값이 `branch.displayTeamName` 과 같은지 확인(예: `남원BP소팀`) |
| 차량 가입이 차단됨 | 소팀장 [차량 관리]의 호출부호·핸드폰번호·소팀명과 정확히 같은지 확인(호출부호는 `592`/`592호` 모두 허용) |
| 푸시가 안 옴 | ① Actions > 호남BP안전체크 매일 푸시 스케줄러 실행 기록 ② Secret `FIREBASE_SERVICE_ACCOUNT` ③ 차량 카드 '가입 완료 · 앱 연결됨' ④ 폰 알림 권한·배터리 최적화 ⑤ 오늘 스케줄 시각이 지났는지 |
| 스케줄러가 60일 뒤 멈춤 | Actions 탭에서 워크플로 `Enable workflow` (또는 keepalive 커밋 확인) |
| CSV 한글 깨짐 | UTF-8 BOM 을 붙였는지(앱은 자동). 엑셀에서 "구분 기호로 분리" 대신 바로 열기 |
