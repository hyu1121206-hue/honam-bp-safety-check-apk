// v1.2.32: 오늘안전다짐 UI — 관리자(소팀장·본부·마스터) 현황 안내 박스 · [오늘안전다짐] 세부 탭 · 차량(BP) 필수 팝업
import {
  PLEDGE_INTRO, PLEDGE_EXAMPLES, PLEDGE_ADMIN_NOTICE, PLEDGE_SHIFT_LABEL, PLEDGE_SHIFT_RANGE, PLEDGE_ON_TIME_RANGE,
  PLEDGE_MIN_NAME_CHARS, PLEDGE_MIN_TEXT_CHARS, PLEDGE_STATUS_LATE,
  pledgeKstDateStr, pledgeKstClock, pledgeCompactText, validatePledgeName, validatePledgeText,
  mapPledges, summarizePledges, buildPledgeCsv, pledgeCsvFileName,
} from "./pledge.js";
import {
  el, clear, card, banner, button, Pill, toast, plusDays, minusDay, dayLabel,
  monthLabel, monthKey, plusMonths, daysOfMonth, downloadBlob, routeError, vehicleTitle,
} from "./util.js";
import * as core from "./core.js";
import { buildBranchFilterChips } from "./inspection.js";
import { SAFETY_AWARENESS_TEXT } from "./safetyculture.js";

/* ======================= 관리자 오늘 현황 상단 간략 안내 박스 ======================= */
/** 컴팩트 1~2줄 카드: 안내 문구 + [내역 보기 →] 버튼(오늘안전다짐 탭 바로 이동) */
export function buildPledgeNoticeCard({ onOpen } = {}) {
  const wrap = el("div", { class: "card pledge-notice-card" });
  wrap.appendChild(el("div", {
    class: "pledge-notice-row",
  }, [
    el("div", { class: "pledge-notice-text small", text: PLEDGE_ADMIN_NOTICE }),
    button("내역 보기 →", () => { if (typeof onOpen === "function") onOpen(); }, "outline", {
      class: "btn btn-outline btn-sm pledge-notice-link", "aria-label": "오늘안전다짐 내역 보기",
    }),
  ]));
  wrap.appendChild(el("div", { class: "small pledge-awareness mt6", text: `💪 ${SAFETY_AWARENESS_TEXT}` }));
  return wrap;
}

/* ======================= 차량(BP) 필수 팝업 — 전체화면 · 닫기 불가 ======================= */
/**
 * 오늘안전다짐 필수 팝업 DOM을 만든다.
 *  · 입력 2가지: ① 오늘 근무자 이름(1명) ② 안전운전 다짐 문구(직접 타이핑 · 공백 제외 12자 이상)
 *  · 예시 5개는 보기 전용(터치해도 자동 입력되지 않음 — 버튼 아님 · user-select:none)
 *  · 선택 칩·자동 채우기·복붙 추천 버튼 없음
 * @param opts { round, draft, onSubmit({ workerName, text }) → Promise<{ok,message}> }
 */
export function buildPledgeGate({ round, draft = {}, onSubmit } = {}) {
  const d = draft || {};
  const late = round && round.status === PLEDGE_STATUS_LATE;
  const wrap = el("section", {
    class: "pledge-gate", id: "pledgeGate", role: "dialog", "aria-modal": "true", "aria-label": "오늘안전다짐",
  });
  const inner = el("div", { class: "pledge-gate-inner" });

  // 상단 헤더 + 교대/정시·지각 상태 배지
  const metaRow = el("div", { class: "pledge-gate-meta row row-wrap" }, [
    el("span", { class: `pill ${round.shift === "night" ? "pill-blue" : "pill-amber"}`, text: `${round.shift === "night" ? "🌙" : "☀"} ${PLEDGE_SHIFT_LABEL[round.shift]}` }),
    el("span", { class: "small muted", text: `${round.shiftDate} ${PLEDGE_SHIFT_LABEL[round.shift]} 근무 (${PLEDGE_SHIFT_RANGE[round.shift]})` }),
    el("span", { class: `pill ${late ? "pill-orange" : "pill-green"} pledge-status-badge`, text: late ? "지각 제출" : "정시 작성 가능" }),
  ]);
  const head = el("div", { class: "pledge-gate-head" }, [
    el("div", { class: "pledge-gate-badge", text: "📋 오늘안전다짐" }),
    el("div", { class: "pledge-gate-title", text: "오늘 안전운전 다짐을 작성해 주세요" }),
    metaRow,
  ]);
  inner.appendChild(head);

  // 취지 안내 + 정시/지각 안내
  const intro = el("div", { class: "card pledge-intro" }, [
    el("div", { class: "pledge-intro-text", text: PLEDGE_INTRO }),
    el("div", { class: `pledge-late-note small mt6${late ? " is-late" : ""}`, text: late
      ? `⏰ 정시 작성 시간(${PLEDGE_ON_TIME_RANGE[round.shift]})이 지나 지각 제출로 접수됩니다.`
      : `정시 작성 시간: ${PLEDGE_ON_TIME_RANGE[round.shift]} (이후 작성하면 지각 제출로 접수됩니다)` }),
    el("div", { class: "pledge-awareness small mt6", text: `💪 ${SAFETY_AWARENESS_TEXT}` }),
  ]);
  inner.appendChild(intro);

  // 입력 2가지
  const nameInput = el("input", {
    type: "text", class: "input pledge-name-input", id: "pledgeWorkerName", placeholder: "예) 홍길동",
    autocomplete: "off", autocapitalize: "off", autocorrect: "off", spellcheck: "false", maxlength: "20",
    "aria-label": "오늘 근무자 이름", value: d.name || "",
  });
  const textInput = el("textarea", {
    class: "input textarea pledge-text-input", id: "pledgeText", rows: "3",
    placeholder: "안전운전 다짐을 직접 입력해 주세요.", autocomplete: "off", autocapitalize: "off", autocorrect: "off", spellcheck: "false",
    maxlength: "200", "aria-label": "안전운전 다짐 문구",
  });
  textInput.value = d.text || "";
  const counter = el("div", { class: "pledge-counter small muted", id: "pledgeCounter" });
  const errorBox = el("div", { class: "banner banner-error pledge-error", id: "pledgeError", hidden: true });
  const submitBtn = el("button", { type: "button", class: "btn btn-primary btn-block btn-big pledge-submit", id: "pledgeSubmit", text: "다짐 제출" });

  const updateCounter = () => {
    const len = [...pledgeCompactText(textInput.value)].length;
    counter.textContent = `공백 제외 ${len}자 / 최소 ${PLEDGE_MIN_TEXT_CHARS}자 이상`;
    counter.style.color = len >= PLEDGE_MIN_TEXT_CHARS ? "var(--green)" : "var(--muted)";
    if (typeof draft === "object" && draft) { draft.name = nameInput.value; draft.text = textInput.value; }
  };
  nameInput.addEventListener("input", () => { if (draft) draft.name = nameInput.value; });
  textInput.addEventListener("input", updateCounter);
  updateCounter();

  const showError = (msg) => { errorBox.textContent = msg || ""; errorBox.hidden = !msg; };
  let busy = false;
  const setBusy = (b) => { busy = b; submitBtn.disabled = b; submitBtn.textContent = b ? "제출 중…" : "다짐 제출"; };

  submitBtn.addEventListener("click", async () => {
    if (busy) return;
    showError("");
    const nv = validatePledgeName(nameInput.value);
    if (!nv.ok) { showError(nv.message); try { nameInput.focus(); } catch {} return; }
    const tv = validatePledgeText(textInput.value);
    if (!tv.ok) { showError(tv.message); try { textInput.focus(); } catch {} return; }
    setBusy(true);
    try {
      const r = await onSubmit({ workerName: nv.value, text: tv.value });
      if (r && r.ok) return; // 성공 시 상위(vehicle.js)에서 모달 해제·홈 이동
      showError((r && r.message) || "제출하지 못했습니다. 잠시 후 다시 시도해 주세요.");
    } catch (e) {
      showError(routeError(e, "제출하지 못했습니다. 잠시 후 다시 시도해 주세요."));
    }
    setBusy(false);
  });

  const formCard = el("div", { class: "card pledge-form" }, [
    el("label", { class: "field" }, [
      el("span", { class: "field-label", text: `① 오늘 근무자 이름 (1명 · ${PLEDGE_MIN_NAME_CHARS}자 이상)` }),
      nameInput,
    ]),
    el("label", { class: "field mt10" }, [
      el("span", { class: "field-label", text: `② 안전운전 다짐 문구 (직접 타이핑 · 공백 제외 ${PLEDGE_MIN_TEXT_CHARS}자 이상)` }),
      textInput,
    ]),
    counter,
    el("div", { class: "mt6" }, [errorBox]),
    el("div", { class: "mt10" }, [submitBtn]),
  ]);
  inner.appendChild(formCard);

  // 보기용 예시 5개 — 일반 텍스트 박스(버튼 아님 · 눌러도 입력되지 않음)
  const exBox = el("div", { class: "card pledge-examples", "aria-label": "보기용 예시" });
  exBox.appendChild(el("div", { class: "field-label", text: "보기용 예시 (눌러도 입력되지 않습니다 — 직접 타이핑해 주세요)" }));
  PLEDGE_EXAMPLES.forEach((ex, i) => {
    exBox.appendChild(el("div", { class: "pledge-example", "data-example-index": String(i + 1), text: `${i + 1}. ${ex}` }));
  });
  inner.appendChild(exBox);

  wrap.appendChild(inner);
  return wrap;
}

/* ======================= 관리자 [오늘안전다짐] 세부 탭 ======================= */
const statusPill = (p) => {
  if (!p) return el("span", { class: "pill pill-gray pledge-status-pill", text: "미작성" });
  if (p.status === PLEDGE_STATUS_LATE) return el("span", { class: "pill pill-orange pledge-status-pill", text: "지각" });
  return el("span", { class: "pill pill-green pledge-status-pill", text: "정상" });
};

/**
 * 소팀장 · 본부 · 마스터 공용 [오늘안전다짐] 세부 탭.
 * @param host 그릴 컨테이너
 * @param opts { isAlive, onlyBranchId (소팀장이면 지사 ID · 본부/마스터는 null), branch (소팀장 지사 객체) }
 */
export async function renderPledgeAdminTab(host, opts = {}) {
  const { isAlive = () => true, onlyBranchId = null, branch = null } = opts;
  const t0 = pledgeKstDateStr();
  const state = {
    date: t0, branchFilter: onlyBranchId || "all", loading: true, message: null,
    branches: [], vehicles: [], pledges: [], csvBusy: false, csvError: null,
  };
  const rootEl = el("div", { class: "pledge-admin", id: "pledgeAdminTab" });
  host.appendChild(rootEl);

  // ---- 지사·차량 목록 ----
  let branches = [];
  try {
    if (onlyBranchId) {
      if (branch) branches = [branch];
      else branches = (await core.listBranches()).filter((b) => b.id === onlyBranchId);
    } else {
      branches = (await core.listBranches()).filter((b) => b.active);
    }
  } catch (e) { state.message = routeError(e); }
  if (onlyBranchId) branches = branches.filter((b) => b.id === onlyBranchId);
  const vehicles = [];
  for (const b of branches) {
    const list = await core.listVehicles(b.id).catch(() => []);
    for (const v of list.filter((x) => x.active)) vehicles.push(Object.assign({}, v, { branchName: b.displayTeamName }));
  }
  state.branches = branches; state.vehicles = vehicles;
  const multiBranch = !onlyBranchId && branches.length > 1;

  let unsub = null;
  function subscribe() {
    if (unsub) { try { unsub(); } catch {} unsub = null; }
    if (!isAlive()) return;
    const onData = (list) => {
      if (!isAlive()) { try { if (unsub) unsub(); } catch {} return; }
      state.pledges = list || [];
      state.loading = false; state.message = null;
      render();
    };
    const onErr = () => {
      if (!isAlive()) return;
      state.loading = false;
      state.message = "오늘안전다짐 내역을 실시간으로 불러오지 못했습니다. 새로고침을 눌러 다시 시도해 주세요.";
      render();
    };
    unsub = onlyBranchId
      ? core.observePledgesOfBranchOnDate(onlyBranchId, state.date, onData, onErr)
      : core.observePledgesOnDate(state.date, onData, onErr);
  }
  function load() {
    state.loading = true; state.message = null; state.csvError = null;
    render();
    subscribe();
  }

  const scopeOf = () => {
    const filterId = onlyBranchId || state.branchFilter;
    const scopeBranches = filterId === "all" ? branches : branches.filter((b) => b.id === filterId);
    const ids = new Set(scopeBranches.map((b) => b.id));
    const scopeVehicles = vehicles.filter((v) => ids.has(v.branchId));
    const scopePledges = (state.pledges || []).filter((p) => ids.has(p.branchId));
    return { scopeBranches, scopeVehicles, scopePledges, pledgeMap: mapPledges(scopePledges) };
  };

  async function downloadCsv(monthly) {
    if (state.csvBusy) return;
    state.csvError = null;
    const { scopeBranches, scopeVehicles } = scopeOf();
    if (!scopeBranches.length) { state.csvError = "내려받을 지사가 없습니다."; render(); return; }
    const dates = monthly ? daysOfMonth(state.date).filter((d) => d <= t0) : [state.date];
    if (!dates.length) { state.csvError = "아직 데이터가 없는 달입니다. [이전날]로 지난달을 선택하세요."; render(); return; }
    state.csvBusy = true; render();
    try {
      const scopeIds = new Set(scopeBranches.map((b) => b.id));
      let allPledges = [];
      if (!monthly) {
        allPledges = (state.pledges || []).filter((p) => scopeIds.has(p.branchId));
      } else {
        for (const d of dates) {
          const list = onlyBranchId
            ? await core.listPledgesOfBranchOnDate(onlyBranchId, d).catch(() => [])
            : await core.listPledgesOnDate(d).catch(() => []);
          allPledges = allPledges.concat((list || []).filter((p) => scopeIds.has(p.branchId)));
        }
      }
      const csv = buildPledgeCsv(dates, scopeBranches, scopeVehicles, allPledges);
      const key = monthly ? monthKey(state.date) : state.date;
      const oneBranch = scopeBranches.length === 1 ? scopeBranches[0] : null;
      downloadBlob(pledgeCsvFileName(oneBranch, key), csv);
      toast("오늘안전다짐 엑셀(CSV) 파일을 만들었습니다.", "ok");
    } catch (e) { state.csvError = routeError(e); }
    state.csvBusy = false;
    if (isAlive()) render();
  }

  function render() {
    if (!isAlive()) return;
    clear(rootEl);
    rootEl.appendChild(el("div", { class: "title", style: { margin: "0 0 4px" }, text: "오늘안전다짐" }));
    rootEl.appendChild(el("div", { class: "small muted mb6", text: "교대(주간·야간)마다 차량(BP)이 직접 작성한 오늘 근무자 이름과 안전운전 다짐입니다. 정시 시간이 지나면 지각으로 접수됩니다." }));

    // ---- 날짜 선택기 (◀ 이전날 · 날짜 · 다음날 ▶) ----
    rootEl.appendChild(el("div", { class: "row pledge-date-row" }, [
      button("◀ 이전날", () => { state.date = minusDay(state.date); state.csvError = null; load(); }, "outline", { class: "btn btn-outline btn-sm pledge-prev-day" }),
      el("strong", { class: "grow pledge-date-label", style: { textAlign: "center" }, text: dayLabel(state.date) }),
      button("다음날 ▶", () => { if (state.date < t0) { state.date = plusDays(state.date, 1); state.csvError = null; load(); } }, "outline", { class: "btn btn-outline btn-sm pledge-next-day", disabled: state.date >= t0 }),
    ]));

    // ---- 소팀 필터 (본부·마스터) ----
    if (multiBranch) {
      rootEl.appendChild(buildBranchFilterChips(branches, state.branchFilter, (id) => { state.branchFilter = id; state.csvError = null; render(); }));
    }
    if (state.message) rootEl.appendChild(banner(state.message, "error"));
    if (state.loading) {
      rootEl.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" }), "불러오는 중…"]));
      return;
    }

    const { scopeBranches, scopeVehicles, pledgeMap } = scopeOf();
    const sum = summarizePledges(scopeVehicles, pledgeMap, state.date);
    // ---- 요약 숫자 (정시 / 지각 / 미작성) ----
    const sumCard = card(
      el("div", { class: "row row-between" }, [
        el("strong", { class: "pledge-sum-title", text: `${state.date === t0 ? "오늘" : state.date} 안전다짐 현황` }),
        button("새로고침", load, "outline", { class: "btn btn-outline btn-sm" }),
      ]),
      el("div", { class: "small muted mt6", text: `대상 ${scopeVehicles.length}대 × 주간·야간 2회차 = ${sum.total}회차` }),
      el("div", { class: "row row-wrap mt6 pledge-sum-pills" }, [
        el("span", { class: "pill pill-green", text: `정시 ${sum.onTime}` }),
        el("span", { class: "pill pill-orange", text: `지각 ${sum.late}` }),
        el("span", { class: "pill pill-gray", text: `미작성 ${sum.missing}` }),
      ]),
      // ---- 일별 / 월별 CSV 다운로드 ----
      el("div", { class: "row row-wrap mt10 pledge-csv-row" }, [
        button(state.csvBusy ? "CSV 만드는 중…" : "⬇ 일별 CSV 다운로드", () => downloadCsv(false), "outline", { class: "btn btn-outline btn-sm pledge-csv-daily", disabled: state.csvBusy }),
        button(state.csvBusy ? "CSV 만드는 중…" : "⬇ 월별 CSV 다운로드", () => downloadCsv(true), "outline", { class: "btn btn-outline btn-sm pledge-csv-monthly", disabled: state.csvBusy }),
      ]),
      state.csvError ? banner(state.csvError, "error") : null,
    );
    rootEl.appendChild(sumCard);

    // ---- 주간 / 야간별 차량 목록 ----
    for (const shift of ["day", "night"]) {
      const sec = el("div", { class: `pledge-shift-section pledge-shift-${shift}` });
      sec.appendChild(el("div", { class: "row row-between", style: { margin: "12px 0 6px" } }, [
        el("strong", { class: "pledge-shift-title", text: `${shift === "day" ? "☀ 주간" : "🌙 야간"} (${PLEDGE_SHIFT_RANGE[shift]})` }),
        el("span", { class: "small muted", text: `정시 ${PLEDGE_ON_TIME_RANGE[shift]}` }),
      ]));
      if (!scopeVehicles.length) {
        sec.appendChild(el("div", { class: "empty", text: "등록된 차량이 없습니다." }));
        rootEl.appendChild(sec);
        continue;
      }
      for (const b of scopeBranches) {
        const bVehicles = scopeVehicles.filter((v) => v.branchId === b.id).sort((a, c) => String(a.callsign).localeCompare(String(c.callsign)));
        if (!bVehicles.length) continue;
        if (scopeBranches.length > 1) sec.appendChild(el("div", { class: "small muted pledge-branch-head", style: { fontWeight: "800", margin: "6px 0 4px" }, text: b.displayTeamName }));
        for (const v of bVehicles) {
          const p = pledgeMap.get(`${v.branchId}_${v.id}_${state.date}_${shift}`) || null;
          const row = el("div", { class: `card pledge-row${p ? "" : " is-missing"}`, "data-vehicle-id": v.id, "data-shift": shift });
          row.appendChild(el("div", { class: "row row-between pledge-row-head" }, [
            el("strong", { class: "pledge-row-veh", text: vehicleTitle(v) }),
            statusPill(p),
          ]));
          if (p) {
            row.appendChild(el("div", { class: "pledge-row-meta small", text: `근무자 ${p.workerName || "-"} · 작성 ${pledgeKstClock(p.createdAtMs) || "-"}` }));
            row.appendChild(el("div", { class: "pledge-row-text", text: p.text || "" }));
          } else {
            row.appendChild(el("div", { class: "pledge-row-meta small muted", text: "아직 작성하지 않았습니다." }));
          }
          sec.appendChild(row);
        }
      }
      rootEl.appendChild(sec);
    }
  }

  load();
  return () => { if (unsub) { try { unsub(); } catch {} unsub = null; } };
}
