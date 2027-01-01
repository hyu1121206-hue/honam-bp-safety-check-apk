// v1.2.8: 관리자 현황(마스터·본부) · 소팀장 오늘 현황 공용 — 차량 카드 항목별 구역 분리
//  ① 헤더(호출부호 + 가입·로그인 배지 + 우측 [로그인 기록]/[전화]) ② 안전메시지 체크(별도 박스 · MM-DD HH:mm 칩 · 초까지 제출 시각)
//  ③ 정기점검 3종(3등분 그리드 · 클릭 시 상세 모달) ④ 안전뉴스(배지 + 최근 시청 한 줄 말줄임) ⑤ 마지막 제출 정보(제출 시각 초까지 + 날씨 태그)
import {
  el, Pill, showModal, formatClock, formatStampSec, photoSrc, vehicleTitle, prettyPhone, callPhoneOf,
  newsViewBadge, newsViewRecentLine,
} from "./util.js";
import * as core from "./core.js";
import { buildRoundBadges, vehicleStatusBadge, roundsOfVehicle } from "./rounds.js";
import { buildVehicleInspectionBadges } from "./inspection.js";
import { vehicleJoinPill, vehicleLoginPill, vehicleDevicePill, vehicleLoginMeta, loginLogButton } from "./loginlog.js";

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

/**
 * 차량 카드 본문(헤더 + ②~⑤ 구역)을 만들어 반환합니다.
 * opts: { branchId, date, branchName, schedules, submissions(이 차량 제출 전체), receipt, newsView, inspections }
 */
export function buildVehicleCardSections(vehicle, {
  branchId, date, branchName = "", schedules = [], submissions = [], receipt = null, newsView = null, inspections = [],
  // v1.2.20: 소팀장/본부/마스터 [기기 초기화] — 함수를 넘길 때만 버튼 표시
  onResetDevice = null,
}) {
  const wrap = el("div", { class: "v-card" });
  const subs = submissions || [];
  const status = vehicleStatusBadge(vehicle, { branchId, date, schedules, submissions: subs, receipt });
  // v1.2.11: 삭제된 스케줄에 연결된 제출 흔적은 '마지막 제출'에도 표시하지 않습니다 — 현재 살아 있는 회차의 제출만 사용.
  const liveRounds = roundsOfVehicle(branchId, date, vehicle.id, schedules, subs);
  const liveSubs = liveRounds.map((r) => r.submission).filter(Boolean);
  // v1.2.10: 그날 이 차량 대상 스케줄이 0건이면 마지막 제출 구역도 '미제출' 대신 '발송 알림 없음'으로 안내
  const hasScheduleToday = liveRounds.length > 0;

  // ---- ① 헤더 줄: [호출부호] + 가입·로그인 배지 + 우측 상태 배지 · [로그인 기록] · [전화] ----
  const main = el("div", { class: "v-head-main" }, [
    el("strong", { class: "v-title", text: vehicleTitle(vehicle) }),
    el("div", { class: "v-pills" }, [vehicleJoinPill(vehicle), vehicleLoginPill(vehicle), vehicleDevicePill(vehicle)]),
  ]);
  const loginMeta = vehicleLoginMeta(vehicle);
  if (loginMeta) main.appendChild(el("div", { class: "v-meta", text: loginMeta }));
  // v1.2.18: 통화 가능 번호(contactPhone)가 등록돼 있으면 한눈에 구분 표시 + 📞 전화 버튼은 그 번호로 연결
  if (vehicle.contactPhone) main.appendChild(el("div", { class: "v-meta v-call", text: "통화: " + prettyPhone(vehicle.contactPhone) }));
  const side = el("div", { class: "v-head-side" }, [
    el("span", { class: `pill ${status.cls}`, text: status.text }),
    el("div", { class: "v-actions" }, [
      loginLogButton(vehicle, branchId, { class: "btn btn-outline btn-sm" }),
      // v1.2.20: 1차량 = 1기기 잠금 — 본부/마스터도 현황 카드에서 기기 고정을 초기화할 수 있습니다.
      onResetDevice ? el("button", {
        type: "button", class: "btn btn-outline btn-sm", text: "기기 초기화", disabled: !vehicle.boundDeviceId,
        on: { click: () => onResetDevice(vehicle) },
      }) : null,
      el("a", {
        class: "icon-btn", href: `tel:${callPhoneOf(vehicle)}`, text: "📞",
        "aria-label": `${vehicleTitle(vehicle)} 전화`, title: vehicle.contactPhone ? "전화 (통화 가능 번호)" : "전화",
      }),
    ]),
  ]);
  wrap.appendChild(el("div", { class: "v-head" }, [main, side]));

  // ---- ② 안전메시지 체크 구역 (별도 박스 · MM-DD HH:mm 칩 · 제출 시각 초까지) ----
  wrap.appendChild(buildRoundBadges(vehicle, {
    branchId, date, schedules, submissions: subs, branchName,
    subInfo: buildScheduleSubInfo(schedules, vehicle, receipt),
  }));

  // ---- ③ 정기점검 3종 구역 (별도 라벨 · 3등분 그리드 · 클릭 시 상세 모달) ----
  const inspSec = el("div", { class: "v-section" });
  inspSec.appendChild(el("div", { class: "v-section-head" }, [
    el("span", { class: "v-section-label", text: "정기점검" }),
  ]));
  const inspRow = buildVehicleInspectionBadges(vehicle, inspections || [], { branchName });
  inspRow.classList.add("v-grid3");
  inspSec.appendChild(inspRow);
  wrap.appendChild(inspSec);

  // ---- ④ 안전뉴스 구역 (별도 라벨 · 배지 + 최근 시청 한 줄 말줄임) ----
  const newsSec = el("div", { class: "v-section" });
  newsSec.appendChild(el("div", { class: "v-section-head" }, [
    el("span", { class: "v-section-label", text: "안전뉴스" }),
    newsViewBadge(newsView),
  ]));
  const recent = newsViewRecentLine(newsView);
  if (recent) newsSec.appendChild(el("div", { class: "v-subline v-ellipsis", text: recent }));
  wrap.appendChild(newsSec);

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
  wrap.appendChild(lastSec);

  return wrap;
}
