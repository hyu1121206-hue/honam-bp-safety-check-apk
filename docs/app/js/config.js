// 호남안전ON 웹앱(PWA) 설정 — 공개 클라이언트 키입니다(보안은 Firestore 규칙이 담당).
export const firebaseConfig = {
  apiKey: "AIzaSyBwt6PnQTWMQ3F5Ra5Qc1vid7yyCV89Dws",
  authDomain: "honam-safety-on.firebaseapp.com",
  projectId: "honam-safety-on",
  storageBucket: "honam-safety-on.firebasestorage.app",
  messagingSenderId: "715521781202",
  appId: "1:715521781202:web:a71fe445c7e8f612a16c0b",
};

export const APP_NAME = "호남안전ON";
export const APP_VERSION = "1.2.3";

// v1.2.0: 차량·관리자 '정기점검' 메뉴 (월 1회 · 블랙박스/사다리 공통 구조)
//  - 사진 필수(최소 1장 · 최대 2장) · 장당 Base64 300,000자(≈225KB) 이하로 압축 → Firestore 1MB 문서 한도 안전
//  - 새 점검표를 추가할 때는 INSPECTION_TYPES 배열에 항목만 추가하면 됩니다(웹·Android 동일 구조).
export const MAX_INSPECTION_PHOTOS = 2;
export const MAX_INSPECTION_PHOTO_BASE64_CHARS = 300000;
export const INSPECTION_PHOTO_MAX_SIDE_PX = 800;
export const INSPECTION_BAD_VALUES = ["불량", "미완료", "이상"];

// 점검표 항목 (사진·비상연락 원문 그대로)
//  kind: "text" = 직접 입력, "choice" = 선택(옵션)
export const INSPECTION_TYPES = [
  {
    key: "blackbox",
    label: "블랙박스",
    menuLabel: "블랙박스 점검",
    icon: "📹",
    items: [
      { key: "type", kind: "text", label: "블랙박스 종류는 무엇인가?", placeholder: "예: 스마트카로졸음", defaultValue: "스마트카로졸음" },
      { key: "power", kind: "choice", label: "블랙박스 작동 상태는 양호한가?", options: ["양호", "불량"] },
      { key: "exterior", kind: "choice", label: "블랙박스 외관상태는 양호한가?", options: ["양호", "불량"] },
      { key: "install", kind: "choice", label: "블랙박스 설치상태는 양호한가?", options: ["양호", "불량"] },
      { key: "attach", kind: "choice", label: "블랙박스 부착상태는 양호한가?", options: ["양호", "불량"] },
      { key: "innercam", kind: "choice", label: "블랙박스 내부카메라 부착상태는 양호한가?", options: ["양호", "불량"] },
      { key: "cushion", kind: "choice", label: "졸음예방 진동방석은 정상 작동하는가?", options: ["양호", "불량"] },
      { key: "uds", kind: "choice", label: "졸음예방 UDS(눈감지기)는 정상 작동하는가?", options: ["양호", "불량"] },
      { key: "sd", kind: "choice", label: "예비 SD카드는 구비되어 있는가?", options: ["양호", "불량"] },
      { key: "update", kind: "choice", label: "안전운전도우미 업데이트는 하였는가?", options: ["완료", "미완료"] },
      { key: "version", kind: "text", label: "안전운전도우미 버전 일자 작성", placeholder: "예: 12월 14일" },
    ],
  },
  {
    key: "ladder",
    label: "사다리",
    menuLabel: "사다리 점검",
    icon: "🪜",
    items: [
      { key: "bolts", kind: "choice", label: "사다리를 구성하는 볼트, 고정나사는 양호한가?", options: ["양호", "불량"] },
      { key: "frame", kind: "choice", label: "사다리 프레임, 발판은 닳거나 깨지지 않았는가?", options: ["양호", "불량"] },
      { key: "slip", kind: "choice", label: "발판 미끄럼방지 부분은 양호한가?", options: ["양호", "불량"] },
      { key: "bent", kind: "choice", label: "사다리 프레임이나 발판은 구부러지지 않았는가?", options: ["양호", "불량"] },
      { key: "hinge", kind: "choice", label: "사다리 안전장치(힌지/안전고리)는 잘 작동되는가?", options: ["양호", "불량"] },
      { key: "loose", kind: "choice", label: "전체 부품이 느슨하고 흔들리지 않는가?", options: ["양호", "불량"] },
      { key: "hingejoint", kind: "choice", label: "경첩 이음쇠는 양호한가?", options: ["양호", "불량"] },
      { key: "boardwear", kind: "choice", label: "발판은 깨지거나 닳지 않았는가?", options: ["양호", "불량"] },
    ],
  },
  {
    key: "extinguisher",
    label: "소화기",
    menuLabel: "차량용 소화기 점검",
    icon: "🧯",
    period: "quarter", // 분기 1회 (1·4·7·10월 1~2일 KST 활성)
    items: [
      { key: "lost", kind: "choice", label: "소화기는 분실되지 않았는가?", options: ["양호", "불량"] },
      { key: "pin", kind: "choice", label: "소화기 안전핀은 빠지지 않고 고정되어 있는가?", options: ["양호", "불량"] },
      { key: "gauge", kind: "choice", label: "소화기 게이지는 초록색에 위치해 있는가?", options: ["양호", "불량"] },
      { key: "age", kind: "choice", label: "소화기 내구년한 이내에 있는가?", options: ["양호", "불량"] },
      { key: "use", kind: "choice", label: "소화기 사용에 문제가 없는가?", options: ["양호", "불량"] },
      { key: "spares", kind: "text", label: "지사 보유 예비 차량용 소화기는 몇대인가?", placeholder: "예: 2" },
    ],
  },
];

// 소화기 분기 점검 활성 기간 (KST 기준 1·4·7·10월 1~2일)
export const EXTINGUISHER_MONTHS = [1, 4, 7, 10];

export function inspectionTypeOf(key) {
  return INSPECTION_TYPES.find((t) => t.key === key) || INSPECTION_TYPES[0];
}

// v1.1.1: 주행 중 안전 뉴스 영상 시청 자동 차단 기준(GPS 속도 km/h) · 하루 안전 뉴스 목표 건수
//  - GPS 속도가 확인되어 이 값 이상이면 재생 차단, 미만이면 바로 재생
//  - 속도를 확인할 수 없으면(실내·터널·권한 거부) '정차 중입니다' 확인 체크로 폴백
export const DRIVING_SPEED_LIMIT_KMH = 15;
export const NEWS_VIEW_TARGET = 3;

// 웹 푸시(Web Push · VAPID) 공개키 — 공개키는 공개되어도 안전하며, 개인키는 GitHub Actions Secret(VAPID_PRIVATE_KEY)에만 둡니다.
export const WEB_PUSH_VAPID_PUBLIC_KEY =
  "BK4zvm2xkv9eUsf8M3rtKadiSl2HFIOW4hf0O4GJ_qvH0ULw32yQkNvAVUhX37V0n934yHWvbQO2Q6pzvlLbUAY";

// 배포 주소 (무료 Firebase Hosting · 공개 · 개인정보 아님)
export const SELECT_PAGE_URL = "https://honam-safety-on.web.app/";
export const PWA_URL = SELECT_PAGE_URL + "app/";
// v1.2.1: 차량 배포 전용 링크 — 접속하면 관리자·마스터 로그인 탭을 숨기고 차량 가입/입장 화면만 표시(기기에 저장·유지)
export const VEHICLE_PWA_URL = PWA_URL + "?mode=vehicle";
// v1.2.1: 차량 전용 모드를 해제하고 3개 탭(관리자·차량·마스터)을 다시 보여 주는 주소
export const ADMIN_PWA_URL = PWA_URL + "?mode=admin";
export const DEFAULT_APK_DOWNLOAD_URL = SELECT_PAGE_URL + "honam-safety-on.apk";

// Android 앱과 100% 동일한 해시 규칙
export const SALT = "honam-bp-safety-check-v1";

export const MAX_SAFETY_MESSAGES = 5;
export const MAX_SAFETY_MESSAGE_LENGTH = 500;
export const CONFIRM_TEXT = "확인완료";
export const PHOTO_MAX_SIDE_PX = 800;
export const MAX_PHOTO_BASE64_CHARS = 600000;

export const WEATHER_OPTIONS = ["맑음", "흐림", "비", "폭설", "결빙/빙판", "한파", "안개", "강풍"];
export const PHOTO_REQUIRED_WEATHERS = ["폭설", "결빙/빙판"];

export const DEFAULT_SAFETY_MESSAGES = [
  "심야 지연출발 금지 · 출발 전 차량 점검 후 안전운행 하세요.",
  "음주·숙취 상태에서는 절대 운행하지 마세요.",
  "차량 외관·타이어·등화·브레이크 이상 여부를 확인하세요.",
  "블랙박스와 안전장비가 정상 작동하는지 확인하세요.",
];

export const DEFAULT_CHECKLIST = [
  "음주·숙취 없음 확인",
  "차량 외관·타이어·등화·브레이크 점검",
  "블랙박스 및 안전장비 이상 없음",
  "지연출발 금지 및 안전운행 확인",
];

export const BUILT_IN_SAFETY_TEMPLATES = [
  {
    id: "builtin_snow",
    title: "폭설",
    messages: [
      "폭설 시 감속운행 · 급제동·급핸들 금지, 안전거리를 평소의 3배 이상 확보하세요.",
      "출발 전 눈·성에 제거와 타이어·체인 상태를 확인하고, 전조등·비상등을 켜고 운행하세요.",
      "폭설 시 위험 구간은 우회하거나 지연 출발을 지사팀장에게 확인받으세요.",
    ],
  },
  {
    id: "builtin_ice",
    title: "결빙/빙판",
    messages: [
      "빙판길에서는 급제동·급가속·급회전 금지, 엔진브레이크로 서서히 감속하세요.",
      "다리 위·터널 출입구·그늘진 커브는 결빙 위험 구간이니 서행하세요.",
      "출발 전 타이어 마모 상태와 워셔액·부동액을 확인하세요.",
    ],
  },
  {
    id: "builtin_cold",
    title: "한파",
    messages: [
      "한파 시 출발 전 배터리와 냉각수(부동액) 상태를 확인하세요.",
      "장시간 야외 근무 시 방한용품을 착용하고, 동상 위험이 느껴지면 즉시 휴식하세요.",
      "창문 결로·성에가 생기면 완전히 제거한 뒤 출발하세요.",
    ],
  },
  {
    id: "builtin_rain",
    title: "비·미끄럼",
    messages: [
      "비 오는 날은 평소보다 20~30% 감속하고 안전거리를 충분히 확보하세요.",
      "빗길 급제동·급핸들 금지, 와이퍼와 전조등 상태를 확인하세요.",
      "웅덩이·터널 출구 등 수막 가능 구간은 서행하고 전조등을 켜세요.",
    ],
  },
  {
    id: "builtin_night",
    title: "야간·심야운행",
    messages: [
      "심야 지연출발 금지 · 출발 전 차량 점검 후 안전운행 하세요.",
      "야간에는 전조등·비상등을 확인하고, 졸음이 느껴지면 즉시 안전한 곳에 정차하세요.",
      "심야 이동 시 목적지와 경로를 지사팀장에게 공유하세요.",
    ],
  },
];

export const QUICK_TIMES = ["04:00", "04:30", "05:00", "05:30", "06:00"];

/* ================= v1.2.3: 계절 × 주간/야간 자동 입력 템플릿 (실시간 기온·날씨 제외) =================
   - 상시 고정 필수 수칙(계절·주야 무관): 교차로 운전수칙 · 도로교통법규 · 도로 제한속도 · 졸음운전 지침 · 통신기기 조작 금지 · 현장 작업 안전
   - 야간(19:00~06:59) 전용 추가: 심야 지연출발 지침(01시 이후) · 산간·외곽 야생동물 출현 대비
   - 계절별(선택한 날짜의 월 기준): 겨울(12~2월) · 봄(3~5월) · 여름(6~8월) · 가을(9~11월)
   - 문구는 최대 5칸(MAX_SAFETY_MESSAGES) 안에 모두 들어가도록 묶고, 소팀장이 그대로 보내거나 원하는 칸만 자유롭게 수정할 수 있습니다. */
export const SAFETY_SEASONS = {
  winter: { label: "겨울", months: [12, 1, 2], line: "기온 하강 도로 결빙·블랙아이스·교량/그늘진 도로 서행, 눈·비·제설 미완료 구간 무리한 진입 금지, 승하차 시 미끄럼·발밑 확인." },
  spring: { label: "봄", months: [3, 4, 5], line: "아침 짙은 안개·황사/미세먼지 시야 확보, 춘곤증 졸음운전 주의, 해빙기 낙석·배수로·현장 주변 확인." },
  summer: { label: "여름", months: [6, 7, 8], line: "폭염·열사병 예방 충분한 수분 섭취·휴식, 장마/국지성 호우 침수 구간 우회 및 감전 주의, 타이어 과열/펑크 점검." },
  autumn: { label: "가을", months: [9, 10, 11], line: "일교차 짙은 안개·낙엽 미끄럼 주의, 조기 일몰 전방 주시 및 전조등 점등, 산간 외곽 야생동물 출현 주의." },
};

export const SEASONAL_FIXED_COMMON = [
  "교차로 운전수칙 준수 — 일시정지 · 우회전 보행자 확인 · 신호 준수",
  "도로교통법규 철저 준수",
  "도로 제한속도 준수 — 감속 운행 · 급가속/급제동 금지",
];

export const SEASONAL_FIXED_DUTIES = [
  "졸음운전 지침 — 신호 지령 시 반드시 관제에 출동 보고 후 출동할 것. 출동 보고 누락 절대 금지.",
  "통신기기 조작 금지 — 운행 중 휴대전화 및 통신기기 조작 금지 (안전한 장소 정차 후 진행).",
  "현장 작업 안전 — 사다리 작업 시 아웃트리거 완전 전개·고정 및 안전모 착용 필수. 당사 지정 사다리 외 절대 사용 금지.",
];

export const SEASONAL_NIGHT_ONLY = {
  lateStart: "심야 지연출발 지침 — 01시 이후 심야 지연출발은 휴게시간 사용 외 소명 불가. 이유 불문 즉시 출발하지 않을 경우 관제에 사유를 예외 없이 즉시 보고.",
  wildlife: "산간·외곽도로 야생동물 갑작스러운 출현 대비, 급격한 핸들 조작 삼가.",
};

/** 날짜(YYYY-MM-DD)의 월 기준 계절 키 */
export function safetySeasonKey(dateStr) {
  const m = parseInt(String(dateStr || "").slice(5, 7), 10);
  if (!m || m < 1 || m > 12 || m === 12 || m <= 2) return "winter";
  if (m <= 5) return "spring";
  if (m <= 8) return "summer";
  return "autumn";
}

/** 발송 시각 기준 주간(07:00~18:59)/야간(19:00~06:59) 키 — 시각 미선택이면 주간 */
export function safetyDayNightKey(timeStr) {
  const parts = String(timeStr || "").trim().split(":");
  if (parts.length !== 2) return "day";
  const h = parseInt(parts[0], 10), mi = parseInt(parts[1], 10);
  if (Number.isNaN(h) || Number.isNaN(mi)) return "day";
  const mins = h * 60 + mi;
  return mins >= 420 && mins < 1140 ? "day" : "night";
}

/** 계절 × 주간/야간 안전 문구 템플릿 — { key, seasonKey, seasonLabel, period, periodLabel, title, header, messages(최대 5) } */
export function seasonalSafetyTemplate(dateStr, timeStr) {
  const seasonKey = safetySeasonKey(dateStr);
  const season = SAFETY_SEASONS[seasonKey];
  const period = safetyDayNightKey(timeStr);
  const isNight = period === "night";
  const periodLabel = isNight ? "야간" : "주간";
  const header = isNight ? `【${season.label} 야간 근무 안전 당부】` : `【${season.label} 주간 안전 키워드】`;
  const fixedTail = "당일 기상·도로 상태 확인 후 운행";
  const messages = isNight
    ? [
        [header, ...SEASONAL_FIXED_COMMON].join("\n"),
        SEASONAL_FIXED_DUTIES.join("\n"),
        SEASONAL_NIGHT_ONLY.lateStart,
        [season.line, SEASONAL_NIGHT_ONLY.wildlife].join("\n"),
        fixedTail,
      ]
    : [
        [header, ...SEASONAL_FIXED_COMMON].join("\n"),
        [SEASONAL_FIXED_DUTIES[0], SEASONAL_FIXED_DUTIES[1]].join("\n"),
        SEASONAL_FIXED_DUTIES[2],
        season.line,
        fixedTail,
      ];
  return {
    key: `${seasonKey}_${period}`, seasonKey, seasonLabel: season.label, period, periodLabel,
    title: `${season.label} ${periodLabel}`, header, messages: messages.map((m) => m.slice(0, MAX_SAFETY_MESSAGE_LENGTH)),
  };
}
