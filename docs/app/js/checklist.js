// 공통 체크리스트 편집기(일괄 발송 예약 + 항목 관리) + 안전 문구 편집기
import {
  MAX_SAFETY_MESSAGES, MAX_SAFETY_MESSAGE_LENGTH, DEFAULT_SAFETY_MESSAGES, QUICK_TIMES,
} from "./config.js";
import {
  el, clear, card, banner, button, Pill, toast, showModal, confirmDialog, textInput, textArea, field,
  dayLabel, today, plusDays, minusDay, isValidTime, parseMinutes, nowMinutes, packSafetyMessages,
  routeError, prettyPhone, normalizePhone,
} from "./util.js";
import * as core from "./core.js";

/* ---------------- 안전 문구 편집기 (최대 5개 · 템플릿 불러오기/저장) ---------------- */
export function buildSafetyMessageEditor({ messages, onChange, label = `안전 문구 (최대 ${MAX_SAFETY_MESSAGES}개)` }) {
  const wrap = el("div", { class: "sme" });
  let msgs = [...messages];
  let showTemplates = false, showSave = false;
  let templates = [];
  let templateTitle = "";
  let msg = null;
  let openTplId = null;

  const render = () => {
    clear(wrap);
    wrap.appendChild(el("div", { class: "row row-between" }, [
      el("div", { class: "grow" }, [
        el("div", { class: "field-label", text: label }),
        el("div", { class: "field-hint", text: `길게 써도 됩니다 · 줄바꿈 가능 · 최대 ${MAX_SAFETY_MESSAGE_LENGTH}자` }),
      ]),
      el("strong", { style: { color: "var(--royal)" }, text: `${msgs.length}/${MAX_SAFETY_MESSAGES}` }),
    ]));
    msgs.forEach((text, index) => {
      const box = el("div", { class: "mt6" });
      box.appendChild(el("div", { class: "row row-between" }, [
        el("span", { class: "field-label", text: `문구 ${index + 1}` }),
        el("span", { class: "field-hint", text: `${text.length}/${MAX_SAFETY_MESSAGE_LENGTH}자` }),
        msgs.length > 1 ? el("button", { type: "button", class: "btn btn-ghost btn-sm", style: { color: "var(--red)" }, text: "삭제", on: { click: () => { onChange(msgs.filter((_, i) => i !== index)); } } }) : null,
      ]));
      const ta = el("textarea", { class: "input textarea", placeholder: "예: 심야 지연출발 금지 · 출발 전 차량 점검 후 안전운행 하세요.", maxlength: String(MAX_SAFETY_MESSAGE_LENGTH) });
      ta.value = text;
      ta.addEventListener("input", () => {
        const limited = ta.value.slice(0, MAX_SAFETY_MESSAGE_LENGTH);
        if (ta.value !== limited) ta.value = limited;
        msgs = msgs.map((m, i) => (i === index ? limited : m));
        onChange(msgs, true);
      });
      box.appendChild(ta);
      wrap.appendChild(box);
    });
    wrap.appendChild(el("div", { class: "mt6" }, [
      msgs.length < MAX_SAFETY_MESSAGES
        ? button(`＋ 문구 추가 (${msgs.length}/${MAX_SAFETY_MESSAGES})`, () => onChange([...msgs, ""]), "outline", { class: "btn btn-outline btn-block" })
        : el("div", { class: "field-hint", text: `최대 ${MAX_SAFETY_MESSAGES}개까지 입력할 수 있습니다. 바꾸려면 기존 문구를 수정하거나 삭제하세요.` }),
    ]));
    wrap.appendChild(el("div", { class: "row mt10" }, [
      button(showTemplates ? "템플릿 닫기" : "템플릿 불러오기", async () => {
        showTemplates = !showTemplates; showSave = false;
        if (showTemplates) { try { templates = await core.listSafetyTemplates(); } catch { templates = []; } }
        render();
      }, "outline", { class: "btn btn-outline grow" }),
      button(showSave ? "저장 닫기" : "템플릿으로 저장", () => { showSave = !showSave; showTemplates = false; render(); }, "outline", { class: "btn btn-outline grow" }),
    ]));
    if (showTemplates) {
      const tplBox = el("div", { class: "mt6" });
      if (!templates.length) tplBox.appendChild(el("div", { class: "field-hint", text: "저장된 템플릿이 없습니다." }));
      for (const t of templates) {
        tplBox.appendChild(el("div", { class: "item" }, [
          el("div", { class: "row row-between" }, [
            el("strong", { text: t.title + (t.builtIn ? " (기본)" : "") }),
            el("div", { class: "row" }, [
              el("button", { type: "button", class: "btn btn-tonal btn-sm", text: "불러오기", on: { click: () => { onChange(t.messages.slice(0, MAX_SAFETY_MESSAGES)); showTemplates = false; render(); } } }),
              !t.builtIn ? el("button", { type: "button", class: "btn btn-ghost btn-sm", style: { color: "var(--red)" }, text: "삭제", on: { click: async () => {
                const r = await core.deleteSafetyTemplate(t.id);
                if (r.ok) { templates = templates.filter((x) => x.id !== t.id); render(); } else toast(r.message, "error");
              } } }) : null,
            ]),
          ]),
          el("div", { class: "small muted", text: t.messages.join(" / ") }),
        ]));
      }
      wrap.appendChild(tplBox);
    }
    if (showSave) {
      const input = textInput({ placeholder: "템플릿 이름 (예: 폭설, 한파)", maxlength: "30" });
      input.value = templateTitle;
      input.addEventListener("input", () => { templateTitle = input.value; });
      wrap.appendChild(el("div", { class: "mt6" }, [
        field("템플릿 이름", input),
        button("현재 문구를 템플릿으로 저장", async () => {
          const r = await core.saveSafetyTemplate(templateTitle, msgs.map((s) => s.trim()).filter(Boolean));
          if (r.ok) { toast("템플릿을 저장했습니다.", "ok"); templateTitle = ""; showSave = false; try { templates = await core.listSafetyTemplates(); } catch {} render(); }
          else toast(r.message, "error");
        }, "primary", { class: "btn btn-primary btn-block" }),
      ]));
    }
  };
  render();
  return wrap;
}

/* ---------------- 체크리스트 항목 관리 + 일괄 발송(예약) ---------------- */
export async function renderChecklistEditor(container, { session, onlyBranchId = null }) {
  const st = {
    items: [], branches: [], counts: new Map(), loading: true, message: null, info: null,
    date: today(), time: "04:00", notice: "", selectedItemIds: new Set(), selectedBranchIds: new Set(), saving: false, batchMsg: null, batchErr: null,
  };

  async function load() {
    st.loading = true;
    try {
      const all = await core.listTemplates();
      let bs = await core.listBranches();
      bs = bs.filter((b) => b.active && (!onlyBranchId || b.id === onlyBranchId));
      const counts = new Map();
      for (const b of bs) {
        try { const vs = await core.listVehicles(b.id); counts.set(b.id, vs.filter((v) => v.active).length); } catch { counts.set(b.id, 0); }
      }
      st.items = all; st.branches = bs; st.counts = counts;
      st.selectedItemIds = new Set(all.filter((i) => i.active).map((i) => i.id));
      st.selectedBranchIds = new Set(bs.map((b) => b.id));
    } catch (e) { st.message = routeError(e); }
    st.loading = false;
    render();
  }

  const activeItems = () => st.items.filter((i) => i.active).sort((a, b) => a.order - b.order);
  const chosenBranches = () => st.branches.filter((b) => st.selectedBranchIds.has(b.id));
  const chosenItems = () => activeItems().filter((i) => st.selectedItemIds.has(i.id));
  const candidates = () => [...chosenItems().map((i) => i.text), ...(st.notice.trim() ? [st.notice] : [])].map((s) => s.trim()).filter(Boolean);
  const finalMessages = () => packSafetyMessages(candidates());

  let previewEl = null, submitBtn = null, timeWarnEl = null, targetInfoEl = null;

  function updateDynamic() {
    const fin = finalMessages();
    const cand = candidates();
    if (previewEl) {
      clear(previewEl);
      if (!fin.length) previewEl.appendChild(el("div", { class: "small", style: { color: "var(--red)" }, text: "체크리스트 항목을 1개 이상 선택하거나 추가 공지를 입력하세요." }));
      fin.forEach((m, i) => previewEl.appendChild(el("div", { class: "small", text: `${i + 1}. ${m.replace(/\n/g, " ").slice(0, 90)}${m.length > 90 ? "…" : ""}` })));
      if (cand.length > MAX_SAFETY_MESSAGES) previewEl.appendChild(el("div", { class: "small muted", text: `선택한 항목이 ${MAX_SAFETY_MESSAGES}개를 넘어, 앞 ${MAX_SAFETY_MESSAGES - 1}개는 그대로 · 나머지는 ${MAX_SAFETY_MESSAGES}번째 문구 하나로 합쳐 저장됩니다.` }));
    }
    const cb = chosenBranches(), cv = cb.reduce((n, b) => n + (st.counts.get(b.id) || 0), 0);
    if (targetInfoEl) {
      clear(targetInfoEl);
      targetInfoEl.appendChild(el("div", { class: "small", style: { fontWeight: "700" }, text: "선택 소팀의 관리 호출부 전체에 동일하게 발송됩니다" }));
      targetInfoEl.appendChild(el("div", { class: "small", text: `선택: ${cb.length}개 소팀 · 관리 호출부 ${cv}대 (소팀별 개별 차량 선택 없음)` }));
    }
    const passed = st.date === today() && isValidTime(st.time) && (parseMinutes(st.time) || 0) <= nowMinutes();
    if (timeWarnEl) {
      timeWarnEl.textContent = passed ? "오늘은 이미 지난 시각입니다. 더 늦은 시각을 고르거나 [내일]을 선택하세요." : "";
      timeWarnEl.hidden = !passed;
    }
    if (submitBtn) submitBtn.disabled = !(isValidTime(st.time) && !passed && cb.length > 0 && fin.length > 0) || st.saving;
  }

  async function doBatchSend() {
    const cb = chosenBranches(), fin = finalMessages();
    const cv = cb.reduce((n, b) => n + (st.counts.get(b.id) || 0), 0);
    const ok = await confirmDialog(
      "일괄 발송(예약) 확인",
      `${st.date} ${st.time}\n대상: ${cb.map((b) => b.displayTeamName).join(", ")} (${cb.length}개 소팀 · 관리 호출부 ${cv}대)\n안전 문구 ${fin.length}개\n미제출 차량 재알림: 5분 간격 · 최대 6회\n\n선택 소팀의 관리 호출부 전체에 동일하게 발송됩니다. 예약할까요?`,
      { okLabel: "예약 발송" },
    );
    if (!ok) return;
    st.saving = true; st.batchErr = null; st.batchMsg = null; updateDynamic(); render();
    const res = await core.saveScheduleBatch(cb.map((b) => b.id), st.date, st.time, fin, 5, 6);
    st.saving = false;
    if (res.ok) {
      const okCount = res.succeeded.length;
      st.batchMsg = `${okCount}개 소팀에 ${st.date} ${st.time} 발송 예약 완료 (관리 호출부 ${cv}대 대상)` + (res.failed.length ? ` · 실패 ${res.failed.length}건` : "");
      st.batchErr = res.failed.length ? res.failed.map(([bid, reason]) => `${(st.branches.find((b) => b.id === bid) || {}).displayTeamName || bid}: ${reason}`).join("\n") : null;
      toast("발송 예약을 저장했습니다.", "ok");
    } else { st.batchErr = res.message || "예약 저장 실패"; }
    render();
  }

  function openItemDialog(item) {
    let text = item ? item.text : "";
    let order = item ? item.order : (st.items.reduce((m, i) => Math.max(m, i.order), 0) + 1);
    let active = item ? item.active : true;
    const ta = textArea({ placeholder: "예: 음주·숙취 없음 확인", maxlength: "120" }); ta.value = text;
    ta.addEventListener("input", () => { text = ta.value; });
    const orderInput = el("input", { type: "number", class: "input", value: String(order), min: "0", max: "999" });
    orderInput.addEventListener("input", () => { order = Number(orderInput.value) || 0; });
    const chk = el("input", { type: "checkbox", checked: active });
    chk.addEventListener("change", () => { active = chk.checked; });
    const errEl = el("div", { class: "banner banner-error", hidden: true });
    showModal({
      title: item ? "체크리스트 항목 수정" : "체크리스트 항목 추가",
      body: el("div", {}, [
        field("항목 내용", ta),
        field("순서", orderInput),
        el("label", { class: "check-row" }, [chk, el("span", { text: "사용 중 (끄면 차량 화면에서 숨김)" })]),
        errEl,
      ]),
      actions: [
        { label: "취소", kind: "outline" },
        { label: "저장", kind: "primary", onClick: async () => {
          const r = await core.saveTemplate(item ? item.id : null, text, order, active);
          if (!r.ok) { errEl.textContent = r.message; errEl.hidden = false; return true; }
          toast("저장했습니다.", "ok");
          await load();
        } },
      ],
    });
  }

  function render() {
    clear(container);
    if (st.loading) { container.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" }), "불러오는 중…"])); return; }
    if (st.message) container.appendChild(banner(st.message, "error"));

    // ===== 일괄 발송(예약) 설정 =====
    const bcard = card(
      el("div", { class: "title", text: "일괄 발송(예약) 설정" }),
      el("div", { class: "small muted", text: "체크리스트 항목·발송 시각·대상 소팀을 한 번에 골라 예약 발송합니다. 대상은 선택한 소팀이 관리하는 활성 호출부(차량) 전체이며 모두 동일하게 발송됩니다." }),
    );
    // ① 날짜
    bcard.appendChild(el("div", { class: "field-label mt10", text: "① 발송 날짜" }));
    bcard.appendChild(el("div", { class: "row" }, [
      button("◀ 이전", () => { st.date = minusDay(st.date); st.batchErr = null; render(); }, "outline", { class: "btn btn-outline btn-sm" }),
      el("strong", { class: "grow", style: { textAlign: "center" }, text: dayLabel(st.date) }),
      button("다음날 ▶", () => { st.date = plusDays(st.date, 1); st.batchErr = null; render(); }, "outline", { class: "btn btn-outline btn-sm" }),
    ]));
    const t0 = today();
    const dateChips = el("div", { class: "wrap-gap mt6" });
    [["오늘", t0], ["내일", plusDays(t0, 1)], ["모레", plusDays(t0, 2)]].forEach(([lb, d]) => dateChips.appendChild(el("button", { type: "button", class: `chip${st.date === d ? " selected" : ""}`, text: lb, on: { click: () => { st.date = d; st.batchErr = null; render(); } } })));
    dateChips.appendChild(el("span", { class: "small muted", style: { marginLeft: "auto", alignSelf: "center" }, text: st.date }));
    bcard.appendChild(dateChips);

    // ② 시각
    bcard.appendChild(el("div", { class: "field-label mt10", text: "② 발송 시각" }));
    const timeInput = el("input", { type: "time", class: "input", value: st.time, on: { change: (e) => { if (e.target.value) { st.time = e.target.value; st.batchErr = null; render(); } } } });
    bcard.appendChild(timeInput);
    const quick = el("div", { class: "wrap-gap mt6" });
    for (const t of QUICK_TIMES) quick.appendChild(el("button", { type: "button", class: `chip${st.time === t ? " selected" : ""}`, text: t, on: { click: () => { st.time = t; st.batchErr = null; render(); } } }));
    bcard.appendChild(quick);
    timeWarnEl = el("div", { class: "small", style: { color: "var(--red)" } });
    bcard.appendChild(timeWarnEl);

    // ③ 체크리스트 항목
    const ai = activeItems();
    bcard.appendChild(el("div", { class: "row row-between mt10" }, [
      el("div", { class: "field-label", text: `③ 체크리스트 항목 (선택 ${chosenItems().length}/${ai.length})` }),
      el("div", { class: "row" }, [
        el("button", { type: "button", class: "btn btn-ghost btn-sm", text: "전체 선택", on: { click: () => { st.selectedItemIds = new Set(ai.map((i) => i.id)); render(); } } }),
        el("button", { type: "button", class: "btn btn-ghost btn-sm", text: "전체 해제", on: { click: () => { st.selectedItemIds = new Set(); render(); } } }),
      ]),
    ]));
    if (!ai.length) bcard.appendChild(el("div", { class: "small muted", text: "사용 중인 체크리스트 항목이 없습니다. 아래에서 항목을 추가하거나 다시 사용으로 바꾸세요." }));
    for (const item of ai) {
      const cbx = el("input", { type: "checkbox", checked: st.selectedItemIds.has(item.id), on: { change: (e) => { if (e.target.checked) st.selectedItemIds.add(item.id); else st.selectedItemIds.delete(item.id); render(); } } });
      bcard.appendChild(el("label", { class: "check-row" }, [cbx, el("span", { class: "grow", text: `${item.order}. ${item.text}` })]));
    }

    // ④ 추가 공지
    bcard.appendChild(el("div", { class: "field-label mt10", text: "④ 추가 공지 (선택)" }));
    const notice = el("textarea", { class: "input textarea", placeholder: "예: 폭설 대비 체인 확인 · 지연출발 금지", maxlength: "300" });
    notice.value = st.notice;
    notice.style.minHeight = "56px";
    notice.addEventListener("input", () => { st.notice = notice.value.slice(0, 300); updateDynamic(); });
    bcard.appendChild(notice);

    // ⑤ 대상 소팀
    bcard.appendChild(el("div", { class: "row row-between mt10" }, [
      el("div", { class: "field-label", text: `⑤ 발송 대상 소팀 (선택 ${chosenBranches().length}/${st.branches.length})` }),
      el("div", { class: "row" }, [
        el("button", { type: "button", class: "btn btn-ghost btn-sm", text: "전체 선택", on: { click: () => { st.selectedBranchIds = new Set(st.branches.map((b) => b.id)); render(); } } }),
        el("button", { type: "button", class: "btn btn-ghost btn-sm", text: "전체 해제", on: { click: () => { st.selectedBranchIds = new Set(); render(); } } }),
      ]),
    ]));
    if (!st.branches.length) bcard.appendChild(el("div", { class: "small muted", text: "등록된(활성) 소팀이 없습니다. [지사·소팀장] 탭에서 먼저 등록하세요." }));
    for (const b of st.branches) {
      const count = st.counts.get(b.id) || 0;
      const cbx = el("input", { type: "checkbox", checked: st.selectedBranchIds.has(b.id), on: { change: (e) => { if (e.target.checked) st.selectedBranchIds.add(b.id); else st.selectedBranchIds.delete(b.id); render(); } } });
      bcard.appendChild(el("label", { class: "check-row" }, [cbx, el("div", { class: "grow" }, [
        el("div", { style: { fontWeight: "700" }, text: b.displayTeamName }),
        el("div", { class: "small", style: { color: count === 0 ? "var(--red)" : "var(--muted)" }, text: `관리 호출부 ${count}대` }),
      ])]));
    }
    targetInfoEl = el("div", { class: "card card-info mt6" });
    bcard.appendChild(targetInfoEl);

    bcard.appendChild(el("div", { class: "field-label mt10", text: `발송될 안전 문구 ${finalMessages().length}개` }));
    previewEl = el("div", {});
    bcard.appendChild(previewEl);
    if (st.batchMsg) bcard.appendChild(banner(st.batchMsg, "ok"));
    if (st.batchErr) bcard.appendChild(banner(st.batchErr, "error"));
    submitBtn = button(st.saving ? "저장 중…" : "선택 지사 일괄 발송(예약)", doBatchSend, "primary", { class: "btn btn-primary btn-block mt10" });
    bcard.appendChild(submitBtn);
    container.appendChild(bcard);

    // ===== 체크리스트 항목 관리 =====
    container.appendChild(el("div", { class: "row row-between mt10" }, [
      el("div", { class: "section-title", style: { margin: 0 }, text: "체크리스트 항목 관리" }),
      button("＋ 항목 추가", () => openItemDialog(null), "primary", { class: "btn btn-primary btn-sm" }),
    ]));
    container.appendChild(el("div", { class: "small muted mb6", text: "추가·수정·비활성화(숨김) 가능 · 모든 지사·차량에 공통 적용됩니다." }));
    const sorted = [...st.items].sort((a, b) => a.order - b.order);
    if (!sorted.length) {
      container.appendChild(card(
        el("div", { class: "empty", text: "등록된 체크리스트 항목이 없습니다." }),
        button("기본 체크리스트 불러오기", async () => {
          const r = await core.seedDefaultTemplates();
          if (r.ok) { toast("기본 체크리스트를 추가했습니다.", "ok"); await load(); } else toast(r.message, "error");
        }, "tonal", { class: "btn btn-tonal btn-block" }),
      ));
    }
    for (const item of sorted) {
      container.appendChild(card(el("div", { class: "row" }, [
        el("div", { class: "grow" }, [
          el("div", { style: { fontWeight: "700" }, text: `${item.order}. ${item.text}` }),
          el("div", { class: "mt6" }, [!item.active ? Pill.gray("사용 안 함") : Pill.green("사용 중")]),
        ]),
        button("수정", () => openItemDialog(item), "outline", { class: "btn btn-outline btn-sm" }),
      ])));
    }
    updateDynamic();
  }

  await load();
  return { reload: load };
}
