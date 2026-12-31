// v1.2.4: 관리자(소팀장·본부·마스터) 현황 탭 — 차량별 "안전메시지 체크 X / N회 완료" 요약 + 회차별 상태 배지 + 회차 제출 상세 팝업
import {
  el, card, Pill, showModal, formatClock, formatStamp, photoSrc, dayLabel, vehicleTitle, prettyPhone,
} from "./util.js";
import * as core from "./core.js";

/** 그날 알림 회차 목록(스케줄 + 제출을 회차별로 짝지음) — core.buildVehicleRounds 와 동일 규칙 */
export function roundsOfVehicle(branchId, date, vehicleId, schedules, submissions) {
  return core.buildVehicleRounds(branchId, date, vehicleId, schedules || [], submissions || []);
}

/** 발송된 회차(status=="sent" · 제출만 있는 회차 포함) 기준 완료 건수 통계 */
export function roundStats(rounds) {
  let total = 0, done = 0;
  for (const r of (rounds || [])) {
    const sentRound = !!(r.schedule && r.schedule.status === "sent") || (!r.schedule && r.submission);
    if (!sentRound) continue;
    total += 1;
    if (r.isSubmitted) done += 1;
  }
  return { total, done };
}

/**
 * 차량 카드용 회차 요약 + 회차별 상태 배지.
 *  - 요약: "안전메시지 체크: X / N회 완료" (완료 초록 · 일부 주황/빨강 · 발송 회차 없음 회색)
 *  - 배지: ✅ HH:mm 완료 (제출시각) / ❌ HH:mm 미제출 / ⚠ HH:mm 놓침 / ⏳ HH:mm 예정
 *  - 배지를 누르면 해당 회차 제출 상세 팝업
 */
export function buildRoundBadges(vehicle, { branchId, date, schedules, submissions, branchName = "" }) {
  const rounds = roundsOfVehicle(branchId, date, vehicle.id, schedules, submissions);
  const { total, done } = roundStats(rounds);
  const wrap = el("div", { class: "mt6" });

  const summaryText = total === 0 ? "안전메시지 체크: 발송 회차 없음" : `안전메시지 체크: ${done} / ${total}회 완료`;
  const summaryCls = total === 0 ? "pill-gray" : (done === total ? "pill-green" : (done === 0 ? "pill-red" : "pill-amber"));
  wrap.appendChild(el("div", { class: "row row-wrap" }, [
    el("span", { class: `pill ${summaryCls}`, style: { fontWeight: "800" }, text: summaryText }),
  ]));

  const row = el("div", { class: "row row-wrap mt6" });
  if (!rounds.length) {
    row.appendChild(el("span", { class: "small muted", text: "이 날짜에는 알림 회차가 없습니다." }));
  }
  for (const r of rounds) {
    const sub = r.submission;
    const timeTxt = r.time || (sub && sub.scheduledTime) || "-";
    let text, cls;
    if (sub) {
      text = `✅ ${timeTxt} 완료 (${formatClock(sub.submittedAt)})`;
      cls = "pill-green";
    } else if (r.schedule && r.schedule.status === "sent") {
      text = `❌ ${timeTxt} 미제출`;
      cls = "pill-red";
    } else if (r.schedule && r.schedule.isMissed) {
      text = `⚠ ${timeTxt} 놓침`;
      cls = "pill-red";
    } else {
      text = `⏳ ${timeTxt} 예정`;
      cls = "pill-gray";
    }
    row.appendChild(el("button", {
      type: "button", class: `pill ${cls}`, text,
      "aria-label": `${timeTxt} 회차 제출 상세 보기`,
      style: { border: 0, cursor: "pointer", fontFamily: "inherit" },
      on: { click: () => openRoundDetailModal(vehicle, r, { branchName, date }) },
    }));
  }
  wrap.appendChild(row);
  return wrap;
}

/** 회차 제출 상세 팝업 — BP근무자 · 문구 체크 N/M · 체크리스트 · 날씨·사진·메모 */
export function openRoundDetailModal(vehicle, round, { branchName = "", date = "" } = {}) {
  const sub = round.submission;
  const timeTxt = round.time || (sub && sub.scheduledTime) || "";
  const title = `${timeTxt ? timeTxt + " " : ""}회차 제출 상세`;
  const body = el("div", {});
  body.appendChild(el("div", {
    class: "small muted mb6",
    text: `${branchName ? branchName + " · " : ""}${vehicleTitle(vehicle)}${vehicle && vehicle.phone ? " · " + prettyPhone(vehicle.phone) : ""}${date ? " · " + dayLabel(date) + " (" + date + ")" : ""}`,
  }));

  if (!sub) {
    const isSent = round.schedule && round.schedule.status === "sent";
    const isMissed = round.schedule && round.schedule.isMissed;
    const stText = isSent ? "아직 제출하지 않았습니다 (미제출)."
      : isMissed ? "발송 시각이 지나 알림이 발송되지 못했습니다 (놓침)."
        : "아직 알림 발송 전입니다 (예정).";
    const stCls = (isSent || isMissed) ? "pill-red" : "pill-gray";
    body.appendChild(el("div", { class: "row row-wrap" }, [
      el("span", { class: `pill ${stCls}`, text: `${timeTxt || "-"} ${isSent ? "미제출" : isMissed ? "놓침" : "예정"}` }),
    ]));
    body.appendChild(el("div", { class: "small mt6", text: stText }));
    if (round.messages && round.messages.length) {
      body.appendChild(el("div", { class: "field-label mt10", text: `안전 문구 (${round.messages.length}개)` }));
      round.messages.forEach((m, i) => body.appendChild(el("div", { class: "small", text: `${i + 1}. ${m}` })));
    }
    showModal({ title, body, actions: [{ label: "닫기", kind: "outline" }] });
    return;
  }

  body.appendChild(el("div", { class: "row row-wrap" }, [
    Pill.green("✅ 제출 완료"),
    Pill.blue(`제출 ${formatStamp(sub.submittedAt)}`),
    Pill.gray(`BP근무자 ${sub.workerName || "-"}`),
  ]));

  const msgs = sub.safetyMessages || [];
  const totalMsgs = msgs.length;
  const checked = (sub.checkedMessageIndices || []).filter((i) => i >= 0 && i < totalMsgs).length;
  body.appendChild(el("div", { class: "field-label mt10", text: `① 안전 문구 확인 체크 (${checked}/${totalMsgs})` }));
  msgs.forEach((m, i) => {
    const ok = (sub.checkedMessageIndices || []).includes(i);
    body.appendChild(el("div", { class: "row", style: { alignItems: "flex-start", padding: "2px 0" } }, [
      el("span", { style: { color: ok ? "var(--green)" : "var(--gray)" }, text: ok ? "✓" : "○" }),
      el("span", { class: "grow", text: m }),
    ]));
  });

  const items = sub.checkedItems || [];
  body.appendChild(el("div", { class: "field-label mt10", text: `② 체크리스트 (${items.length}개)` }));
  if (!items.length) body.appendChild(el("div", { class: "small muted", text: "체크리스트 기록이 없습니다." }));
  items.forEach((t) => body.appendChild(el("div", { class: "small", text: "✓ " + t })));

  body.appendChild(el("div", { class: "field-label mt10", text: "③ 날씨·환경 / 사진 / 메모" }));
  const meta = el("div", { class: "row row-wrap" });
  if (sub.weather) meta.appendChild(Pill.blue(sub.weather));
  meta.appendChild(el("span", { class: "small muted", text: `확인완료 '${sub.confirmText || "-"}'` }));
  body.appendChild(meta);
  if (sub.hasPhoto) {
    body.appendChild(el("div", { class: "mt6" }, [
      el("img", {
        class: "photo-preview", src: photoSrc(sub.photoBase64), alt: "현장 사진",
        on: { click: () => showModal({ title: "현장 사진", body: el("img", { class: "photo-zoom", src: photoSrc(sub.photoBase64) }), actions: [{ label: "닫기", kind: "outline" }] }) },
      }),
    ]));
  }
  if (sub.memo) body.appendChild(el("div", { class: "small mt6", text: "특이사항 메모: " + sub.memo }));

  showModal({ title, body, actions: [{ label: "닫기", kind: "outline" }] });
}
