// v1.2.4: 관리자(소팀장·본부·마스터) 현황 탭 — 차량별 "안전메시지 체크 X / N회 완료" 요약 + 회차별 상태 배지 + 회차 제출 상세 팝업
// v1.2.6: 차량 카드 하단 별도 구역(전체 폭) · 작고 컴팩트한 칩 · 항상 시간순(HH:mm 오름차순) · 삭제된 스케줄의 남은 제출 흔적 제외
// v1.2.8: 회차 칩에 날짜+시각(MM-DD HH:mm) 표시 · 제출 시각은 초까지(MM-DD HH:mm:ss) · 실제 회차 기준 상태 배지(전원 제출/미제출 N/진행중) 계산
import {
  el, card, Pill, showModal, formatClock, formatStampSec, photoSrc, dayLabel, vehicleTitle, prettyPhone, parseMinutes,
} from "./util.js";
import * as core from "./core.js";

/** 그날 알림 회차 목록(스케줄 + 제출을 회차별로 짝지음) — core.buildVehicleRounds 와 동일 규칙
 *  v1.2.6: 현재 존재하는 daily_schedules 회차만(삭제된 스케줄에 남은 예전 제출 흔적 제외) · 항상 시각(HH:mm) 오름차순 */
export function roundsOfVehicle(branchId, date, vehicleId, schedules, submissions) {
  return core.buildVehicleRounds(branchId, date, vehicleId, schedules || [], submissions || [])
    .filter((r) => !!r.schedule)
    .sort((a, b) => {
      const am = parseMinutes(a.time), bm = parseMinutes(b.time);
      return (am == null ? 99999 : am) - (bm == null ? 99999 : bm) || String(a.time || "").localeCompare(String(b.time || ""));
    });
}

/** 발송된 회차(status==="sent") 기준 완료 건수 통계 */
export function roundStats(rounds) {
  let total = 0, done = 0;
  for (const r of (rounds || [])) {
    if (!r.schedule || r.schedule.status !== "sent") continue;
    total += 1;
    if (r.isSubmitted) done += 1;
  }
  return { total, done };
}

/** 회차 날짜 라벨 "MM-DD" — 스케줄/제출 날짜, 없으면 보고 있는 날짜 */
export function roundDateLabel(r, fallbackDate = "") {
  const d = (r && r.schedule && r.schedule.date) || (r && r.submission && r.submission.date) || fallbackDate || "";
  const s = String(d);
  return s.length >= 10 ? s.slice(5, 10) : s;
}

/** v1.2.8: 회차별 상태 집계 — 실제 존재하는 스케줄 기준
 *  total/done/unsubmitted = 발송 완료(status "sent") 회차 · missed = 발송 놓침 · pending = 발송 전(예정) · submittedAny = 짝지어진 제출 수 */
export function roundStatusSummary(rounds) {
  let total = 0, done = 0, unsubmitted = 0, missed = 0, pending = 0, submittedAny = 0;
  for (const r of (rounds || [])) {
    if (r.isSubmitted) submittedAny += 1;
    const sc = r.schedule;
    if (!sc) continue;
    if (sc.status === "sent") {
      total += 1;
      if (r.isSubmitted) done += 1;
      else unsubmitted += 1;
    } else if (sc.isMissed) {
      missed += 1;
    } else {
      pending += 1;
    }
  }
  return { total, done, unsubmitted, missed, pending, submittedAny };
}

/** v1.2.8: 차량 상태 배지 — 실제 회차별 미제출이 있으면 '제출 완료'가 아니라 '미제출 N회'
 *  (삭제된 스케줄에 남은 제출 흔적 때문에 '제출 완료'로 잘못 보이던 모순 수정) */
export function vehicleStatusBadge(vehicle, { branchId, date, schedules, submissions, receipt }) {
  const subs = submissions || [];
  const rounds = roundsOfVehicle(branchId, date, vehicle.id, schedules, subs);
  const st = roundStatusSummary(rounds);
  // v1.2.10: 그날 이 차량을 대상으로 한 스케줄이 0건이면 '미제출' 대신 '발송 알림 없음'(회색)
  if (!rounds.length) return { text: "발송 알림 없음", cls: "pill-gray" };
  // v1.2.23(추가): 하루 2~4건 이상 다중 체크리스트 — 완료 N/M · 미제출 K (N/M) · 예정 M건 으로 집계 표시
  if (rounds.length >= 2) {
    if (st.unsubmitted > 0) return { text: `미제출 ${st.unsubmitted} (${st.done}/${st.total})`, cls: st.done > 0 ? "pill-amber" : "pill-red" };
    if (st.total > 0 && st.done === st.total) return { text: `완료 ${st.done}/${st.total}`, cls: "pill-green" };
    if (st.total === 0 && st.missed === 0 && st.pending > 0) return { text: `예정 ${st.pending}건`, cls: "pill-gray" };
  }
  if (st.unsubmitted > 0) return { text: `미제출 ${st.unsubmitted}회`, cls: "pill-red" };
  if (st.total > 0 && st.done === st.total) return { text: "제출 완료", cls: "pill-green" };
  // v1.2.11: 삭제된 스케줄에 남은 제출 흔적이 아니라 현재 살아 있는 회차에 짝지어진 제출만 인정
  if (st.total === 0 && rounds.some((r) => r.submission)) return { text: "제출 완료", cls: "pill-green" };
  if (st.missed > 0) return { text: "발송 놓침", cls: "pill-red" };
  if (receipt) return { text: "수신됨(미제출)", cls: "pill-blue" };
  if (st.pending > 0) return { text: "발송 전", cls: "pill-gray" };
  return { text: "미발송", cls: "pill-gray" };
}

/** v1.2.8: 소팀 전체의 회차 기준 집계 (대상 차량 = 그날 발송 대상 스케줄이 있는 차량) */
export function branchRoundSummary(vehicles, { branchId, date, schedules, submissionsByVehicle }) {
  let targetVehicles = 0, unsubmittedVehicles = 0, submittedVehicles = 0;
  let sentSlots = 0, doneSlots = 0, pendingSlots = 0, missedSlots = 0;
  for (const v of (vehicles || [])) {
    const rounds = roundsOfVehicle(branchId, date, v.id, schedules, (submissionsByVehicle && submissionsByVehicle.get(v.id)) || []);
    const st = roundStatusSummary(rounds);
    if (rounds.length) targetVehicles += 1;
    sentSlots += st.total; doneSlots += st.done; pendingSlots += st.pending; missedSlots += st.missed;
    if (st.unsubmitted > 0) unsubmittedVehicles += 1;
    else if (st.submittedAny > 0) submittedVehicles += 1;
  }
  return { targetVehicles, unsubmittedVehicles, submittedVehicles, sentSlots, doneSlots, pendingSlots, missedSlots };
}

/** v1.2.8: 소팀 헤더 우측 상태 배지 — 실제 회차별 미제출이 있으면 '전원 제출' 대신 '미제출 N대' / '진행중' */
export function branchStatusBadge(sum, { hasSchedule = false } = {}) {
  if (sum.unsubmittedVehicles > 0) return { text: `미제출 ${sum.unsubmittedVehicles}대`, cls: "pill-red" };
  if (sum.sentSlots === 0) return hasSchedule ? { text: "발송 전", cls: "pill-blue" } : { text: "일정 없음", cls: "pill-gray" };
  if (sum.pendingSlots > 0 || sum.missedSlots > 0) return { text: "진행중", cls: "pill-amber" };
  if (sum.targetVehicles > 0 && sum.submittedVehicles >= sum.targetVehicles) return { text: "전원 제출", cls: "pill-green" };
  return { text: "진행중", cls: "pill-amber" };
}

/**
 * 차량 카드 안전메시지 체크 구역 (v1.2.8: 별도 박스 · 날짜+시각 칩 · 제출 시각 초까지).
 *  - 요약: "안전메시지 체크: X / N회 완료" (완료 초록 · 일부 주황/빨강 · 발송 알림 없음 회색)
 *  - 칩: ✅ MM-DD HH:mm 완료 (MM-DD HH:mm:ss) / ❌ MM-DD HH:mm 미제출 / ⚠ MM-DD HH:mm 놓침 / ⏳ MM-DD HH:mm 예정
 *  - subInfo: 예정/발송/확인(앱 열기) 시각 한 줄 서브 정보
 *  - 칩을 누르면 해당 회차 제출 상세 팝업
 */
export function buildRoundBadges(vehicle, { branchId, date, schedules, submissions, branchName = "", subInfo = "" }) {
  const rounds = roundsOfVehicle(branchId, date, vehicle.id, schedules, submissions);
  const st = roundStatusSummary(rounds);
  const { total, done } = st;
  const wrap = el("div", { class: "v-section round-section" });
  const block = el("div", { class: "round-block" });

  // v1.2.8: 발송 전(예정)만 있거나 놓침만 있는 경우도 모순 없이 안내
  const summaryText = total > 0 ? `안전메시지 체크: ${done} / ${total}회 완료`
    : (st.pending > 0 ? `안전메시지 체크: 발송 전 (예정 ${st.pending}회)`
      : (st.missed > 0 ? `안전메시지 체크: 발송 놓침 ${st.missed}회` : "안전메시지 체크: 발송 알림 없음"));
  const summaryCls = total > 0 ? (done === total ? "pill-green" : (done === 0 ? "pill-red" : "pill-amber"))
    : (st.missed > 0 && st.pending === 0 ? "pill-red" : "pill-gray");
  block.appendChild(el("span", { class: `pill ${summaryCls} round-summary`, text: summaryText }));

  // v1.2.23(추가): 회차별 항목을 시각순 1줄 컴팩트 행으로 정리 — 06:00 · ✅ 완료 / 14:00 · ❌ 미제출 / 18:00 · ⏰ 예정
  const row = el("div", { class: "round-rows" });
  if (!rounds.length) {
    row.appendChild(el("span", { class: "small muted", text: "이 날짜에는 발송된 안전 알림이 없습니다." }));
  }
  for (const r of rounds) {
    const sub = r.submission;
    const timeTxt = r.time || (sub && sub.scheduledTime) || "-";
    const when = `${roundDateLabel(r, date)} ${timeTxt}`.trim();
    let statusTxt, cls, subTxt = "";
    if (sub) {
      statusTxt = "✅ 완료"; cls = "pill-green";
      subTxt = formatStampSec(sub.submittedAt) ? `제출 ${formatStampSec(sub.submittedAt)}` : "";
    } else if (r.schedule && r.schedule.status === "sent") {
      statusTxt = "❌ 미제출"; cls = "pill-red";
    } else if (r.schedule && r.schedule.isMissed) {
      statusTxt = "⚠ 놓침"; cls = "pill-red";
    } else {
      statusTxt = "⏰ 예정"; cls = "pill-gray";
    }
    row.appendChild(el("button", {
      type: "button", class: "round-row", "aria-label": `${when} 회차 제출 상세 보기`,
      on: { click: () => openRoundDetailModal(vehicle, r, { branchName, date }) },
    }, [
      el("span", { class: "round-row-time", text: timeTxt }),
      el("span", { class: `pill ${cls} round-row-status`, text: statusTxt }),
      el("span", { class: "round-row-sub small muted", text: subTxt || when }),
      el("span", { class: "round-row-arrow", text: "›", "aria-hidden": "true" }),
    ]));
  }
  block.appendChild(row);
  if (subInfo) block.appendChild(el("div", { class: "v-subline v-ellipsis", text: subInfo }));
  wrap.appendChild(block);
  return wrap;
}

/** 회차 제출 상세 팝업 — BP근무자 · 문구 체크 N/M · 체크리스트 · 날씨·사진·메모 */
export function openRoundDetailModal(vehicle, round, { branchName = "", date = "" } = {}) {
  const sub = round.submission;
  const timeTxt = round.time || (sub && sub.scheduledTime) || "";
  const when = `${roundDateLabel(round, date)} ${timeTxt}`.trim();
  const title = `${when ? when + " " : ""}회차 제출 상세`;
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
      el("span", { class: `pill ${stCls}`, text: `${when || "-"} ${isSent ? "미제출" : isMissed ? "놓침" : "예정"}` }),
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
    Pill.blue(`제출 ${formatStampSec(sub.submittedAt)}`),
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
