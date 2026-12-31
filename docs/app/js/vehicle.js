// 차량(호출부) 화면 — v1.1.1: 4개 탭(홈 · 안전체크 · 안전뉴스 · 제출기록) · 알림 회차별 독립 제출 · 안전 뉴스 시청 횟수/주행 중 차단
import {
  WEATHER_OPTIONS, PHOTO_REQUIRED_WEATHERS, CONFIRM_TEXT, DEFAULT_SAFETY_MESSAGES,
  DRIVING_SPEED_LIMIT_KMH, NEWS_VIEW_TARGET,
} from "./config.js";
import {
  el, clear, card, banner, button, Pill, toast, dayLabel, today, formatClock, formatStamp,
  isConfirmValid, isConfirmTextValid, photoSrc, compressImage, routeError, showModal,
  managerRoleLabel, josaIga, newsViewSummary, newsViewDistinct,
} from "./util.js";
import * as core from "./core.js";
import { buildWebPushCard, showPushOnboardingPrompt } from "./webpush.js";

const TAB_LIST = [
  ["home", "🏠 홈"],
  ["check", "✅ 안전체크"],
  ["news", "📺 안전뉴스"],
  ["history", "📋 제출기록"],
];

function timeBadge(time) {
  if (!time) return null;
  return core.isDaytime(time) ? Pill.amber("☀ 주간") : Pill.blue("🌙 야간");
}

function roundStatusPill(r) {
  if (r.isSubmitted) return Pill.green("제출 완료");
  if (r.isMissed) return Pill.red("알림 놓침");
  if (r.isSent) return Pill.red("미제출");
  if (r.schedule) return Pill.blue("알림 예정");
  return Pill.gray("알림 없음");
}

export async function renderVehicle(root, { session, onLogout }) {
  const todayStr = today();
  const branchId = session.branchId, vehicleId = session.vehicleId;

  const state = {
    vehicle: null, templates: [], schedules: [], submissions: [], history: [], news: null, newsView: null,
    branchName: "", loading: true, message: null, info: null, tab: "home",
  };
  let dialogOpen = false;
  let pushPromptChecked = false;
  let newsCheckBusy = false;
  let openCheckOnStart = false;
  try { openCheckOnStart = new URLSearchParams(location.search).get("push") === "1"; } catch { openCheckOnStart = false; }

  clear(root);
  const bodyEl = el("div", { class: "page" });
  const tabsEl = el("nav", { class: "tabs" });
  const bar = el("header", { class: "app-bar" }, [
    el("div", { class: "bar-text" }, [
      el("div", { class: "bar-title", text: "호남안전ON" }),
      el("div", { class: "bar-sub", text: `${session.name} 차량 · ${dayLabel(todayStr)}` }),
    ]),
    el("button", { type: "button", class: "bar-btn", text: "로그아웃", on: { click: onLogout } }),
  ]);
  root.appendChild(bar);
  root.appendChild(tabsEl);
  root.appendChild(bodyEl);

  if (!branchId || !vehicleId) {
    bodyEl.appendChild(el("div", { class: "card" }, [
      el("p", { text: "차량 정보가 연결되어 있지 않습니다. [차량 가입/입장]에서 다시 가입해 주세요." }),
      button("로그아웃", onLogout, "primary", { class: "btn btn-primary btn-block" }),
    ]));
    return;
  }

  function roleLabel() { return managerRoleLabel(state.branchName); }
  function roleIga() { return josaIga(roleLabel()); }

  async function load() {
    state.loading = true;
    try {
      const [v, tAll, scs, subs, hist, news, branch, newsView] = await Promise.all([
        core.getVehicle(vehicleId).catch(() => null),
        core.listTemplates().catch(() => []),
        // v1.1.0: 그날 알림 회차 전체(주간·야간 등) + 내 회차별 제출 문서 전체
        core.listSchedulesOnDate(branchId, todayStr).catch(() => []),
        core.listVehicleSubmissionsOnDate(branchId, vehicleId, todayStr).catch(() => []),
        core.listVehicleSubmissions(branchId, vehicleId, 14).catch(() => []),
        core.getSafetyNews().catch(() => null),
        // v1.0.9: 소속 팀명으로 소팀장 호칭(예: 남원BP소팀장)을 표시하기 위해 자기 지사 문서 1건만 조회
        core.getBranch(branchId).catch(() => null),
        // v1.1.1: 오늘 내 안전 뉴스 시청 기록(재생 열람 횟수)
        core.getNewsView(todayStr, branchId, vehicleId).catch(() => null),
      ]);
      state.vehicle = v;
      state.branchName = (branch && branch.name) || "";
      state.templates = (tAll || []).filter((x) => x.active).sort((a, b) => a.order - b.order);
      state.schedules = scs || []; state.submissions = subs || []; state.history = hist || [];
      state.news = news;
      state.newsView = newsView;
      state.message = null;
      const sent = state.schedules.filter((s) => s.isSent).sort((a, b) => (b.sentAt || 0) - (a.sentAt || 0))[0];
      if (sent) {
        await core.recordPushReceipt(session, todayStr, sent.time, "app_open", false).catch(() => {});
      }
    } catch (e) {
      state.message = "불러오기 실패: " + routeError(e);
    }
    state.loading = false;
    render();
    if (openCheckOnStart) {
      // 알림(웹 푸시)을 눌러 들어온 경우 → 안전체크 탭의 미제출 회차 작성창을 바로 연다
      openCheckOnStart = false;
      try { history.replaceState(null, "", location.pathname); } catch {}
      state.tab = "check";
      render();
      const target = computeRounds().filter((r) => r.isSent && !r.isSubmitted)
        .sort((a, b) => ((b.schedule && b.schedule.sentAt) || 0) - ((a.schedule && a.schedule.sentAt) || 0))[0];
      if (target) openCheckDialog(target, true);
    }
    if (!pushPromptChecked) {
      pushPromptChecked = true;
      showPushOnboardingPrompt(session, { onEnabled: () => { render(); } }).catch(() => {});
    }
  }

  function computeRounds() {
    let list = core.buildVehicleRounds(branchId, todayStr, vehicleId, state.schedules, state.submissions);
    if (!list.length) {
      const first = state.schedules[0];
      const msgs = (first && first.safetyMessages && first.safetyMessages.length) ? first.safetyMessages : [...DEFAULT_SAFETY_MESSAGES];
      const docId = `${branchId}_${todayStr}_${vehicleId}`;
      list = [{
        key: docId, docId, schedule: null, submission: null, messages: msgs, isLegacySlot: true, time: "",
        summary: msgs.length > 1 ? `${msgs[0]} 외 ${msgs.length - 1}건` : (msgs[0] || ""),
        isSubmitted: false, isSent: false, isMissed: false,
      }];
    }
    return list;
  }

  function drawTabs() {
    clear(tabsEl);
    for (const [k, label] of TAB_LIST) {
      tabsEl.appendChild(el("button", {
        type: "button", class: `tab${state.tab === k ? " active" : ""}`, text: label,
        on: { click: () => { if (state.tab === k) return; state.tab = k; state.message = null; state.info = null; render(); window.scrollTo({ top: 0 }); } },
      }));
    }
  }

  function render() {
    clear(bodyEl);
    drawTabs();
    if (state.loading) { bodyEl.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" }), "불러오는 중…"])); return; }
    if (state.message) bodyEl.appendChild(banner(state.message, "error"));
    if (state.info) bodyEl.appendChild(banner(state.info, "ok"));
    const rs = computeRounds();
    if (state.tab === "check") renderCheckList(rs);
    else if (state.tab === "news") renderNews();
    else if (state.tab === "history") renderHistory();
    else renderHome(rs);
  }

  /* ---------------- 탭: 홈 ---------------- */
  function renderHome(rs) {
    const cur = core.pickCurrentRound(rs);
    const sc = cur && cur.schedule;
    const todayRounds = rs.filter((r) => r.schedule || r.submission);
    const msgs = (cur && cur.messages) || [...DEFAULT_SAFETY_MESSAGES];
    const rl = roleLabel(), ri = roleIga();

    // ---- 오늘(대표) 알림 시각 ----
    let scPill;
    if (!todayRounds.length) scPill = Pill.gray("미설정");
    else if (cur.isSubmitted && !(sc && sc.isSent)) scPill = Pill.green("제출 완료");
    else if (sc && sc.isSent) scPill = Pill.green("알림 발송됨" + (sc.sentAt ? " " + formatClock(sc.sentAt) : ""));
    else if (sc && sc.isMissed) scPill = Pill.red("알림 놓침");
    else if (sc) scPill = Pill.blue("알림 예정");
    else scPill = Pill.green("제출 완료");
    bodyEl.appendChild(card(
      el("div", { class: "row row-between" }, [
        el("span", { class: "small muted", text: "오늘 알림 시각" + (todayRounds.length > 1 ? ` · 오늘 ${todayRounds.length}회차` : "") }),
        el("div", { class: "row" }, [scPill, el("button", { type: "button", class: "btn btn-ghost btn-sm", text: "새로고침", on: { click: () => load() } })]),
      ]),
      el("div", { class: "big-time", text: (cur && cur.time) || "미설정" }),
      (!sc && !(cur && cur.submission)) ? el("div", { class: "small", style: { color: "var(--red)" }, text: `${rl}${ri} 아직 오늘 알림 시각을 설정하지 않았습니다.` }) : null,
      sc ? el("div", { class: "small muted", text: `제출 전 ${sc.repeatIntervalMinutes}분 간격 · 최대 ${sc.maxRepeatCount}회 재알림 (${sc.repeatCount}/${sc.maxRepeatCount}회 발송)` }) : null,
      sc ? el("div", { class: "small muted mt6", text: "알림이 새로 올 때마다 안전체크를 새로 제출합니다. 이미 제출한 회차는 다시 알림하지 않습니다." }) : null,
    ));

    // ---- 알림 받기 (웹 푸시 · 끄기 불가 배지) ----
    bodyEl.appendChild(buildWebPushCard(session, { branchName: state.branchName }));

    // ---- 오늘의 안전 메시지 (탭하면 안전체크 탭으로 이동 · 미제출 회차가 1건이면 바로 작성창) ----
    bodyEl.appendChild(el("div", {
      class: "card card-yellow card-clickable",
      role: "button",
      tabindex: "0",
      "aria-label": "오늘의 안전 메시지 — 눌러서 안전체크 탭으로 이동",
      on: {
        click: goCheck,
        keydown: (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); goCheck(); } },
      },
    }, [
      el("div", { class: "row row-between" }, [
        el("div", { class: "title", style: { margin: 0 }, text: `오늘의 안전 메시지 (${msgs.length}개)` }),
        el("span", { class: "small tap-arrow", text: "⌄", "aria-hidden": "true" }),
      ]),
      el("div", { class: "small", text: `${rl}${ri} 오늘 보낸 안전 문구입니다. 모든 문구를 읽고 하나씩 체크한 뒤 '확인완료'를 입력해 주세요.` }),
      el("div", { class: "small mt6 tap-hint", text: "눌러서 안전체크 탭으로 이동" }),
    ]));

    // ---- 오늘 회차별 제출 현황 요약 ----
    const sum = card(el("div", { class: "title", text: "오늘 회차별 제출 현황" }));
    if (!todayRounds.length) {
      sum.appendChild(el("div", { class: "small muted", text: "아직 오늘 알림 회차가 없습니다." }));
    } else {
      for (const r of [...todayRounds].sort((a, b) => String(a.time).localeCompare(String(b.time)))) {
        sum.appendChild(el("div", {
          class: "round-row",
          role: "button", tabindex: "0",
          on: {
            click: () => openRoundFromHome(r),
            keydown: (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); openRoundFromHome(r); } },
          },
        }, [
          el("div", { class: "row row-wrap" }, [timeBadge(r.time), el("strong", { text: r.time || "알림 없음" })]),
          roundStatusPill(r),
        ]));
      }
      sum.appendChild(el("div", { class: "small muted mt6", text: "회차를 누르면 안전체크 탭에서 작성·확인할 수 있습니다." }));
    }
    bodyEl.appendChild(sum);
  }

  function goCheck() {
    state.tab = "check"; state.message = null; state.info = null;
    render();
    const unsubmitted = computeRounds().filter((r) => !r.isSubmitted);
    if (unsubmitted.length === 1) openCheckDialog(unsubmitted[0], true);
  }

  function openRoundFromHome(r) {
    state.tab = "check"; state.message = null; state.info = null;
    render();
    openCheckDialog(r, !r.isSubmitted);
  }

  /* ---------------- 탭: 안전체크 (회차별 카드 목록) ---------------- */
  function renderCheckList(rs) {
    bodyEl.appendChild(el("div", { class: "row row-between" }, [
      el("div", {}, [
        el("div", { class: "title", style: { margin: 0 }, text: "오늘의 안전체크" }),
        el("div", { class: "small muted", text: `${dayLabel(todayStr)} · 알림 ${rs.length}회차 · 새 알림이 오면 회차 카드가 추가됩니다` }),
      ]),
    ]));
    if (!state.templates.length) {
      bodyEl.appendChild(el("div", { class: "small mt6", style: { color: "var(--red)" }, text: `체크리스트 항목이 아직 없습니다. ${roleLabel()} 또는 본부 관리자에게 문의하세요.` }));
    }
    for (const r of rs) {
      const sub = r.submission;
      const c = card();
      c.appendChild(el("div", { class: "row row-between" }, [
        el("div", { class: "row row-wrap" }, [
          timeBadge(r.time),
          el("strong", { style: { fontSize: "16px" }, text: r.time ? `${r.time} 알림` : "오늘 안전체크" }),
        ]),
        roundStatusPill(r),
      ]));
      c.appendChild(el("div", { class: "small mt6", text: r.summary || "안전 문구를 불러오는 중입니다." }));
      if (sub) {
        c.appendChild(el("div", { class: "small muted mt6", text: `BP근무자 ${sub.workerName || "-"} · 제출 ${formatStamp(sub.submittedAt)}` }));
      } else if (r.schedule && !r.schedule.isSent && !r.schedule.isMissed) {
        c.appendChild(el("div", { class: "small muted mt6", text: "알림 예정 · 알림이 오면 이 카드에서 바로 작성합니다." }));
      }
      c.appendChild(el("div", { class: "mt10" }, [
        r.isSubmitted
          ? button("보기 / 수정", () => openCheckDialog(r, false), "outline", { class: "btn btn-outline btn-block" })
          : button("▶ 안전체크 작성하기", () => openCheckDialog(r, true), "primary", { class: "btn btn-primary btn-block" }),
      ]));
      bodyEl.appendChild(c);
    }
    bodyEl.appendChild(el("div", { class: "small muted mt6", text: "회차마다 따로 제출합니다. BP근무자 이름은 작성할 때마다 새로 입력합니다." }));
  }

  /* ---------------- 탭: 안전뉴스 ---------------- */
  function renderNews() {
    const news = state.news;
    const items = (news && news.items) || [];
    const nv = state.newsView;
    const watched = nv && nv.viewCount > 0;
    bodyEl.appendChild(card(
      el("div", { class: "row row-between" }, [
        el("div", { class: "title", style: { margin: 0 }, text: "오늘의 안전 뉴스" }),
        items.length ? Pill.blue(`${items.length}건`) : Pill.gray("준비 중"),
      ]),
      el("div", { class: "small muted mt6", text: items.length ? `공식 방송사 뉴스 영상 ${items.length}건 · ${(news && news.date) || ""}` : "오늘의 공식 방송사 교통·안전사고 뉴스 영상을 불러오는 중입니다." }),
      el("div", { class: "small mt6", style: { color: "var(--red)", fontWeight: "700" }, text: "※ 출발 전·정차 중에만 시청해 주세요" }),
      el("div", { class: "small muted mt6", text: `※ 재생 열람 횟수 기준 · 주행 중(GPS ${DRIVING_SPEED_LIMIT_KMH}km/h 이상)에는 재생이 자동 차단됩니다.` }),
      el("div", { class: "row row-wrap mt6" }, [
        watched ? Pill.blue(`오늘 내 시청 ${newsViewSummary(nv).split(" ")[0]} (${nv.viewCount}회)`) : Pill.gray("오늘 내 시청 0건 (0회)"),
        watched ? el("span", { class: "small muted", text: `최근 재생 ${formatClock(nv.lastViewedAtMs)}` }) : null,
      ]),
    ));
    if (!items.length) { bodyEl.appendChild(el("div", { class: "empty", text: "오늘의 안전 뉴스가 아직 없습니다." })); return; }
    const box = card();
    items.forEach((item, idx) => {
      box.appendChild(el("div", { class: "item" }, [
        el("div", { class: "row row-wrap" }, [
          Pill.blue(item.source || "뉴스"),
          item.region ? Pill.gray(item.region) : null,
          el("span", { class: "small muted", style: { marginLeft: "auto" }, text: `${idx + 1}/${items.length}` }),
        ]),
        el("div", { class: "title mt6", style: { fontSize: "15px" }, text: item.title }),
        item.summary ? el("div", { class: "small", text: item.summary }) : null,
        el("div", { class: "mt6" }, [button("▶ 공식 영상 재생", () => requestNewsPlay(item), "primary", { class: "btn btn-primary btn-block" })]),
        el("div", { class: "mt6" }, [el("a", { href: item.youtubeUrl, target: "_blank", rel: "noopener noreferrer", class: "small", text: "유튜브 앱·브라우저에서 열기 ↗" })]),
      ]));
    });
    bodyEl.appendChild(box);
  }

  /* ---------------- 탭: 제출기록 ---------------- */
  function renderHistory() {
    bodyEl.appendChild(el("div", { class: "section-title", style: { marginTop: 0 }, text: "내 최근 제출 기록" }));
    if (!state.history.length) bodyEl.appendChild(el("div", { class: "empty", text: "아직 제출 기록이 없습니다." }));
    for (const h of state.history) {
      bodyEl.appendChild(card(
        el("div", { class: "row row-between" }, [
          el("div", {}, [
            el("strong", { text: dayLabel(h.date) }),
            h.scheduledTime ? el("div", { class: "small muted", text: `알림 시각 ${h.scheduledTime}` }) : null,
          ]),
          Pill.green(`제출 완료 ${formatClock(h.submittedAt)}`),
        ]),
        el("div", { class: "small muted mt6", text: `BP근무자 ${h.workerName || "-"} · 문구 체크 ${h.checkedMessageIndices.length}/${h.safetyMessages.length} · '${CONFIRM_TEXT}' 입력 ${isConfirmTextValid(h.confirmText) ? "✓" : "-"}${h.weather ? " · 날씨 " + h.weather : ""}${h.hasPhoto ? " · 사진 있음" : " · 사진 없음"}` }),
        h.memo ? el("div", { class: "small", text: "메모: " + h.memo }) : null,
      ));
    }
  }

  /* ---------------- 회차 작성 / 보기 / 수정 모달 ---------------- */
  function openCheckDialog(round, startEdit) {
    if (dialogOpen) return;
    dialogOpen = true;
    const sub0 = round.submission;
    const msgs = (sub0 && sub0.safetyMessages && sub0.safetyMessages.length) ? sub0.safetyMessages : round.messages;
    let editing = startEdit || !sub0;
    let submitting = false;
    let dialogError = null;
    let form = { workerName: "", checkedIds: new Set(), checkedMsg: new Set(), memo: "", weather: "", photoBase64: null, confirmInput: "" };
    let submitBtn = null, hintEl = null;
    const body = el("div", {});

    const modal = showModal({
      title: round.time ? `${round.time} 알림 · 안전체크` : "오늘 안전체크",
      body,
      actions: [],
      onClose: () => { dialogOpen = false; },
    });

    function fillFromSubmission(sub) {
      form = {
        workerName: "",
        checkedIds: new Set((sub.checkedItemIds || []).filter((id) => state.templates.some((t) => t.id === id))),
        checkedMsg: new Set((sub.checkedMessageIndices || []).filter((i) => i >= 0 && i < msgs.length)),
        memo: sub.memo || "", weather: sub.weather || "", photoBase64: sub.photoBase64 || null, confirmInput: "",
      };
    }

    function zoomPhoto(b64) {
      showModal({
        title: "현장 사진",
        body: el("img", { class: "photo-zoom", src: photoSrc(b64), alt: "현장 사진 확대" }),
        actions: [{ label: "닫기", kind: "outline" }],
      });
    }

    function draw() {
      clear(body);
      body.appendChild(el("div", { class: "small muted", text: `${dayLabel(todayStr)} · ${roleLabel()}${roleIga()} 보낸 안전 문구 ${msgs.length}개` }));
      if (dialogError) body.appendChild(banner(dialogError, "error"));
      if (!editing && sub0) drawSubmitted(sub0);
      else drawForm();
    }

    function drawSubmitted(sub) {
      const items = [];
      items.push(el("div", { class: "row mt10" }, [
        el("span", { style: { color: "var(--green)", fontSize: "22px" }, text: "✔" }),
        el("div", { class: "grow" }, [
          el("div", { class: "title", style: { color: "var(--green)", margin: 0 }, text: "안전체크 제출 완료" }),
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
      items.push(el("div", { class: "mt10" }, [button("내용 수정", () => { fillFromSubmission(sub); editing = true; dialogError = null; draw(); }, "outline", { class: "btn btn-outline btn-block" })]));
      items.push(el("div", { class: "mt6" }, [button("닫기", () => modal.close(), "ghost", { class: "btn btn-ghost btn-block" })]));
      body.appendChild(el("div", {}, items));
    }

    function drawForm() {
      const f = form;
      // ---- BP근무자 (매번 빈칸에서 직접 입력) ----
      const workerLabel = el("div", { class: "title", style: { margin: 0, color: f.workerName.trim() ? "var(--royal)" : "var(--red)" }, text: `BP근무자 ${f.workerName.trim() || "[이름 입력]"} 입니다` });
      const workerInput = el("input", {
        type: "text", class: "input", placeholder: "예: 홍길동", value: f.workerName, maxlength: "30",
        on: { input: (e) => { f.workerName = e.target.value.slice(0, 30); workerLabel.textContent = `BP근무자 ${f.workerName.trim() || "[이름 입력]"} 입니다`; workerLabel.style.color = f.workerName.trim() ? "var(--royal)" : "var(--red)"; updateSubmitState(); } },
      });
      body.appendChild(card(
        el("div", { class: "title mt10", text: "BP근무자 (근무자 이름 · 매번 직접 입력)" }),
        workerLabel,
        el("div", { class: "mt6" }, [workerInput]),
        el("div", { class: "small muted mt6", text: "근무자가 매일 달라지므로 회차를 열 때마다 근무자 이름을 직접 입력해야 제출됩니다." }),
      ));

      // ---- ① 안전 문구 체크 ----
      const msgCard = card(el("div", { class: "title", text: "① 안전 문구 확인 체크 (모두 체크해야 제출)" }));
      const msgCountEl = el("div", { class: "small", style: { fontWeight: "700" } });
      const refreshMsgCount = () => {
        const c = msgs.filter((_, i) => f.checkedMsg.has(i)).length;
        msgCountEl.textContent = `체크 ${c}/${msgs.length}`;
        msgCountEl.style.color = c === msgs.length ? "var(--green)" : "var(--muted)";
      };
      msgs.forEach((m, i) => {
        msgCard.appendChild(el("label", { class: "check-row" }, [
          el("input", { type: "checkbox", checked: f.checkedMsg.has(i), on: { change: (e) => { if (e.target.checked) f.checkedMsg.add(i); else f.checkedMsg.delete(i); refreshMsgCount(); updateSubmitState(); } } }),
          el("span", { class: "grow", text: m }),
        ]));
      });
      refreshMsgCount();
      msgCard.appendChild(msgCountEl);
      body.appendChild(msgCard);

      // ---- ② 체크리스트 ----
      const tplCard = card(el("div", { class: "title", text: "② 오늘의 안전 체크리스트" }));
      if (!state.templates.length) tplCard.appendChild(el("div", { class: "small", style: { color: "var(--red)" }, text: `체크리스트 항목이 아직 없습니다. ${roleLabel()} 또는 본부 관리자에게 문의하세요.` }));
      for (const item of state.templates) {
        tplCard.appendChild(el("label", { class: "check-row" }, [
          el("input", { type: "checkbox", checked: f.checkedIds.has(item.id), on: { change: (e) => { if (e.target.checked) f.checkedIds.add(item.id); else f.checkedIds.delete(item.id); updateSubmitState(); } } }),
          el("span", { class: "grow", text: item.text }),
        ]));
      }
      body.appendChild(tplCard);

      // ---- ③ 날씨·환경 + 현장 사진(특이사항 있을 때만) ----
      const wCard = card(el("div", { class: "title", text: "③ 오늘의 날씨·환경 (필수)" }));
      const chipWrap = el("div", { class: "wrap-gap" });
      const chipEls = [];
      const photoHintEl = el("div", { class: "small mt6", style: { color: "var(--amber)", fontWeight: "700" }, hidden: true });
      const refreshWeatherUi = () => {
        chipEls.forEach(([w, btn]) => { btn.className = `chip${f.weather === w ? " selected" : ""}`; });
        const hint = PHOTO_REQUIRED_WEATHERS.includes(f.weather) || !!(f.memo || "").trim();
        photoHintEl.hidden = !hint;
        photoHintEl.textContent = !hint ? "" : (PHOTO_REQUIRED_WEATHERS.includes(f.weather)
          ? `'${f.weather}' 선택 · 특이사항이 있으면 현장 사진을 함께 첨부해 주세요 (선택)`
          : "특이사항이 적혀 있으면 현장 사진을 함께 첨부해 주세요 (선택)");
      };
      for (const w of WEATHER_OPTIONS) {
        const btn = el("button", { type: "button", class: `chip${f.weather === w ? " selected" : ""}`, text: w, on: { click: () => { f.weather = f.weather === w ? "" : w; refreshWeatherUi(); updateSubmitState(); } } });
        chipEls.push([w, btn]);
        chipWrap.appendChild(btn);
      }
      wCard.appendChild(chipWrap);
      refreshWeatherUi();
      wCard.appendChild(photoHintEl);
      wCard.appendChild(el("div", { class: "field-label mt10", text: "특이사항·폭설/결빙 사진 (특이사항 있을 때만 첨부)" }));
      wCard.appendChild(el("div", { class: "small muted", text: "평소에는 사진 없이 제출됩니다. 사고·도로 이상·폭설·결빙 등 특이사항이 있을 때만 찍어 주세요." }));
      if (f.photoBase64) wCard.appendChild(el("div", { class: "mt6" }, [el("img", { class: "photo-preview", src: photoSrc(f.photoBase64), alt: "현장 사진", on: { click: () => zoomPhoto(f.photoBase64) } })]));
      const onPhotoPicked = async (e) => {
        const file = e.target.files && e.target.files[0];
        e.target.value = "";
        if (!file) return;
        try {
          const b64 = await compressImage(file, 800);
          if (!b64) throw new Error("사진을 처리하지 못했습니다.");
          f.photoBase64 = b64; dialogError = null; draw();
        } catch (err) { dialogError = err.message || "사진을 처리하지 못했습니다. 다른 사진을 선택해 주세요."; draw(); }
      };
      const cameraInput = el("input", { type: "file", accept: "image/*", capture: "environment", style: { display: "none" }, on: { change: onPhotoPicked } });
      const galleryInput = el("input", { type: "file", accept: "image/*", style: { display: "none" }, on: { change: onPhotoPicked } });
      wCard.appendChild(cameraInput); wCard.appendChild(galleryInput);
      wCard.appendChild(el("div", { class: "row mt6" }, [
        button("카메라 촬영", () => cameraInput.click(), "outline", { class: "btn btn-outline grow" }),
        button("갤러리 선택", () => galleryInput.click(), "outline", { class: "btn btn-outline grow" }),
      ]));
      if (f.photoBase64) wCard.appendChild(el("div", { class: "mt6" }, [button("사진 삭제", () => { f.photoBase64 = null; draw(); }, "ghost", { style: { color: "var(--red)" } })]));
      wCard.appendChild(el("div", { class: "small muted mt6", text: "사진은 자동으로 긴 변 800px·JPEG 압축되어 저장됩니다(무료 한도 유지)." }));
      body.appendChild(wCard);

      // ---- ④ 메모 + ⑤ 확인완료 ----
      const memoInput = el("textarea", { class: "input textarea", placeholder: "예: 폭설로 ○○구간 우회, 타이어 공기압 보충 필요", on: { input: (e) => { f.memo = e.target.value; refreshWeatherUi(); } } });
      memoInput.value = f.memo;
      body.appendChild(card(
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
      if (round.submission) actionWrap.appendChild(button("수정 취소", () => { editing = false; dialogError = null; draw(); }, "ghost", { class: "btn btn-ghost btn-block mt6" }));
      else actionWrap.appendChild(button("닫기", () => modal.close(), "ghost", { class: "btn btn-ghost btn-block mt6" }));
      body.appendChild(actionWrap);
      updateSubmitState();
    }

    function updateSubmitState() {
      if (!submitBtn) return;
      const f = form;
      const remaining = state.templates.filter((t) => !f.checkedIds.has(t.id)).length;
      const msgsRemaining = msgs.filter((_, i) => !f.checkedMsg.has(i)).length;
      const confirmOk = isConfirmValid(f.confirmInput);
      const enabled = !!f.workerName.trim() && state.templates.length > 0 && remaining === 0 && msgsRemaining === 0 && !!f.weather && confirmOk && !submitting;
      submitBtn.disabled = !enabled;
      submitBtn.textContent = submitting ? "제출 중…" : (round.submission ? "수정 제출하기" : "제출하기");
      const ch = document.getElementById("confirmHint");
      if (ch) {
        ch.textContent = confirmOk ? "확인 완료되었습니다." : (f.confirmInput.replace(/\s/g, "") ? `정확히 '${CONFIRM_TEXT}'를 입력해 주세요.` : "공백은 자동으로 무시됩니다.");
        ch.style.color = confirmOk ? "var(--green)" : (f.confirmInput.replace(/\s/g, "") ? "var(--red)" : "var(--muted)");
      }
      if (hintEl) {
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
    }

    async function onSubmit() {
      if (submitting) return;
      const f = form;
      const sub = round.submission;
      submitting = true; dialogError = null; updateSubmitState();
      const checkedList = state.templates.filter((t) => f.checkedIds.has(t.id));
      const res = await core.submitChecklist(session, {
        date: todayStr,
        scheduleId: round.schedule ? round.schedule.id : (sub ? (sub.scheduleId || null) : null),
        scheduledTime: round.schedule ? round.schedule.time : (sub ? sub.scheduledTime : null),
        checkedItemIds: checkedList.map((t) => t.id), checkedItems: checkedList.map((t) => t.text),
        memo: f.memo, callsign: (state.vehicle && state.vehicle.callsign) || session.name,
        driverName: (state.vehicle && state.vehicle.driverName) || null,
        safetyMessages: msgs, checkedMessageIndices: [...f.checkedMsg].sort((a, b) => a - b),
        confirmText: f.confirmInput.replace(/\s/g, ""), weather: f.weather, photoBase64: f.photoBase64,
        workerName: f.workerName,
      });
      submitting = false;
      if (res.ok) {
        dialogOpen = false;
        modal.close();
        state.info = "안전체크를 제출했습니다.";
        await load();
        toast("안전체크를 제출했습니다.", "ok");
      } else {
        dialogError = res.message || "제출 실패";
        draw();
      }
    }

    draw();
  }

  /* ---------------- v1.1.1: 주행 중(GPS 15km/h 이상) 영상 시청 자동 차단 + 정차 확인 폴백 ---------------- */
  function resolveNewsVideoId(item) {
    if (item && item.videoId) return item.videoId;
    const m = /[?&]v=([A-Za-z0-9_-]{11})/.exec((item && item.youtubeUrl) || "");
    return m ? m[1] : "";
  }

  // GPS 속도 측정: coords.speed(m/s) → km/h. 확인 불가(실내·터널·권한 거부·speed null)는 status "unknown"
  function measureSpeedKmh() {
    return new Promise((resolve) => {
      if (!navigator.geolocation || typeof navigator.geolocation.getCurrentPosition !== "function") {
        resolve({ status: "unknown" }); return;
      }
      let done = false;
      const finish = (r) => { if (done) return; done = true; clearTimeout(timer); resolve(r); };
      const timer = setTimeout(() => finish({ status: "unknown" }), 9000);
      try {
        navigator.geolocation.getCurrentPosition(
          (pos) => {
            const sp = pos && pos.coords ? pos.coords.speed : null;
            if (typeof sp === "number" && Number.isFinite(sp) && sp >= 0) {
              const kmh = Math.round(sp * 3.6 * 10) / 10;
              finish({ status: kmh >= DRIVING_SPEED_LIMIT_KMH ? "moving" : "stopped", kmh });
            } else finish({ status: "unknown" });
          },
          () => finish({ status: "unknown" }),
          { enableHighAccuracy: true, timeout: 8000, maximumAge: 0 }
        );
      } catch { finish({ status: "unknown" }); }
    });
  }

  async function requestNewsPlay(item) {
    if (newsCheckBusy) return;
    newsCheckBusy = true;
    try {
      const res = await measureSpeedKmh();
      if (res.status === "moving") { showDrivingBlockedModal(res.kmh); return; }
      if (res.status === "stopped") { playNewsAndRecord(item); return; }
      showStationaryConfirmModal(item);
    } finally { newsCheckBusy = false; }
  }

  function showDrivingBlockedModal(kmh) {
    const body = el("div", {}, [
      el("div", { class: "banner banner-error", style: { fontWeight: "800", margin: "0 0 8px", fontSize: "15px" }, text: "🚫 주행 중에는 안전 뉴스 영상을 시청할 수 없습니다. 안전한 곳에 정차한 뒤 시청해 주세요." }),
      el("div", { class: "small", style: { fontWeight: "700", color: "var(--red)" }, text: `현재 감지 속도: ${kmh} km/h (기준 ${DRIVING_SPEED_LIMIT_KMH} km/h 이상)` }),
    ]);
    showModal({ title: "🚫 주행 중 영상 시청 차단", body, actions: [{ label: "확인", kind: "outline" }] });
  }

  function showStationaryConfirmModal(item) {
    let checked = false;
    const playBtn = el("button", { type: "button", class: "btn btn-primary btn-block btn-big", text: "영상 재생", disabled: true });
    const chk = el("input", {
      type: "checkbox",
      on: { change: (e) => { checked = !!e.target.checked; playBtn.disabled = !checked; } },
    });
    const modal = showModal({
      title: "정차 확인",
      body: el("div", {}, [
        el("div", { class: "banner banner-error", style: { fontWeight: "700", margin: "0 0 8px" }, text: "현재 이동 속도를 확인할 수 없습니다. 안전한 곳에 정차 중인가요?" }),
        el("label", { class: "check-row" }, [chk, el("span", { class: "grow", text: "네, 정차 중입니다 (운전 중 아님)" })]),
        el("div", { class: "mt10" }, [playBtn]),
      ]),
      actions: [{ label: "닫기", kind: "outline" }],
    });
    playBtn.addEventListener("click", () => { if (!checked) return; modal.close(); playNewsAndRecord(item); });
  }

  // 실제 재생 모달을 열 때마다 news_views viewCount +1 · videoIds 추가 (재생 열람 횟수 기준)
  function playNewsAndRecord(item) {
    const videoId = resolveNewsVideoId(item);
    openNewsVideo(item, () => { if (state.tab === "news") render(); });
    core.recordNewsView(session, {
      date: todayStr, videoId, title: item.title,
      callsign: (state.vehicle && state.vehicle.callsign) || session.name,
    }).then((r) => {
      if (r.ok && r.view) {
        state.newsView = r.view;
        if (state.tab === "news") render();
      } else if (r && r.message) {
        toast("시청 기록 저장 실패: " + r.message, "error");
      }
    }).catch(() => {});
  }

  function openNewsVideo(item, onClose) {
    const videoId = resolveNewsVideoId(item);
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
    showModal({ title: "공식 뉴스 영상", body, actions: [{ label: "닫기", kind: "outline" }], onClose });
  }

  await load();
}
