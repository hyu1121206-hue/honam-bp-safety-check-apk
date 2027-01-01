// v1.2.23: 긴급 안전 메시지 — [긴급 발송] · [즉시발송처리 결과] 탭 (소팀장 · 본부 관리자 · 마스터 공용)
//  · 권한: 소팀장 = 자기 소팀 차량만 선택·발송·조회·삭제 / 본부·마스터 = 전체 소팀·전체 차량
//  · 발송 → Firestore urgent_messages/{id} 생성 → 워커(dispatch_pushes.py)가 즉시 1회차 푸시 · 확인 전까지 3분 간격 최대 10회
//  · [즉시발송처리 결과] 일별 조회 · 대상 차량별 확인 상태 · [삭제](확인 팝업 → 반복 푸시 즉시 중단)
import { DEFAULT_URGENT_TITLE, URGENT_MAX_SENDS, URGENT_ACK_TEXT } from "./config.js";
import {
  el, clear, card, banner, button, Pill, toast, confirmDialog, field,
  dayLabel, today, plusDays, minusDay, formatStampSec, formatClock, vehicleTitle,
  routeError, kstDateStr,
} from "./util.js";
import * as core from "./core.js";

function roleText(role) {
  if (role === "master") return "마스터";
  if (role === "hq") return "본부 관리자";
  if (role === "branch_manager") return "소팀장";
  return role || "-";
}

function kstToday() { return kstDateStr(new Date()); }

/** 차량 표시 이름 — 차량 목록에 없으면 차량 ID */
function vehicleLabelFor(vehiclesById, vid) {
  const v = vehiclesById && vehiclesById.get ? vehiclesById.get(vid) : null;
  return v ? vehicleTitle(v) : vid;
}

/* ======================= ① 긴급 발송 탭 ======================= */
export async function renderUrgentSendTab(host, { session, onlyBranchId = null, isAlive = () => true }) {
  const isManagerOnly = session.role === "branch_manager";
  const state = {
    branches: [], vehicles: [], selected: new Set(), branchFilter: "all",
    title: "", body: "", loading: true, message: null, info: null, busy: false,
    // v1.2.24: 확인 방식 — "button"(간편 확인: 버튼만) | "text"(문구 입력 확인 · 기본값)
    ackMode: "text",
  };
  const rootEl = el("div", {});
  host.appendChild(rootEl);

  if (!isManagerOnly) {
    try { state.branches = (await core.listBranches() || []).filter((b) => b && b.active !== false); } catch { state.branches = []; }
  } else {
    try {
      const b = await core.getBranch(onlyBranchId);
      state.branches = b ? [b] : [];
    } catch { state.branches = []; }
  }
  if (!isAlive()) return () => {};

  let unsubVehicles = null;
  const onVehicles = (list) => {
    if (!isAlive()) return;
    let vs = (list || []).filter((v) => v && v.active !== false);
    if (isManagerOnly && onlyBranchId) vs = vs.filter((v) => v.branchId === onlyBranchId);
    state.vehicles = vs.sort((a, b) => String(a.branchId).localeCompare(String(b.branchId)) || String(a.callsign).localeCompare(String(b.callsign)));
    // 삭제·비활성 차량은 선택에서 제거
    for (const id of [...state.selected]) if (!state.vehicles.some((v) => v.id === id)) state.selected.delete(id);
    state.loading = false;
    render();
  };
  if (isManagerOnly) unsubVehicles = core.observeVehicles(onlyBranchId, onVehicles);
  else unsubVehicles = core.observeAllVehicles(onVehicles);

  const branchNameOf = (branchId) => {
    const b = state.branches.find((x) => x.id === branchId);
    return (b && (b.displayTeamName || b.name)) || branchId || "소팀 미지정";
  };
  const branchManagerNameOf = (branchId) => {
    const b = state.branches.find((x) => x.id === branchId);
    return (b && (b.managerDisplayTitle || b.managerName)) || "";
  };
  const branchGroupLabel = (branchId, list) => {
    const mgr = branchManagerNameOf(branchId);
    return `${branchNameOf(branchId)}${mgr ? ` (${mgr})` : ""} · ${list.length}대`;
  };

  function visibleVehicles() {
    if (state.branchFilter === "all") return state.vehicles;
    return state.vehicles.filter((v) => v.branchId === state.branchFilter);
  }
  function groupedVehicles() {
    const groups = new Map();
    for (const v of visibleVehicles()) {
      const key = v.branchId || "";
      if (!groups.has(key)) groups.set(key, []);
      groups.get(key).push(v);
    }
    return [...groups.entries()];
  }

  async function submitSend() {
    if (state.busy) return;
    const ids = [...state.selected];
    if (!ids.length) { toast("보낼 차량을 1대 이상 선택하세요.", "error"); return; }
    const bodyText = state.body.trim();
    if (!bodyText) { toast("안전 문구 본문을 입력하세요.", "error"); return; }
    const titleText = state.title.trim() || DEFAULT_URGENT_TITLE;
    const targetVehicles = state.vehicles.filter((v) => state.selected.has(v.id));
    const names = targetVehicles.map((v) => vehicleTitle(v)).slice(0, 8).join(", ");
    const more = targetVehicles.length > 8 ? ` 외 ${targetVehicles.length - 8}대` : "";
    const ackMode = state.ackMode === "button" ? "button" : "text";
    const ackModeLabel = ackMode === "button" ? "간편 확인 (버튼만 눌러 확인)" : "문구 입력 확인 (\"확인했습니다 안전하게 근무하겠습니다\" 입력)";
    const ok = await confirmDialog(
      "🚨 긴급 메시지 즉시 발송",
      `대상 차량 ${ids.length}대: ${names}${more}\n\n제목: ${titleText}\n\n문구: ${bodyText}\n\n확인 방식: ${ackModeLabel}\n\n발송하면 차량 앱에 닫을 수 없는 긴급 팝업이 뜨고, 차량이 [확인 완료]를 누르기 전까지 3분 간격으로 최대 ${URGENT_MAX_SENDS}회 반복 알림이 발송됩니다. 지금 발송할까요?`,
      { okLabel: "🚨 즉시 발송", danger: true }
    );
    if (!ok) return;
    state.busy = true; state.message = null; state.info = null; render();
    const branchIds = [...new Set(targetVehicles.map((v) => v.branchId).filter(Boolean))];
    const r = await core.createUrgentMessage(session, { title: titleText, body: bodyText, targetVehicleIds: ids, branchIds, vehicles: targetVehicles.map((v) => ({ id: v.id, branchId: v.branchId })), ackMode });
    state.busy = false;
    if (r.ok) {
      state.selected = new Set(); state.title = ""; state.body = ""; state.ackMode = "text";
      state.info = `긴급 안전 메시지를 발송했습니다. 곧 1회차 푸시가 발송되며, 확인 전까지 3분 간격 최대 ${URGENT_MAX_SENDS}회 반복됩니다. 진행 상황은 [즉시발송처리 결과] 탭에서 확인하세요.`;
      toast("긴급 안전 메시지를 발송했습니다.", "ok");
    } else {
      state.message = r.message || "긴급 메시지 발송에 실패했습니다.";
    }
    render();
  }

  const render = () => {
    if (!isAlive()) return;
    clear(rootEl);
    rootEl.appendChild(el("div", { class: "title", text: "🚨 긴급 발송" }));
    rootEl.appendChild(el("div", { class: "small muted mb6", text: "선택한 차량에게 지금 바로 긴급 안전 메시지를 보냅니다. 차량 앱에는 닫을 수 없는 긴급 팝업이 자동으로 뜨고, 차량이 [확인 완료]를 누를 때까지 3분 간격으로 최대 10회 반복 알림이 발송됩니다." }));
    if (state.message) rootEl.appendChild(banner(state.message, "error"));
    if (state.info) rootEl.appendChild(banner(state.info, "ok"));
    if (state.loading) { rootEl.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" }), "불러오는 중…"])); return; }

    const form = card();
    // ---- ① 대상 차량 다중 체크박스 (소팀별 묶음 · 전체 선택/해제) ----
    form.appendChild(el("div", { class: "field-label", style: { margin: 0 }, text: "① 보낼 차량 선택 (다중 체크)" }));
    if (!isManagerOnly && state.branches.length > 1) {
      const chips = el("div", { class: "row row-wrap mt6" });
      chips.appendChild(el("button", { type: "button", class: `chip${state.branchFilter === "all" ? " selected" : ""}`, text: "전체 소팀", on: { click: () => { state.branchFilter = "all"; render(); } } }));
      for (const b of state.branches) {
        chips.appendChild(el("button", { type: "button", class: `chip${state.branchFilter === b.id ? " selected" : ""}`, text: b.displayTeamName || b.name || b.id, on: { click: () => { state.branchFilter = b.id; render(); } } }));
      }
      form.appendChild(chips);
    }
    const vis = visibleVehicles();
    const visAllSelected = vis.length > 0 && vis.every((v) => state.selected.has(v.id));
    form.appendChild(el("div", { class: "row row-between mt6" }, [
      el("span", { class: "small muted", text: `표시 차량 ${vis.length}대 · 선택 ${state.selected.size}대` }),
      vis.length ? button(visAllSelected ? "전체 해제" : "전체 선택", () => {
        if (visAllSelected) vis.forEach((v) => state.selected.delete(v.id));
        else vis.forEach((v) => state.selected.add(v.id));
        render();
      }, "outline", { class: "btn btn-outline btn-sm" }) : null,
    ]));
    if (!state.vehicles.length) {
      form.appendChild(el("div", { class: "small mt6", style: { color: "var(--red)", fontWeight: "700" }, text: isManagerOnly ? "사용 중인 차량이 없습니다. [차량 관리] 탭에서 차량을 먼저 등록하세요." : "등록된 차량이 없습니다." }));
    } else {
      for (const [bid, list] of groupedVehicles()) {
        const groupBox = el("div", { class: "urgent-group mt6" });
        const gSelected = list.filter((v) => state.selected.has(v.id)).length;
        const gAll = gSelected === list.length && list.length > 0;
        // v1.2.23(추가): 소팀장별 그룹 헤더 체크박스 — 한 번에 그룹 전체 선택/해제
        const grpChk = el("input", { type: "checkbox", checked: gAll, "aria-label": `${branchNameOf(bid)} 전체 선택` });
        grpChk.indeterminate = gSelected > 0 && !gAll;
        grpChk.addEventListener("change", () => {
          if (grpChk.checked) list.forEach((v) => state.selected.add(v.id));
          else list.forEach((v) => state.selected.delete(v.id));
          render();
        });
        groupBox.appendChild(el("label", { class: "check-row urgent-group-head" }, [
          grpChk,
          el("span", { class: "grow small", style: { fontWeight: "800", color: "var(--navy)" }, text: `${branchGroupLabel(bid, list)} · ${gSelected}/${list.length}대 선택` }),
        ]));
        // v1.2.23(추가): 발송 차량 체크박스 2열 그리드
        const vehGrid = el("div", { class: "veh-grid" });
        for (const v of list) {
          const chk = el("input", { type: "checkbox", checked: state.selected.has(v.id) });
          chk.addEventListener("change", () => { if (chk.checked) state.selected.add(v.id); else state.selected.delete(v.id); render(); });
          const versionTxt = v.appVersion ? `v${v.appVersion}` : "버전 미확인";
          const loginTxt = v.isLoggedIn ? "● 로그인됨" : "로그아웃됨";
          vehGrid.appendChild(el("label", { class: "check-row veh-grid-item" }, [
            chk,
            el("span", { class: "grow veh-grid-text" }, [
              el("span", { class: "veh-grid-name", text: vehicleTitle(v), title: `${vehicleTitle(v).length > 0 ? vehicleTitle(v) : ""}` }),
              el("span", { class: "small muted veh-grid-sub", text: `${versionTxt} · ${loginTxt}${v.fcmToken ? "" : " · 토큰 없음"}` }),
            ]),
          ]));
        }
        groupBox.appendChild(vehGrid);
        form.appendChild(groupBox);
      }
    }
    form.appendChild(el("div", { class: "small mt6", style: { fontWeight: "700", color: state.selected.size ? "var(--royal)" : "var(--red)" }, text: state.selected.size ? `발송 대상: 선택 ${state.selected.size}대` : "발송할 차량을 1대 이상 선택하세요." }));

    // ---- ② 제목(선택) + 안전 문구 본문(필수) ----
    const titleIn = el("input", { type: "text", class: "input", placeholder: DEFAULT_URGENT_TITLE, maxlength: "80", value: state.title });
    titleIn.addEventListener("input", () => { state.title = titleIn.value; });
    form.appendChild(el("div", { class: "mt10" }, [field("② 제목 (선택 — 비우면 기본값)", titleIn)]));
    const bodyIn = el("textarea", { class: "input textarea", placeholder: "예: 폭우로 하천이 범람하고 있습니다. 교량·저지대 도로는 절대 통행하지 말고 우회하세요.", maxlength: "500" });
    bodyIn.value = state.body;
    bodyIn.addEventListener("input", () => { state.body = bodyIn.value; });
    form.appendChild(el("div", { class: "mt6" }, [field("③ 안전 문구 본문 (필수 · 최대 500자)", bodyIn)]));
    form.appendChild(el("div", { class: "small muted", text: state.ackMode === "button"
      ? `푸시 알림에는 본문 요약과 함께 "확인 완료 버튼을 눌러 주세요" 안내가 표시됩니다.`
      : `푸시 알림에는 본문 요약과 함께 "확인했습니다 안전하게 근무하겠습니다 입력 필요" 안내가 표시됩니다.` }));

    // ---- ④ 확인 방식 선택 (v1.2.24 · 2종 라디오 · 기본값 text) ----
    form.appendChild(el("div", { class: "field-label mt10", style: { margin: 0 }, text: "④ 차량 확인 방식" }));
    const ackModeBox = el("div", { class: "ack-mode-list mt6", role: "radiogroup", "aria-label": "차량 확인 방식" });
    [
      { value: "button", title: "간편 확인", sub: " (버튼만 눌러 확인)" },
      { value: "text", title: "문구 입력 확인", sub: ` ("${URGENT_ACK_TEXT}" 입력)` },
    ].forEach((opt) => {
      const checked = state.ackMode === opt.value;
      const radio = el("input", { type: "radio", name: "urgentAckMode", value: opt.value, checked });
      radio.addEventListener("change", () => { if (radio.checked) { state.ackMode = opt.value; render(); } });
      ackModeBox.appendChild(el("label", { class: `ack-mode-option${checked ? " selected" : ""}` }, [
        radio,
        el("span", { class: "ack-mode-text" }, [
          el("span", { class: "ack-mode-title", text: opt.title }),
          el("span", { class: "ack-mode-sub", text: opt.sub }),
        ]),
      ]));
    });
    form.appendChild(ackModeBox);
    form.appendChild(el("div", { class: "small muted mt6", text: "※ 로그아웃된 차량은 푸시 토큰이 남아 있으면 알림은 가지만, 로그인 후 팝업을 확인할 수 있습니다." }));

    const sendBtn = el("button", {
      type: "button", class: "btn btn-danger btn-block btn-big mt10",
      text: state.busy ? "발송 중…" : "🚨 즉시 발송", disabled: state.busy,
      on: { click: () => submitSend() },
    });
    form.appendChild(sendBtn);
    rootEl.appendChild(form);
  };

  render();
  return () => { try { if (unsubVehicles) unsubVehicles(); } catch {} };
}

/* ======================= ② 즉시발송처리 결과 탭 ======================= */
export async function renderUrgentResultsTab(host, { session, onlyBranchId = null, isAlive = () => true }) {
  const isManagerOnly = session.role === "branch_manager";
  const state = {
    date: kstToday(), messages: [], vehiclesById: new Map(), loading: true,
    message: null, info: null, expanded: new Map(),
  };
  const rootEl = el("div", {});
  host.appendChild(rootEl);

  let unsubVehicles = null;
  let unsubMessages = null;

  const onVehicles = (list) => {
    if (!isAlive()) return;
    const map = new Map();
    for (const v of (list || [])) if (v && v.id) map.set(v.id, v);
    state.vehiclesById = map;
    render();
  };
  if (isManagerOnly) unsubVehicles = core.observeVehicles(onlyBranchId, onVehicles);
  else unsubVehicles = core.observeAllVehicles(onVehicles);

  const subscribeMessages = () => {
    if (unsubMessages) { try { unsubMessages(); } catch {} unsubMessages = null; }
    const date = state.date;
    const onData = (list) => {
      if (!isAlive()) return;
      state.messages = list || [];
      state.loading = false;
      render();
    };
    const onErr = (err) => { state.loading = false; state.message = "긴급 메시지를 불러오지 못했습니다: " + routeError(err); render(); };
    if (isManagerOnly) unsubMessages = core.observeUrgentMessagesForManager(date, onlyBranchId, onData, onErr);
    else unsubMessages = core.observeUrgentMessagesOnDate(date, onData, onErr);
  };

  const setDate = (d) => {
    if (!d) return;
    state.date = d; state.loading = true; state.message = null; state.info = null;
    subscribeMessages();
    render();
  };

  async function removeMessage(m) {
    const ok = await confirmDialog(
      "긴급 메시지 삭제",
      `[${formatClock(m.createdAt)}] 긴급 안전 메시지를 삭제할까요?\n\n제목: ${m.title}\n문구: ${m.body}\n\n삭제하면 진행 중인 반복 푸시가 즉시 중단되고 복구할 수 없습니다.`,
      { okLabel: "삭제", danger: true }
    );
    if (!ok) return;
    const r = await core.deleteUrgentMessage(m.id);
    if (r.ok) { state.message = null; state.info = "긴급 메시지를 삭제했습니다. 반복 푸시가 중단됩니다."; }
    else { state.message = r.message || "삭제에 실패했습니다."; state.info = null; }
    render();
  }

  const targetStatusLine = (m, vid) => {
    const t = m.targets[vid] || { status: "pending", sendCount: 0 };
    const name = vehicleLabelFor(state.vehiclesById, vid);
    if (t.status === "acked") {
      const when = t.ackedAt ? ` (${formatStampSec(t.ackedAt)})` : "";
      return el("div", { class: "item-line" }, [
        el("span", { class: "k2", text: name }),
        el("span", { class: "v2", style: { color: "var(--green)" }, text: `✅ 확인 완료${when}${t.ackText ? " · " + t.ackText : ""}` }),
      ]);
    }
    return el("div", { class: "item-line" }, [
      el("span", { class: "k2", text: name }),
      el("span", { class: "v2 bad", text: `⏳ 미확인 (${t.sendCount}/${m.maxSends}회 발송됨)` }),
    ]);
  };

  const render = () => {
    if (!isAlive()) return;
    clear(rootEl);
    const tNow = kstToday();
    rootEl.appendChild(el("div", { class: "title", text: "즉시발송처리 결과" }));
    rootEl.appendChild(el("div", { class: "small muted mb6", text: "선택한 날짜에 발송한 긴급 안전 메시지와 차량별 확인 상태를 보여줍니다. 차량이 [확인 완료]를 누르면 즉시 '✅ 확인 완료'로 바뀌고 반복 푸시가 중단됩니다. 카드의 [버튼 확인]/[문구 입력] 배지는 그 메시지의 확인 방식입니다. [삭제]는 확인 팝업 후 진행 중인 반복 푸시까지 즉시 중단합니다." }));
    // ---- 날짜 선택기 (◀ 이전날 · 달력 · 다음날 ▶ · 오늘, 기본 오늘 KST) ----
    const dateIn = el("input", {
      type: "date", class: "input", value: state.date, "aria-label": "즉시발송처리 결과 날짜 선택",
      style: { textAlign: "center", fontWeight: "700", color: "var(--royal)", paddingLeft: "4px", paddingRight: "4px", minWidth: "0" },
    });
    dateIn.addEventListener("change", () => { const v = dateIn.value; if (v) setDate(v); else render(); });
    rootEl.appendChild(el("div", { class: "row mt6", style: { gap: "6px" } }, [
      el("button", { type: "button", class: "btn btn-outline btn-sm", text: "◀ 이전날", on: { click: () => setDate(minusDay(state.date)) } }),
      el("div", { class: "grow" }, [dateIn]),
      el("button", { type: "button", class: "btn btn-outline btn-sm", text: "다음날 ▶", on: { click: () => setDate(plusDays(state.date, 1)) } }),
    ]));
    rootEl.appendChild(el("div", { class: "row row-between mt6" }, [
      el("div", { class: "small muted", text: dayLabel(state.date) }),
      el("button", { type: "button", class: "btn btn-outline btn-sm", text: "오늘", disabled: state.date === tNow, on: { click: () => setDate(tNow) } }),
    ]));
    if (state.message) rootEl.appendChild(banner(state.message, "error"));
    if (state.info) rootEl.appendChild(banner(state.info, "ok"));
    if (state.loading) { rootEl.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" }), "불러오는 중…"])); return; }
    const list = state.messages.filter((m) => !m.deleted);
    if (!list.length) { rootEl.appendChild(el("div", { class: "empty", text: "이 날짜에 발송한 긴급 안전 메시지가 없습니다." })); return; }
    rootEl.appendChild(el("div", { class: "field-label mt10", text: `발송 건 (${list.length}건)` }));
    for (const m of list) {
      const open = state.expanded.has(m.id) ? state.expanded.get(m.id) : true;
      const done = m.totalCount > 0 && m.ackedCount >= m.totalCount;
      const c = card(
        el("div", { class: "row row-between" }, [
          el("div", { class: "row row-wrap" }, [Pill.red("🚨 긴급"), Pill.green(`확인 ${m.ackedCount}/${m.totalCount}명`), done ? Pill.green("전체 확인 완료") : Pill.amber("확인 대기 중"), Pill.gray(m.ackMode === "button" ? "버튼 확인" : "문구 입력")]),
          el("span", { class: "small muted", text: formatClock(m.createdAt) }),
        ]),
        el("div", { class: "small muted mt6", text: `발송 ${formatStampSec(m.createdAt)} · 보낸 사람: ${m.createdByName || "-"} (${roleText(m.createdByRole)})` }),
        el("div", { style: { fontWeight: "800", color: "var(--navy)", marginTop: "6px" }, text: m.title }),
        el("div", { class: "urgent-result-body mt6", text: m.body }),
        open ? el("div", { class: "mt6" }, m.targetVehicleIds.map((vid) => targetStatusLine(m, vid))) : null,
        el("div", { class: "row row-wrap mt10" }, [
          button(open ? "▲ 접기" : "▼ 차량별 상태 보기", () => { state.expanded.set(m.id, !open); render(); }, "outline", { class: "btn btn-outline btn-sm" }),
          button("삭제", () => removeMessage(m), "outline", { class: "btn btn-outline btn-sm", style: { color: "var(--red)" } }),
        ]),
      );
      rootEl.appendChild(c);
    }
  };

  subscribeMessages();
  render();
  return () => {
    try { if (unsubMessages) unsubMessages(); } catch {}
    try { if (unsubVehicles) unsubVehicles(); } catch {}
  };
}
