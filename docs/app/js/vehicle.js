// 차량(호출부) 화면 — 본인 체크리스트만 표시 (다른 메뉴·관리 기능 없음)
import {
  WEATHER_OPTIONS, PHOTO_REQUIRED_WEATHERS, CONFIRM_TEXT, DEFAULT_SAFETY_MESSAGES,
} from "./config.js";
import {
  el, clear, card, banner, button, Pill, toast, dayLabel, today, formatClock, formatStamp,
  isConfirmValid, isConfirmTextValid, photoSrc, compressImage, routeError, showModal,
  managerRoleLabel, josaIga,
} from "./util.js";
import * as core from "./core.js";
import { buildWebPushCard, showPushOnboardingPrompt } from "./webpush.js";

export async function renderVehicle(root, { session, onLogout }) {
  const todayStr = today();
  const branchId = session.branchId, vehicleId = session.vehicleId;

  const state = {
    vehicle: null, templates: [], schedule: null, submission: null, history: [], receipt: null, news: null,
    branchName: "",
    loading: true, editing: false, message: null, info: null, submitting: false, busyPhoto: false,
  };
  let formStore = { workerName: "", checkedIds: new Set(), checkedMsg: new Set(), memo: "", weather: "", photoBase64: null, confirmInput: "" };
  const resetForm = () => { formStore = { workerName: "", checkedIds: new Set(), checkedMsg: new Set(), memo: "", weather: "", photoBase64: null, confirmInput: "" }; };

  clear(root);
  const bodyEl = el("div", { class: "page" });
  const bar = el("header", { class: "app-bar" }, [
    el("div", { class: "bar-text" }, [
      el("div", { class: "bar-title", text: "호남안전ON" }),
      el("div", { class: "bar-sub", text: `${session.name} 차량 · ${dayLabel(todayStr)}` }),
    ]),
    el("button", { type: "button", class: "bar-btn", text: "로그아웃", on: { click: onLogout } }),
  ]);
  root.appendChild(bar);
  root.appendChild(bodyEl);

  let submitBtn = null, hintEl = null, workerLabel = null, confirmHint = null;
  let pushPromptChecked = false;
  // v1.0.9: '오늘의 안전 메시지' 카드를 누르면 아래 체크리스트(이 앵커)로 부드럽게 스크롤하고 잠깐 강조합니다.
  let checklistAnchor = null, flashTimer = null, scrollTimer = null;

  function goChecklist() {
    const target = checklistAnchor;
    if (!target) return;
    target.scrollIntoView({ behavior: "smooth", block: "start" });
    target.classList.remove("flash-highlight");
    void target.offsetWidth; // 애니메이션 재실행
    target.classList.add("flash-highlight");
    clearTimeout(flashTimer); clearTimeout(scrollTimer);
    flashTimer = setTimeout(() => target.classList.remove("flash-highlight"), 2000);
    scrollTimer = setTimeout(() => {
      // 일부 구형 크롬에서 smooth 스크롤이 무시되는 경우를 위한 최종 위치 보정
      if (target.isConnected) {
        const rect = target.getBoundingClientRect();
        if (rect.top < 0 || rect.top > window.innerHeight * 0.7) target.scrollIntoView({ block: "start" });
      }
    }, 650);
  }

  if (!branchId || !vehicleId) {
    bodyEl.appendChild(el("div", { class: "card" }, [
      el("p", { text: "차량 정보가 연결되어 있지 않습니다. [차량 가입/입장]에서 다시 가입해 주세요." }),
      button("로그아웃", onLogout, "primary", { class: "btn btn-primary btn-block" }),
    ]));
    return;
  }

  async function load() {
    state.loading = true;
    try {
      const [v, tAll, sc, sub, hist, news, branch] = await Promise.all([
        core.getVehicle(vehicleId).catch(() => null),
        core.listTemplates().catch(() => []),
        // v1.0.8: 같은 날 주간·야간 여러 예약이 있을 수 있어 그날 목록에서 대표 예약을 고른다(발송분 우선, 없으면 가장 가까운 예정)
        core.getActiveScheduleOnDate(branchId, todayStr).catch(() => null),
        core.getSubmission(branchId, todayStr, vehicleId).catch(() => null),
        core.listVehicleSubmissions(branchId, vehicleId, 14).catch(() => []),
        core.getSafetyNews().catch(() => null),
        // v1.0.9: 소속 팀명으로 소팀장 호칭(예: 남원BP소팀장)을 표시하기 위해 자기 지사 문서 1건만 조회
        core.getBranch(branchId).catch(() => null),
      ]);
      state.vehicle = v;
      state.branchName = (branch && branch.name) || "";
      state.templates = (tAll || []).filter((x) => x.active).sort((a, b) => a.order - b.order);
      state.schedule = sc; state.submission = sub; state.history = hist;
      state.news = news;
      if (sub) state.editing = false;
      state.message = null;
      if (sc && sc.isSent) {
        await core.recordPushReceipt(session, todayStr, sc.time, "app_open", false).catch(() => {});
      }
      state.receipt = await core.getPushReceipt(todayStr, branchId, vehicleId).catch(() => null);
    } catch (e) {
      state.message = "불러오기 실패: " + routeError(e);
    }
    state.loading = false;
    render();
    // 차량 로그인 직후 알림(웹 푸시)이 아직 안 켜져 있으면 '알림 켜기' 유도 팝업을 자동 표시 (세션당 1번 확인)
    if (!pushPromptChecked) {
      pushPromptChecked = true;
      showPushOnboardingPrompt(session, { onEnabled: () => { render(); } }).catch(() => {});
    }
  }

  function messages() {
    const sc = state.schedule, sub = state.submission;
    if (sc && sc.safetyMessages && sc.safetyMessages.length) return sc.safetyMessages;
    if (sub && sub.safetyMessages && sub.safetyMessages.length) return sub.safetyMessages;
    return [...DEFAULT_SAFETY_MESSAGES];
  }

  function render() {
    clear(bodyEl);
    if (state.loading) { bodyEl.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" }), "불러오는 중…"])); return; }
    if (state.message) bodyEl.appendChild(banner(state.message, "error"));
    if (state.info) bodyEl.appendChild(banner(state.info, "ok"));

    const sc = state.schedule, sub = state.submission, msgs = messages();
    const vehicleTitle = state.vehicle ? state.vehicle.displayCallSign : session.name;
    // v1.0.9: '지사팀장' 대신 로그인한 차량의 소속 팀명 기반 호칭(예: 남원BP소팀장이) 자동 표시
    const roleLabel = managerRoleLabel(state.branchName);
    const roleIga = josaIga(roleLabel);
    bar.querySelector(".bar-sub").textContent = `${vehicleTitle} 차량 · ${dayLabel(todayStr)}`;

    // ---- 오늘 알림 시각 ----
    let scPill;
    if (!sc) scPill = Pill.gray("미설정");
    else if (sc.isSent) scPill = Pill.green("알림 발송됨" + (sc.sentAt ? " " + formatClock(sc.sentAt) : ""));
    else if (sc.isMissed) scPill = Pill.red("알림 놓침");
    else scPill = Pill.blue("알림 예정");
    bodyEl.appendChild(card(
      el("div", { class: "row row-between" }, [
        el("span", { class: "small muted", text: "오늘 알림 시각" }),
        el("div", { class: "row" }, [scPill, el("button", { type: "button", class: "btn btn-ghost btn-sm", text: "새로고침", on: { click: () => load() } })]),
      ]),
      el("div", { class: "big-time", text: sc ? sc.time : "미설정" }),
      !sc ? el("div", { class: "small", style: { color: "var(--red)" }, text: `${roleLabel}${roleIga} 아직 오늘 알림 시각을 설정하지 않았습니다.` }) : null,
      sc ? el("div", { class: "small muted", text: `제출 전 ${sc.repeatIntervalMinutes}분 간격 · 최대 ${sc.maxRepeatCount}회 재알림 (${sc.repeatCount}/${sc.maxRepeatCount}회 발송)` }) : null,
    ));

    // ---- 알림 수신 기록 ----
    if (sc && sc.isSent) {
      const r = state.receipt;
      bodyEl.appendChild(card(
        el("div", { class: "small muted", text: "오늘 알림 수신 기록" }),
        el("div", { class: "row row-wrap mt6" }, [
          r ? Pill.blue(`${r.sourceLabel} ${formatClock(r.receivedAtMs)}`) : Pill.amber("수신 기록 대기"),
          r && r.openedAtMs ? Pill.green(`열람 ${formatClock(r.openedAtMs)}`) : null,
        ]),
        el("div", { class: "small muted mt6", text: "아이폰 웹앱은 알림을 홈 화면에 추가한 뒤 아이폰 설정에서 허용해야 받을 수 있습니다. 이 화면을 연 시각도 수신 기록으로 남습니다." }),
      ));
    }

    // ---- 오늘의 안전 메시지 안내 (v1.0.9: 카드 전체를 누르면 아래 체크리스트로 이동) ----
    bodyEl.appendChild(el("div", {
      class: "card card-yellow card-clickable",
      role: "button",
      tabindex: "0",
      "aria-label": "오늘의 안전 메시지 — 눌러서 체크리스트로 이동",
      on: {
        click: goChecklist,
        keydown: (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); goChecklist(); } },
      },
    }, [
      el("div", { class: "row row-between" }, [
        el("div", { class: "title", style: { margin: 0 }, text: `오늘의 안전 메시지 (${msgs.length}개)` }),
        el("span", { class: "small tap-arrow", text: "⌄", "aria-hidden": "true" }),
      ]),
      el("div", { class: "small", text: `${roleLabel}${roleIga} 오늘 보낸 안전 문구입니다. 모든 문구를 읽고 하나씩 체크한 뒤 '확인완료'를 입력해 주세요.` }),
      el("div", { class: "small mt6 tap-hint", text: "눌러서 체크리스트로 이동" }),
    ]));

    // ---- 오늘의 안전 뉴스 (공식 방송사 유튜브 뉴스 2~3건 · 매일 자동 교체) ----
    const newsItems = (state.news && state.news.items) || [];
    const newsCard = card(
      el("div", { class: "row row-between" }, [
        el("div", { class: "title", style: { margin: 0 }, text: "오늘의 안전 뉴스" }),
        newsItems.length ? Pill.blue(`${newsItems.length}건`) : Pill.gray("준비 중"),
      ]),
      el("div", { class: "small muted mt6", text: newsItems.length ? `공식 방송사 뉴스 영상 ${newsItems.length}건 · ${(state.news && state.news.date) || ""}` : "오늘의 공식 방송사 교통·안전사고 뉴스 영상을 불러오는 중입니다." }),
      el("div", { class: "small mt6", style: { color: "var(--red)", fontWeight: "700" }, text: "※ 출발 전·정차 중에만 시청해 주세요" }),
      el("div", { class: "mt10" }, [button(`▶ 오늘의 안전 뉴스 보기 (${newsItems.length}건)`, () => openNewsModal(), "primary", { class: "btn btn-primary btn-block", disabled: !newsItems.length })]),
    );
    bodyEl.appendChild(newsCard);

    // ---- 알림 받기 (웹 푸시) ----
    bodyEl.appendChild(buildWebPushCard(session, { branchName: state.branchName }));

    if (sub && !state.editing) renderSubmitted(sub, msgs, roleLabel);
    else renderForm(sub, msgs, roleLabel);

    // ---- 내 최근 제출 기록 ----
    bodyEl.appendChild(el("div", { class: "section-title", text: "내 최근 제출 기록" }));
    if (!state.history.length) bodyEl.appendChild(el("div", { class: "empty", text: "아직 제출 기록이 없습니다." }));
    for (const h of state.history) {
      bodyEl.appendChild(card(
        el("div", { class: "row row-between" }, [
          el("strong", { text: dayLabel(h.date) }),
          Pill.green(`제출 ${formatClock(h.submittedAt)}`),
        ]),
        el("div", { class: "small muted mt6", text: `BP근무자 ${h.workerName || "-"} · 문구 체크 ${h.checkedMessageIndices.length}/${h.safetyMessages.length} · '${CONFIRM_TEXT}' 입력 ${isConfirmTextValid(h.confirmText) ? "✓" : "-"}${h.weather ? " · 날씨 " + h.weather : ""}${h.hasPhoto ? " · 사진 있음" : ""}` }),
        h.memo ? el("div", { class: "small", text: "메모: " + h.memo }) : null,
      ));
    }
  }

  function renderSubmitted(sub, msgs, roleLabel) {
    const items = [];
    items.push(el("div", { class: "row" }, [
      el("span", { style: { color: "var(--green)", fontSize: "22px" }, text: "✔" }),
      el("div", { class: "grow" }, [
        el("div", { class: "title", style: { color: "var(--green)", margin: 0 }, text: "오늘 안전체크 제출 완료" }),
        el("div", { class: "small muted", text: `BP근무자 ${sub.workerName || "-"}입니다 · 제출 시각 ${formatStamp(sub.submittedAt)}${sub.scheduledTime ? " · 알림 " + sub.scheduledTime : ""}` }),
      ]),
    ]));
    items.push(el("div", { class: "field-label mt10", text: `확인한 안전 문구 (${sub.checkedMessageIndices.length}/${sub.safetyMessages.length})` }));
    sub.safetyMessages.forEach((m, i) => {
      const ok = sub.checkedMessageIndices.includes(i);
      items.push(el("div", { class: "row", style: { alignItems: "flex-start", padding: "2px 0" } }, [
        el("span", { style: { color: ok ? "var(--green)" : "var(--gray)" }, text: "✓" }),
        el("span", { class: "grow", text: m }),
      ]));
    });
    items.push(el("div", { class: "small mt6", text: `✓ '${CONFIRM_TEXT}' 입력 완료 (${sub.confirmText})` }));
    if (sub.checkedItems.length) {
      items.push(el("div", { class: "field-label mt10", text: "체크리스트" }));
      for (const t of sub.checkedItems) items.push(el("div", { class: "small", text: "✓ " + t }));
    }
    if (sub.weather) items.push(el("div", { class: "row mt6" }, [el("span", { class: "small muted", text: "날씨·환경" }), Pill.blue(sub.weather)]));
    if (sub.hasPhoto) items.push(el("div", { class: "mt6" }, [
      el("div", { class: "field-label", text: "현장 사진 (눌러서 확대)" }),
      el("img", { class: "photo-preview", src: photoSrc(sub.photoBase64), alt: "현장 사진", on: { click: () => zoomPhoto(sub.photoBase64) } }),
    ]));
    if (sub.memo) items.push(el("div", { class: "mt6" }, [el("div", { class: "field-label", text: "특이사항 메모" }), el("div", { text: sub.memo })]));
    items.push(el("div", { class: "mt10" }, [button("내용 수정", () => {
      formStore = {
        workerName: "", checkedIds: new Set(sub.checkedItemIds.filter((id) => state.templates.some((t) => t.id === id))),
        checkedMsg: new Set(sub.checkedMessageIndices.filter((i) => i >= 0 && i < msgs.length)),
        memo: sub.memo || "", weather: sub.weather || "", photoBase64: sub.photoBase64 || null, confirmInput: "",
      };
      state.editing = true; state.message = null; state.info = null; render();
    }, "outline", { class: "btn btn-outline btn-block" })]));
    const doneCard = card(...items);
    doneCard.classList.add("scroll-target");
    checklistAnchor = doneCard;
    bodyEl.appendChild(doneCard);
  }

  function renderForm(sub, msgs, roleLabel) {
    const f = formStore;
    const photoHint = PHOTO_REQUIRED_WEATHERS.includes(f.weather) || !!(f.memo || "").trim();

    // ---- BP근무자 (매번 빈칸으로 시작) ----
    workerLabel = el("div", { class: "title", style: { margin: 0, color: f.workerName.trim() ? "var(--royal)" : "var(--red)" }, text: `BP근무자 ${f.workerName.trim() || "[이름 입력]"} 입니다` });
    const workerInput = el("input", {
      type: "text", class: "input", placeholder: "예: 홍길동", value: f.workerName, maxlength: "30",
      on: { input: (e) => { f.workerName = e.target.value.slice(0, 30); workerLabel.textContent = `BP근무자 ${f.workerName.trim() || "[이름 입력]"} 입니다`; workerLabel.style.color = f.workerName.trim() ? "var(--royal)" : "var(--red)"; updateSubmitState(); } },
    });
    const workerCard = card(
      el("div", { class: "title", text: "BP근무자 (오늘 근무자 이름 · 매일 직접 입력)" }),
      workerLabel,
      el("div", { class: "mt6" }, [workerInput]),
      el("div", { class: "small muted mt6", text: "근무자가 매일 달라지므로 알림을 열 때마다 그날 근무자 이름을 직접 입력해야 제출됩니다." }),
    );
    workerCard.classList.add("scroll-target");
    checklistAnchor = workerCard; // '오늘의 안전 메시지' 카드 클릭 시 여기로 이동
    bodyEl.appendChild(workerCard);

    // ---- ① 안전 문구 체크 ----
    const msgCard = card(el("div", { class: "title", text: "① 안전 문구 확인 체크 (모두 체크해야 제출)" }));
    msgs.forEach((m, i) => {
      msgCard.appendChild(el("label", { class: "check-row" }, [
        el("input", { type: "checkbox", checked: f.checkedMsg.has(i), on: { change: (e) => { if (e.target.checked) f.checkedMsg.add(i); else f.checkedMsg.delete(i); render(); } } }),
        el("span", { class: "grow", text: m }),
      ]));
    });
    const msgCount = msgs.filter((_, i) => f.checkedMsg.has(i)).length;
    msgCard.appendChild(el("div", { class: "small", style: { color: msgCount === msgs.length ? "var(--green)" : "var(--muted)", fontWeight: "700" }, text: `체크 ${msgCount}/${msgs.length}` }));
    bodyEl.appendChild(msgCard);

    // ---- ② 체크리스트 ----
    const tplCard = card(el("div", { class: "title", text: "② 오늘의 안전 체크리스트" }));
    if (!state.templates.length) tplCard.appendChild(el("div", { class: "small", style: { color: "var(--red)" }, text: `체크리스트 항목이 아직 없습니다. ${roleLabel} 또는 본부 관리자에게 문의하세요.` }));
    for (const item of state.templates) {
      tplCard.appendChild(el("label", { class: "check-row" }, [
        el("input", { type: "checkbox", checked: f.checkedIds.has(item.id), on: { change: (e) => { if (e.target.checked) f.checkedIds.add(item.id); else f.checkedIds.delete(item.id); updateSubmitState(); } } }),
        el("span", { class: "grow", text: item.text }),
      ]));
    }
    bodyEl.appendChild(tplCard);

    // ---- ③ 날씨·환경 + 현장 사진 ----
    const wCard = card(el("div", { class: "title", text: "③ 오늘의 날씨·환경 (필수)" }));
    const chipWrap = el("div", { class: "wrap-gap" });
    for (const w of WEATHER_OPTIONS) {
      chipWrap.appendChild(el("button", { type: "button", class: `chip${f.weather === w ? " selected" : ""}`, text: w, on: { click: () => { f.weather = f.weather === w ? "" : w; render(); } } }));
    }
    wCard.appendChild(chipWrap);
    if (photoHint) wCard.appendChild(el("div", { class: "small mt6", style: { color: "var(--amber)", fontWeight: "700" }, text: PHOTO_REQUIRED_WEATHERS.includes(f.weather) ? `'${f.weather}' 선택 · 특이사항이 있으면 현장 사진을 함께 첨부해 주세요 (선택)` : "특이사항이 적혀 있으면 현장 사진을 함께 첨부해 주세요 (선택)" }));
    wCard.appendChild(el("div", { class: "field-label mt10", text: "특이사항·폭설/결빙 사진 (특이사항 있을 때만 첨부)" }));
    wCard.appendChild(el("div", { class: "small muted", text: "평소에는 사진 없이 제출됩니다. 사고·도로 이상·폭설·결빙 등 특이사항이 있을 때만 찍어 주세요." }));
    if (f.photoBase64) wCard.appendChild(el("div", { class: "mt6" }, [el("img", { class: "photo-preview", src: photoSrc(f.photoBase64), alt: "현장 사진", on: { click: () => zoomPhoto(f.photoBase64) } })]));

    const cameraInput = el("input", { type: "file", accept: "image/*", capture: "environment", style: { display: "none" }, on: { change: (e) => onPhotoPicked(e) } });
    const galleryInput = el("input", { type: "file", accept: "image/*", style: { display: "none" }, on: { change: (e) => onPhotoPicked(e) } });
    wCard.appendChild(cameraInput); wCard.appendChild(galleryInput);
    wCard.appendChild(el("div", { class: "row mt6" }, [
      button("카메라 촬영", () => cameraInput.click(), "outline", { class: "btn btn-outline grow" }),
      button("갤러리 선택", () => galleryInput.click(), "outline", { class: "btn btn-outline grow" }),
    ]));
    if (f.photoBase64) wCard.appendChild(el("div", { class: "mt6" }, [button("사진 삭제", () => { f.photoBase64 = null; render(); }, "ghost", { style: { color: "var(--red)" } })]));
    wCard.appendChild(el("div", { class: "small muted mt6", text: "사진은 자동으로 긴 변 800px·JPEG 압축되어 저장됩니다(무료 한도 유지)." }));
    bodyEl.appendChild(wCard);

    // ---- ④ 메모 + ⑤ 확인완료 ----
    const memoInput = el("textarea", { class: "input textarea", placeholder: "예: 폭설로 ○○구간 우회, 타이어 공기압 보충 필요", on: { input: (e) => { f.memo = e.target.value; } } });
    memoInput.value = f.memo;
    bodyEl.appendChild(card(
      el("div", { class: "title", text: "④ 특이사항 / 건의 메모 (선택)" }),
      memoInput,
      el("div", { class: "title mt10", text: "⑤ 확인완료 입력 (필수)" }),
      el("div", { class: "small", text: `아래 칸에 정확히 "${CONFIRM_TEXT}" 라고 직접 입력해 주세요.` }),
      el("div", { class: "mt6" }, [el("input", {
        type: "text", class: "input", placeholder: CONFIRM_TEXT, value: f.confirmInput, autocomplete: "off",
        on: { input: (e) => { f.confirmInput = e.target.value; updateSubmitState(); } },
      })]),
      el("div", { class: "small muted", id: "confirmHint", text: "공백은 자동으로 무시됩니다." }),
    ));

    // ---- 제출 버튼 ----
    submitBtn = el("button", { type: "button", class: "btn btn-primary btn-big btn-block", on: { click: onSubmit } });
    hintEl = el("div", { class: "small mt6", style: { color: "var(--red)" } });
    const actionWrap = el("div", { class: "mt10" }, [submitBtn, hintEl]);
    if (sub) actionWrap.appendChild(button("수정 취소", () => { state.editing = false; state.message = null; state.info = null; render(); }, "ghost", { class: "btn btn-ghost btn-block mt6" }));
    bodyEl.appendChild(actionWrap);
    updateSubmitState();
  }

  function updateSubmitState() {
    if (!submitBtn) return;
    const f = formStore, msgs = messages(), sub = state.submission;
    const remaining = state.templates.filter((t) => !f.checkedIds.has(t.id)).length;
    const msgsRemaining = msgs.filter((_, i) => !f.checkedMsg.has(i)).length;
    const confirmOk = isConfirmValid(f.confirmInput);
    // 사진은 특이사항이 있을 때만 선택적으로 첨부 (평소에는 사진 없이도 제출 가능)
    const enabled = !!f.workerName.trim() && state.templates.length > 0 && remaining === 0 && msgsRemaining === 0 && !!f.weather && confirmOk && !state.submitting;
    submitBtn.disabled = !enabled;
    submitBtn.textContent = state.submitting ? "제출 중…" : (sub ? "수정 제출하기" : "제출하기");
    const ch = document.getElementById("confirmHint");
    if (ch) {
      ch.textContent = confirmOk ? "확인 완료되었습니다." : (f.confirmInput.replace(/\s/g, "") ? `정확히 '${CONFIRM_TEXT}'를 입력해 주세요.` : "공백은 자동으로 무시됩니다.");
      ch.style.color = confirmOk ? "var(--green)" : (f.confirmInput.replace(/\s/g, "") ? "var(--red)" : "var(--muted)");
    }
    if (enabled || state.templates.length === 0) hintEl.textContent = "";
    else {
      const hints = [];
      if (!f.workerName.trim()) hints.push("BP근무자 이름 입력");
      if (msgsRemaining > 0) hints.push(`안전 문구 체크 ${msgsRemaining}개 남음`);
      if (remaining > 0) hints.push(`체크리스트 ${remaining}개 남음`);
      if (!f.weather) hints.push("날씨·환경 선택");
      if (!confirmOk) hints.push(`'${CONFIRM_TEXT}' 입력`);
      hintEl.textContent = "제출하려면: " + hints.join(" · ");
    }
  }

  async function onPhotoPicked(e) {
    const file = e.target.files && e.target.files[0];
    e.target.value = "";
    if (!file) return;
    state.busyPhoto = true; state.message = null;
    try {
      const b64 = await compressImage(file, 800);
      if (!b64) throw new Error("사진을 처리하지 못했습니다.");
      formStore.photoBase64 = b64;
      render();
    } catch (err) {
      state.message = err.message || "사진을 처리하지 못했습니다. 다른 사진을 선택해 주세요.";
      render();
    }
    state.busyPhoto = false;
  }

  async function onSubmit() {
    if (state.submitting) return;
    const f = formStore, msgs = messages(), sub = state.submission, sc = state.schedule;
    const checkedList = state.templates.filter((t) => f.checkedIds.has(t.id));
    state.submitting = true; state.message = null; state.info = null; updateSubmitState();
    const res = await core.submitChecklist(session, {
      date: todayStr, scheduledTime: (sc && sc.time) || (sub && sub.scheduledTime) || null,
      checkedItemIds: checkedList.map((t) => t.id), checkedItems: checkedList.map((t) => t.text),
      memo: f.memo, callsign: (state.vehicle && state.vehicle.callsign) || session.name,
      driverName: (state.vehicle && state.vehicle.driverName) || null,
      safetyMessages: msgs, checkedMessageIndices: [...f.checkedMsg].sort((a, b) => a - b),
      confirmText: f.confirmInput.replace(/\s/g, ""), weather: f.weather, photoBase64: f.photoBase64,
      workerName: f.workerName,
    });
    state.submitting = false;
    if (res.ok) {
      state.info = "오늘 안전체크를 제출했습니다.";
      state.editing = false;
      resetForm();
      await load();
      toast("오늘 안전체크를 제출했습니다.", "ok");
    } else {
      state.message = res.message || "제출 실패";
      render();
    }
  }

  function openNewsModal() {
    const news = state.news;
    const items = (news && news.items) || [];
    if (!items.length) { toast("오늘의 안전 뉴스가 아직 없습니다.", "info"); return; }
    const body = el("div", {});
    body.appendChild(el("div", { class: "small muted", text: `${news.date || ""} · 공식 방송사 뉴스 영상 ${items.length}건` }));
    body.appendChild(el("div", { class: "banner banner-error mt6", style: { fontWeight: "700" }, text: "※ 출발 전·정차 중에만 시청해 주세요" }));
    items.forEach((item, idx) => {
      const box = el("div", { class: "item" }, [
        el("div", { class: "row row-wrap" }, [
          Pill.blue(item.source || "뉴스"),
          item.region ? Pill.gray(item.region) : null,
          el("span", { class: "small muted", style: { marginLeft: "auto" }, text: `${idx + 1}/${items.length}` }),
        ]),
        el("div", { class: "title mt6", style: { fontSize: "15px" }, text: item.title }),
        item.summary ? el("div", { class: "small", text: item.summary }) : null,
        el("div", { class: "mt6" }, [button("▶ 공식 영상 재생", () => { modal.close(); openNewsVideo(item); }, "primary", { class: "btn btn-primary btn-block" })]),
        el("div", { class: "mt6" }, [el("a", { href: item.youtubeUrl, target: "_blank", rel: "noopener noreferrer", class: "small", text: "유튜브 앱·브라우저에서 열기 ↗" })]),
      ]);
      body.appendChild(box);
    });
    const modal = showModal({
      title: "오늘의 안전 뉴스",
      body,
      actions: [{ label: "닫기", kind: "outline" }],
    });
  }

  function openNewsVideo(item) {
    const videoId = item.videoId || (() => { const m = /[?&]v=([A-Za-z0-9_-]{11})/.exec(item.youtubeUrl || ""); return m ? m[1] : ""; })();
    const body = el("div", {});
    body.appendChild(el("div", { class: "banner banner-error", style: { fontWeight: "700", margin: "0 0 8px" }, text: "※ 출발 전·정차 중에만 시청해 주세요" }));
    if (videoId) {
      const frame = el("iframe", {
        src: `https://www.youtube.com/embed/${encodeURIComponent(videoId)}?autoplay=1&playsinline=1&rel=0`,
        allow: "autoplay; encrypted-media; fullscreen", allowfullscreen: true,
        style: { width: "100%", aspectRatio: "16 / 9", border: "0", borderRadius: "10px", background: "#000", display: "block" },
      });
      body.appendChild(frame);
    }
    body.appendChild(el("div", { class: "row row-wrap mt6" }, [Pill.blue(item.source || "뉴스"), item.region ? Pill.gray(item.region) : null]));
    body.appendChild(el("div", { class: "title mt6", style: { fontSize: "15px" }, text: item.title }));
    if (item.summary) body.appendChild(el("div", { class: "small", text: item.summary }));
    body.appendChild(el("div", { class: "mt10" }, [
      el("a", { href: item.youtubeUrl, target: "_blank", rel: "noopener noreferrer", class: "btn btn-outline btn-block", text: "유튜브 앱·브라우저에서 열기 ↗" }),
    ]));
    showModal({ title: "공식 뉴스 영상", body, actions: [{ label: "닫기", kind: "outline" }] });
  }

  function zoomPhoto(b64) {
    showModal({
      title: "현장 사진",
      body: el("img", { class: "photo-zoom", src: photoSrc(b64), alt: "현장 사진 확대" }),
      actions: [{ label: "닫기", kind: "outline" }],
    });
  }

  await load();
}
