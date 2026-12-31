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
// 차량(호출부)은 모바일키퍼 업무폰에서 APK 설치가 막히므로 웹앱을 기본으로 고른다
export const VEHICLE_LINK_KINDS = [
  { key: "vehicle_web", label: "차량용 웹앱" },
  { key: "all", label: "선택 페이지(전체)" },
  { key: "android", label: "안드로이드 APK" },
];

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
  return `① 설치·접속 (안드로이드·아이폰·업무폰 선택):\n${SELECT_PAGE_URL}\n· 안드로이드(관리자·개인폰 권장): [안드로이드 앱 다운로드] 버튼 → APK 설치\n· 아이폰·모바일키퍼 업무폰(차량): [차량 기사님용 웹앱 열기] 버튼 → 홈 화면에 추가\n(안드로이드 APK 직다운: ${url})`;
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

// v1.2.1: 차량 안내 문자 전용 ② 단계 — 웹앱은 차량 전용 화면(?mode=vehicle)으로 바로 열림
function vehicleJoinStepSection(kind) {
  if (kind === "android") {
    return `② 앱 설치 후 아래 링크를 누르면 [차량 가입/입장] 탭이 바로 열립니다.\n${DEEP_LINK_VEHICLE}`;
  }
  if (kind === "vehicle_web") {
    return "② 홈 화면에 추가한 호남안전ON을 열면 차량 전용 화면(안전체크 · 정기점검)이 바로 열립니다.";
  }
  return `② 가입·로그인 방법\n· 안드로이드 앱: 설치 후 아래 링크를 누르면 [차량 가입/입장] 탭이 바로 열립니다.\n  ${DEEP_LINK_VEHICLE}\n· 아이폰·업무폰 웹앱: 아래 주소로 열면 차량 전용 화면(안전체크 · 정기점검)이 바로 열립니다.\n  ${vehicleWebUrl()}`;
}

export function buildVehicleMessage(teamNameInput, callsign, area, phone, apkUrl, kind = "vehicle_web") {
  const teamName = toTeamName(teamNameInput);
  const target = displayTarget(callsign, area);
  const plainCallSign = formatCallSign(callsign);
  const lines = [
    `[${APP_NAME}] ${teamName} 차량 안전체크 가입 안내`,
    "",
    installSection(kind, apkUrl),
    "",
    vehicleJoinStepSection(kind),
    "",
    "③ 가입 화면에서 아래 정보를 직접 입력해 주세요. (지사팀장이 미리 등록한 정보와 일치해야 가입)",
    `· 소팀명: ${teamName}`,
    `· 호출부호: ${plainCallSign}`,
  ];
  if (area) lines.push(`· 담당지역: ${area}`);
  lines.push(`· 핸드폰번호: ${prettyPhone(phone)}`);
  lines.push("");
  lines.push(`가입하면 매일 정해진 시간에 ${target} 안전 문구와 체크리스트 알림이 울립니다.`);
  return lines.join("\n").trim();
}

export function buildManagerMessage(teamNameInput, managerTitle, managerPhone, apkUrl, kind = "all") {
  const teamDisplay = toTeamName(teamNameInput);
  const lines = [
    `[${APP_NAME}] ${teamDisplay} 소팀장 앱 초대 안내`,
    "",
    installSection(kind, apkUrl),
    "",
    joinStepSection(kind, DEEP_LINK_ADMIN, "관리자 로그인"),
    "",
    "③ 가입 화면에서 아래 정보를 직접 입력해 주세요.",
    `· 소팀명: ${teamDisplay}`,
    `· 소팀장 이름: ${managerTitle}`,
    `· 핸드폰번호: ${prettyPhone(managerPhone)}`,
    "",
    "로그인하면 마스터 승인 대기로 접수됩니다. 마스터가 승인하면 차량 등록과 매일 다른 알림 시각·안전 문구 설정을 할 수 있습니다.",
  ];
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
  body.appendChild(el("div", { class: "field-label", text: "링크 종류 (탭해서 선택)" }));
  body.appendChild(chips);
  body.appendChild(el("div", { class: "field-label mt10", text: "보낼 문구 미리보기" }));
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
