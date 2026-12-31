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
export const APP_VERSION = "1.1.1";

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
