# 호남안전ON 보안 구조 (SECURITY)

> 앱 패키지 `com.namwon.safetycheck` · Firebase 프로젝트 `honam-safety-on` · Firestore 리전 `asia-northeast3 (서울)` · **Spark 무료 요금제 전용(Blaze 업그레이드 금지)**

이 문서는 「호남안전ON」의 보안 설계와 운영 방법을 정리합니다. 비밀번호·전화번호 원문은 코드·저장소·문서·로그 어디에도 기록하지 않습니다.

---

## 1. 한눈에 보는 보안 계층

| 계층 | 적용 내용 |
|---|---|
| **통신** | `android:usesCleartextTraffic="false"` + `res/xml/network_security_config.xml` → **HTTPS(TLS)만 허용**, 시스템 CA만 신뢰 |
| **저장(로컬)** | `android:allowBackup="false"` · `fullBackupContent="false"` · `data_extraction_rules.xml` → 클라우드 백업/기기 이전 차단 |
| **릴리스 빌드** | v1.0.2는 안정성을 위해 `isMinifyEnabled = false`(R8 축소·난독화 끔). 난독화는 보안의 근거로 쓰지 않으며 실제 차단은 서버 규칙(`firestore.rules`)·해시 검증이 담당. `proguard-rules.pro` 유지 규칙은 보강해 두어 추후 다시 켤 수 있음 |
| **인증** | Firebase **익명(Anonymous) 인증** + Firestore 규칙의 서버측 검증. 마스터 비밀번호는 `SHA-256("pw:"+SALT+":"+비밀번호)`, 전화번호는 `SHA-256("phone:"+SALT+":"+번호)` 해시만 비교 |
| **인가** | 4단계 역할(MASTER > HQ(최대 3명) > BRANCH_MANAGER > VEHICLE). 모든 업무 데이터 접근은 `bindings/{uid}` + 실제 디렉터리 문서를 규칙이 함께 확인 |
| **자동 차단** | 로그인 **연속 5회 실패** → 15분 자동 잠금(로컬 SharedPreferences + Firestore `security_blocks/{uid}`), 반복되면 영구 잠금 플래그 |
| **감사 로그** | `security_audit_logs` — 로그인 실패·자동 잠금·점검 모드 차단·관리자 잠금 해제 이력 **영구 보관**, 마스터만 조회/삭제 |
| **점검 모드** | `system_config/security_policy.maintenanceMode` — 켜면 마스터를 제외한 모든 로그인·업무 데이터 접근을 **서버 규칙에서** 차단 |
| **인앱 업데이트** | `system_config/app_release` — 인증 사용자 읽기, 마스터만 쓰기. APK 링크는 `https://`만 허용, SHA-256 무결성 값 표시 |
| **자동 로그인** | 로그인 화면 체크박스(기본 켜짐). 기기에는 `autoLoginEnabled` Boolean 하나만 저장하고 **비밀번호·전화번호는 저장하지 않음**. 앱 시작 시 서버 `bindings/{uid}`(규칙이 해시 검증)와 `security_blocks/{uid}`(차단)·`system_config/master_admin`(마스터 해시 일치)을 확인해 유효할 때만 로그인 화면을 건너뜀. 로그아웃하면 자동 로그인 해제 + 바인딩 삭제 |
| **오류 보고** | `SafetyApp` 전역 UncaughtExceptionHandler가 마지막 크래시 요약(시각·스레드·예외·스택 25줄, 5자리 이상 숫자는 가림)을 기기에 저장 → 다음 실행 시 "이전 오류 보고서 보기" 다이얼로그로 확인 후 삭제 |

---

## 2. Firestore 보안 규칙 핵심 (`firestore.rules`)

### 2.1 기본 원칙
- `bindings/{uid}`: 본인 UID 문서만 생성/삭제 가능. 생성 시 이름·전화번호(+핀 해시)가 사전 등록 디렉터리와 일치해야 함(마스터는 `master_admin` 해시와 모두 일치).
- 승인(`approvalStatus == 'APPROVED'`) 전에는 지사팀장·본부 관리자 권한이 켜지지 않음.
- 제출(`submissions`)은 안전 문구 전부 체크 + `확인완료` 정확 입력 + 날씨/사진 조건을 규칙에서 이중 강제.
- `system_config/master_admin` 은 **클라이언트 쓰기 전면 차단**(콘솔에서만 작성), 읽기도 `isActiveMaster()` 외 차단.
- `system_config/app_release` 읽기: 인증 사용자(차단 UID 제외) / 쓰기: `isActiveMaster()` + 필드 형식 검증(`validAppRelease`).
- `system_config/security_policy` 읽기: 인증 사용자 / 쓰기: `isActiveMaster()` + `maintenanceMode is bool`.

### 2.2 자동 차단·해제 권한 분리 (`security_blocks/{uid}`)

문서 필드: `blockedAt`, `reason`, `lockedUntil`(timestamp), `permanent`(bool), `active`(bool), `targetRole`(`master|hq|branch_manager|vehicle|unknown`), `branchId`, 해제 시 `unlockedAt`, `unlockedByRole`.

| 동작 | 허용 권한 |
|---|---|
| 자기 자신 차단(생성·연장, `active == true`, 15분~24시간 이내) | 본인 익명 UID만 (`validSelfBlock` 형식 검증) |
| **해제(`active = false`)** — `targetRole == 'master'` 또는 `'unknown'`(무단 접근 의심) | **`isActiveMaster()` 만** |
| **해제** — `targetRole`이 `hq` · `branch_manager` · `vehicle` (비밀번호/로그인 실패 자동 잠금) | **`isActiveMaster()` 또는 `isActiveHq()`** |
| **해제** — `targetRole == 'vehicle'` 이고 같은 `branchId` | 위 권한 + **해당 지사의 활성 `BRANCH_MANAGER`** |
| 삭제 | `isActiveMaster()` 만 |

- 차단된 UID(`isBlocked()`: `active == true` 이고 `permanent == true` 이거나 `lockedUntil > request.time`)는 `bindings`·`branches`·`vehicles`·`hq_admins`·`daily_schedules`·`submissions`·`checklist_templates`·`safety_templates`·`push_logs`·`meta` 등 **모든 업무 데이터 접근이 규칙에서 전면 차단**됩니다.
- 활성 마스터(`isActiveMaster()`)는 점검 모드·차단과 무관하게 항상 접근 가능(마스터가 잠겨 관리 불능이 되는 일 방지).
- 잠금 시간이 지나면 `isBlocked()` 가 자동으로 false가 되어 **기간 만료 자동 해제**됩니다. 영구 잠금(`permanent == true`)은 관리자 해제만 가능합니다.

### 2.3 감사 로그 (`security_audit_logs/{logId}`)

필드: `createdAt`(number), `uid`, `eventType`(`login_failed` / `auto_lock` / `blocked_attempt` / `unauthorized_access` / `maintenance_blocked` / `unlocked_by_admin`), `targetRole`, `detail`, `masterRead`(항상 false로 생성).

- **create**: 인증 사용자가 **자신의 UID로** 추가만 가능. 비밀번호·전화번호 **원문은 절대 기록 금지**(역할·사유·UID 앞자리만).
- **read/list**: `isActiveMaster()` 만. **update: 항상 false**(위변조 차단). **delete**: `isActiveMaster()` 만.
- 마스터의 미확인 알림 기준은 `system_config/security_policy.lastReadAt` — `createdAt > lastReadAt` 인 기록을 대시보드 상단 배지로 표시하고 [모두 확인] 시 `lastReadAt` 만 갱신합니다.

### 2.4 마스터 전용 잠금 모드

- `system_config/security_policy.maintenanceMode == true` 이면 `maintenanceLocked()` 가 참이 되어 마스터 외 모든 업무 데이터 접근이 거부됩니다(마스터의 바인딩 생성은 예외 허용).
- 앱은 `observeSecurityPolicy()` 로 실시간 감지해 마스터 외 역할에는 **"현재 마스터 관리자 점검 중이라 접근이 제한됩니다."** 화면만 표시합니다.

---

## 3. 로그인 실패 자동 차단 (클라이언트 + 서버)

1. `SafetyRepository` 의 `loginAdmin` · `joinVehicle` · `loginMaster` 공개 래퍼가 실패를 기록합니다.
   - 입력값 누락·형식 오류(`credentialFailure = false`)는 실패 횟수에 **넣지 않습니다**.
2. **연속 5회** 실패 시:
   - 로컬 `SharedPreferences("safety_security_prefs")`: `fail_*` 0, `block_until_*` = now+15분, `block_count_*` +1, 3회째 차단부터 `block_perm_* = true`(영구 잠금 플래그).
   - Firestore `security_blocks/{uid}` 생성/갱신(`active=true`, `lockedUntil`, `permanent`, `targetRole`, `branchId`).
   - `security_audit_logs` 에 `auto_lock` 기록.
3. 잠금 중에는 서버 규칙이 업무 데이터를 차단하고, 앱은 남은 시간을 안내합니다.
4. 관리자가 `security_blocks/{uid}` 를 `active=false` 로 해제하면 다음 로그인 시도 때 앱이 원격 상태를 확인해 로컬 잠금도 자동으로 풉니다. `unlocked_by_admin` 이 감사 로그에 남습니다.
5. `LoginScreen` 에는 별도의 짧은 쿨다운(3회 연속 실패 시 30초 버튼 잠금)이 있어 무차별 입력을 늦춥니다. 마스터 로그인 실패 메시지는 계정·설정 존재 여부를 드러내지 않는 일반 문구입니다.

> **한계**: 익명 UID 기반이라 앱을 삭제·재설치하거나 데이터 초기화로 새 익명 UID를 받으면 `security_blocks/{uid}` 차단을 우회할 수 있습니다. 아래 App Check(Play Integrity)를 결합하면 재설치·변조 앱 우회를 크게 줄일 수 있습니다.

---

## 4. App Check(Play Integrity) 적용 방법 (추후 권장)

> Spark(무료) 요금제에서도 Play Integrity 기반 App Check는 사용할 수 있습니다. 켜기 전 Firebase 콘솔의 안내와 무료 할당량을 확인하세요.

1. **Google Play Console**에서 앱(`com.namwon.safetycheck`)을 등록(내부 테스트 트랙 가능)하고 Play Integrity API를 사용 설정합니다.
2. **Firebase 콘솔 → App Check → 앱(Android) → Play Integrity** 선택 → 등록.
3. 앱 코드: `app/build.gradle.kts` 에 `implementation("com.google.firebase:firebase-appcheck-playintegrity")` 추가 후 `MainActivity.onCreate` 의 `FirebaseApp.initializeApp(this)` 다음 줄에 설치:
   ```kotlin
   FirebaseAppCheck.getInstance().installAppCheckProviderFactory(PlayIntegrityAppCheckProviderFactory.getInstance())
   ```
   디버그 빌드로 테스트할 때는 디버그 토큰을 콘솔에 등록하거나 `DebugAppCheckProviderFactory` 를 사용합니다.
4. 콘솔 → App Check → **Firestore** 에서 **적용(Enforce)** 을 켭니다. (처음 켜면 앱의 정상 요청이 막히지 않게 모니터링 → 적용 순서로 진행)
5. 규칙에 `request.auth != null` 외에 App Check 토큰 검증(`request.auth.token` 또는 Firebase 콘솔 강제)이 자동 적용됩니다.

---

## 5. 무료 Spark 한도와 보안 규칙의 관계

| 항목 | Spark 무료 한도(일) | 비고 |
|---|---|---|
| Firestore 읽기 | 50,000/일 | 규칙의 `get()`/`exists()` 호출도 읽기에 포함됩니다. 차단·점검 확인용 `get()` 이 규칙마다 추가되지만 차량 5대 규모에서는 하루 수천 건 이내 |
| Firestore 쓰기 | 20,000/일 | 로그인 실패 기록·감사 로그도 실패 시에만 발생(하루 수십 건) |
| 삭제 | 20,000/일 | 감사 로그는 삭제하지 않고 보관 |
| 저장 | 1 GiB | 사진은 문서 내 Base64(800px JPEG) |
| 네트워크 | 10 GiB/월 | — |

- **유료(Blaze) 전환·결제수단 등록은 하지 않습니다.** Storage·Cloud Functions(예약)·예약 백업은 쓰지 않습니다.
- 감사 로그가 오래 쌓이면 문서 수가 늘지만, 일 20건 이하 수준이면 수년간 1 GiB 한도 안에 충분합니다.

---

## 6. 사고 대응 체크리스트

### 6.1 마스터 비밀번호 유출 의심 시 (즉시 세션 무효화)
1. Firebase 콘솔 → Firestore → `system_config/master_admin` 문서의 `passwordHash` 를 **새 비밀번호의 해시**로 교체:
   `sha256("pw:honam-bp-safety-check-v1:<새 비밀번호>")`
2. `isActiveMaster()` 는 바인딩의 `passwordHash` 와 문서의 값을 비교하므로 **기존 마스터 세션은 즉시 권한이 사라집니다.** (관리 화면·미리보기·발권 모두 차단)
3. 필요 시 `bindings` 컬렉션에서 기존 마스터 uid 문서를 삭제(추가 정리).
4. `system_config/master_admin` 이름·전화해시를 바꾼 경우도 동일하게 기존 바인딩이 무효화됩니다.

### 6.2 자동 잠금·수상한 접근이 보이면
1. 마스터 대시보드 상단 **🔔 보안 알림 배지** → [보안 관리] 탭.
2. `security_audit_logs` 에서 시각·역할·UID 앞자리·사유 확인(영구 보관).
3. `security_blocks` 목록에서 **차단 해제** — `master`/`unknown` 은 마스터만, `hq`·`branch_manager`·`vehicle` 은 마스터·본부가, 차량은 해당 지사 지사팀장도 해제 가능. 해제 이력은 `unlocked_by_admin` 으로 기록됩니다.
4. 대규모 오용 정황이면 **마스터 전용 잠금 모드**를 켜서 마스터 외 모든 접근을 서버에서 차단한 뒤 조사합니다.

### 6.3 권한 회수
- 지사팀장: 마스터 화면 [지사·소팀장]에서 핸드폰번호를 비워 저장 → 즉시 규칙에서 권한 차단.
- 본부 관리자: [본부 관리자]에서 삭제(카운터 자동 -1).
- 차량: [차량 관리]에서 비활성 또는 번호 변경 → 기존 세션 무효.

---

## 7. 마스터 대시보드 보안 화면

| 위치 | 기능 |
|---|---|
| 상단 배지 | 미확인 보안 기록 수 · 차단 중 UID 수 · 잠금 모드 ON — 누르면 [보안 관리] 탭으로 이동 |
| [보안 관리] 탭 | ① 마스터 전용 잠금 모드 토글 ② 차단된 UID 목록 · 차단 해제 ③ 보안 기록(최신 50건) · [모두 확인] · 실시간 미확인 표시 |
| [배포 관리] 탭 | 새 버전 배포 정보(`app_release`) 조회·편집 — 버전 코드·이름·최소 요구 버전·https 링크·SHA-256·강제 업데이트·변경 사항 |
| [본부 관리자]의 [보안 잠금] 탭 | `hq`/`branch_manager`/`vehicle` 자동 잠금 해제 |
| [지사팀장]의 [보안 잠금] 탭 | 자기 지사 `vehicle` 자동 잠금 해제 |

---

## 8. 인앱 업데이트 무결성

- 앱은 시작 시 `system_config/app_release` 를 실시간 구독하고, `BuildConfig.VERSION_CODE < latestVersionCode` 이면 업데이트 안내를 띄웁니다.
- `forceUpdate == true` 이거나 현재 버전이 `minRequiredVersionCode` 미만이면 **닫기 불가(필수 업데이트)**.
- 다운로드 버튼은 **`https://` 주소만** 브라우저/다운로더로 엽니다(`openHttpsUrl`). `http://`, `file://`, `intent:` 등은 차단.
- `sha256` 값이 있으면 다이얼로그에 표시해 내려받은 APK 의 SHA-256 과 대조할 수 있습니다.
- 서버 규칙(`validAppRelease`)도 `https://` 링크·길이·형식을 검증하며, 쓰기는 `isActiveMaster()` 만 가능합니다.
