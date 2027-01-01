// v1.2.23(추가): 본부 관리자·마스터 [안전 점검스케줄] 알림 발송 폼 — 소팀장과 동일한 날짜·시각·안전 문구·대상 차량 선택
//  · 소팀(지사)별 그룹 카드 + 그룹 헤더 전체 선택 체크박스(☑ 남원BP소팀 (전휴성) · 5/5대)
//  · 발송 차량 체크박스 2열 그리드
//  · 선택한 차량이 속한 소팀(branchId)마다 daily_schedules 문서를 각각 생성 → 차량 앱·요청 리스트·오늘 현황과 100% 연동
import { MAX_SAFETY_MESSAGES, QUICK_TIMES, seasonalSafetyTemplate } from "./config.js";
import {
  el, clear, card, banner, button, Pill, toast, field,
  dayLabel, today, plusDays, minusDay, isValidTime, parseMinutes, nowMinutes, routeError, vehicleTitle, formatClock,
} from "./util.js";
import * as core from "./core.js";
import { buildSafetyMessageEditor } from "./checklist.js";

export async function renderAdminScheduleTab(host, { session, isAlive = () => true }) {
  const tNow = today();
  const initialTpl = seasonalSafetyTemplate(tNow, "", 0);
  const state = {
    branches: [], vehicles: [], selected: new Set(), loading: true,
    selectedDate: tNow, time: "", msgs: [...initialTpl.messages], variantIndex: 0, autoFilled: true,
    templateKey: initialTpl.key, templateNote: null,
    saving: false, message: null, info: null, schedulesByBranch: new Map(),
  };
  const rootEl = el("div", {});
  host.appendChild(rootEl);

  try { state.branches = (await core.listBranches() || []).filter((b) => b && b.active !== false); } catch { state.branches = []; }
  if (!isAlive()) return () => {};

  let unsubVehicles = null;
  unsubVehicles = core.observeAllVehicles((list) => {
    if (!isAlive()) return;
    state.vehicles = (list || []).filter((v) => v && v.active !== false)
      .sort((a, b) => String(a.branchId).localeCompare(String(b.branchId)) || String(a.callsign).localeCompare(String(b.callsign)));
    for (const id of [...state.selected]) if (!state.vehicles.some((v) => v.id === id)) state.selected.delete(id);
    state.loading = false;
    render();
  });

  const branchNameOf = (branchId) => {
    const b = state.branches.find((x) => x.id === branchId);
    return (b && (b.displayTeamName || b.name)) || branchId || "소팀 미지정";
  };
  const branchManagerNameOf = (branchId) => {
    const b = state.branches.find((x) => x.id === branchId);
    return (b && (b.managerDisplayTitle || b.managerName)) || "";
  };

  function groupedVehicles() {
    const groups = [];
    const byBranch = new Map();
    for (const v of state.vehicles) {
      if (!byBranch.has(v.branchId)) byBranch.set(v.branchId, []);
      byBranch.get(v.branchId).push(v);
    }
    for (const b of state.branches) groups.push([b.id, byBranch.get(b.id) || []]);
    for (const [bid, list] of byBranch) if (!state.branches.some((b) => b.id === bid)) groups.push([bid, list]);
    return groups;
  }

  async function reloadSchedules() {
    // 중복 확인용: 선택한 날짜의 각 소팀 예약 시각을 불러옵니다(실패해도 등록은 가능)
    const map = new Map();
    await Promise.all(state.branches.map(async (b) => {
      try { map.set(b.id, await core.listSchedulesOnDate(b.id, state.selectedDate)); } catch { map.set(b.id, []); }
    }));
    state.schedulesByBranch = map;
  }

  async function submitSchedule() {
    if (state.saving) return;
    const valid = state.msgs.map((x) => x.trim()).filter(Boolean);
    if (!isValidTime(state.time)) { state.message = "발송 시각을 선택하세요. (예: 04:30)"; state.info = null; render(); return; }
    if (!valid.length) { state.message = "안전 문구를 최소 1개 입력하세요."; state.info = null; render(); return; }
    const selectedVehicles = state.vehicles.filter((v) => state.selected.has(v.id));
    if (!selectedVehicles.length) { state.message = "발송할 차량을 1대 이상 선택하세요."; state.info = null; render(); return; }
    const byBranch = new Map();
    for (const v of selectedVehicles) {
      if (!byBranch.has(v.branchId)) byBranch.set(v.branchId, []);
      byBranch.get(v.branchId).push(v.id);
    }
    state.saving = true; state.message = null; state.info = null; render();
    const okNames = [], failMsgs = [];
    for (const [bid, ids] of byBranch) {
      const r = await core.requestSchedule(bid, state.selectedDate, state.time, valid, 5, 6, ids);
      if (r.ok) okNames.push(`${branchNameOf(bid)} ${ids.length}대`);
      else failMsgs.push(`${branchNameOf(bid)}: ${r.message || "등록 실패"}`);
    }
    state.saving = false;
    if (okNames.length) {
      state.info = `${dayLabel(state.selectedDate)} ${state.time} (${core.isDaytime(state.time) ? "주간" : "야간"}) 스케줄을 등록했습니다: ${okNames.join(", ")}. 각 소팀의 [요청 리스트]와 차량 앱에 바로 반영됩니다.`;
      state.time = ""; state.selected = new Set(); state.autoFilled = true; state.templateNote = null;
      toast("스케줄을 등록했습니다.", "ok");
    }
    state.message = failMsgs.length ? "일부 등록 실패 — " + failMsgs.join(" / ") : null;
    await reloadSchedules();
    render();
  }

  const render = () => {
    if (!isAlive()) return;
    clear(rootEl);
    const tpl = seasonalSafetyTemplate(state.selectedDate, state.time, state.variantIndex);
    const selectedVehicles = state.vehicles.filter((v) => state.selected.has(v.id));
    const selectedCount = selectedVehicles.length;
    if (state.autoFilled && tpl.key !== state.templateKey) {
      state.variantIndex = 0;
      state.msgs = [...tpl.messages];
      state.templateKey = tpl.key;
      state.templateNote = `계절·주야가 바뀌어 안전 문구를 '${tpl.title}' 템플릿으로 자동으로 채웠습니다.`;
    }
    const tplOutdated = !state.autoFilled && tpl.key !== state.templateKey;
    rootEl.appendChild(el("div", { class: "title", text: "안전 점검스케줄 · 스케줄 시작 (본부·마스터)" }));
    rootEl.appendChild(el("div", { class: "small muted mb6", text: "소팀장 화면과 동일하게 날짜·시각·안전 문구·발송 대상 차량을 정해 알림을 등록합니다. 소팀별로 차량을 체크하면 그 소팀의 일정(daily_schedules)에 각각 등록되어 차량 앱·요청 리스트·오늘 현황에 바로 반영됩니다." }));
    if (state.message) rootEl.appendChild(banner(state.message, "error"));
    if (state.info) rootEl.appendChild(banner(state.info, "ok"));
    if (state.loading) { rootEl.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" }), "불러오는 중…"])); return; }

    const form = card();
    // ---- ① 소팀장별 그룹 체크박스 + 2열 그리드 ----
    const allSelected = state.vehicles.length > 0 && state.vehicles.every((v) => state.selected.has(v.id));
    form.appendChild(el("div", { class: "row row-between" }, [
      el("div", { class: "field-label", style: { margin: 0 }, text: "① 발송 대상 차량 선택 (소팀장별 그룹 체크 · 2열)" }),
      button(allSelected ? "전체 해제" : "전체 선택", () => {
        state.selected = allSelected ? new Set() : new Set(state.vehicles.map((v) => v.id));
        render();
      }, "outline", { class: "btn btn-outline btn-sm" }),
    ]));
    form.appendChild(el("div", { class: "field-hint", text: "소팀별 그룹 헤더 체크박스로 한 번에 선택/해제할 수 있습니다. 기본은 미선택(0대)이며, 1대 이상 체크해야 [스케줄 시작]을 누를 수 있습니다." }));
    if (!state.vehicles.length) {
      form.appendChild(el("div", { class: "small mt6", style: { color: "var(--red)", fontWeight: "700" }, text: "등록된 차량이 없습니다." }));
    } else {
      for (const [bid, list] of groupedVehicles()) {
        const groupBox = el("div", { class: "urgent-group mt6" });
        const gSelected = list.filter((v) => state.selected.has(v.id)).length;
        const gAll = list.length > 0 && gSelected === list.length;
        const mgr = branchManagerNameOf(bid);
        const grpChk = el("input", { type: "checkbox", checked: gAll, disabled: !list.length, "aria-label": `${branchNameOf(bid)} 전체 선택` });
        grpChk.indeterminate = gSelected > 0 && !gAll;
        grpChk.addEventListener("change", () => {
          if (grpChk.checked) list.forEach((v) => state.selected.add(v.id));
          else list.forEach((v) => state.selected.delete(v.id));
          render();
        });
        groupBox.appendChild(el("label", { class: "check-row urgent-group-head" }, [
          grpChk,
          el("span", { class: "grow small", style: { fontWeight: "800", color: "var(--navy)" }, text: `☑ ${branchNameOf(bid)}${mgr ? ` (${mgr})` : ""} · ${gSelected}/${list.length}대` }),
        ]));
        if (!list.length) {
          groupBox.appendChild(el("div", { class: "small muted", text: "등록된 차량이 없습니다." }));
        } else {
          const grid = el("div", { class: "veh-grid" });
          for (const v of list) {
            const chk = el("input", { type: "checkbox", checked: state.selected.has(v.id) });
            chk.addEventListener("change", () => { if (chk.checked) state.selected.add(v.id); else state.selected.delete(v.id); render(); });
            const verTxt = v.appVersion ? `v${v.appVersion}` : "구버전";
            grid.appendChild(el("label", { class: "check-row veh-grid-item" }, [
              chk,
              el("span", { class: "grow veh-grid-text" }, [
                el("span", { class: "veh-grid-name", text: vehicleTitle(v), title: vehicleTitle(v) }),
                el("span", { class: "small muted veh-grid-sub", text: `${verTxt} · ${v.isLoggedIn ? "● 로그인됨" : "로그아웃됨"}` }),
              ]),
            ]));
          }
          groupBox.appendChild(grid);
        }
        form.appendChild(groupBox);
      }
    }
    form.appendChild(el("div", { class: "small mt6", style: { fontWeight: "700", color: selectedCount ? "var(--royal)" : "var(--red)" }, text: selectedCount ? `발송 대상: 선택 ${selectedCount}대` : "발송할 차량을 1대 이상 선택하세요." }));

    // ---- ② 날짜 선택 ----
    form.appendChild(el("div", { class: "field-label mt10", text: "② 날짜 선택" }));
    const dateIn = el("input", { type: "date", class: "input", value: state.selectedDate, min: tNow });
    dateIn.addEventListener("change", () => {
      const v = dateIn.value; if (!v) return;
      state.selectedDate = v < tNow ? tNow : v; state.message = null; reloadSchedules().then(() => render());
    });
    form.appendChild(el("div", { class: "row mt6" }, [
      el("button", { type: "button", class: "btn btn-outline btn-sm", text: "◀ 이전 날", disabled: state.selectedDate <= tNow, on: { click: () => { if (state.selectedDate > tNow) { state.selectedDate = minusDay(state.selectedDate); state.message = null; reloadSchedules().then(() => render()); } } } }),
      el("div", { class: "grow" }, [dateIn]),
      el("button", { type: "button", class: "btn btn-outline btn-sm", text: "다음 날 ▶", on: { click: () => { state.selectedDate = plusDays(state.selectedDate, 1); state.message = null; reloadSchedules().then(() => render()); } } }),
    ]));
    form.appendChild(el("div", { class: "small muted mt6", text: `${dayLabel(state.selectedDate)} (${state.selectedDate}) · 오늘(${tNow})부터 선택할 수 있습니다.` }));

    // ---- ③ 발송 시각 ----
    form.appendChild(el("div", { class: "field-label mt10", text: "③ 발송 시각 선택 (주간·야간 모두 가능)" }));
    const timeIn = el("input", { type: "time", class: "input", value: state.time });
    timeIn.addEventListener("change", () => { state.time = timeIn.value; render(); });
    form.appendChild(el("div", { class: "row mt6" }, [
      el("div", { class: "grow" }, [field("발송 시각 선택", timeIn)]),
      state.time ? el("div", { style: { alignSelf: "center" } }, [core.isDaytime(state.time) ? Pill.amber("☀ 주간") : Pill.blue("🌙 야간")]) : null,
    ]));
    form.appendChild(el("div", { class: "row row-wrap mt6" }, QUICK_TIMES.map((t) => el("button", { type: "button", class: `chip${state.time === t ? " selected" : ""}`, text: t, on: { click: () => { state.time = t; render(); } } }))));
    const timePassedToday = state.time && state.selectedDate === tNow && (parseMinutes(state.time) ?? 0) <= nowMinutes();
    if (timePassedToday) form.appendChild(el("div", { class: "small mt6", style: { color: "var(--red)", fontWeight: "700" }, text: "오늘은 이미 지난 시각입니다. 더 늦은 시각을 선택하세요." }));
    // 선택한 차량이 속한 소팀 중 같은 날짜·시각 예약이 이미 있는 곳 안내
    const dupBranches = [];
    if (state.time) {
      for (const [bid, ids] of (() => { const m = new Map(); for (const v of selectedVehicles) { if (!m.has(v.branchId)) m.set(v.branchId, []); m.get(v.branchId).push(v.id); } return m; })()) {
        const list = state.schedulesByBranch.get(bid) || [];
        if (list.some((s) => s && s.time === state.time && (s.targetVehicleIds || []).some((id) => ids.includes(id)))) dupBranches.push(branchNameOf(bid));
      }
    }
    if (dupBranches.length) form.appendChild(el("div", { class: "small mt6", style: { color: "var(--red)", fontWeight: "700" }, text: `이미 같은 날짜·시각에 예약된 차량이 있는 소팀: ${dupBranches.join(", ")} — 그 소팀은 등록 시 오류가 날 수 있으니 [요청 리스트]에서 기존 예약을 확인하세요.` }));

    // ---- ④ 안전 문구 ----
    form.appendChild(el("div", { class: "mt10" }, [
      el("div", { class: "field-label", style: { margin: 0 }, text: `계절·주야 자동 템플릿: ${tpl.title}` }),
      el("div", { class: "mt6" }, [button("🔄 계절·주야 자동 문구 채우기", () => {
        const next = seasonalSafetyTemplate(state.selectedDate, state.time, state.variantIndex + 1);
        state.variantIndex = next.variantIndex; state.msgs = [...next.messages]; state.autoFilled = true;
        state.templateKey = next.key; state.templateNote = `'${next.title}' 템플릿으로 안전 문구 ${MAX_SAFETY_MESSAGES}칸을 채웠습니다.`;
        state.message = null; render(); toast(`'${next.title}' 템플릿을 채웠습니다.`, "ok");
      }, "tonal", { class: "btn btn-tonal btn-block" })]),
      state.templateNote ? el("div", { class: "small mt6", style: { color: "var(--green)", fontWeight: "700" }, text: state.templateNote }) : null,
      tplOutdated ? el("div", { class: "small mt6", style: { color: "var(--red)", fontWeight: "700" }, text: `날짜·시각에 맞는 '${tpl.title}' 템플릿이 있습니다. [🔄 계절·주야 자동 문구 채우기]를 누르면 새 템플릿으로 채워집니다.` }) : null,
    ]));
    form.appendChild(el("div", { class: "mt6" }, [buildSafetyMessageEditor({
      messages: state.msgs, label: `④ 안전 문구 (최대 ${MAX_SAFETY_MESSAGES}개)`,
      onChange: (next, quiet) => { state.msgs = next; state.autoFilled = false; state.templateNote = null; if (!quiet) render(); },
    })]));
    const messagesBlank = !state.msgs.some((m) => m.trim());
    if (messagesBlank) form.appendChild(el("div", { class: "small mt6", style: { color: "var(--red)", fontWeight: "700" }, text: "안전 문구를 최소 1개 입력하세요." }));

    const canStart = !!state.time && !timePassedToday && !messagesBlank && selectedCount > 0 && !state.saving;
    form.appendChild(button(state.saving ? "등록 중…" : "스케줄 시작", () => submitSchedule(), "primary", { class: "btn btn-primary btn-block btn-big mt10", disabled: !canStart }));
    if (!canStart && !state.saving) {
      form.appendChild(el("div", { class: "small muted mt6", text: selectedCount === 0 ? "발송할 차량을 1대 이상 선택하세요." : !state.time ? "발송 시각을 선택하면 [스케줄 시작]을 누를 수 있습니다." : messagesBlank ? "안전 문구를 입력하면 [스케줄 시작]을 누를 수 있습니다." : "오늘 지난 시각은 등록할 수 없습니다." }));
    }
    rootEl.appendChild(form);
  };

  await reloadSchedules().catch(() => {});
  state.loading = state.vehicles.length ? false : state.loading;
  render();
  return () => { try { if (unsubVehicles) unsubVehicles(); } catch {} };
}
