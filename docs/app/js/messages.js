// 가입·초대 문자 문구 + 보내기 모달 (Android JoinMessages.kt v1.0.6 과 같은 문구)
import { SELECT_PAGE_URL, PWA_URL, VEHICLE_PWA_URL, DEFAULT_APK_DOWNLOAD_URL } from "./config.js";
import {
  toTeamName, formatCallSign, displayTarget, prettyPhone, el, showModal, clear, toast,
  shareText, copyText, smsHref, normalizePhone,
} from "./util.js";
import { getApkDownloadUrl } from "./core.js";

export const APP_NAME = "호남안전ON";
export const DEEP_LINK_VEHICLE = "honambpsafety://join?tab=vehicle";
export const DEEP_LINK_ADMIN = "honambpsafety://join-admin?tab=admin";

export const LINK_KINDS = [
  { key: "all", label: "선택 페이지(전체)" },
  { key: "android", label: "안드로이드 APK" },
  { key: "iphone", label: "아이폰 웹앱" },
];
// 차량(호출부) 가입 안내 문자는 v1.2.14부터 웹앱 전용 링크 하나만 안내하므로 링크 종류 칩이 없습니다.
// v1.2.16: 소팀장 초대 문자도 안드로이드·아이폰 방법을 한 번에 안내하므로 링크 종류 칩이 없습니다.

export function vehicleWebUrl() {
  // v1.2.1: 차량 전용 로그인 화면 (?mode=vehicle) — 관리자·마스터 탭 숨김
  return VEHICLE_PWA_URL;
}

function installSection(kind, apkUrl) {
  const url = (apkUrl || "").trim() || DEFAULT_APK_DOWNLOAD_URL;
  if (kind === "android") {
    return `① 앱 설치 (안드로이드 APK 다운로드 · 개인폰 권장):\n${url}`;
  }
  if (kind === "iphone") {
    return `① 아이폰 웹앱 접속 (앱 설치 없이 바로 사용):\n${PWA_URL}\n· Safari에서 열고 공유 버튼(□↑) → [홈 화면에 추가]를 누르면 앱처럼 사용할 수 있습니다.\n· 안드로이드 앱을 쓰는 분은 ${SELECT_PAGE_URL} 에서 받으세요.`;
  }
  if (kind === "vehicle_web") {
    return `① 웹앱 바로 열기 (설치 없음 · 모바일키퍼 업무폰 OK):\n${vehicleWebUrl()}\n· Safari·브라우저에서 열고 공유 → [홈 화면에 추가]하면 앱처럼 사용할 수 있습니다.\n· 안드로이드 개인폰은 선택 페이지에서 APK를 받을 수 있습니다: ${SELECT_PAGE_URL}`;
  }
  return `① 설치·접속 (안드로이드·아이폰·업무폰 선택):\n${SELECT_PAGE_URL}\n· 안드로이드(관리자·개인폰 권장): [안드로이드 앱 다운로드] 버튼 → APK 설치\n· 아이폰·모바일키퍼 업무폰(차량): [차량 BP용 웹앱 열기] 버튼 → 홈 화면에 추가\n(안드로이드 APK 직다운: ${url})`;
}

function joinStepSection(kind, deepLink, tabLabel) {
  if (kind === "android") {
    return `② 앱 설치 후 아래 링크를 누르면 [${tabLabel}] 탭이 바로 열립니다.\n${deepLink}`;
  }
  if (kind === "iphone" || kind === "vehicle_web") {
    return `② 홈 화면에 추가한 호남안전ON을 열고 [${tabLabel}] 탭을 눌러 주세요.`;
  }
  return `② 가입·로그인 방법\n· 안드로이드 앱: 설치 후 아래 링크를 누르면 [${tabLabel}] 탭이 바로 열립니다.\n  ${deepLink}\n· 아이폰·업무폰 웹앱: 홈 화면의 호남안전ON을 열고 [${tabLabel}] 탭을 눌러 주세요.`;
}

/**
 * v1.2.14: 차량 가입 안내 문자 — Android JoinMessages.forVehicle 과 같은 문구.
 *  - 웹앱 전용 링크(?mode=vehicle) 하나만 안내 (안드로이드 APK·선택 페이지 줄 제거)
 *  - pin: 소팀장이 차량 등록/수정에서 **방금 지정한** PIN 4자리(메모리 평문)일 때만 넘김.
 *    Firestore 에는 pinHash(SHA-256)만 저장되어 복원할 수 없으므로, 저장된 차량에서 나중에 다시 보낼 때(pin 없음)는
 *    `· PIN 번호` 줄을 생략합니다. (임의 값 넣지 않음)
 */
export function buildVehicleMessage(teamNameInput, callsign, area, phone, pin = null) {
  const teamName = toTeamName(teamNameInput);
  const target = displayTarget(callsign, area);
  const plainCallSign = formatCallSign(callsign);
  const pinText = String(pin == null ? "" : pin).trim();
  const lines = [
    `[${APP_NAME}] ${teamName} 차량 안전체크 가입 안내`,
    "",
    "① 웹앱 바로 열기 (설치 없음 · 업무폰 OK):",
    vehicleWebUrl(),
    "· 브라우저(크롬·사파리)에서 열고 메뉴/공유 → [홈 화면에 추가]하면 앱처럼 바로 열립니다.",
    "",
    "② 홈 화면에 추가한 호남안전ON을 열면 차량 전용 화면이 바로 열립니다.",
    "",
    "③ 가입 화면에서 아래 정보를 직접 입력해 주세요. (소팀장이 미리 등록한 정보와 일치해야 가입)",
    `· 소팀명: ${teamName}`,
    `· 호출부호: ${plainCallSign}`,
  ];
  if (String(area || "").trim()) lines.push(`· 담당지역: ${String(area).trim()}`);
  lines.push(`· 핸드폰번호: ${prettyPhone(phone)}`);
  if (pinText) lines.push(`· PIN 번호: ${pinText}`);
  lines.push(
    "",
    "[주요 메뉴 안내]",
    "· 홈: 오늘 날씨(GPS·최저/최고)와 안전 소식 한눈에 보기",
    "· 안전체크: 알림 온 안전 문구 확인·체크 후 제출 (최근 24시간·날짜별 조회)",
    "· 안전뉴스: 오늘의 안전 영상 4개 + 날씨·기상 안전뉴스 (정차 중에만 시청)",
    "· 정기점검: 블랙박스·사다리(매월), 차량용 소화기(1·4·7·10월) 점검 등록",
    "  ※ 장비 이상 시 추가 등록할 수 있으며, 이상 유무를 바로 확인·조치하기 위함입니다.",
    "· 제출기록: 내가 올린 안전체크·점검 내역 확인 및 수정",
    "",
    // v1.2.21: 최초 로그인 시 알림·위치 권한 허용 필수 안내
    "※ 최초 로그인 시 뜨는 [알림 허용]과 [위치(GPS) 허용]을 반드시 눌러 주세요!",
    "(거부 시 안전 알림·현재 위치 날씨를 받을 수 없습니다)",
    "",
    `가입 후 알림 허용까지 눌러 주시면 정해진 시간에 ${target} 안전 문구 알림이 울립니다.`,
  );
  return lines.join("\n").trim();
}

/**
 * v1.2.16: 소팀장 앱 초대 문자 — Android JoinMessages.forManager 와 같은 문구.
 *  - 안드로이드(앱 설치 + honambpsafety://join-admin?tab=admin 딥링크)와
 *    아이폰(앱 설치 불가 · 웹앱 전용 ?mode=admin) 방법을 한 번에 안내 (링크 종류 칩 없음).
 *  - pin: 마스터/본부가 소팀장 PIN 4자리를 **방금 지정·저장한 직후** 넘기는 평문 PIN(메모리)일 때만
 *    `· PIN 번호: ...` 줄을 포함합니다. Firestore 에는 managerPinHash 만 저장되어 나중에 다시 보낼 때는 생략합니다.
 */
export function buildManagerMessage(teamNameInput, managerTitle, managerPhone, pin = null) {
  const teamDisplay = toTeamName(teamNameInput);
  const pinText = String(pin == null ? "" : pin).trim();
  const apkUrl = SELECT_PAGE_URL + "honam-safety-on.apk";
  const adminWebUrl = PWA_URL + "?mode=admin";
  const lines = [
    `[${APP_NAME}] ${teamDisplay} 소팀장 앱 초대 안내`,
    "",
    "① 기기별 설치·접속 방법",
    "· 안드로이드 (앱 설치):",
    `  ${apkUrl}`,
    "  (설치 후 아래 링크를 누르면 [관리자 로그인] 탭이 바로 열립니다)",
    `  ${DEEP_LINK_ADMIN}`,
    "",
    "· 아이폰 (앱 설치 불가 · 웹앱 전용):",
    `  ${adminWebUrl}`,
    "  (Safari에서 열고 공유 → [홈 화면에 추가]하면 앱처럼 쓸 수 있습니다.",
    "   위 링크는 차량용과 달리 [관리자·소팀장 로그인] 화면이 바로 열립니다.)",
    "",
    "② 가입 화면에서 아래 정보를 직접 입력해 주세요.",
    `· 소팀명: ${teamDisplay}`,
    `· 소팀장 이름: ${managerTitle}`,
    `· 핸드폰번호: ${prettyPhone(managerPhone)}`,
  ];
  if (pinText) lines.push(`· PIN 번호: ${pinText}`);
  lines.push(
    "",
    "로그인 후 [재승인 요청하기]를 눌러 주시면 마스터 승인 대기로 접수됩니다.",
    "승인되면 차량 등록과 매일 다른 알림 시각·안전 문구 설정을 바로 사용하실 수 있습니다.",
  );
  return lines.join("\n").trim();
}

export function buildHqMessage(name, phone, apkUrl, kind = "all") {
  const lines = [
    `[${APP_NAME}] 본부 관리자 초대 안내`,
    "",
    installSection(kind, apkUrl),
    "",
    joinStepSection(kind, DEEP_LINK_ADMIN, "관리자 로그인"),
    "",
    "③ 가입 화면에서 아래 정보를 직접 입력해 주세요. (소팀명은 비워두세요)",
    `· 이름: ${name}`,
    `· 핸드폰번호: ${prettyPhone(phone)}`,
    "",
    "로그인하면 마스터 승인 대기로 접수됩니다. 마스터가 승인하면 본부 관리자로 입장됩니다.",
  ];
  return lines.join("\n").trim();
}

/**
 * 가입·배포 링크 보내기 모달.
 * kind 칩(전체(선택 페이지) / 안드로이드 APK만 / 아이폰 웹앱만)을 탭하면 문자 본문이 즉시 바뀝니다.
 * build(kind, apkUrl) → 문자열
 */
export async function openSendLinkModal({ title, phone, build, initialKind = "all", kinds = LINK_KINDS }) {
  let apkUrl = DEFAULT_APK_DOWNLOAD_URL;
  try { apkUrl = await getApkDownloadUrl(); } catch {}
  let kind = initialKind;
  const preview = el("div", { class: "msg-box pre" });
  const chips = el("div", { class: "wrap-gap" });
  const body = el("div", {});

  const currentMessage = () => build(kind, apkUrl);
  const refresh = () => {
    clear(chips);
    for (const k of kinds) {
      chips.appendChild(el("button", {
        type: "button", class: `chip${kind === k.key ? " selected" : ""}`, text: k.label,
        on: { click: () => { kind = k.key; refresh(); } },
      }));
    }
    preview.textContent = currentMessage();
    smsLink.setAttribute("href", smsHref(phone, currentMessage()));
  };

  const smsLink = el("a", { class: "btn btn-primary btn-block", href: smsHref(phone, currentMessage()), text: "문자(SMS)로 보내기" });
  body.appendChild(el("div", { class: "field-label", text: "보낼 대상" }));
  body.appendChild(el("div", { class: "small mb6", text: `${title} · ${prettyPhone(phone)}` }));
  // v1.2.14: kinds 가 비어 있으면(차량 가입 안내 = 웹앱 링크 하나만) 링크 종류 칩 줄을 숨깁니다.
  if (kinds.length) {
    body.appendChild(el("div", { class: "field-label", text: "링크 종류 (탭해서 선택)" }));
    body.appendChild(chips);
  }
  body.appendChild(el("div", { class: `field-label${kinds.length ? " mt10" : ""}`, text: "보낼 문구 미리보기" }));
  body.appendChild(preview);
  body.appendChild(el("div", { class: "col mt10" }, [
    smsLink,
    el("button", { type: "button", class: "btn btn-tonal btn-block", text: "카카오톡/공유로 보내기", on: { click: () => shareText("가입 링크 보내기", currentMessage()) } }),
    el("button", { type: "button", class: "btn btn-outline btn-block", text: "문구 복사", on: { click: () => copyText("가입 링크", currentMessage()) } }),
  ]));
  refresh();
  const m = showModal({ title, body, actions: [{ label: "닫기", kind: "outline" }] });
  // 문자 앱으로 넘어가면 모달 닫기
  smsLink.addEventListener("click", () => setTimeout(() => m.close(null), 400));
  return m;
}

export { normalizePhone, toast };
