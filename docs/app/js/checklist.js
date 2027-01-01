// 📋 기본 점검 항목 관리(체크리스트 문항 편집, v1.2.5 안전 점검스케줄 탭 하단 통합) + 안전 문구 편집기(최대 7개)
import {
  MAX_SAFETY_MESSAGES, MAX_SAFETY_MESSAGE_LENGTH, DEFAULT_SAFETY_MESSAGES, QUICK_TIMES,
} from "./config.js";
import {
  el, clear, card, banner, button, Pill, toast, showModal, confirmDialog, textInput, textArea, field,
  dayLabel, today, plusDays, minusDay, isValidTime, parseMinutes, nowMinutes, packSafetyMessages,
  routeError, prettyPhone, normalizePhone,
} from "./util.js";
import * as core from "./core.js";

/* ---------------- 안전 문구 편집기 (v1.2.5 최대 7개 · 템플릿 불러오기/저장) ---------------- */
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

/* ---------------- 📋 기본 점검 항목 관리 (v1.2.5: [안전 점검스케줄] 탭 하단으로 통합 · 본부/마스터는 [안전 점검스케줄] 탭에서 편집) ---------------- */
export async function renderChecklistEditor(container, { session, onlyBranchId = null, branch = null, title = "기본 점검 항목 관리", note = "날짜·시각·안전 문구 알림 예약은 소팀장이 [안전 점검스케줄] 탭에서 설정합니다." }) {
  const st = { items: [], loading: true, message: null };

  async function load() {
    st.loading = true;
    try {
      st.items = await core.listTemplates();
      st.message = null;
    } catch (e) { st.message = routeError(e); }
    st.loading = false;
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
      title: item ? "점검 항목 수정" : "점검 항목 추가",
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

    container.appendChild(el("div", { class: "row row-between" }, [
      el("div", { class: "section-title", style: { margin: 0 }, text: "📋 " + title }),
      button("＋ 항목 추가", () => openItemDialog(null), "primary", { class: "btn btn-primary btn-sm" }),
    ]));
    container.appendChild(el("div", { class: "small muted mb6", text: "차량이 매일 체크하는 체크리스트 문항을 추가·수정·삭제·숨김합니다. 모든 지사·차량에 공통 적용됩니다." }));
    container.appendChild(el("div", { class: "small muted mb6", text: "v1.2.21: [삭제]는 항목을 목록에서 완전히 지웁니다. 이미 제출된 과거 점검 기록에는 그 시점의 문항 내용이 그대로 남아 있어 깨지지 않습니다." }));
    if (note) container.appendChild(el("div", { class: "small muted mb6", text: note }));

    const sorted = [...st.items].sort((a, b) => a.order - b.order);
    if (!sorted.length) {
      container.appendChild(card(
        el("div", { class: "empty", text: "등록된 점검 항목이 없습니다." }),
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
        // v1.2.21: 점검 관리 항목 [삭제] — 확인 팝업 후 완전 삭제 (과거 제출 기록은 스냅샷이라 영향 없음)
        button("삭제", async () => {
          const ok = await confirmDialog(
            "점검 항목 삭제",
            `'${item.order}. ${item.text}' 항목을 삭제할까요?\n삭제해도 이미 제출된 과거 점검 기록은 그대로 남습니다.`,
            { okLabel: "삭제", danger: true },
          );
          if (!ok) return;
          const r = await core.deleteTemplate(item.id);
          if (r.ok) { toast("점검 항목을 삭제했습니다.", "ok"); await load(); }
          else toast(r.message || "삭제하지 못했습니다.", "error");
        }, "ghost", { class: "btn btn-ghost btn-sm", style: { color: "var(--red)" } }),
      ])));
    }
  }

  await load();
  return { reload: load };
}
