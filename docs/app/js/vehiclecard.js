// v1.2.8: 관리자 현황(마스터·본부) · 소팀장 오늘 현황 공용 — 차량 카드 항목별 구역 분리
//  ① 헤더(호출부호 + 가입·로그인 배지 + 우측 [로그인 기록]/[전화]) ② 안전메시지 체크(별도 박스 · MM-DD HH:mm 칩 · 초까지 제출 시각)
//  ③ 정기점검 3종(3등분 그리드 · 클릭 시 상세 모달) ④ 안전뉴스(배지 + 최근 시청 한 줄 말줄임) ⑤ 마지막 제출 정보(제출 시각 초까지 + 날씨 태그)
//
// v1.2.21: 컴팩트 아코디언 — 기본은 접힘(요약 2줄)이라 1화면에 차량 여러 대가 한눈에 들어옵니다.
//  · 1줄: 호출부호(굵게) + 핵심 상태 배지(제출 완료/미제출 N회/발송 전/발송 알림 없음 …) + [🔔 재로그인](미로그인 차량) + 📞 + ▼/▲
//  · 2줄: 요약 칩 — 정기점검 X/3 · 로그인 상태(● 로그인됨 / 로그아웃됨) · 뉴스 X/4(시청한 경우에만) + 권한 경고 칩(알림 꺼짐 / GPS 꺼짐 — 문제 있을 때만)
//  · v1.2.22: '뉴스 미시청' 칩은 숨기고(v1.2.21+ 시청한 차량만 뉴스 X/4 표시) 로그인 상태 배지를 접힘에 바로 표시합니다.
//  · ▼(▲) 를 누르면 기존 상세(가입·로그인·기기 배지, 최근 접속, 통화번호, 회차별 체크, 정기점검 3종, 안전뉴스, 마지막 제출,
//    [로그인 기록]·[기기 초기화]·[재로그인 알림], 권한 상태 + [📍 GPS 켜기 알림])가 전부 펼쳐집니다.
//  · 펼침 상태는 모듈 메모리(expandedVehicleIds)에 기억되어 실시간 갱신·재렌더에도 유지됩니다.
//  · [전체 펼치기]/[전체 접기] 는 manager.js · admin.js 에서 setAllVehicleCardsExpanded() 로 제어합니다.
import {
  el, Pill, showModal, formatClock, formatStampSec, photoSrc, vehicleTitle, prettyPhone, callPhoneOf,
  newsViewBadge, newsViewRecentLine, newsViewDistinct, toast, copyText,
} from "./util.js";
import { NEWS_VIEW_TARGET, APP_VERSION } from "./config.js";
import * as core from "./core.js";
import { buildRoundBadges, vehicleStatusBadge, roundsOfVehicle } from "./rounds.js";
import { buildVehicleInspectionBadges, vehicleInspectionStatuses } from "./inspection.js";
import { vehicleJoinPill, vehicleLoginPill, vehicleDevicePill, vehicleLoginMeta, loginLogButton } from "./loginlog.js";

/* ======================= v1.2.21: 펼침 상태(아코디언) ======================= */
const expandedVehicleIds = new Set();

/** 해당 차량 카드가 펼쳐져 있는지 */
export function isVehicleCardExpanded(vehicleId) {
  return expandedVehicleIds.has(vehicleId);
}
/** 차량 카드 하나만 펼치기/접기 */
export function setVehicleCardExpanded(vehicleId, expanded) {
  if (!vehicleId) return;
  if (expanded) expandedVehicleIds.add(vehicleId);
  else expandedVehicleIds.delete(vehicleId);
}
/** 여러 차량 카드 전체 펼치기(true) / 전체 접기(false) — [전체 펼치기]/[전체 접기] 버튼용 */
export function setAllVehicleCardsExpanded(vehicleIds, expanded) {
  for (const id of vehicleIds || []) {
    if (!id) continue;
    if (expanded) expandedVehicleIds.add(id);
    else expandedVehicleIds.delete(id);
  }
}

/* ======================= v1.2.21: 권한 상태(알림·GPS) ======================= */
/** 켜져 있지 않은 권한만 경고 칩으로 — 기록이 없는(구버전) 차량은 표시하지 않습니다. */
export function permissionWarnings(vehicle) {
  const out = [];
  const np = String((vehicle && vehicle.notificationPermission) || "");
  const lp = String((vehicle && vehicle.locationPermission) || "");
  if (np === "denied" || np === "default") out.push({ key: "noti", text: "알림 꺼짐" });
  if (lp === "prompt" || lp === "denied") out.push({ key: "gps", text: "GPS 꺼짐" });
  return out;
}
/** v1.2.22: 위치(GPS)가 꺼짐(prompt/denied) 상태인지 */
export function isGpsOff(vehicle) {
  const lp = String((vehicle && vehicle.locationPermission) || "");
  return lp === "prompt" || lp === "denied";
}
/** v1.2.22: [📍 GPS 켜기 알림] 푸시를 보낼 수 있는 차량인지 — GPS 꺼짐 + (FCM 토큰·알림 허용 또는 웹 푸시) (v1.2.31 웹 푸시 지원) */
export function canSendGpsNotice(vehicle) {
  if (!vehicle) return false;
  return isGpsOff(vehicle) && core.hasGpsNoticeChannel(vehicle);
}
/** v1.2.31: [🔔 재로그인 알림] 푸시를 보낼 수 있는 차량인지 — 로그아웃 + (FCM 토큰 또는 웹 푸시) */
export function canSendReloginNotice(vehicle) {
  if (!vehicle) return false;
  return !vehicle.isLoggedIn && core.hasVehiclePushChannel(vehicle);
}
/** 펼침 상태 '권한 상태' 줄 — 알림: 허용 ✅ / 꺼짐 ❌ / 미설정 · GPS: 허용 ✅ / 꺼짐 ❌ / 미설정
 *  v1.2.22: 아직 권한 정보를 한 번도 보내지 않은 차량(permissionsUpdatedAt 없음)은 '미설정' 대신 '구버전(미갱신)'으로 통일 */
export function permissionStateText(vehicle) {
  const np = String((vehicle && vehicle.notificationPermission) || "");
  const lp = String((vehicle && vehicle.locationPermission) || "");
  const reported = !!(vehicle && vehicle.permissionsUpdatedAt);
  const unsetTxt = reported ? "미설정" : "구버전(미갱신)";
  const nTxt = np === "granted" ? "허용 ✅" : (np === "denied" || np === "default") ? "꺼짐 ❌" : unsetTxt;
  const lTxt = lp === "granted" ? "허용 ✅" : (lp === "denied" || lp === "prompt") ? "꺼짐 ❌" : unsetTxt;
  return `알림: ${nTxt} · GPS: ${lTxt}`;
}
export const PERMISSION_GUIDE_TEXT = [
  "[호남안전ON] 알림·위치 허용 방법",
  "· 알림: 브라우저 주소창 왼쪽 자물쇠(또는 ⋮ 메뉴) → 사이트 설정 → 알림 → 허용",
  "  (아이폰은 설정 앱 → 알림 → 호남안전ON → 알림 허용)",
  "· 위치(GPS): 설정 앱 → 위치 → 이 브라우저(호남안전ON) → 허용",
  "두 항목을 모두 허용해야 안전 알림과 현재 위치 날씨를 받을 수 있습니다.",
].join("\n");

/** 예정/발송/확인(앱 열기) 시각 — 안전메시지 체크 구역 한 줄 서브 정보 */
export function buildScheduleSubInfo(schedules, vehicle, receipt) {
  const vScheds = (schedules || []).filter((x) => core.scheduleTargetsVehicle(x, vehicle.id));
  const sc = core.pickScheduleOnDate(vScheds) || vScheds[0] || null;
  // v1.2.11: 살아 있는 스케줄이 없으면 수신 기록만 남아 있어도 서브 정보를 표시하지 않습니다(삭제된 회차 흔적 숨김).
  if (!sc) return "";
  const parts = [];
  if (sc.isMissed) parts.push(`예정 ${sc.time} · 발송 놓침`);
  else if (sc.isSent) parts.push(`예정 ${sc.time} · 발송 ${sc.sentAt ? formatClock(sc.sentAt) : "완료"}`);
  else parts.push(`예정 ${sc.time} · 발송 전`);
  if (receipt && receipt.receivedAtMs > 0) {
    const how = receipt.source === "app_open" ? "확인(앱 열기)" : (receipt.sourceLabel || "수신");
    const opened = receipt.openedAtMs && receipt.openedAtMs > 0 && receipt.openedAtMs !== receipt.receivedAtMs ? ` · 열람 ${formatClock(receipt.openedAtMs)}` : "";
    parts.push(`${how} ${formatClock(receipt.receivedAtMs)}${opened}`);
  } else if (sc && sc.isSent) {
    parts.push("수신 기록 없음(대기)");
  }
  return parts.join(" · ");
}

/* ======================= v1.2.23: 차량 앱 버전 표시 ======================= */
//  · 최신 버전(latestVersionName)은 system_config/app_release 에서 한 번 읽어 둡니다(실패 시 웹 APP_VERSION 기준).
let latestVersionName = APP_VERSION;
export function setLatestAppVersion(name) {
  const v = String(name || "").trim();
  if (v) latestVersionName = v;
}
export function getLatestAppVersion() { return latestVersionName; }
try {
  core.getAppRelease().then((r) => { if (r && r.latestVersionName) latestVersionName = String(r.latestVersionName).trim(); }).catch(() => {});
} catch {}

/**
 * v1.2.23: 차량 버전 상태 — 펼침/접힘 카드 표시용.
 *  · 최신과 같음 → { outdated:false, text:"버전: v1.2.23" }
 *  · 다름(또는 appVersion 없음) → { outdated:true, text:"구버전 v1.2.21" / "버전 미확인(구버전)" }
 *  · updateNoticeCount/updateNoticeVersion → (업데이트 알림 N/5회)
 */
export function vehicleVersionInfo(vehicle, latestName = latestVersionName) {
  const av = String((vehicle && vehicle.appVersion) || "").trim();
  const latest = String(latestName || APP_VERSION).trim();
  const count = Math.max(0, Number((vehicle && vehicle.updateNoticeCount) || 0) || 0);
  const noticeVersion = String((vehicle && vehicle.updateNoticeVersion) || "").trim();
  const noticeMatches = count > 0 && (!noticeVersion || noticeVersion === latest);
  if (!av) {
    return {
      known: false, outdated: true, appVersion: "", latest,
      text: "버전 미확인(구버전)", short: "버전 미확인",
      noticeCount: noticeMatches ? count : 0, lastNoticeAt: (vehicle && vehicle.updateNoticeLastSentAt) || 0,
    };
  }
  const outdated = !!latest && av !== latest;
  return {
    known: true, outdated, appVersion: av, latest,
    text: outdated ? `구버전 v${av}` : `버전: v${av}`, short: `v${av}`,
    noticeCount: noticeMatches ? count : 0, lastNoticeAt: (vehicle && vehicle.updateNoticeLastSentAt) || 0,
  };
}

/**
 * v1.2.21: 접힘(요약) 상태에 쓰는 값 계산 — 상태 배지 · 정기점검 X/3 · 뉴스 X/4 · 권한 경고.
 * opts: { branchId, date, schedules, submissions, receipt, newsView, inspections }
 */
export function vehicleCardSummary(vehicle, opts = {}) {
  const { branchId, date, schedules = [], submissions = [], receipt = null, newsView = null, inspections = [] } = opts;
  const subs = submissions || [];
  const status = vehicleStatusBadge(vehicle, { branchId, date, schedules, submissions: subs, receipt });
  const sts = vehicleInspectionStatuses(inspections || []);
  const inspDone = sts.filter((s) => s.status === "done").length;
  const inspIssue = sts.some((s) => s.status === "issue");
  const newsCount = newsView && newsView.viewCount > 0 ? newsView.viewCount : 0;
  const newsDistinct = newsCount ? newsViewDistinct(newsView) : 0;
  return {
    status, inspDone, inspIssue, inspTotal: sts.length,
    newsCount, newsDistinct, newsTarget: NEWS_VIEW_TARGET,
    permWarnings: permissionWarnings(vehicle),
    version: vehicleVersionInfo(vehicle),
  };
}

/**
 * v1.2.35: 접힘 차량 카드 — 오늘 보낸 회차별 제출/미제출 + 예약 예정 한 줄 표시 (추가 Firestore 읽기 0 · roundsOfVehicle 재사용)
 *  · 발송 회차 1~2개: "01:00 ✓ · 06:00 ✕" (제출=초록 ✓ · 미제출=빨강 ✕)
 *  · 발송 회차 3개 이상: 전부 완료 "3/3 ✓" · 미제출 있으면 "2/3 (06:00 미)" (미제출 최대 2개 + 외 N건)
 *  · 예약 예정(status scheduled) 회차: "22:00 예정" (주황/중립 작게)
 *  반환: [{ key, text, tone: "ok"|"miss"|"sched"|"summary-ok"|"summary-miss" }]
 */
export function collapsedRoundMarks(rounds) {
  const list = Array.isArray(rounds) ? rounds : [];
  const sent = list.filter((r) => r.schedule && r.schedule.status === "sent");
  const scheduled = list.filter((r) => r.schedule && !r.isSubmitted && r.schedule.status === "scheduled");
  const out = [];
  const done = sent.filter((r) => r.isSubmitted).length;
  const missing = sent.filter((r) => !r.isSubmitted);
  if (sent.length === 1 || sent.length === 2) {
    for (const r of sent) {
      out.push({ key: `r-${r.time}`, text: `${r.time} ${r.isSubmitted ? "✓" : "✕"}`, tone: r.isSubmitted ? "ok" : "miss" });
    }
  } else if (sent.length >= 3) {
    if (missing.length === 0) {
      out.push({ key: "sum-ok", text: `${done}/${sent.length} ✓`, tone: "summary-ok" });
    } else {
      const times = missing.map((r) => r.time).filter(Boolean);
      const shown = times.slice(0, 2).join(", ");
      const extra = times.length > 2 ? ` 외 ${times.length - 2}건` : "";
      out.push({ key: "sum-miss", text: `${done}/${sent.length} (${shown} 미${extra})`, tone: "summary-miss" });
    }
  }
  for (const r of scheduled) out.push({ key: `s-${r.time}`, text: `${r.time} 예정`, tone: "sched" });
  return out;
}

/** v1.2.35: 접힘 카드 색깔 점 — 초록 완료 · 주황 예정/지각 · 빨강 미제출 · 회색 알림 없음 */
export function vehicleCardDotTone(statusCls, statusText = "") {
  const c = String(statusCls || "");
  const t = String(statusText || "");
  if (t.includes("미제출") || t.includes("놓침")) return "red";
  if (c.includes("pill-green") || c.includes("pill-online")) return "green";
  if (c.includes("pill-red")) return "red";
  if (c.includes("pill-gray") || c.includes("pill-offline")) return "gray";
  return "orange";
}

/**
 * 차량 카드 (v1.2.21 컴팩트 아코디언).
 * opts: { branchId, date, branchName, schedules, submissions(이 차량 제출 전체), receipt, newsView, inspections, onResetDevice }
 */
export function buildVehicleCardSections(vehicle, {
  branchId, date, branchName = "", schedules = [], submissions = [], receipt = null, newsView = null, inspections = [],
  // v1.2.32: 오늘안전다짐(주간/야간) — { day: pledge|null, night: pledge|null } · 접힘 요약에 작은 칩 표시
  pledges = null,
  // v1.2.20: 소팀장/본부/마스터 [기기 초기화] — 함수를 넘길 때만 버튼 표시
  onResetDevice = null,
  // v1.2.31: 수동 [🔄 업데이트 알림 보내기] 요청자 표시(예: "남원BP소팀장 홍길동" · "본부 관리자 홍길동" · "마스터") — 넘길 때만 개별 버튼 표시
  requestedBy = null,
  // v1.2.36: 정기점검 상세 모달의 관리자 답변 작성/수정에 쓸 로그인 세션
  session = null,
}) {
  const subs = submissions || [];
  const summary = vehicleCardSummary(vehicle, { branchId, date, schedules, submissions: subs, receipt, newsView, inspections });
  const wrap = el("div", { class: "v-card" });
  // v1.2.11: 삭제된 스케줄에 연결된 제출 흔적은 '마지막 제출'에도 표시하지 않습니다 — 현재 살아 있는 회차의 제출만 사용.
  const liveRounds = roundsOfVehicle(branchId, date, vehicle.id, schedules, subs);
  const liveSubs = liveRounds.map((r) => r.submission).filter(Boolean);
  // v1.2.10: 그날 이 차량 대상 스케줄이 0건이면 마지막 제출 구역도 '미제출' 대신 '발송 알림 없음'으로 안내
  const hasScheduleToday = liveRounds.length > 0;

  /* ---- [재로그인 알림] — 로그아웃된 차량에 재로그인 안내 푸시 1회 예약 ---- */
  const sendReloginNotice = async () => {
    if (!core.hasVehiclePushChannel(vehicle)) { toast("푸시 수신 수단(앱 토큰·웹 푸시)이 없어 직접 전화(📞) 또는 안내 문자로 요청해 주세요.", "info"); return; }
    const r = await core.requestReloginNotice(vehicle.id);
    if (r.ok) toast("재로그인 푸시 알림을 예약했습니다. 다음 발송 때(5분 이내) 1회 발송됩니다.", "ok");
    else toast(r.message || "재로그인 알림을 예약하지 못했습니다.", "error");
  };

  /* ---- [📍 GPS 켜기 알림] — GPS 꺼진 차량에 위치 허용 요청 푸시 1회 예약 ---- */
  const sendGpsNotice = async () => {
    const r = await core.requestGpsNotice(vehicle.id);
    if (r.ok) toast("위치(GPS) 켜기 알림을 예약했습니다. 다음 발송 때(5분 이내) 1회 발송됩니다.", "ok");
    else toast(r.message || "GPS 켜기 알림을 예약하지 못했습니다.", "error");
  };

  /* ---- v1.2.31: [🔄 업데이트 알림 보내기] — 구버전 차량에 최신 버전 업데이트 요청 1회 예약 ---- */
  const sendUpdateNotice = async () => {
    const vi = summary.version;
    if (!vi.outdated) { toast("이미 최신 버전입니다.", "info"); return; }
    const r = await core.requestManualUpdateNotice([vehicle.id], requestedBy || "");
    if (r.ok) toast("업데이트 알림을 요청했습니다. 다음 스케줄러 실행(1분 이내)에 1회 발송됩니다.", "ok");
    else toast(r.message || "업데이트 알림을 요청하지 못했습니다.", "error");
  };

  /* ======================= 접힘(요약) 2줄 ======================= */
  let expanded = isVehicleCardExpanded(vehicle.id);
  const detail = el("div", { class: "v-detail", hidden: !expanded });
  const arrow = el("span", { class: "v-toggle-arrow", text: expanded ? "▲" : "▼", "aria-hidden": "true" });
  const toggleBtn = el("button", {
    type: "button", class: "v-toggle", "aria-expanded": expanded ? "true" : "false",
    "aria-label": `${vehicleTitle(vehicle)} ${expanded ? "상세 접기" : "상세 펼치기"}`,
    on: { click: (e) => {
      e.stopPropagation();
      expanded = !expanded;
      setVehicleCardExpanded(vehicle.id, expanded);
      detail.hidden = !expanded;
      if (row2) row2.hidden = !expanded;
      wrap.classList.toggle("expanded", expanded);
      toggleBtn.setAttribute("aria-expanded", expanded ? "true" : "false");
      toggleBtn.setAttribute("aria-label", `${vehicleTitle(vehicle)} ${expanded ? "상세 접기" : "상세 펼치기"}`);
      arrow.textContent = expanded ? "▲" : "▼";
    } },
  }, [arrow]);

  const actions = el("div", { class: "v-c-actions" });
  // v1.2.21: 로그아웃된 차량(isLoggedIn=false)만 [재로그인 알림] 표시 — v1.2.31: FCM 토큰 또는 웹 푸시 구독 보유 기준
  if (core.hasVehiclePushChannel(vehicle) && !vehicle.isLoggedIn) {
    actions.appendChild(el("button", {
      type: "button", class: "v-relogin-mini", text: "🔔 재로그인", title: "재로그인 알림 보내기",
      "aria-label": `${vehicleTitle(vehicle)} 재로그인 알림 보내기`,
      on: { click: (e) => { e.stopPropagation(); sendReloginNotice(); } },
    }));
  }
  actions.appendChild(el("a", {
    class: "icon-btn", href: `tel:${callPhoneOf(vehicle)}`, text: "📞",
    "aria-label": `${vehicleTitle(vehicle)} 전화`, title: vehicle.contactPhone ? "전화 (통화 가능 번호)" : "전화",
  }));
  actions.appendChild(toggleBtn);

  const dotTone = vehicleCardDotTone(summary.status.cls, summary.status.text);
  const row1 = el("div", { class: "v-c-row" }, [
    el("div", { class: "v-c-main" }, [
      el("span", { class: `v-dot v-dot-${dotTone}`, "aria-hidden": "true" }),
      el("strong", { class: "v-c-title v-ellipsis", text: vehicleTitle(vehicle) }),
      el("span", { class: `pill ${summary.status.cls} v-c-badge`, text: summary.status.text }),
    ]),
    actions,
  ]);
  wrap.appendChild(row1);

  // ---- 2줄: 요약 칩 (정기점검 X/3 · 로그인 상태 · 뉴스 X/4(시청 시에만) · 권한 경고) ----
  // v1.2.36: 접힘 상태엔 차량명+상태 점+회차 표시만 간결하게 — 보조 칩은 카드를 펼쳤을 때만 표시
  const row2 = el("div", { class: "v-c-chips" });
  row2.hidden = !expanded;
  const inspCls = summary.inspIssue ? "pill-red" : (summary.inspTotal > 0 && summary.inspDone >= summary.inspTotal ? "pill-green" : "pill-gray");
  row2.appendChild(el("span", {
    class: `pill v-chip ${inspCls}`,
    text: summary.inspIssue ? `정기점검 불량 ⚠ (${summary.inspDone}/${summary.inspTotal})` : `정기점검 ${summary.inspDone}/${summary.inspTotal}`,
  }));
  // v1.2.22: 로그인 상태 배지 — 접힘 상태에서 바로 확인 (● 로그인됨 / 로그아웃됨)
  row2.appendChild(el("span", {
    class: `pill v-chip v-login-chip ${vehicle.isLoggedIn ? "pill-online" : "pill-offline"}`,
    text: vehicle.isLoggedIn ? "● 로그인됨" : "로그아웃됨",
  }));
  // v1.2.32: 오늘안전다짐 요약 칩 — 주간 ✓ / 주간 지각 / 주간 미작성 · 야간 ... (작게 · 카드 높이 유지)
  if (pledges && typeof pledges === "object") {
    for (const [shiftKey, shiftLabel] of [["day", "주간"], ["night", "야간"]]) {
      const p = pledges[shiftKey] || null;
      const cls = !p ? "pill-gray" : (p.status === "late" ? "pill-orange" : "pill-green");
      const txt = !p ? `${shiftLabel} 미작성` : (p.status === "late" ? `${shiftLabel} 지각` : `${shiftLabel} ✓`);
      row2.appendChild(el("span", {
        class: `pill v-chip v-pledge-chip ${cls}`, text: txt,
        title: p ? `${shiftLabel} 오늘안전다짐 · ${p.workerName || ""} ${formatClock(p.createdAtMs)}`.trim() : `${shiftLabel} 오늘안전다짐 미작성`,
      }));
    }
  }
  // v1.2.24: 알림 허용 상태 — granted 면 ● 로그인됨과 같은 초록 톤의 '● 알림 켜짐' 칩 표시
  //  · denied/default → 아래 빨강 '⚠ 알림 꺼짐' 유지 · 권한 미보고(구버전) → 표시 안 함
  if (String(vehicle.notificationPermission || "") === "granted") {
    row2.appendChild(el("span", { class: "pill v-chip pill-online v-noti-chip", text: "● 알림 켜짐" }));
  }
  // v1.2.22: 안전뉴스는 시청 기록이 있을 때만(뉴스 X/4) — '뉴스 미시청' 칩은 숨김
  if (summary.newsCount > 0) {
    const newsCls = summary.newsDistinct >= summary.newsTarget ? "pill-green" : "pill-blue";
    row2.appendChild(el("span", { class: `pill v-chip ${newsCls}`, text: `뉴스 ${summary.newsDistinct}/${summary.newsTarget}` }));
  }
  // 접힘 카드에도 ⚠ 알림 꺼짐 / ⚠ GPS 꺼짐 경고 칩을 그대로 표시 (둘 다 granted 일 때만 숨김)
  for (const w of summary.permWarnings) {
    row2.appendChild(el("span", { class: "pill v-chip pill-red v-perm-warn", text: `⚠ ${w.text}` }));
  }
  // v1.2.23: 구버전일 때만 접힘에 작은 버전 배지(최신이면 숨김 — 2줄 높이 유지)
  if (summary.version && summary.version.outdated) {
    row2.appendChild(el("span", {
      class: `pill v-chip pill-amber v-version-chip${summary.version.known ? "" : " v-version-unknown"}`,
      text: summary.version.known ? `구버전 ${summary.version.short}` : "버전 미확인",
      title: summary.version.noticeCount > 0 ? `업데이트 알림 ${summary.version.noticeCount}/5회 발송됨` : "구버전 앱",
    }));
  }
  wrap.appendChild(row2);

  // ---- v1.2.35: 오늘 회차별 제출/미제출 · 예약 예정 한 줄 (접힘 카드 · 추가 읽기 0) ----
  const roundMarks = collapsedRoundMarks(liveRounds);
  if (roundMarks.length) {
    const marksRow = el("div", { class: "v-round-line", "data-round-marks": "1" });
    for (const mk of roundMarks) {
      marksRow.appendChild(el("span", { class: `v-round-mark v-rm-${mk.tone}`, text: mk.text }));
    }
    wrap.appendChild(marksRow);
  }

  /* ======================= 펼침(상세) ======================= */
  // ---- ① 상세 헤더: 가입·로그인·기기 배지 · 최근 접속 · 통화번호 · [로그인 기록]/[기기 초기화] ----
  detail.appendChild(el("div", { class: "v-d-head" }, [
    el("div", { class: "v-pills" }, [vehicleJoinPill(vehicle), vehicleLoginPill(vehicle), vehicleDevicePill(vehicle)]),
  ]));
  const loginMeta = vehicleLoginMeta(vehicle);
  if (loginMeta) detail.appendChild(el("div", { class: "v-meta v-d-meta", text: loginMeta }));
  // v1.2.23: 차량 앱 버전 — 최신이면 초록 칩, 구버전이면 주황 배지 + (업데이트 알림 N/5회)
  const verInfo = summary.version;
  const verLine = el("div", { class: "v-meta v-d-meta v-version-line" }, [
    el("span", { class: `pill ${verInfo.outdated ? "pill-amber" : "pill-green"} v-version-badge`, text: verInfo.text }),
    verInfo.noticeCount > 0
      ? el("span", { class: "small muted v-update-notice-count", text: ` (업데이트 알림 ${verInfo.noticeCount}/5회${verInfo.lastNoticeAt ? " · 마지막 " + formatStampSec(verInfo.lastNoticeAt) : ""})` })
      : null,
  ]);
  detail.appendChild(verLine);
  // v1.2.31: 수동 [🔄 업데이트 알림 보내기] — 구버전 차량만 · 이미 최신이면 비활성 · 요청 중이면 (요청됨)
  if (requestedBy !== null) {
    const manualRow = el("div", { class: "row row-wrap mt6 v-manual-update-row" });
    manualRow.appendChild(el("button", {
      type: "button", class: "btn btn-tonal btn-sm v-manual-update-btn",
      text: vehicle.manualUpdateNoticePending ? "🔄 업데이트 알림 (요청됨)" : "🔄 업데이트 알림 보내기",
      disabled: !verInfo.outdated || vehicle.manualUpdateNoticePending,
      title: verInfo.outdated ? `최신 v${verInfo.latest} 업데이트 요청 보내기` : "이미 최신 버전입니다",
      on: { click: () => sendUpdateNotice() },
    }));
    if (!verInfo.outdated) manualRow.appendChild(el("span", { class: "small muted", text: "최신 버전이라 보낼 업데이트 알림이 없습니다." }));
    else if (vehicle.manualUpdateNoticePending) manualRow.appendChild(el("span", { class: "small v-manual-update-pending", style: { color: "var(--blue)", fontWeight: "800" }, text: "요청됨 · 다음 스케줄러 실행(1분 이내)에 1회 발송" }));
    else if (vehicle.manualUpdateNoticeSentAtMs) manualRow.appendChild(el("span", { class: "small muted", text: `마지막 수동 요청 ${formatStampSec(vehicle.manualUpdateNoticeSentAtMs)}${vehicle.manualUpdateNoticeTargetVersion ? ` · v${vehicle.manualUpdateNoticeTargetVersion}` : ""}` }));
    detail.appendChild(manualRow);
  }
  // v1.2.18: 통화 가능 번호(contactPhone)가 등록돼 있으면 한눈에 구분 표시 + 📞 전화 버튼은 그 번호로 연결
  if (vehicle.contactPhone) detail.appendChild(el("div", { class: "v-meta v-call v-d-meta", text: "통화: " + prettyPhone(vehicle.contactPhone) }));

  // ---- v1.2.21: 권한 상태 줄 (알림 · GPS) ----
  const permBox = el("div", { class: "v-section v-perm-section" });
  permBox.appendChild(el("div", { class: "v-section-head" }, [
    el("span", { class: "v-section-label", text: "권한 상태" }),
    el("span", { class: `small ${summary.permWarnings.length ? "" : "muted"}`, style: summary.permWarnings.length ? { color: "var(--red)", fontWeight: "800" } : {}, text: permissionStateText(vehicle) }),
  ]));
  if (vehicle.permissionsUpdatedAt) {
    permBox.appendChild(el("div", { class: "small muted", text: "차량 기기 확인 " + formatStampSec(vehicle.permissionsUpdatedAt) }));
  } else {
    permBox.appendChild(el("div", { class: "small muted", text: "구버전(미갱신) 차량입니다. 차량이 최신 앱(v1.2.23 이상)을 열면 권한 상태가 자동으로 갱신됩니다." }));
  }
  const notiOff = summary.permWarnings.some((w) => w.key === "noti");
  const gpsOff = summary.permWarnings.some((w) => w.key === "gps");
  if (summary.permWarnings.length) {
    let warnText;
    if (notiOff) {
      warnText = "알림 권한이 꺼져 푸시를 보낼 수 없습니다. 아래 안내를 복사해 보내거나 📞 전화로 켜 달라고 요청하세요."
        + (gpsOff ? " 위치(GPS)도 함께 꺼져 있습니다." : "");
    } else {
      warnText = "위치(GPS)가 꺼져 있으면 현재 위치 날씨를 받을 수 없습니다. [📍 GPS 켜기 알림]으로 차량에 알림을 보내거나 안내를 복사해 보내 주세요.";
    }
    permBox.appendChild(el("div", { class: "small mt6", style: { color: "var(--red)", fontWeight: "700" }, text: warnText }));
    if (gpsOff && !notiOff && !core.hasVehiclePushChannel(vehicle)) {
      permBox.appendChild(el("div", { class: "small mt6", style: { color: "var(--red)", fontWeight: "700" },
        text: "푸시 수신 수단(앱 토큰·웹 푸시)이 없어 GPS 켜기 알림을 보낼 수 없습니다. 📞 전화로 요청해 주세요." }));
    }
    if (vehicle.gpsNoticePending) {
      permBox.appendChild(el("div", { class: "small mt6", style: { color: "var(--blue)", fontWeight: "800" },
        text: "📍 GPS 켜기 알림 전송 대기 중 (5분 이내 1회 발송)" }));
    }
    const permBtns = [];
    if (canSendGpsNotice(vehicle)) {
      permBtns.push(el("button", {
        type: "button", class: "btn btn-tonal btn-sm", text: vehicle.gpsNoticePending ? "📍 GPS 켜기 알림 (요청됨)" : "📍 GPS 켜기 알림",
        disabled: vehicle.gpsNoticePending,
        on: { click: () => sendGpsNotice() },
      }));
    }
    permBtns.push(el("button", { type: "button", class: "btn btn-outline btn-sm", text: "권한 켜기 안내 복사", on: { click: () => copyText("권한 켜기 안내", PERMISSION_GUIDE_TEXT) } }));
    permBtns.push(el("a", { class: "btn btn-outline btn-sm", href: `tel:${callPhoneOf(vehicle)}`, text: "📞 전화" }));
    permBox.appendChild(el("div", { class: "row row-wrap mt6" }, permBtns));
  }
  detail.appendChild(permBox);

  // ---- ② 안전메시지 체크 구역 (별도 박스 · MM-DD HH:mm 칩 · 제출 시각 초까지) ----
  detail.appendChild(buildRoundBadges(vehicle, {
    branchId, date, schedules, submissions: subs, branchName,
    subInfo: buildScheduleSubInfo(schedules, vehicle, receipt),
  }));

  // ---- ③ 정기점검 3종 구역 (별도 라벨 · 3등분 그리드 · 클릭 시 상세 모달) ----
  const inspSec = el("div", { class: "v-section" });
  inspSec.appendChild(el("div", { class: "v-section-head" }, [
    el("span", { class: "v-section-label", text: "정기점검" }),
  ]));
  const inspRow = buildVehicleInspectionBadges(vehicle, inspections || [], { branchName, session });
  inspRow.classList.add("v-grid3");
  inspSec.appendChild(inspRow);
  detail.appendChild(inspSec);

  // ---- ④ 안전뉴스 구역 (별도 라벨 · 배지 + 최근 시청 한 줄 말줄임) ----
  const newsSec = el("div", { class: "v-section" });
  newsSec.appendChild(el("div", { class: "v-section-head" }, [
    el("span", { class: "v-section-label", text: "안전뉴스" }),
    newsViewBadge(newsView),
  ]));
  const recent = newsViewRecentLine(newsView);
  if (recent) newsSec.appendChild(el("div", { class: "v-subline v-ellipsis", text: recent }));
  detail.appendChild(newsSec);

  // ---- ⑤ 마지막 제출 정보 (제출 시각 초까지 + 날씨 태그) ----
  const lastSec = el("div", { class: "v-section v-last" });
  lastSec.appendChild(el("div", { class: "v-section-head" }, [
    el("span", { class: "v-section-label", text: "마지막 제출" }),
  ]));
  if (liveSubs.length) {
    const sub = [...liveSubs].sort((a, b) => (b.submittedAt || 0) - (a.submittedAt || 0))[0];
    const totalMsgs = sub.safetyMessages ? sub.safetyMessages.length : 0;
    const checked = (sub.checkedMessageIndices || []).filter((i) => i >= 0 && i < totalMsgs).length;
    lastSec.appendChild(el("div", {
      class: "v-last-line",
      text: `제출 ${formatStampSec(sub.submittedAt)} · BP근무자 ${sub.workerName || "-"} · 문구 ${checked}/${totalMsgs} 체크 · ${sub.confirmText || "-"}`,
    }));
    const extras = el("div", { class: "v-last-meta" });
    if (sub.weather) extras.appendChild(Pill.blue(sub.weather));
    if (sub.hasPhoto) {
      extras.appendChild(el("img", {
        class: "photo-thumb", src: photoSrc(sub.photoBase64), alt: "현장 사진",
        on: { click: () => showModal({ title: "현장 사진", body: el("img", { class: "photo-zoom", src: photoSrc(sub.photoBase64) }), actions: [{ label: "닫기", kind: "outline" }] }) },
      }));
    }
    if (extras.childNodes.length) lastSec.appendChild(extras);
    if (sub.memo) lastSec.appendChild(el("div", { class: "small", style: { marginTop: "4px" }, text: "메모: " + sub.memo }));
  } else {
    lastSec.appendChild(el("div", { class: "v-last-empty", text: `${hasScheduleToday ? "미제출" : "발송 알림 없음"} · ${prettyPhone(vehicle.phone || "")}` }));
  }
  detail.appendChild(lastSec);

  // ---- ⑥ 관리 버튼 줄: [로그인 기록] · [기기 초기화] · [재로그인 알림] ----
  const manageRow = el("div", { class: "row row-wrap mt6" }, [loginLogButton(vehicle, branchId, { class: "btn btn-outline btn-sm" })]);
  // v1.2.20: 1차량 = 1기기 잠금 — 본부/마스터도 현황 카드에서 기기 고정을 초기화할 수 있습니다.
  if (onResetDevice) {
    manageRow.appendChild(el("button", {
      type: "button", class: "btn btn-outline btn-sm", text: "기기 초기화", disabled: !vehicle.boundDeviceId,
      on: { click: () => onResetDevice(vehicle) },
    }));
  }
  if (!vehicle.isLoggedIn) {
    if (core.hasVehiclePushChannel(vehicle)) {
      manageRow.appendChild(el("button", {
        type: "button", class: "btn btn-tonal btn-sm", text: "🔔 재로그인 알림",
        on: { click: () => sendReloginNotice() },
      }));
    } else {
      manageRow.appendChild(el("span", { class: "small", style: { color: "var(--red)", fontWeight: "700" }, text: "푸시 수신 수단(앱 토큰·웹 푸시)이 없어 직접 전화(📞) 또는 안내 문자로 요청해 주세요." }));
    }
  }
  detail.appendChild(manageRow);

  wrap.appendChild(detail);
  return wrap;
}

/* ======================= v1.2.31: 오늘의 알림 카드 — 기본 접힘 아코디언 (소팀장·본부·마스터 공용) ======================= */
//  · 접힘: 헤더(`오늘의 알림 · N건` + 상태 배지 + ▼) + 회차별 1줄 요약(시간 · ☀/🌙 · 발송 대상 · 상태)
//  · 펼침: 기존과 동일하게 회차별 시간·안전 문구 N개 전체·발송 대상·미제출 재알림 문구
//  · 헤더나 회차 줄을 누르면 펼쳐지고, 다시 누르면 접힙니다. key 별로 펼침 상태를 기억합니다.
const noticeAccordionExpanded = new Set();
export function isNoticeAccordionExpanded(key) { return noticeAccordionExpanded.has(key); }
export function setNoticeAccordionExpanded(key, expanded) {
  if (!key) return;
  if (expanded) noticeAccordionExpanded.add(key); else noticeAccordionExpanded.delete(key);
}
export function buildTodayNoticeAccordion(schedules, vehicles, { key = "today", title = "오늘의 알림", isToday = true, className = "" } = {}) {
  const rounds = [...(schedules || [])].sort((a, b) => String(a.time).localeCompare(String(b.time)));
  const sc = core.pickScheduleOnDate(rounds) || rounds[0] || null;
  const wrap = el("section", { class: `card noti-card ${className}`.trim() });
  const draw = () => {
    wrap.textContent = "";
    const expanded = noticeAccordionExpanded.has(key);
    const scPill = !sc ? Pill.gray("미설정") : sc.isSent ? Pill.green("발송 완료" + (sc.sentAt ? " " + formatClock(sc.sentAt) : "")) : sc.isMissed ? Pill.red("놓침") : Pill.blue("발송 예정");
    const headTitle = rounds.length > 0 ? `${title} · ${rounds.length}건` : title;
    // v1.2.35: 접힘 1줄 요약 — 완료(발송) X · 예정 Y ▾
    const doneCount = rounds.filter((r) => r.isSent || r.isMissed).length;
    const pendingCount = rounds.filter((r) => !r.isSent && !r.isMissed).length;
    const toggle = () => { if (!sc) return; setNoticeAccordionExpanded(key, !expanded); draw(); };
    wrap.appendChild(el("button", {
      type: "button", class: "noti-card-head noti-card-toggle", "aria-expanded": expanded ? "true" : "false",
      "aria-label": `${headTitle} ${expanded ? "접기" : "펼치기"}`,
      on: { click: toggle },
    }, [
      el("span", { class: "noti-card-title", text: headTitle }),
      rounds.length ? el("span", { class: "noti-sum-line", text: `완료 ${doneCount} · 예정 ${pendingCount}` }) : scPill,
      sc ? el("span", { class: "noti-arrow", text: expanded ? "▲" : "▼", "aria-hidden": "true" }) : null,
    ]));
    if (!sc) {
      wrap.appendChild(el("div", { class: "small mt6", style: { color: "var(--red)" }, text: isToday ? "오늘 알림 시각이 아직 설정되지 않았습니다. [안전 점검스케줄] 탭에서 설정하세요." : "이 날짜에는 등록된 안전 알림이 없습니다." }));
      return;
    }
    if (!expanded) {
      // v1.2.35: 기본 1줄 접힘 — 첫 화면에서 차량 카드들이 바로 보이도록 요약만 표시
      const list = el("div", { class: "noti-collapsed-list noti-collapsed-1line" });
      for (const item of rounds) {
        const isDay = core.isDaytime(item.time);
        const st = item.isSent ? "완료" + (item.sentAt ? " " + formatClock(item.sentAt) : "") : item.isMissed ? "놓침" : "예정";
        const stCls = item.isSent ? "is-sent" : item.isMissed ? "is-missed" : "is-pending";
        list.appendChild(el("button", {
          type: "button", class: "noti-round-line", title: "눌러서 펼치기",
          "aria-label": `${item.time} 알림 ${st} — 눌러서 펼치기`,
          on: { click: toggle },
        }, [
          el("span", { class: "noti-round-time", text: item.time }),
          el("span", { class: "noti-round-dn", text: isDay ? "☀" : "🌙" }),
          el("span", { class: `noti-round-state ${stCls}`, text: st }),
        ]));
      }
      wrap.appendChild(list);
      return;
    }
    rounds.forEach((item, idx) => {
      if (idx > 0) wrap.appendChild(el("div", { class: "noti-round-divider" }));
      wrap.appendChild(el("div", { class: "big-time", text: item.time }));
      wrap.appendChild(el("div", { class: "field-label", text: `${isToday ? "오늘의 " : ""}안전 문구 ${item.safetyMessages.length}개` }));
      item.safetyMessages.forEach((m, i) => wrap.appendChild(el("div", { class: "small", text: `${i + 1}. ${m}` })));
      wrap.appendChild(el("div", { class: "small mt6", style: { fontWeight: "700", color: "var(--royal)" }, text: `발송 대상: ${core.scheduleTargetLabel(item, vehicles)}` }));
      wrap.appendChild(el("div", { class: "small muted mt6", text: `미제출 재알림: ${item.repeatIntervalMinutes}분 간격 · 최대 ${item.maxRepeatCount}회 (발송 ${item.repeatCount}회) · 제출 완료 차량은 자동 제외` }));
    });
    if (rounds.length > 1) wrap.appendChild(el("div", { class: "small muted mt6", text: "회차마다 별도로 제출받습니다. 알림이 발송된 회차만 재알림됩니다." }));
  };
  draw();
  return wrap;
}
