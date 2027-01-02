// 차량(호출부) 화면 — v1.2.0: 7개 탭(홈 · 안전체크 · 블랙박스 점검 · 사다리 점검 · 차량용 소화기 점검 · 안전뉴스 · 제출기록) · 알림 회차별 독립 제출 · 안전 뉴스 시청 횟수/주행 중 차단
import {
  WEATHER_OPTIONS, PHOTO_REQUIRED_WEATHERS, CONFIRM_TEXT, DEFAULT_SAFETY_MESSAGES,
  DRIVING_SPEED_LIMIT_KMH, NEWS_VIEW_TARGET,
  INSPECTION_TYPES, INSPECTION_BAD_VALUES, MAX_INSPECTION_PHOTOS,
  APP_VERSION, URGENT_ACK_TEXT,
} from "./config.js";
import {
  el, clear, card, banner, button, Pill, toast, dayLabel, today, plusDays, minusDay, formatClock, formatStamp, formatStampSec,
  isConfirmValid, isConfirmTextValid, photoSrc, compressImage, compressInspectionImage, routeError, showModal,
  managerRoleLabel, josaIga, newsViewSummary, newsViewDistinct,
  inspectionType, inspectionLabel, inspectionIssues, inspectionItemLines, inspectionBadge, inspectionPhotoFileName,
  kstDateStr, kstParts, isExtinguisherOpen, isExtinguisherPopupDay, isMonthlyInspectionPopupDay, pendingMonthlyInspectionTypes,
  BLACKBOX_POPUP_NOTICE,
  nextExtinguisherPeriodLabel, currentQuarter, quarterLabel, quarterOfDateStr,
  monthLabel, formatCallSign,
} from "./util.js";
import * as core from "./core.js";
import { buildWebPushCard, showPushOnboardingPrompt, disableWebPush, enableWebPush, pushSupported, isIOS, isStandalone, getCurrentSubscription } from "./webpush.js";
import { openInspectionPhotoModal, openDeleteInspectionConfirm, buildInspectionReplyBubble } from "./inspection.js";
import { loadWeather, onWeatherChange, weatherCardEl, weatherOneLineEl, openWeatherDetailModal } from "./weather.js";
// v1.2.35: 오늘의 안전문화 컴팩트 카드 (주간/야간 작성 시간 · 이달 정기점검 · 한 줄 슬로건 · 뉴스 확인)
import { buildSafetyCultureCard, safetySloganFor, INSPECTION_RULE_TEXT, SAFETY_AWARENESS_TEXT } from "./safetyculture.js";
import { buildHomeNewsCard, renderNewsBody, openNewsVideoModal, resolveNewsVideoId as resolveNewsVideoIdShared } from "./news.js";
// v1.2.25: ⚠️ 중대재해 알림 탭 (차량·소팀장·본부·마스터 공용 컴포넌트)
import { renderDisasterTab } from "./disaster.js";
// v1.2.30: 하단 고정 내비 5탭 + 상단 세부 탭 — 관리자(nav.js)와 같은 컴포넌트·디자인·동작
import { buildBottomNav, buildSubTabs, attachSubTabSwipe } from "./nav.js";
// v1.2.32: 오늘안전다짐 — 교대(주간/야간) 미작성 시 전체화면 필수 팝업
import { buildPledgeGate } from "./pledgeui.js";
import { pledgeRoundAt, pledgeRoundDocId } from "./pledge.js";
// v1.2.34: 홈 화면 아이콘 미확인 알림 배지
import { setBadgeCounter, clearBadgeCounter, refreshAppBadge, computeVehicleBadgeCount, countBadgeUnsubmittedRounds, countPendingInspectionBadges } from "./badge.js";

// v1.2.30: 대원(차량) 하단 고정 내비 5탭 — 홈 · 안전체크 · 뉴스(안전뉴스·중대재해) · 정기점검(3종) · 제출기록
//  · 세부 탭이 있는 그룹만 상단에 세부 탭(buildSubTabs)을 표시하고, 그룹별 마지막 선택을 기억합니다.
//  · state.tab 값(잎 탭)은 기존 그대로 유지(home·check·inspect_*·news·disaster·history) → 딥링크·기존 로직 호환.
const NAV_GROUPS = [
  { key: "home", label: "홈", subs: [] },
  { key: "check", label: "안전체크", subs: [] },
  { key: "news", label: "뉴스", subs: [{ key: "news", label: "안전뉴스" }, { key: "disaster", label: "중대재해" }] },
  { key: "inspect", label: "정기점검", subs: [{ key: "inspect_ladder", label: "사다리 점검" }, { key: "inspect_blackbox", label: "블랙박스 점검" }, { key: "inspect_extinguisher", label: "차량용 소화기 점검" }] },
  { key: "history", label: "제출기록", subs: [] },
];
const groupOfTab = (tab) => NAV_GROUPS.find((g) => g.key === tab || g.subs.some((s) => s.key === tab)) || NAV_GROUPS[0];

// v1.2.22: 화면으로 돌아왔을 때(visibilitychange) 현재 차량 화면의 권한을 다시 검사
let activePermRecheck = null;
if (typeof document !== "undefined") {
  document.addEventListener("visibilitychange", () => {
    if (document.visibilityState === "visible" && typeof activePermRecheck === "function") { try { activePermRecheck(); } catch {} }
  });
}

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

export async function renderVehicle(root, { session, onLogout, openCheckOnStart = false }) {
  const todayStr = today();
  const branchId = session.branchId, vehicleId = session.vehicleId;

  const state = {
    vehicle: null, templates: [], schedules: [], submissions: [], history: [], news: null, newsView: null,
    inspections: [], expandedInsp: new Set(), branchName: "", loading: true, message: null, info: null, tab: "home",
    // v1.2.30: 하단 내비 그룹별 마지막으로 보던 세부 탭 기억 (예: 뉴스→중대재해, 정기점검→사다리)
    lastTabByGroup: {},
    // v1.2.4: 차량 안전체크 — 최근 24시간 기본(checkDate = null) + 날짜별 넘김(checkDate = "YYYY-MM-DD")
    allSchedules: [], allSubmissions: [], checkDate: null,
    // v1.2.11: 차량 안전체크 회차 카드 아코디언 펼침 상태
    checkExpanded: new Map(),
    // v1.2.22: 홈 상단 권한 유도 배너용 현재 권한 상태(알림 · GPS)
    permNoti: (typeof Notification !== "undefined" && Notification.permission) ? String(Notification.permission) : "default",
    permGps: "prompt",
    // v1.2.32: 오늘안전다짐 팝업 입력값 초안(교대 시간 변경·재렌더 시에도 입력 유지 — 빈 값으로 자동 채우지 않음)
    pledgeDraft: { name: "", text: "" },
  };
  // v1.2.32: 오늘안전다짐 상태 — 현재 교대 회차 문서가 없으면 필수 팝업(권한 게이트 통과 후)
  let pledgeState = { loading: true, done: false, docId: "", round: null, roundKey: "", pledge: null };
  let pledgeCheckSeq = 0;
  let pledgeHistoryPushed = false;
  let dialogOpen = false;
  // v1.2.5: 현재 열려 있는 회차 모달 { modal, scheduleId, close } — 관리자가 해당 알림을 삭제하면 안전하게 닫습니다.
  let activeDialog = null;
  let pushPromptChecked = false;
  // v1.2.34: 미확인 긴급 메시지 목록(배지 계산과 팝업이 같이 사용) — 아래 구독 콜백에서 갱신
  let urgentList = [];
  let newsCheckBusy = false;
  // v1.2.3: 알림 클릭 → '안전체크' 탭 직행 (?go=check · ?push=1 · SW postMessage)
  let pendingOpenCheck = !!openCheckOnStart;
  // v1.2.13: 정기점검 통합 팝업(매월 1~2일 사다리·1·4·7·10월 소화기 + 매월 15일 이후 블랙박스) · '오늘 그만 보기'는 KST 날짜 키로 로컬 저장
  let inspPopupOpen = false;
  const INSP_POPUP_DISMISS_KEY = "honam_insp_popup_dismissed_v1213";
  function isInspPopupDismissedToday(now = new Date()) {
    try { return localStorage.getItem(INSP_POPUP_DISMISS_KEY) === kstDateStr(now); } catch { return false; }
  }
  function setInspPopupDismissed(now = new Date()) {
    try { localStorage.setItem(INSP_POPUP_DISMISS_KEY, kstDateStr(now)); } catch {}
  }
  // v1.2.25: 중대재해 알림 클릭(?go=disaster) → '중대재해' 탭 직행
  let pendingOpenDisaster = false;
  try {
    const p = new URLSearchParams(location.search);
    if (p.get("go") === "check" || p.get("push") === "1") pendingOpenCheck = true;
    if (p.get("go") === "disaster") { pendingOpenDisaster = true; state.tab = "disaster"; }
  } catch { pendingOpenCheck = !!openCheckOnStart; }

  clear(root);
  // v1.2.30: 관리자 화면과 같은 구조 — 상단 세부 탭(tabsEl) + 본문(.page.page-with-bottomnav) + 하단 고정 내비(bottomHost)
  const tabsEl = el("div", { hidden: true });
  const bodyEl = el("div", { class: "page page-with-bottomnav" });
  const bottomHost = el("div", { hidden: true });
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
  root.appendChild(bottomHost);

  if (!branchId || !vehicleId) {
    bodyEl.appendChild(el("div", { class: "card" }, [
      el("p", { text: "차량 정보가 연결되어 있지 않습니다. [차량 가입/입장]에서 다시 가입해 주세요." }),
      button("로그아웃", onLogout, "primary", { class: "btn btn-primary btn-block" }),
    ]));
    return;
  }

  function roleLabel() { return managerRoleLabel(state.branchName); }
  function roleIga() { return josaIga(roleLabel()); }

  /* ---------------- v1.2.34: 홈 화면 아이콘 미확인 알림 배지 (추가 Firestore 읽기 0) ----------------
     차량(BP) 배지 = 미확인 긴급 메시지 수 + 최근 24시간 발송된 미제출 회차 수 + (현재 교대 오늘안전다짐 미제출 +1) */
  function vehicleBadgeCount() {
    if (state.loading) return 0;
    let unsubmittedRounds = 0, missingInspections = 0;
    try {
      // v1.2.36: 주·야간 교대 시간 기준 — 주간(07:00~18:59) 알림은 19:00까지 · 야간(19:00~06:59) 알림은 07:00까지 배지 포함(놓쳐도 기록엔 미제출로 남음)
      const nowMs = Date.now();
      const rounds = roundsLast24h().filter((r) => r.schedule && !r.isSubmitted && (r.isSent || r.schedule.status === "sent" || (r.roundDate === todayStr && r.schedule.status === "scheduled")));
      unsubmittedRounds = countBadgeUnsubmittedRounds(rounds, nowMs, todayStr);
      // v1.2.36: 정기점검 미제출 배지 — 소화기(1·4·7·10월 1~10일) +1 · 블랙박스(15일~말일) +1 (이미 불러온 기록 재사용 · 추가 읽기 0)
      missingInspections = countPendingInspectionBadges(state.inspections || [], nowMs);
    } catch { unsubmittedRounds = 0; missingInspections = 0; }
    const pledgeMissing = !!(pledgeState.round && !pledgeState.done);
    return computeVehicleBadgeCount({ urgentPending: urgentList.length, unsubmittedRounds, pledgeMissing, missingInspections });
  }
  const vehicleBadgeCounter = () => vehicleBadgeCount();
  setBadgeCounter(vehicleBadgeCounter);

  async function load() {
    state.loading = true;
    try {
      const [v, tAll, allScs, allSubs, hist, news, branch, newsView, insps] = await Promise.all([
        core.getVehicle(vehicleId).catch(() => null),
        core.listTemplates().catch(() => []),
        // v1.2.4: 지사 전체 알림 회차 + 내 제출 전체 → 최근 24시간/날짜별(이전날·다음날) 화면에 사용
        core.listSchedules(branchId).catch(() => []),
        core.listVehicleSubmissions(branchId, vehicleId, 200).catch(() => []),
        core.listVehicleSubmissions(branchId, vehicleId, 14).catch(() => []),
        core.getSafetyNews().catch(() => null),
        // v1.0.9: 소속 팀명으로 소팀장 호칭(예: 남원BP소팀장)을 표시하기 위해 자기 지사 문서 1건만 조회
        core.getBranch(branchId).catch(() => null),
        // v1.1.1: 오늘 내 안전 뉴스 시청 기록(재생 열람 횟수)
        core.getNewsView(todayStr, branchId, vehicleId).catch(() => null),
        // v1.2.0: 내 정기점검 기록(블랙박스·사다리·소화기 전체 · 최신순)
        core.listVehicleInspections(branchId, vehicleId, null).catch(() => []),
      ]);
      state.vehicle = v;
      // v1.2.23: 차량 앱 버전 기록 — 로그인/홈 진입 시 appVersion · appVersionUpdatedAt 갱신(구버전이면 업데이트 안내 푸시 대상)
      if (v && v.appVersion !== APP_VERSION) {
        try { await core.reportVehicleAppVersion(vehicleId); state.vehicle = Object.assign({}, v, { appVersion: APP_VERSION, appVersionUpdatedAt: Date.now() }); } catch {}
      }
      // v1.2.31: 브라우저의 실제 웹 푸시 구독 상태를 vehicles/{id}.webPushActive 에 반영(값이 다를 때만 1회 쓰기 · 추가 읽기 0)
      if (v) {
        try {
          const sub = pushSupported() ? await getCurrentSubscription() : null;
          const activeNow = !!sub && (typeof Notification === "undefined" || Notification.permission === "granted");
          if (activeNow !== !!v.webPushActive) {
            await core.syncVehicleWebPushActive(vehicleId, activeNow, !!v.webPushActive);
            state.vehicle = Object.assign({}, state.vehicle || v, { webPushActive: activeNow });
          }
        } catch {}
      }
      state.branchName = (branch && branch.name) || "";
      state.templates = (tAll || []).filter((x) => x.active).sort((a, b) => a.order - b.order);
      state.allSchedules = allScs || []; state.allSubmissions = allSubs || [];
      // v1.2.7: 발송 대상 차량(targetVehicleIds)에 내가 포함된 스케줄만 표시·수신 기록 대상 (대상 미지정 = 전체 호환)
      state.schedules = state.allSchedules.filter((x) => x.date === todayStr && core.scheduleTargetsVehicle(x, vehicleId)).sort((a, b) => String(a.time).localeCompare(String(b.time)));
      state.submissions = state.allSubmissions.filter((x) => x.date === todayStr);
      state.history = hist || [];
      state.news = news;
      state.newsView = newsView;
      state.inspections = insps || [];
      state.message = null;
      const sent = state.schedules.filter((s) => s.isSent).sort((a, b) => (b.sentAt || 0) - (a.sentAt || 0))[0];
      if (sent) {
        await core.recordPushReceipt(session, todayStr, sent.time, "app_open", false).catch(() => {});
      }
    } catch (e) {
      state.message = "불러오기 실패: " + routeError(e);
    }
    // v1.2.32: 오늘안전다짐 — 현재 교대 회차 문서 1건 getDoc(결정적 ID · 1 read)로 미작성 여부 확인 → 필수 팝업
    await checkPledge();
    state.loading = false;
    render();
    reportPermissions(false);
    if (!pledgeGateOpen()) {
      if (pendingOpenCheck) runOpenCheck();
      // v1.2.25: 첫 화면/db 로드가 끝나면 ?go=disaster 딥링크를 소비(주소창 정리 + [중대재해] 탭)
      if (pendingOpenDisaster) runOpenDisaster();
    }
    if (!pushPromptChecked) {
      pushPromptChecked = true;
      // v1.2.22: 권한 게이트가 떠 있으면 별도 알림 유도 팝업을 겹쳐 띄우지 않습니다(게이트에서 바로 알림 허용).
      if (!permGate().open && !pledgeGateOpen()) showPushOnboardingPrompt(session, { onEnabled: () => { render(); reportPermissions(true); } }).catch(() => {});
    }
    if (state.tab === "home" && !permGate().open && !pledgeGateOpen()) maybeShowMonthlyInspectionPopup();
  }

  /* ---------------- v1.2.32: 오늘안전다짐 필수 팝업 (권한 게이트 통과 후 → 미작성 교대 회차일 때만) ---------------- */
  function pledgeGateOpen() {
    return !permGate().open && !state.loading && !!pledgeState.round && !pledgeState.done;
  }
  /** 현재 시각(KST)의 교대 회차로 문서 존재 확인 — 같은 회차면 추가 읽기 없이 상태만 갱신 */
  async function checkPledge(now = new Date()) {
    const round = pledgeRoundAt(now);
    const docId = pledgeRoundDocId(branchId, vehicleId, round);
    if (pledgeState.round && pledgeState.roundKey === round.roundKey && pledgeState.docId === docId) {
      const statusChanged = pledgeState.round.status !== round.status;
      pledgeState.round = round;
      if (statusChanged && !state.loading) render();
      return;
    }
    const seq = ++pledgeCheckSeq;
    let existing = null;
    try { existing = await core.getSafetyPledge(branchId, vehicleId, round.shiftDate, round.shift); } catch { existing = null; }
    if (seq !== pledgeCheckSeq) return;
    pledgeState = { loading: false, done: !!existing, docId, round, roundKey: round.roundKey, pledge: existing };
    if (!state.loading) render();
  }
  function lockPledgeHistory() {
    if (pledgeHistoryPushed) return;
    try { history.pushState({ honamPledgeGate: true }, ""); pledgeHistoryPushed = true; } catch {}
  }
  function releasePledgeHistoryLock() {
    if (!pledgeHistoryPushed) return;
    pledgeHistoryPushed = false;
    try { if (history.state && history.state.honamPledgeGate) history.back(); } catch {}
  }
  const onPledgePopState = () => { if (pledgeGateOpen()) lockPledgeHistory(); };
  if (typeof window !== "undefined") window.addEventListener("popstate", onPledgePopState);
  function renderPledgeGate() {
    lockPledgeHistory();
    const gate = buildPledgeGate({
      round: pledgeState.round,
      draft: state.pledgeDraft,
      onSubmit: async ({ workerName, text }) => {
        const nowRound = pledgeRoundAt(new Date());
        if (!pledgeState.round || nowRound.roundKey !== pledgeState.round.roundKey) {
          await checkPledge(new Date());
          return { ok: false, message: "교대 시간이 바뀌어 새 회차로 다시 불러왔습니다. 다시 작성해 주세요." };
        }
        const r = await core.submitSafetyPledge({
          branchId, vehicleId, callsign: (state.vehicle && state.vehicle.callsign) || session.name || "",
          round: nowRound, workerName, text,
        });
        if (!r.ok) return r;
        pledgeState = Object.assign({}, pledgeState, { done: true, round: nowRound, pledge: r.pledge || null, docId: pledgeRoundDocId(branchId, vehicleId, nowRound), roundKey: nowRound.roundKey });
        releasePledgeHistoryLock();
        state.pledgeDraft = { name: "", text: "" };
        state.tab = "home"; state.message = null; state.info = "오늘안전다짐을 제출했습니다.";
        try { toast("오늘안전다짐을 제출했습니다. 안전한 하루 되세요!", "ok"); } catch {}
        render();
        try { window.scrollTo({ top: 0 }); } catch {}
        return { ok: true };
      },
    });
    bodyEl.appendChild(gate);
  }

  /* ---------------- v1.2.21: 차량 권한 상태(알림·GPS) Firestore 보고 ----------------
     · notificationPermission: Notification.permission ("granted" | "denied" | "default")
     · locationPermission: navigator.permissions geolocation ("granted" | "denied" | "prompt")
     · 관리자 현황 카드에서 '알림 꺼짐 / GPS 꺼짐' 경고 칩과 '권한 상태' 줄로 보입니다. */
  let lastPermSig = "";
  async function reportPermissions(force = false) {
    try {
      const rawN = (typeof Notification !== "undefined" && Notification.permission) ? String(Notification.permission) : "default";
      const np = rawN === "granted" || rawN === "denied" ? rawN : "default";
      let lp = "prompt";
      if (navigator.permissions && typeof navigator.permissions.query === "function") {
        try {
          const st = await navigator.permissions.query({ name: "geolocation" });
          lp = st.state === "granted" ? "granted" : st.state === "denied" ? "denied" : "prompt";
        } catch { lp = "prompt"; }
      }
      const sig = `${np}|${lp}`;
      const changed = np !== state.permNoti || lp !== state.permGps;
      state.permNoti = np; state.permGps = lp;
      if (!force && sig === lastPermSig) { if (changed && !state.loading) render(); return; }
      lastPermSig = sig;
      await core.updateVehiclePermissions(vehicleId, { notificationPermission: np, locationPermission: lp });
      // v1.2.22: 권한이 바뀌면 홈 상단 유도 배너를 바로 갱신
      // v1.2.25: 홈 외 탭(중대재해 딥링크 ?go=disaster 등)에서도 권한이 확인되면 게이트가 바로 열리도록 다시 그립니다
      if (changed && !state.loading) render();
    } catch {}
  }
  try {
    if (navigator.permissions && typeof navigator.permissions.query === "function") {
      navigator.permissions.query({ name: "geolocation" }).then((st) => { st.onchange = () => reportPermissions(true); }).catch(() => {});
    }
  } catch {}
  // v1.2.22: 설정 화면에서 권한을 켜고 돌아오면 자동으로 다시 검사(게이트가 바로 닫히도록)
  activePermRecheck = () => { if (state.loading) return; checkPledge(new Date()).catch(() => {}); reportPermissions(true); };

  /* ---------------- v1.2.22: 홈 상단 권한 유도 배너 (🔔 알림 켜기 · 📍 GPS 켜기) + 어디서 켜는지 단계별 안내 ---------------- */
  const PERM_GUIDE_STEPS = {
    noti: {
      title: "🔔 알림 켜는 방법",
      lines: [
        "📱 안드로이드(크롬)",
        "· 홈 화면의 호남안전ON 아이콘을 길게 누르기 → ⓘ 앱 정보 → 알림 → 알림 허용",
        "· 또는 크롬 ⋮ → 설정 → 사이트 설정 → 알림 → 허용",
        "",
        "🍎 아이폰(Safari)",
        "· 설정 → 알림 → 호남안전ON(또는 Safari) → 알림 허용",
        "· 홈 화면에 추가한 앱이 아니면 Safari 공유(□↑) → [홈 화면에 추가] 후 다시 시도해 주세요.",
      ],
    },
    gps: {
      title: "📍 위치(GPS) 켜는 방법",
      lines: [
        "📱 안드로이드(크롬)",
        "· 크롬 ⋮ → 설정 → 사이트 설정 → 위치 → honam-safety-on.web.app → 허용",
        "· 또는 휴대폰 설정 → 위치 → 위치 사용 켜기",
        "",
        "🍎 아이폰(Safari)",
        "· 설정 → 개인정보 보호 및 보안 → 위치 서비스 → Safari 웹사이트 → 앱을 사용하는 동안",
        "· 또는 설정 → 개인정보 보호 및 보안 → 위치 서비스 → 켜기",
      ],
    },
  };
  function showPermGuideModal(kind) {
    const g = PERM_GUIDE_STEPS[kind];
    if (!g) return;
    const body = el("div", {});
    for (const line of g.lines) {
      body.appendChild(el("div", { class: line ? "pre" : "", style: line.startsWith("📱") || line.startsWith("🍎") ? { fontWeight: "800", color: "var(--navy)", marginTop: line.startsWith("🍎") ? "10px" : "0" } : { lineHeight: "1.55" }, text: line }));
    }
    showModal({ title: g.title, body, actions: [{ label: "확인", kind: "outline" }] });
  }
  async function onBannerNotiClick() {
    await requestNotiPermission();
    // 권한 요청 후에도 계속 꺼져 있으면 어디서 켜는지 단계별 안내 모달
    if (state.permNoti !== "granted" && !(isIOS() && !isStandalone())) showPermGuideModal("noti");
  }
  function onBannerGpsClick() {
    requestGpsPermission().then(() => { if (state.permGps !== "granted") showPermGuideModal("gps"); });
  }
  /** v1.2.22: 알림 권한 요청 — 권한 팝업을 먼저 띄우고, 차단/미지원이면 안내만 갱신 */
  async function requestNotiPermission() {
    if (isIOS() && !isStandalone()) { render(); return; }
    if (typeof Notification === "undefined" || typeof Notification.requestPermission !== "function") { await reportPermissions(true); render(); return; }
    if (state.permNoti === "denied") { render(); return; }
    const r = await enableWebPush(session);
    await reportPermissions(true);
    if (!r.ok && typeof Notification !== "undefined" && Notification.permission === "granted") toast(r.message || "알림 설정에 실패했습니다.", "error");
    if (!state.loading) render();
  }
  /** v1.2.22: 위치(GPS) 권한 요청 — OS 권한 팝업을 먼저 띄우고, 차단/실패면 상태만 갱신 */
  function requestGpsPermission() {
    return new Promise((resolve) => {
      if (!navigator.geolocation || typeof navigator.geolocation.getCurrentPosition !== "function" || state.permGps === "denied") {
        reportPermissions(true).then(() => { if (!state.loading) render(); resolve(); });
        return;
      }
      navigator.geolocation.getCurrentPosition(
        () => { reportPermissions(true).then(() => { loadWeather({ force: true }).catch(() => {}); if (!state.loading) render(); resolve(); }); },
        () => { reportPermissions(true).then(() => { if (!state.loading) render(); resolve(); }); },
        { enableHighAccuracy: false, timeout: 8000, maximumAge: 0 }
      );
    });
  }
  /* ---- v1.2.22: 필수 권한 게이트 — 차량 로그인 후 알림·GPS 둘 다 허용해야 홈 진입 ---- */
  function permGate() {
    const iosTab = isIOS() && !isStandalone();
    const notiSupported = iosTab ? false : (typeof Notification !== "undefined" && typeof Notification.requestPermission === "function");
    const gpsSupported = !!(navigator.geolocation && typeof navigator.geolocation.getCurrentPosition === "function");
    const notiOk = iosTab ? false : (state.permNoti === "granted" || !notiSupported);
    const gpsOk = state.permGps === "granted" || !gpsSupported;
    return {
      iosTab, notiSupported, gpsSupported,
      notiOk, gpsOk,
      notiPass: notiOk || (iosTab && !isStandalone()),
      gpsPass: gpsOk,
      open: !(notiOk || iosTab) || !gpsOk,
      notiDenied: state.permNoti === "denied",
      gpsDenied: state.permGps === "denied",
    };
  }
  function buildInlinePermGuide(kind) {
    const g = PERM_GUIDE_STEPS[kind];
    const box = el("div", { class: "perm-guide-inline" });
    box.appendChild(el("div", { class: "perm-guide-title", text: g.title }));
    for (const line of g.lines) {
      box.appendChild(el("div", {
        class: line ? "pre" : "",
        style: line.startsWith("📱") || line.startsWith("🍎") ? { fontWeight: "800", color: "var(--navy)", marginTop: line.startsWith("🍎") ? "8px" : "2px" } : { lineHeight: "1.5", fontSize: "12.5px" },
        text: line,
      }));
    }
    return box;
  }
  function renderPermGate() {
    const g = permGate();
    const wrap = el("div", { class: "perm-gate" });
    wrap.appendChild(el("div", { class: "card perm-gate-head" }, [
      el("div", { class: "perm-gate-icon", text: "🔐" }),
      el("div", { class: "title", style: { margin: "4px 0 0" }, text: "필수 권한을 허용해 주세요" }),
      el("div", { class: "small muted mt6", text: "안전 알림을 받고 현재 위치 날씨를 보려면 알림과 위치(GPS) 권한을 모두 허용해야 합니다. 허용하면 자동으로 홈 화면으로 넘어갑니다." }),
    ]));
    // 1) 알림 권한 카드
    const notiCard = el("div", { class: "card perm-gate-card" });
    notiCard.appendChild(el("div", { class: "row row-between" }, [
      el("strong", { text: "🔔 알림 권한" }),
      el("span", { class: `pill ${g.notiOk ? "pill-green" : "pill-red"}`, text: g.notiOk ? "허용 완료 ✅" : (g.iosTab ? "홈 화면 추가 필요" : "미허용") }),
    ]));
    if (g.iosTab) {
      notiCard.appendChild(el("div", { class: "small muted mt6", text: "아이폰은 Safari 공유(□↑) → [홈 화면에 추가]로 연 앱에서만 알림을 받을 수 있습니다. 홈 화면에 추가한 뒤 이 화면을 다시 열어 주세요." }));
    } else if (!g.notiSupported) {
      notiCard.appendChild(el("div", { class: "small muted mt6", text: "이 브라우저는 알림 기능을 지원하지 않아 통과됩니다." }));
    } else if (!g.notiOk) {
      notiCard.appendChild(el("div", { class: "small mt6", style: { color: "var(--red)", fontWeight: "700" }, text: g.notiDenied ? "알림이 차단되어 있습니다. 아래 안내대로 브라우저·기기 설정에서 허용해 주세요." : "[알림 허용하기]를 누르고 열리는 팝업에서 [허용]을 눌러 주세요." }));
      notiCard.appendChild(el("button", { type: "button", class: "btn btn-primary btn-block mt10", text: "알림 허용하기", on: { click: () => { requestNotiPermission(); } } }));
      if (g.notiDenied) notiCard.appendChild(buildInlinePermGuide("noti"));
    }
    wrap.appendChild(notiCard);
    // 2) 위치(GPS) 권한 카드
    const gpsCard = el("div", { class: "card perm-gate-card" });
    gpsCard.appendChild(el("div", { class: "row row-between" }, [
      el("strong", { text: "📍 위치(GPS) 권한" }),
      el("span", { class: `pill ${g.gpsOk ? "pill-green" : "pill-red"}`, text: g.gpsOk ? "허용 완료 ✅" : "미허용" }),
    ]));
    if (!g.gpsSupported) {
      gpsCard.appendChild(el("div", { class: "small muted mt6", text: "이 브라우저는 위치(GPS)를 지원하지 않아 통과됩니다." }));
    } else if (!g.gpsOk) {
      gpsCard.appendChild(el("div", { class: "small mt6", style: { color: "var(--red)", fontWeight: "700" }, text: g.gpsDenied ? "위치(GPS)가 차단되어 있습니다. 아래 안내대로 브라우저·기기 설정에서 허용해 주세요." : "[위치 허용하기]을 누르고 열리는 팝업에서 [허용]을 눌러 주세요." }));
      gpsCard.appendChild(el("button", { type: "button", class: "btn btn-primary btn-block mt10", text: "위치 허용하기", on: { click: () => { requestGpsPermission(); } } }));
      if (g.gpsDenied) gpsCard.appendChild(buildInlinePermGuide("gps"));
    }
    wrap.appendChild(gpsCard);
    wrap.appendChild(el("button", { type: "button", class: "btn btn-outline btn-block", text: "다시 확인", on: { click: () => { reportPermissions(true).then(() => render()); } } }));
    bodyEl.appendChild(wrap);
  }
  function buildPermissionBanners() {
    const out = [];
    const notiOff = state.permNoti !== "granted";
    const gpsOff = state.permGps === "prompt" || state.permGps === "denied";
    if (notiOff) {
      out.push(el("div", { class: "perm-banner perm-banner-noti" }, [
        el("div", { class: "perm-banner-text" }, [
          el("strong", { text: "🔔 알림이 꺼져 있어 안전 알림을 받을 수 없습니다." }),
          el("div", { class: "small", text: state.permNoti === "denied" ? "탭하면 브라우저 설정에서 켜는 방법을 안내합니다." : "탭해서 알림을 허용해 주세요." }),
        ]),
        el("button", { type: "button", class: "btn btn-primary btn-sm", text: "🔔 알림 켜기", on: { click: () => onBannerNotiClick() } }),
      ]));
    }
    if (gpsOff) {
      out.push(el("div", { class: "perm-banner perm-banner-gps" }, [
        el("div", { class: "perm-banner-text" }, [
          el("strong", { text: "📍 위치(GPS)가 꺼져 있어 현재 위치 날씨를 볼 수 없습니다." }),
          el("div", { class: "small", text: state.permGps === "denied" ? "탭하면 브라우저 설정에서 켜는 방법을 안내합니다." : "탭해서 위치(GPS)를 허용해 주세요." }),
        ]),
        el("button", { type: "button", class: "btn btn-primary btn-sm", text: "📍 GPS 켜기", on: { click: () => onBannerGpsClick() } }),
      ]));
    }
    return out;
  }

  /* ---------------- v1.2.3: 알림 클릭 → 안전체크 탭 직행 ----------------
     · ?go=check · ?push=1 주소, 또는 서비스워커의 OPEN_SAFETY_CHECK 메시지로 호출
     · 미제출(발송됨·미제출) 회차가 정확히 1건이면 바로 작성 모달, 아니면 안전체크 탭 목록 */
  function runOpenCheck() {
    if (state.loading) { pendingOpenCheck = true; return true; }
    pendingOpenCheck = false;
    try { history.replaceState(null, "", location.pathname); } catch {}
    state.tab = "check"; state.message = null; state.info = null;
    render();
    window.scrollTo({ top: 0 });
    const targets = computeRounds().filter((r) => r.isSent && !r.isSubmitted)
      .sort((a, b) => ((b.schedule && b.schedule.sentAt) || 0) - ((a.schedule && a.schedule.sentAt) || 0));
    if (targets.length === 1) openCheckDialog(targets[0], true);
    return true;
  }

  /** v1.2.25: 알림 클릭 → '중대재해' 탭 직행 (?go=disaster · 서비스워커 OPEN_SAFETY_CHECK 메시지) */
  function runOpenDisaster() {
    if (state.loading) { pendingOpenDisaster = true; return true; }
    pendingOpenDisaster = false;
    try { history.replaceState(null, "", location.pathname); } catch {}
    state.tab = "disaster"; state.message = null; state.info = null;
    render();
    window.scrollTo({ top: 0 });
    return true;
  }

  /** 특정 날짜(YYYY-MM-DD)의 알림 회차 + 내 제출 상태 목록 (v1.2.4: 날짜별 넘김)
   *  v1.2.10: 소팀장이 등록한 스케줄이 없는 날은 임의의 기본 회차를 만들지 않는다 — 발송 알림 없음(빈 상태) */
  function roundsForDate(date) {
    const scs = state.allSchedules.filter((x) => x.date === date);
    const subs = state.allSubmissions.filter((x) => x.date === date);
    let list = core.buildVehicleRounds(branchId, date, vehicleId, scs, subs);
    // v1.2.5: 관리자가 삭제한 알림(스케줄)의 흔적(제출 전용 회차)은 안전체크·홈 회차 목록에서 제외 — 제출기록 탭에는 그대로 남습니다.
    list = list.filter((r) => !!r.schedule);
    return list.map((r) => Object.assign({ roundDate: date }, r));
  }

  function computeRounds() {
    return roundsForDate(todayStr);
  }

  /** 알림 회차 예정 시각(ms, KST) — 날짜 + 시각 */
  function roundScheduledAtMs(date, time) {
    const t = /^([01]\d|2[0-3]):[0-5]\d$/.test(String(time || "")) ? time : "00:00";
    const ms = Date.parse(`${date}T${t}:00+09:00`);
    return Number.isNaN(ms) ? null : ms;
  }

  /**
   * v1.2.4: 최근 24시간 기본 뷰 — 현재 시각 기준 now-24h ~ now+24h 안에 예정된 알림 회차 중
   *  발송됐거나(발송 완료·놓침·제출) 오늘 예정인 회차만 보여 줍니다.
   */
  function roundsLast24h() {
    const nowMs = Date.now();
    const from = nowMs - 24 * 3600 * 1000, to = nowMs + 24 * 3600 * 1000;
    const dates = [minusDay(todayStr), todayStr, plusDays(todayStr, 1)];
    const out = [];
    for (const date of dates) {
      for (const r of roundsForDate(date)) {
        const at = roundScheduledAtMs(date, (r.schedule && r.schedule.time) || r.time || (r.submission && r.submission.scheduledTime) || "");
        if (at == null || at < from || at > to) continue;
        const isSentish = r.isSent || r.isSubmitted || r.isMissed;
        const todayScheduled = date === todayStr && !!(r.schedule && r.schedule.status === "scheduled");
        if (isSentish || todayScheduled) out.push(Object.assign({ scheduledAtMs: at }, r));
      }
    }
    return out.sort((a, b) => (a.scheduledAtMs || 0) - (b.scheduledAtMs || 0));
  }

  /* v1.2.30: 하단 고정 내비 5탭 + 상단 세부 탭 (관리자 nav.js 컴포넌트 그대로 사용)
     · 홈 · 안전체크 · 뉴스(안전뉴스·중대재해) · 정기점검(블랙박스·사다리·차량용 소화기) · 제출기록 — 가로 스크롤 0 */
  function selectTab(k) {
    if (pledgeGateOpen()) return; // v1.2.32: 오늘안전다짐 미작성 중에는 다른 탭으로 빠져나갈 수 없음
    if (state.tab === k) return;
    const prev = state.tab;
    state.tab = k; state.message = null; state.info = null;
    render();
    window.scrollTo({ top: 0 });
    // 홈으로 돌아올 때만 미제출 정기점검 팝업 (기존 동작 그대로)
    if (k === "home" && prev !== "home" && !permGate().open) maybeShowMonthlyInspectionPopup();
  }
  function selectGroup(k) {
    const g = NAV_GROUPS.find((x) => x.key === k) || NAV_GROUPS[0];
    const target = state.lastTabByGroup[k] || (g.subs.length ? g.subs[0].key : g.key);
    selectTab(target);
  }
  function drawNav() {
    const g = groupOfTab(state.tab);
    state.lastTabByGroup[g.key] = state.tab;
    // 상단 세부 탭 — 세부 탭이 있는 그룹(뉴스·정기점검)에서만 표시
    clear(tabsEl);
    if (g.subs.length) {
      tabsEl.hidden = false;
      tabsEl.appendChild(buildSubTabs(g.subs, state.tab, selectTab));
    } else {
      tabsEl.hidden = true;
    }
    // 하단 고정 내비 5탭 — 현재 그룹 활성 표시(블루 + 연파랑 pill)
    clear(bottomHost);
    bottomHost.hidden = false;
    bottomHost.appendChild(buildBottomNav(NAV_GROUPS.map((x) => ({ key: x.key, label: x.label })), g.key, selectGroup));
  }

  function render() {
    renderBody();
    // v1.2.34: 화면 상태가 바뀔 때마다 지금 메모리 기준 미확인 개수로 아이콘 배지 재동기화(추가 Firestore 읽기 0)
    try { refreshAppBadge(); } catch {}
  }

  function renderBody() {
    clear(bodyEl);
    drawNav();
    if (state.loading) { bodyEl.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" }), "불러오는 중…"])); return; }
    if (state.message) bodyEl.appendChild(banner(state.message, "error"));
    if (state.info) bodyEl.appendChild(banner(state.info, "ok"));
    // v1.2.22: 필수 권한 게이트 — 알림·GPS 둘 다 허용하기 전에는 홈(다른 탭 포함)으로 넘어가지 않습니다. (차량 전용 · 관리자 화면 해당 없음)
    if (permGate().open) { tabsEl.hidden = true; bottomHost.hidden = true; renderPermGate(); return; }
    // v1.2.32: 오늘안전다짐 필수 팝업 — 권한 게이트 통과 후, 현재 교대 회차 문서가 없으면 전체화면 닫기 불가 팝업(홈·다른 탭·뒤로가기 차단)
    if (pledgeGateOpen()) { tabsEl.hidden = true; bottomHost.hidden = true; renderPledgeGate(); return; }
    const rs = computeRounds();
    if (state.tab === "check") renderCheckList();
    else if (state.tab.startsWith("inspect_")) renderInspect(state.tab.slice("inspect_".length));
    else if (state.tab === "news") renderNews();
    else if (state.tab === "disaster") renderDisaster();
    else if (state.tab === "history") renderHistory();
    else renderHome(rs);
  }

  /* ---------------- 탭: 홈 (v1.2.35 심플 리디자인) ---------------- */
  //  · 지금 할 일 1장 크게 → 예약 예정 카드(주황 테두리 · 예약 시각 도달 시 자동 활성화) → 오늘 날씨 1줄 → 오늘의 안전문화 → 한 줄 슬로건
  //  · 기존 상세(웹 푸시 · 오늘의 안전 뉴스 · 안전 메시지 · 회차 현황)는 그 아래에 유지
  let upcomingTimer = null;
  function scheduleUpcomingTick(rounds) {
    try { if (upcomingTimer) clearTimeout(upcomingTimer); } catch {}
    upcomingTimer = null;
    const nowMs = Date.now();
    const next = (rounds || [])
      .filter((r) => r.schedule && r.schedule.status === "scheduled" && !r.isSubmitted)
      .map((r) => roundScheduledAtMs(todayStr, r.time))
      .filter((ms) => ms != null && ms > nowMs)
      .sort((a, b) => a - b)[0];
    if (!next) return;
    const delay = Math.min(Math.max(500, next - nowMs + 300), 12 * 3600 * 1000);
    upcomingTimer = setTimeout(() => {
      if (state.tab !== "home") return;
      // 예약 시각 도달 → 잠금 버튼 자동 활성화(관리자가 발송하면 실시간 구독으로도 갱신됨)
      load().catch(() => {});
    }, delay);
  }

  function renderHome(rs) {
    const cur = core.pickCurrentRound(rs);
    const sc = cur && cur.schedule;
    const todayRounds = rs.filter((r) => r.schedule || r.submission);
    // v1.2.10: 소팀장이 등록한 오늘(대상 차량 포함) 스케줄 존재 여부 — 없으면 작성 카드·버튼을 절대 표시하지 않는다
    const hasSchedule = todayRounds.some((r) => !!r.schedule);
    const msgs = (cur && cur.messages) || [...DEFAULT_SAFETY_MESSAGES];
    const rl = roleLabel(), ri = roleIga();

    // v1.2.35: 오늘 회차 구분 — 발송 후 미제출 / 예약 예정(status scheduled · 아직 발송 전)
    const unsubmittedSent = todayRounds.filter((r) => r.schedule && !r.isSubmitted && (r.isSent || r.schedule.status === "sent"));
    const scheduledUpcoming = todayRounds.filter((r) => r.schedule && !r.isSubmitted && !r.isSent && r.schedule.status === "scheduled")
      .sort((a, b) => String(a.time).localeCompare(String(b.time)));
    const pledgeDoneNow = !!(pledgeState.round && pledgeState.done);
    scheduleUpcomingTick(todayRounds);

    // ---- v1.2.22: 홈 상단 권한 유도 배너 — 알림이 꺼졌거나 GPS가 꺼져 있으면 눈에 띄게 안내 ----
    for (const b of buildPermissionBanners()) bodyEl.appendChild(b);

    // ---- ① 지금 할 일 1장 크게 ----
    {
      let title = "오늘 할 일을 확인하세요", sub = "", btnLabel = "", onAct = null, tone = "";
      if (unsubmittedSent.length) {
        const r = unsubmittedSent[0];
        title = "미제출 안전체크 작성";
        sub = `${r.time || ""} ${core.isDaytime(r.time) ? "주간" : "야간"} 안전체크 · 아직 제출하지 않았어요` + (unsubmittedSent.length > 1 ? ` (외 ${unsubmittedSent.length - 1}건)` : "");
        btnLabel = "바로 작성하기 →"; onAct = () => openRoundFromHome(r); tone = "todo";
      } else if (scheduledUpcoming.length) {
        title = "예약 예정 안전체크"; sub = `${scheduledUpcoming[0].time} ${core.isDaytime(scheduledUpcoming[0].time) ? "주간" : "야간"} 안전체크 · 시간이 되면 작성 버튼이 열려요`; btnLabel = ""; tone = "wait";
      } else if (pledgeDoneNow && !hasSchedule) {
        title = "오늘 안전체크 완료"; sub = "오늘 예약된 안전 알림이 없습니다."; btnLabel = ""; tone = "done";
      } else if (pledgeDoneNow) {
        title = "오늘 안전체크 완료"; sub = "오늘 할 일을 모두 마쳤어요. 안전한 하루 되세요!"; btnLabel = ""; tone = "done";
      } else {
        title = "오늘 안전체크"; sub = hasSchedule ? "제출할 안전체크를 확인해 주세요." : "오늘 예약된 알림이 없습니다."; btnLabel = hasSchedule ? "안전체크 열기 →" : ""; onAct = hasSchedule ? goCheck : null; tone = "todo";
      }
      const big = el("section", { class: `card todo-hero todo-${tone}`, "data-todo-hero": "1" });
      big.appendChild(el("div", { class: "todo-kicker", text: "지금 할 일" }));
      big.appendChild(el("div", { class: "todo-title", text: title }));
      if (sub) big.appendChild(el("div", { class: "todo-sub", text: sub }));
      if (btnLabel && onAct) {
        big.appendChild(el("button", { type: "button", class: "btn todo-btn", text: btnLabel, on: { click: onAct } }));
      }
      bodyEl.appendChild(big);
    }

    // ---- ② 예약 예정 카드 (주황 테두리 · 예약 시각 도달 시 자동 활성화) ----
    for (const r of scheduledUpcoming) {
      const t = r.time || "";
      const dayNight = core.isDaytime(t) ? "주간" : "야간";
      const atMs = roundScheduledAtMs(todayStr, t);
      const reached = atMs != null && Date.now() >= atMs;
      const cardEl = el("section", { class: "card reserved-card", "data-reserved-round": t });
      cardEl.appendChild(el("div", { class: "reserved-head" }, [
        el("span", { class: "pill reserved-pill", text: "예약 예정" }),
        el("strong", { class: "reserved-title", text: `${t} ${dayNight} 안전체크` }),
      ]));
      cardEl.appendChild(el("div", { class: "reserved-sub", text: reached ? "예약 시각이 되었어요. 지금 작성할 수 있습니다." : `미리 확인해 두세요. ${t}에 작성 버튼이 열려요.` }));
      cardEl.appendChild(el("button", {
        type: "button", class: "btn reserved-btn", text: reached ? "지금 작성하기 →" : `${t}에 작성 활성화`,
        disabled: !reached,
        on: { click: () => { if (reached) openRoundFromHome(r); } },
      }));
      bodyEl.appendChild(cardEl);
    }

    // ---- ③ 오늘 날씨 1줄 (기존 GPS 날씨 모듈 재사용 · 추가 비용 0원) ----
    bodyEl.appendChild(weatherOneLineEl({ onDetail: openWeatherDetailModal }));

    // ---- ④ 오늘의 안전문화 (주간/야간 작성 시간 · 이달 정기점검 · 슬로건 · 뉴스 확인하기→) ----
    bodyEl.appendChild(buildSafetyCultureCard({
      variant: "vehicle",
      onGoNews: () => { state.tab = "news"; state.message = null; state.info = null; render(); try { window.scrollTo({ top: 0 }); } catch {} },
    }));

    if (!hasSchedule) {
      // ---- v1.2.10: 발송된 안전 알림이 없는 날 — 깔끔한 빈 상태만 안내 ----
      bodyEl.appendChild(card(
        el("div", { class: "row row-between" }, [
          el("span", { class: "small muted", text: "오늘 알림" }),
          el("div", { class: "row row-wrap" }, [Pill.gray("발송 알림 없음"), el("button", { type: "button", class: "btn btn-ghost btn-sm", text: "새로고침", on: { click: () => { try { core.clearQueryCache(); } catch {} load(); } } })]),
        ]),
        el("div", { class: "title", style: { margin: "8px 0 0" }, text: "🔕 오늘 발송된 안전 알림이 없습니다." }),
        el("div", { class: "small muted mt6", text: `${rl}${ri} 오늘 안전 알림을 등록하지 않았습니다. 소팀장이 알림을 등록하면 이 화면과 [안전체크] 탭에 표시됩니다.` }),
      ));
      // ---- 알림 받기 (웹 푸시 · 끄기 불가 배지) ----
      bodyEl.appendChild(buildWebPushCard(session, { branchName: state.branchName }));
      bodyEl.appendChild(buildHomeNewsCard({
        items: (state.news && state.news.items) || [],
        newsView: state.newsView,
        onGoNews: () => { state.tab = "news"; state.message = null; state.info = null; render(); window.scrollTo({ top: 0 }); },
      }));
      return;
    }

    // ---- 오늘(대표) 알림 시각 ----
    let scPill;
    if (!todayRounds.length) scPill = Pill.gray("발송 알림 없음");
    else if (cur.isSubmitted && !(sc && sc.isSent)) scPill = Pill.green("제출 완료");
    else if (sc && sc.isSent) scPill = Pill.green("알림 발송됨" + (sc.sentAt ? " " + formatClock(sc.sentAt) : ""));
    else if (sc && sc.isMissed) scPill = Pill.red("알림 놓침");
    else if (sc) scPill = Pill.blue("알림 예정");
    else scPill = Pill.green("제출 완료");
    bodyEl.appendChild(card(
      el("div", { class: "row row-between" }, [
        el("span", { class: "small muted", text: "오늘 알림 시각" + (todayRounds.length > 1 ? ` · 오늘 ${todayRounds.length}회차` : "") }),
        el("div", { class: "row row-wrap" }, [scPill, el("button", { type: "button", class: "btn btn-ghost btn-sm", text: "새로고침", on: { click: () => { try { core.clearQueryCache(); } catch {} load(); } } })]),
      ]),
      el("div", { class: "big-time", text: (cur && cur.time) || "미설정" }),
      (!sc && !(cur && cur.submission)) ? el("div", { class: "small", style: { color: "var(--red)" }, text: `${rl}${ri} 아직 오늘 알림 시각을 설정하지 않았습니다.` }) : null,
      sc ? el("div", { class: "small muted", text: `제출 전 ${sc.repeatIntervalMinutes}분 간격 · 최대 ${sc.maxRepeatCount}회 재알림 (${sc.repeatCount}/${sc.maxRepeatCount}회 발송)` }) : null,
      sc ? el("div", { class: "small muted mt6", text: "알림이 새로 올 때마다 안전체크를 새로 제출합니다. 이미 제출한 회차는 다시 알림하지 않습니다." }) : null,
    ));

    // ---- 알림 받기 (웹 푸시 · 끄기 불가 배지) ----
    bodyEl.appendChild(buildWebPushCard(session, { branchName: state.branchName }));

    // ---- v1.2.16: 오늘의 안전 뉴스 4건 (공식 방송사 영상) — v1.2.21: 중복이던 5번째 🌤️ 날씨·기상 안전뉴스 줄 제거 ----
    bodyEl.appendChild(buildHomeNewsCard({
      items: (state.news && state.news.items) || [],
      newsView: state.newsView,
      onGoNews: () => { state.tab = "news"; state.message = null; state.info = null; render(); window.scrollTo({ top: 0 }); },
    }));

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
      sum.appendChild(el("div", { class: "small muted", text: "오늘 발송된 안전 알림이 없습니다." }));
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
    // v1.2.10: 소팀장 스케줄이 있는 회차만 작성 모달을 연다
    const unsubmitted = computeRounds().filter((r) => r.schedule && !r.isSubmitted);
    if (unsubmitted.length === 1) openCheckDialog(unsubmitted[0], true);
  }

  function openRoundFromHome(r) {
    if (!r || !r.schedule) return; // v1.2.10: 스케줄 없는 임의 회차는 열지 않음
    state.tab = "check"; state.message = null; state.info = null;
    render();
    openCheckDialog(r, !r.isSubmitted);
  }

  /* ---------------- 탭: 안전체크 (v1.2.4: 최근 24시간 기본 + 이전날/다음날 넘김 · 회차별 카드 목록) ---------------- */
  function renderCheckList() {
    const is24 = state.checkDate == null;
    const viewDate = is24 ? null : state.checkDate;
    const rs = is24 ? roundsLast24h() : roundsForDate(viewDate);

    bodyEl.appendChild(el("div", { class: "row row-between" }, [
      el("div", {}, [
        el("div", { class: "title", style: { margin: 0 }, text: "안전체크" }),
        el("div", { class: "small muted", text: is24
          ? `최근 24시간 · 알림 ${rs.filter((r) => r.schedule || r.submission).length}회차 · 날짜별로 넘겨 볼 수 있습니다`
          : `${dayLabel(viewDate)} (${viewDate}) · 알림 ${rs.length}회차` }),
      ]),
    ]));

    // ---- 날짜 넘김: ◀ 이전날 · 오늘(MM-DD) · 최근 24시간 · 다음날 ▶ ----
    const goPrev = () => { state.checkDate = is24 ? minusDay(todayStr) : minusDay(state.checkDate); state.info = null; render(); window.scrollTo({ top: 0 }); };
    const goNext = () => { state.checkDate = is24 ? plusDays(todayStr, 1) : plusDays(state.checkDate, 1); state.info = null; render(); window.scrollTo({ top: 0 }); };
    const goToday = () => { state.checkDate = null; state.info = null; render(); window.scrollTo({ top: 0 }); };
    const nav = el("div", { class: "row mt6", style: { gap: "6px" } }, [
      button("◀ 이전날", goPrev, "outline", { class: "btn btn-outline btn-sm grow" }),
      button(`오늘(${todayStr.slice(5)}) · 최근 24시간`, goToday, is24 ? "tonal" : "outline", { class: `btn ${is24 ? "btn-tonal" : "btn-outline"} btn-sm grow` }),
      button("다음날 ▶", goNext, "outline", { class: "btn btn-outline btn-sm grow" }),
    ]);
    bodyEl.appendChild(nav);
    if (!is24) {
      bodyEl.appendChild(el("div", { class: "small mt6", style: { color: "var(--royal)", fontWeight: "700" }, text: `${dayLabel(viewDate)} 알림 회차를 보고 있습니다. [오늘 · 최근 24시간]을 누르면 바로 돌아갑니다.` }));
    }

    if (!state.templates.length) {
      bodyEl.appendChild(el("div", { class: "small mt6", style: { color: "var(--red)" }, text: `체크리스트 항목이 아직 없습니다. ${roleLabel()} 또는 본부 관리자에게 문의하세요.` }));
    }
    if (!rs.length) {
      bodyEl.appendChild(el("div", { class: "empty mt6", text: is24
        ? "오늘 발송된 안전 알림이 없습니다. 소팀장이 안전 알림을 등록하면 이 화면에 표시됩니다."
        : `${dayLabel(viewDate)}에는 발송된 안전 알림이 없습니다.` }));
    }
    // v1.2.11: 회차별 알림 카드 아코디언 — 헤더(시각·주야·상태·▼/▲)를 누르면 접힘/펼침.
    //   기본값: 이미 제출한 회차는 접힘, 아직 제출 전(예정·미제출)인 회차는 펼침.
    const roundKey = (r, rDate) => r.key || r.docId || (r.schedule && r.schedule.id) || `${rDate || todayStr}|${r.time || ""}`;
    const isRoundOpen = (r, rDate) => {
      const k = roundKey(r, rDate);
      if (!state.checkExpanded.has(k)) state.checkExpanded.set(k, !r.isSubmitted);
      return state.checkExpanded.get(k);
    };
    if (rs.length) {
      bodyEl.appendChild(el("div", { class: "row row-wrap mt6" }, [
        button("전체 펼치기", () => { rs.forEach((r) => state.checkExpanded.set(roundKey(r, r.roundDate || todayStr), true)); render(); }, "outline", { class: "btn btn-outline btn-sm" }),
        button("전체 접기", () => { rs.forEach((r) => state.checkExpanded.set(roundKey(r, r.roundDate || todayStr), false)); render(); }, "outline", { class: "btn btn-outline btn-sm" }),
      ]));
    }
    for (const r of rs) {
      const sub = r.submission;
      const rDate = r.roundDate || todayStr;
      const open = isRoundOpen(r, rDate);
      const toggle = () => { state.checkExpanded.set(roundKey(r, rDate), !isRoundOpen(r, rDate)); render(); };
      const c = card(el("div", {
        class: "row row-between acc-head", role: "button", tabindex: "0", "aria-expanded": String(open),
        on: {
          click: toggle,
          keydown: (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); toggle(); } },
        },
      }, [
        el("div", { class: "row row-wrap grow" }, [
          timeBadge(r.time),
          el("strong", { style: { fontSize: "16px" }, text: r.time ? `${r.time} 알림` : "안전 알림" }),
          roundStatusPill(r),
        ]),
        el("span", { class: "acc-arrow", text: open ? "▲" : "▼", "aria-hidden": "true" }),
      ]));
      if (open) {
        const body = el("div", { class: "acc-body" });
        if (rDate !== todayStr) {
          body.appendChild(el("div", { class: "small muted mb6", text: `알림 날짜 · ${dayLabel(rDate)} (${rDate})` }));
        }
        const msgs = (r.messages && r.messages.length) ? r.messages : null;
        if (msgs) {
          body.appendChild(el("div", { class: "field-label", text: `안전 문구 ${msgs.length}개` }));
          msgs.forEach((m, i) => body.appendChild(el("div", { class: "small", text: `${i + 1}. ${m}` })));
        } else {
          body.appendChild(el("div", { class: "small", text: r.summary || "안전 문구를 불러오는 중입니다." }));
        }
        if (sub) {
          body.appendChild(el("div", { class: "small muted mt6", text: `BP근무자 ${sub.workerName || "-"} · 제출 ${formatStamp(sub.submittedAt)}` }));
        } else if (r.schedule && !r.schedule.isSent && !r.schedule.isMissed) {
          body.appendChild(el("div", { class: "small muted mt6", text: "알림 예정 · 알림이 오면 이 카드에서 바로 작성합니다." }));
        }
        body.appendChild(el("div", { class: "mt10" }, [
          r.isSubmitted
            ? button("보기 / 수정", () => openCheckDialog(r, false, rDate), "outline", { class: "btn btn-outline btn-block" })
            : button("▶ 안전체크 작성하기", () => openCheckDialog(r, true, rDate), "primary", { class: "btn btn-primary btn-block", disabled: !r.schedule }),
        ]));
        c.appendChild(body);
      }
      bodyEl.appendChild(c);
    }
    bodyEl.appendChild(el("div", { class: "small muted mt6", text: "회차마다 따로 제출합니다. BP근무자 이름은 작성할 때마다 새로 입력합니다." }));
  }

  /* ---------------- v1.2.0: 정기점검 탭 (블랙박스 점검 · 사다리 점검 · 차량용 소화기 점검) ---------------- */
  function currentInspectionPeriod(type) {
    const now = new Date();
    return type === "extinguisher" ? currentQuarter(now) : kstDateStr(now).slice(0, 7);
  }
  function inspectionsOfType(type) {
    return (state.inspections || []).filter((i) => i.type === type).sort((a, b) => (b.createdAtMs || 0) - (a.createdAtMs || 0));
  }
  function periodInspections(type) {
    const period = currentInspectionPeriod(type);
    return inspectionsOfType(type).filter((i) => (type === "extinguisher" ? i.quarter === period : i.month === period));
  }

  // v1.2.12: 정기점검 통합 팝업 · 차량 로그인/홈 진입 시 미제출 항목이 1개 이상일 때만 표시
  //  - 매월 1~2일: 사다리 점검(월 1회)
  //  - 매월 15일~말일: 블랙박스 점검(월 1회 · 해당 월로 업데이트 후 업로드)
  //  - 1·4·7·10월 1~10일: 차량용 소화기 점검(분기 점검 · 내용연한 + 게이지 녹색 확인)
  //  - 작성·업로드는 기존대로 기간 내 언제든 가능(블랙박스·사다리 매월 1~말일 · 소화기 1·4·7·10월 1~말일)
  //  - 이미 제출한 항목은 자동 제외 · 전부 제출했으면 팝업 없음 · [오늘 그만 보기]는 KST 날짜 키로 로컬 저장
  function maybeShowMonthlyInspectionPopup() {
    if (inspPopupOpen || state.loading || dialogOpen) return;
    const now = new Date();
    if (!isMonthlyInspectionPopupDay(now)) return;
    if (isInspPopupDismissedToday(now)) return;
    const due = pendingMonthlyInspectionTypes(state.inspections, now);
    if (!due.length) return;
    inspPopupOpen = true;
    const p = kstParts(now);
    const monthKey = kstDateStr(now).slice(0, 7);
    const modal = showModal({
      title: "📋 이번 달 미제출 정기점검 안내",
      body: el("div", {}, [
        el("div", { style: { fontWeight: "700" }, text: "이번 달 아직 제출되지 않은 정기점검이 있습니다." }),
        el("div", { class: "small muted mt6", text: `${p.y}년 ${p.m}월 · 사다리·블랙박스는 월 1회(사다리 1~2일 · 블랙박스 15일~말일 안내), 차량용 소화기는 분기 점검(1·4·7·10월 1~10일) 미제출 시 안내합니다.` }),
        ...due.map((type) => {
          const schema = inspectionType(type);
          const periodText = type === "extinguisher" ? `${quarterLabel(currentQuarter(now))} 점검` : `${monthLabel(`${monthKey}-01`)} 점검`;
          return el("div", { class: "card", style: { margin: "8px 0 0" } }, [
            el("div", { class: "row row-between" }, [
              el("strong", { text: `${schema.icon} ${schema.menuLabel}` }),
              Pill.red("미제출"),
            ]),
            el("div", { class: "small muted mt6", text: `${periodText} · ${INSPECTION_RULE_TEXT[type] || ""} · ${schema.items.length}개 항목 · 사진 필수(최대 ${MAX_INSPECTION_PHOTOS}장)` }),
            type === "blackbox" ? el("div", { class: "small", style: { marginTop: "6px", fontWeight: "700", color: "var(--royal)" }, text: BLACKBOX_POPUP_NOTICE }) : null,
            el("div", { class: "mt6" }, [button(`${schema.label} 점검하기`, () => {
              modal.close();
              state.tab = `inspect_${type}`; state.message = null; state.info = null;
              openInspectionForm(type);
              render(); window.scrollTo({ top: 0 });
            }, "primary", { class: "btn btn-primary btn-block" })]),
          ]);
        }),
      ]),
      actions: [
        { label: "오늘 그만 보기", kind: "outline", onClick: () => { setInspPopupDismissed(now); } },
        { label: "닫기", kind: "outline" },
      ],
      onClose: () => { inspPopupOpen = false; },
    });
  }

  function inspectionCardForVehicle(insp) {
    const schema = inspectionType(insp.type);
    const issues = inspectionIssues(insp);
    const key = insp.id;
    const expanded = !!(state.expandedInsp && state.expandedInsp.has(key));
    const photos = insp.photos || [];
    const summaryBits = [];
    if (insp.type === "blackbox") summaryBits.push(`버전 일자 ${insp.versionDate || "-"}`, `종류 ${insp.blackboxType || "-"}`);
    if (insp.type === "extinguisher" && insp.items && insp.items.spares) summaryBits.push(`예비 소화기 ${insp.items.spares}대`);
    summaryBits.push(`사진 ${photos.length}장`);

    const c = card();
    const head = el("div", {
      class: "row row-between", role: "button", tabindex: "0", style: { cursor: "pointer" },
      "aria-expanded": expanded ? "true" : "false",
      on: {
        click: () => {
          if (!state.expandedInsp) state.expandedInsp = new Set();
          if (state.expandedInsp.has(key)) state.expandedInsp.delete(key); else state.expandedInsp.add(key);
          render();
        },
        keydown: (e) => {
          if (e.key === "Enter" || e.key === " ") {
            e.preventDefault();
            if (!state.expandedInsp) state.expandedInsp = new Set();
            if (state.expandedInsp.has(key)) state.expandedInsp.delete(key); else state.expandedInsp.add(key);
            render();
          }
        },
      },
    }, [
      el("div", { class: "grow" }, [
        el("strong", { text: insp.date }),
        el("div", { class: "small muted", text: `제출 ${formatStamp(insp.createdAtMs)} · ${summaryBits.join(" · ")}` }),
      ]),
      el("div", { class: "row" }, [
        el("button", {
          type: "button", class: "btn btn-outline btn-sm insp-del-btn", text: "삭제",
          style: { color: "var(--red)", borderColor: "var(--red)", fontWeight: "800", padding: "5px 9px" },
          "aria-label": `${insp.date} ${schema.menuLabel} 기록 삭제`,
          on: { click: (e) => { e.stopPropagation(); openDeleteInspectionConfirm(insp, { mode: "vehicle", session }); } },
        }),
        inspectionBadge(insp), el("span", { class: "small", style: { fontWeight: "800", color: "var(--royal)" }, text: expanded ? "▲" : "▼" }),
      ]),
    ]);
    c.appendChild(head);
    // 접힘 상태: 불량 항목만 한 줄 요약해 바로 보이게 (양호면 "모든 항목 양호") + v1.2.36 관리자 답변 말풍선(있을 때만)
    if (!expanded) {
      c.appendChild(el("div", { class: "small mt6", style: { color: issues.length ? "var(--red)" : "var(--green)", fontWeight: "700" }, text: issues.length
        ? `불량 ${issues.length}건 · ${issues.map((x) => `${x.label} → ${x.value}`).join(" / ")}`
        : `${schema.items.length}개 항목 모두 양호 · 눌러서 전체 항목·사진·수정 보기` }));
      const rbCollapsed = buildInspectionReplyBubble(insp);
      if (rbCollapsed) c.appendChild(rbCollapsed);
      return c;
    }
    // 펼침 상태: 전체 항목별 결과 + 기타 메모 + 사진 썸네일 + [내용 수정]
    const box = el("div", { class: "msg-box mt6" });
    inspectionItemLines(insp).forEach((l) => box.appendChild(el("div", { class: "item-line" }, [
      el("span", { class: "k2", text: l.label }),
      el("span", { class: `v2${INSPECTION_BAD_VALUES.includes(l.value) ? " bad" : ""}`, text: l.value || "-" }),
    ])));
    c.appendChild(box);
    if (insp.notes) c.appendChild(el("div", { class: "small mt6", text: "기타: " + insp.notes }));
    const rbExpanded = buildInspectionReplyBubble(insp);
    if (rbExpanded) c.appendChild(rbExpanded);
    if (photos.length) {
      c.appendChild(el("div", { class: "row row-wrap mt6" }, photos.map((b64, idx) => el("img", {
        class: "photo-thumb-lg", src: photoSrc(b64), alt: `점검 사진 ${idx + 1}`,
        on: { click: () => openInspectionPhotoModal(insp, idx) },
      }))));
      c.appendChild(el("div", { class: "small muted mt6", text: `사진 ${photos.length}장 · 사진을 누르면 확대·다운로드(저장)·공유` }));
    }
    c.appendChild(el("div", { class: "row mt10" }, [
      button("내용 수정", () => openInspectionForm(insp.type, insp), "primary", { class: "btn btn-primary grow" }),
      button("삭제", () => openDeleteInspectionConfirm(insp, { mode: "vehicle", session }), "danger", { class: "btn btn-danger" }),
    ]));
    return c;
  }

  function renderInspect(type) {
    const schema = inspectionType(type);
    const isExt = type === "extinguisher";
    const now = new Date();
    const open = isExt ? isExtinguisherOpen(now) : true;
    const period = currentInspectionPeriod(type);
    const allType = inspectionsOfType(type);
    const thisPeriod = periodInspections(type);
    const hasPreviousIssue = allType.some((i) => inspectionIssues(i).length > 0);
    const canCreate = !isExt || open || hasPreviousIssue;
    const periodText = isExt ? quarterLabel(period) : monthLabel(`${period}-01`);

    bodyEl.appendChild(el("div", { class: "title", text: `${schema.icon} ${schema.menuLabel}` }));
    bodyEl.appendChild(el("div", { class: "small muted mb6", text: isExt
      ? `분기 점검 (1·4·7·10월) · ${INSPECTION_RULE_TEXT.extinguisher} · 미제출 알림 팝업 1~10일 · 차량용 소화기 점검표`
      : type === "blackbox"
        ? `월 1회 정기점검 · ${INSPECTION_RULE_TEXT.blackbox} · 15일 이후 미제출 알림 팝업 · ${schema.menuLabel} 점검표 (${schema.items.length}개 항목)`
        : `월 1회 정기점검 · ${INSPECTION_RULE_TEXT.ladder} · 1~2일 미제출 알림 팝업 · ${schema.menuLabel} 점검표 (${schema.items.length}개 항목)` }));

    if (isExt) {
      const p = kstParts(now);
      if (open) bodyEl.appendChild(banner(`🧯 분기 소화기 점검 기간입니다! (1·4·7·10월 해당 월 내내 작성) — ${quarterLabel(period)} 점검을 ${p.m}월 안에 작성해 주세요.`, "ok"));
      else bodyEl.appendChild(banner(`지금은 소화기 점검 기간이 아닙니다. 다음 분기 점검 기간: ${nextExtinguisherPeriodLabel(now)} — 1·4·7·10월 해당 월 내내 작성할 수 있습니다.`, "info"));
    }

    const statusCard = card(
      el("div", { class: "row row-between" }, [
        el("div", {}, [
          el("div", { class: "small muted", text: isExt ? "이번 분기 점검" : "이번 달 점검" }),
          el("strong", { style: { fontSize: "17px" }, text: periodText }),
        ]),
        thisPeriod.length
          ? (thisPeriod.some((i) => inspectionIssues(i).length) ? Pill.red("불량 있음") : Pill.green("점검 완료"))
          : Pill.gray("미제출"),
      ]),
    );
    if (thisPeriod.length) {
      statusCard.appendChild(el("div", { class: "small muted mt6", text: `이번 기간 제출 ${thisPeriod.length}건 · 최근 ${formatStamp(thisPeriod[0].createdAtMs)}` }));
    }
    statusCard.appendChild(el("div", { class: "mt10" }, [button("＋ 새 점검 생성", () => openInspectionForm(type), "primary", { class: "btn btn-primary btn-block btn-big", disabled: !canCreate })]));
    if (!canCreate) {
      statusCard.appendChild(el("div", { class: "small mt6", style: { color: "var(--amber)", fontWeight: "700" }, text: "소화기 점검은 1·4·7·10월 해당 월에만 작성할 수 있습니다. 이전 점검에 불량이 있으면 재점검(새 점검 생성)이 가능합니다." }));
    } else if (isExt && !open) {
      statusCard.appendChild(el("div", { class: "small mt6", style: { color: "var(--amber)", fontWeight: "700" }, text: "이전 점검에 불량이 있어 재점검(새 점검 생성)을 만들 수 있습니다." }));
    } else if (isExt) {
      statusCard.appendChild(el("div", { class: "small muted mt6", text: "1·4·7·10월 해당 월 내내 점검·재점검을 만들 수 있습니다. 사진은 필수(최소 1장 · 최대 2장)입니다." }));
    } else {
      statusCard.appendChild(el("div", { class: "small muted mt6", text: "매월 1회 기본 점검 · 이상이 있으면 [＋ 새 점검 생성]으로 언제든 다시 점검할 수 있습니다. 사진은 필수(최소 1장 · 최대 2장)입니다." }));
    }
    bodyEl.appendChild(statusCard);

    bodyEl.appendChild(el("div", { class: "section-title", text: isExt ? "이번 분기 / 최근 점검 내역" : "이번 달 / 최근 점검 내역" }));
    if (!allType.length) bodyEl.appendChild(el("div", { class: "empty", text: `아직 ${schema.menuLabel} 기록이 없습니다. [＋ 새 점검 생성]을 눌러 작성해 주세요.` }));
    for (const insp of allType.slice(0, 12)) bodyEl.appendChild(inspectionCardForVehicle(insp));
  }

  /* ---------------- v1.2.0: 정기점검 작성 모달 ---------------- */
  function openInspectionForm(type, existing = null) {
    if (dialogOpen) return;
    const schema = inspectionType(type);
    const isExt = type === "extinguisher";
    const isEdit = !!existing;
    const now = new Date();
    if (isExt && !isEdit && !isExtinguisherOpen(now) && !inspectionsOfType(type).some((i) => inspectionIssues(i).length > 0)) {
      toast("소화기 점검은 1·4·7·10월 해당 월 내내 작성할 수 있습니다. 지금은 작성 기간이 아닙니다.", "error");
      return;
    }
    dialogOpen = true;
    const form = {
      items: {}, photos: isEdit ? [...(existing.photos || [])] : [], notes: isEdit ? (existing.notes || "") : "",
      submitting: false, error: null,
    };
    for (const it of schema.items) {
      form.items[it.key] = isEdit ? String((existing.items || {})[it.key] == null ? "" : existing.items[it.key]) : (it.kind === "text" ? (it.defaultValue || "") : "");
    }
    const body = el("div", {});
    let modal = null;
    let pickTarget = 0;
    const callsignText = (() => {
      const v = state.vehicle;
      const cs = formatCallSign((v && v.callsign) || session.name || "");
      return v && v.area ? `${cs} [${v.area}]` : cs;
    })();

    modal = showModal({
      title: `${schema.icon} ${schema.menuLabel} ${isEdit ? "수정" : "작성"}`,
      body,
      actions: [],
      dismissable: false,
      onClose: () => { dialogOpen = false; },
    });

    const draw = () => {
      clear(body);
      // ---- 호출부 자동 입력(읽기 전용) ----
      body.appendChild(card(
        el("div", { class: "field-label", text: "호출부 (로그인한 호출부 자동 입력)" }),
        el("input", { type: "text", class: "input", value: callsignText, readOnly: true, style: { background: "var(--surface2)", fontWeight: "800" } }),
        el("div", { class: "small muted mt6", text: `${isExt ? quarterLabel(currentInspectionPeriod(type)) : monthLabel(`${currentInspectionPeriod(type)}-01`)} · ${schema.menuLabel} (${schema.items.length}개 항목)` }),
      ));
      if (form.error) body.appendChild(banner(form.error, "error"));

      // ---- 항목 ----
      const itemCard = card(el("div", { class: "title", text: `점검 항목 (${schema.items.length}개)` }));
      schema.items.forEach((it, idx) => {
        const wrap = el("div", { class: "mt10" });
        wrap.appendChild(el("div", { style: { fontWeight: "700", fontSize: "14px" }, text: `${idx + 1}. ${it.label}` }));
        const val = form.items[it.key] || "";
        if (it.kind === "text") {
          wrap.appendChild(el("div", { class: "mt6" }, [el("input", {
            type: "text", class: "input", placeholder: it.placeholder || "직접 입력", value: val, maxlength: "120",
            on: { input: (e) => { form.items[it.key] = e.target.value; form.error = null; refreshHint(); } },
          })]));
        } else {
          wrap.appendChild(el("div", { class: "row mt6" }, it.options.map((opt) => {
            const bad = INSPECTION_BAD_VALUES.includes(opt);
            const selected = val === opt;
            const b = el("button", {
              type: "button", text: opt,
              class: `btn grow ${selected ? "btn-primary" : "btn-outline"}`,
              style: selected && bad ? { background: "var(--red)", color: "#fff" } : null,
              on: { click: () => { form.items[it.key] = selected ? "" : opt; form.error = null; draw(); } },
            });
            return b;
          })));
        }
        itemCard.appendChild(wrap);
      });
      body.appendChild(itemCard);

      // ---- 사진 (필수 · 최소 1장 · 최대 2장) ----
      const photoCard = card(el("div", { class: "title", text: `사진 첨부 (필수 · 최소 1장 · 최대 ${MAX_INSPECTION_PHOTOS}장)` }));
      photoCard.appendChild(el("div", { class: "small muted", text: "점검 대상(블랙박스·사다리·소화기)이 잘 보이게 촬영해 주세요. 긴 변 800px·장당 280KB 이하 JPEG로 자동 압축됩니다." }));
      if (form.photos.length) {
        photoCard.appendChild(el("div", { class: "row row-wrap mt6" }, form.photos.map((b64, i) => el("div", { class: "col" }, [
          el("img", { class: "photo-thumb-lg", src: photoSrc(b64), alt: `첨부 사진 ${i + 1}`, on: { click: () => openInspectionPhotoModal({ photos: form.photos, callsign: callsignText, area: "", date: kstDateStr(new Date()), type }, i) } }),
          button("사진 삭제", () => { form.photos.splice(i, 1); form.error = null; draw(); }, "ghost", { class: "btn btn-ghost btn-sm", style: { color: "var(--red)" } }),
        ]))));
      }
      photoCard.appendChild(el("div", { class: "small mt6", style: { fontWeight: "700", color: form.photos.length ? "var(--green)" : "var(--red)" }, text: `첨부 사진 ${form.photos.length}/${MAX_INSPECTION_PHOTOS}장` + (form.photos.length ? "" : " · 사진은 필수입니다") }));
      if (form.photos.length < MAX_INSPECTION_PHOTOS) {
        const onPicked = async (e) => {
          const file = e.target.files && e.target.files[0];
          e.target.value = "";
          if (!file) return;
          if (form.photos.length >= MAX_INSPECTION_PHOTOS) { form.error = `사진은 최대 ${MAX_INSPECTION_PHOTOS}장까지 첨부할 수 있습니다.`; draw(); return; }
          try {
            const b64 = await compressInspectionImage(file);
            if (!b64) throw new Error("empty");
            form.photos.push(b64); form.error = null; draw();
          } catch (err) { form.error = "사진을 처리하지 못했습니다. 다른 사진을 선택해 주세요."; draw(); }
        };
        const cameraInput = el("input", { type: "file", accept: "image/*", capture: "environment", style: { display: "none" }, on: { change: onPicked } });
        const galleryInput = el("input", { type: "file", accept: "image/*", style: { display: "none" }, on: { change: onPicked } });
        photoCard.appendChild(cameraInput); photoCard.appendChild(galleryInput);
        photoCard.appendChild(el("div", { class: "row mt6" }, [
          button("카메라 촬영", () => cameraInput.click(), "outline", { class: "btn btn-outline grow" }),
          button("갤러리 선택", () => galleryInput.click(), "outline", { class: "btn btn-outline grow" }),
        ]));
      } else {
        photoCard.appendChild(el("div", { class: "small muted mt6", text: "사진 2장 첨부됨 (최대). 바꾸려면 사진을 삭제 후 다시 첨부하세요." }));
      }
      body.appendChild(photoCard);

      // ---- 기타 공란 ----
      const notesInput = el("textarea", { class: "input textarea", placeholder: "기타 의견·특이사항을 자유롭게 작성해 주세요 (선택)", on: { input: (e) => { form.notes = e.target.value; } } });
      notesInput.value = form.notes;
      body.appendChild(card(el("div", { class: "title", text: "기타 (자유 작성 · 선택)" }), notesInput));

      // ---- 제출 ----
      const submitBtn = el("button", { type: "button", class: "btn btn-primary btn-big btn-block", text: form.submitting ? "저장 중…" : (isEdit ? "수정 저장" : "제출하기"), disabled: form.submitting, on: { click: onSubmit } });
      hintEl = el("div", { class: "small mt6", style: { color: "var(--red)" } });
      body.appendChild(el("div", { class: "mt10" }, [submitBtn, hintEl]));
      body.appendChild(el("div", { class: "mt6" }, [button("닫기", () => modal.close(), "ghost", { class: "btn btn-ghost btn-block" })]));
      refreshHint();
    };

    let hintEl = null;
    function refreshHint() {
      if (!hintEl) return;
      const missing = schema.items.filter((it) => !String(form.items[it.key] || "").trim()).length;
      const parts = [];
      if (missing) parts.push(`미입력 항목 ${missing}개`);
      if (!form.photos.length) parts.push("사진 0장 (최소 1장 필수)");
      hintEl.textContent = parts.length ? "제출하려면: " + parts.join(" · ") : "";
      hintEl.style.color = parts.length ? "var(--red)" : "var(--muted)";
    }

    async function onSubmit() {
      if (form.submitting) return;
      const missingItem = schema.items.find((it) => !String(form.items[it.key] || "").trim());
      if (missingItem) { form.error = `'${missingItem.label}' 항목에 답해 주세요.`; draw(); return; }
      if (!form.photos.length) { form.error = "사진을 최소 1장 이상 첨부해 주세요"; draw(); return; }
      if (form.photos.length > MAX_INSPECTION_PHOTOS) { form.error = `사진은 최대 ${MAX_INSPECTION_PHOTOS}장까지 첨부할 수 있습니다.`; draw(); return; }
      form.submitting = true; form.error = null; draw();
      const dateStr = kstDateStr(new Date());
      const res = isEdit
        ? await core.updateInspection(session, existing, { items: form.items, notes: form.notes, photos: form.photos })
        : await core.submitInspection(session, {
          type, date: dateStr, callsign: (state.vehicle && state.vehicle.callsign) || session.name,
          area: (state.vehicle && state.vehicle.area) || "", branchName: state.branchName,
          items: form.items, notes: form.notes, photos: form.photos,
        });
      form.submitting = false;
      if (res.ok && res.inspection) {
        dialogOpen = false;
        modal.close();
        if (isEdit) {
          state.inspections = (state.inspections || []).map((i) => (i.id === res.inspection.id ? res.inspection : i));
          state.info = `${schema.menuLabel}을(를) 수정했습니다.`;
          render();
          toast(`${schema.menuLabel}을(를) 수정했습니다.`, "ok");
        } else {
          state.inspections = [res.inspection, ...(state.inspections || [])];
          state.info = `${schema.menuLabel}을(를) 제출했습니다.`;
          render();
          toast(`${schema.menuLabel}을(를) 제출했습니다.`, "ok");
        }
      } else {
        form.error = (res && res.message) || "제출하지 못했습니다.";
        draw();
      }
    }

    draw();
  }

  /* ---------------- 탭: 안전뉴스 (v1.2.21: 공식 방송사 영상 4건만 1/4~4/4 · 맨 위 GPS 날씨 카드는 유지) ---------------- */
  function renderNews() {
    const news = state.news;
    const items = (news && news.items) || [];
    // v1.2.12: 안전뉴스 탭 상단에도 GPS 날씨 카드 (관리자 안전뉴스 탭과 같은 구성)
    bodyEl.appendChild(weatherCardEl({ onDetail: openWeatherDetailModal }));
    renderNewsBody(bodyEl, {
      items,
      date: (news && news.date) || "",
      newsView: state.newsView,
      vehicleMode: true,
      onPlayVideo: requestNewsPlay,
    });
  }

  /* ---------------- 탭: ⚠️ 중대재해 (v1.2.25 · 차량·관리자 공용 컴포넌트) ---------------- */
  function renderDisaster() {
    const host = el("div", {});
    bodyEl.appendChild(host);
    renderDisasterTab(host, { isAlive: () => state.tab === "disaster" });
  }

  /* ---------------- 탭: 제출기록 (v1.2.0: 일일 안전체크 + 정기점검 3종 카드 → 상세 팝업 · 내용 수정) ---------------- */
  function makeClickableCard(node, onClick) {
    node.classList.add("card-clickable");
    node.setAttribute("role", "button");
    node.tabIndex = 0;
    node.addEventListener("click", onClick);
    node.addEventListener("keydown", (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); onClick(); } });
    return node;
  }

  function openPhotoZoom(b64, title = "첨부 사진") {
    if (!b64) return;
    showModal({ title, body: el("img", { class: "photo-zoom", src: photoSrc(b64), alt: title }), actions: [{ label: "닫기", kind: "outline" }] });
  }

  function openCheckHistoryDetail(h) {
    const body = el("div", {});
    body.appendChild(el("div", { class: "small muted", text: `${dayLabel(h.date)}${h.scheduledTime ? " · 알림 " + h.scheduledTime : ""} · 제출 ${formatStamp(h.submittedAt)}` }));
    body.appendChild(el("div", { class: "title mt6", style: { fontSize: "15px" }, text: `BP근무자 ${h.workerName || "-"}` }));
    body.appendChild(el("div", { class: "field-label mt10", text: `확인한 안전 문구 (${h.checkedMessageIndices.length}/${h.safetyMessages.length})` }));
    h.safetyMessages.forEach((m, i) => {
      const ok = h.checkedMessageIndices.includes(i);
      body.appendChild(el("div", { class: "small", style: { color: ok ? "var(--green)" : "var(--muted)" }, text: `${ok ? "✓" : "-"} ${m}` }));
    });
    if (h.checkedItems && h.checkedItems.length) {
      body.appendChild(el("div", { class: "field-label mt10", text: "오늘의 안전 체크리스트" }));
      h.checkedItems.forEach((t) => body.appendChild(el("div", { class: "small", style: { color: "var(--green)" }, text: "✓ " + t })));
    }
    body.appendChild(el("div", { class: "small mt6", text: `✓ '${CONFIRM_TEXT}' 입력 완료 (${h.confirmText})` }));
    if (h.weather) body.appendChild(el("div", { class: "row row-wrap mt6" }, [el("span", { class: "small muted", text: "날씨·환경" }), Pill.blue(h.weather)]));
    if (h.memo) body.appendChild(el("div", { class: "small mt6", text: "특이사항: " + h.memo }));
    if (h.hasPhoto) {
      body.appendChild(el("div", { class: "field-label mt6", text: "현장 사진 (눌러서 확대)" }));
      body.appendChild(el("img", { class: "photo-thumb-lg", src: photoSrc(h.photoBase64), alt: "현장 사진", on: { click: () => openPhotoZoom(h.photoBase64, "현장 사진") } }));
    }
    const modal = showModal({ title: "안전체크 제출 상세", body, actions: [{ label: "닫기", kind: "outline" }] });
    body.appendChild(el("div", { class: "mt10" }, [button("내용 수정", () => {
      modal.close();
      // 기존 안전체크 수정 모달 그대로 열기 (BP근무자는 빈칸에서 다시 입력 · 과거 날짜 문서는 원래 날짜로 갱신)
      openCheckDialog({ key: h.id, submission: h, messages: h.safetyMessages, time: h.scheduledTime || "", schedule: null }, true, h.date);
    }, "primary", { class: "btn btn-primary btn-block btn-big" })]));
  }

  function openInspectionDetailModal(insp) {
    const schema = inspectionType(insp.type);
    const body = el("div", {});
    body.appendChild(el("div", { class: "small muted", text: `${insp.date} · 제출 ${formatStamp(insp.createdAtMs)} · ${schema.menuLabel}` }));
    body.appendChild(el("div", { class: "row row-wrap mt6" }, [inspectionBadge(insp)]));
    if (insp.type === "blackbox") {
      body.appendChild(el("div", { class: "row row-wrap mt6" }, [
        Pill.blue(`블랙박스 종류 ${insp.blackboxType || "-"}`), Pill.gray(`버전 일자 ${insp.versionDate || "-"}`),
      ]));
    }
    body.appendChild(el("div", { class: "field-label mt10", text: `점검 항목 결과 (${schema.items.length}개)` }));
    const box = el("div", { class: "msg-box mt6" });
    inspectionItemLines(insp).forEach((l) => box.appendChild(el("div", { class: "item-line" }, [
      el("span", { class: "k2", text: l.label }),
      el("span", { class: `v2${INSPECTION_BAD_VALUES.includes(l.value) ? " bad" : ""}`, text: l.value || "-" }),
    ])));
    body.appendChild(box);
    if (insp.notes) body.appendChild(el("div", { class: "small mt6", text: "기타: " + insp.notes }));
    const photos = insp.photos || [];
    if (photos.length) {
      body.appendChild(el("div", { class: "field-label mt6", text: `첨부 사진 ${photos.length}장 (눌러서 확대·다운로드·공유)` }));
      body.appendChild(el("div", { class: "row row-wrap mt6" }, photos.map((b64, idx) => el("img", {
        class: "photo-thumb-lg", src: photoSrc(b64), alt: `점검 사진 ${idx + 1}`, on: { click: () => openInspectionPhotoModal(insp, idx) },
      }))));
    }
    const modal = showModal({ title: `${schema.icon} ${schema.menuLabel} 상세`, body, actions: [{ label: "닫기", kind: "outline" }] });
    // v1.2.26: 상세 모달에서도 [내용 수정] · 빨간 [삭제] (오등록 기록 삭제 → 관리자 현황·집계에도 함께 반영)
    body.appendChild(el("div", { class: "row mt10" }, [
      button("내용 수정", () => {
        modal.close();
        openInspectionForm(insp.type, insp);
      }, "primary", { class: "btn btn-primary btn-big grow" }),
      button("삭제", () => openDeleteInspectionConfirm(insp, { mode: "vehicle", session, onDeleted: () => { try { modal.close(); } catch {} } }), "danger", { class: "btn btn-danger btn-big" }),
    ]));
  }

  function renderHistory() {
    bodyEl.appendChild(el("div", { class: "section-title", style: { marginTop: 0 }, text: "내 최근 제출 기록" }));
    bodyEl.appendChild(el("div", { class: "small muted mb6", text: "카드를 누르면 상세 보기 · [내용 수정]으로 다시 고칠 수 있습니다. (일일 안전체크 + 블랙박스·사다리·소화기 점검)" }));
    const entries = [];
    for (const h of state.history || []) entries.push({ kind: "check", at: h.submittedAt || 0, h });
    for (const insp of state.inspections || []) entries.push({ kind: "inspect", at: insp.createdAtMs || 0, insp });
    entries.sort((a, b) => (b.at || 0) - (a.at || 0));
    if (!entries.length) bodyEl.appendChild(el("div", { class: "empty", text: "아직 제출 기록이 없습니다." }));
    for (const e of entries.slice(0, 30)) {
      if (e.kind === "check") {
        const h = e.h;
        const c = card(
          el("div", { class: "row row-between" }, [
            el("div", {}, [
              el("strong", { text: dayLabel(h.date) }),
              h.scheduledTime ? el("div", { class: "small muted", text: `알림 시각 ${h.scheduledTime}` }) : null,
            ]),
            Pill.green(`제출 완료 ${formatClock(h.submittedAt)}`),
          ]),
          el("div", { class: "small muted mt6", text: `일일 안전체크 · BP근무자 ${h.workerName || "-"} · 문구 체크 ${h.checkedMessageIndices.length}/${h.safetyMessages.length}${h.weather ? " · 날씨 " + h.weather : ""}${h.hasPhoto ? " · 사진 있음" : ""}` }),
          h.memo ? el("div", { class: "small", text: "메모: " + h.memo }) : null,
          el("div", { class: "small mt6", style: { color: "var(--royal)", fontWeight: "700" }, text: "눌러서 상세 보기 · 내용 수정 ▸" }),
        );
        bodyEl.appendChild(makeClickableCard(c, () => openCheckHistoryDetail(h)));
      } else {
        const insp = e.insp;
        const issues = inspectionIssues(insp);
        const c = card(
          el("div", { class: "row row-between" }, [
            el("div", {}, [
              el("strong", { text: `${inspectionType(insp.type).icon} ${inspectionType(insp.type).menuLabel}` }),
              el("div", { class: "small muted", text: `${insp.date} · 제출 ${formatClock(insp.createdAtMs)}` }),
            ]),
            inspectionBadge(insp),
          ]),
          issues.length
            ? el("div", { class: "small mt6", style: { color: "var(--red)", fontWeight: "700" }, text: `불량 ${issues.length}건 · ${issues.map((x) => x.label).join(", ")}` })
            : el("div", { class: "small mt6", style: { color: "var(--green)", fontWeight: "700" }, text: `${inspectionType(insp.type).items.length}개 항목 모두 양호` }),
          insp.notes ? el("div", { class: "small", text: "기타: " + insp.notes }) : null,
          el("div", { class: "small mt6", style: { color: "var(--royal)", fontWeight: "700" }, text: "눌러서 상세 보기 · 내용 수정 ▸" }),
          el("div", { class: "row mt6", style: { justifyContent: "flex-end" } }, [
            button("삭제", (e) => { e.stopPropagation(); openDeleteInspectionConfirm(insp, { mode: "vehicle", session }); }, "danger", { class: "btn btn-danger btn-sm" }),
          ]),
        );
        bodyEl.appendChild(makeClickableCard(c, () => openInspectionDetailModal(insp)));
      }
    }
  }

  /* ---------------- 회차 작성 / 보기 / 수정 모달 ---------------- */
  function openCheckDialog(round, startEdit, dateOverride = null) {
    if (dialogOpen) return;
    // v1.2.10: 소팀장이 등록·발송한 스케줄이 없는 회차는 새로 작성할 수 없습니다 (제출기록 열람·수정은 기존처럼 허용)
    if (!round || (!round.submission && !round.schedule)) {
      toast("오늘 발송된 안전 알림이 없습니다.", "info");
      return;
    }
    dialogOpen = true;
    const subDate = dateOverride || todayStr; // v1.2.0: 제출기록(과거 날짜) 상세 → 내용 수정 시 원래 날짜 문서를 갱신
    const sub0 = round.submission;
    const msgs = (sub0 && sub0.safetyMessages && sub0.safetyMessages.length) ? sub0.safetyMessages : round.messages;
    let editing = startEdit || !sub0;
    let submitting = false;
    let dialogError = null;
    let form = { workerName: "", checkedIds: new Set(), checkedMsg: new Set(), memo: "", weather: "", photoBase64: null, confirmInput: "" };
    let submitBtn = null, hintEl = null;
    // v1.2.29: 날씨 선택 필수 — 미선택 상태로 [제출]을 누르면 안내 문구 표시 + 날씨 선택 영역으로 스크롤/포커스
    let weatherErrorEl = null, weatherCardEl = null, firstWeatherChipEl = null;
    const body = el("div", {});

    const activeScheduleId = round.schedule ? round.schedule.id : null;
    const modal = showModal({
      title: round.time ? `${round.time} 알림 · 안전체크` : "안전 알림 · 안전체크",
      body,
      actions: [],
      onClose: () => {
        dialogOpen = false;
        if (activeDialog && activeDialog.modal === modal) activeDialog = null;
      },
    });
    activeDialog = { modal, scheduleId: activeScheduleId, close: () => modal.close() };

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
      body.appendChild(el("div", { class: "small muted", text: `${dayLabel(subDate)} · ${roleLabel()}${roleIga()} 보낸 안전 문구 ${msgs.length}개` }));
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
      if (sub.weather) items.push(el("div", { class: "row row-wrap mt6" }, [el("span", { class: "small muted", text: "날씨·환경" }), Pill.blue(sub.weather)]));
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
      // v1.2.29: 날씨 선택 필수 — 초기값은 항상 미선택("") · 라벨에 날씨 * 표시 · 미선택 [제출] 차단 + 안내 + 스크롤/포커스
      const wCard = card(el("div", { class: "title", text: "③ 오늘의 날씨·환경 (날씨 * · 필수)" }));
      weatherCardEl = wCard;
      const weatherErrorElLocal = el("div", { class: "small", role: "alert", hidden: true, style: { color: "var(--red)", fontWeight: "800", marginTop: "6px" } });
      weatherErrorEl = weatherErrorElLocal;
      wCard.appendChild(weatherErrorElLocal);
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
        const btn = el("button", { type: "button", class: `chip${f.weather === w ? " selected" : ""}`, text: w, "data-weather": w, on: { click: () => {
          f.weather = f.weather === w ? "" : w;
          if (f.weather) { weatherErrorElLocal.hidden = true; weatherErrorElLocal.textContent = ""; }
          refreshWeatherUi(); updateSubmitState();
        } } });
        chipEls.push([w, btn]);
        chipWrap.appendChild(btn);
      }
      firstWeatherChipEl = chipEls.length ? chipEls[0][1] : null;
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
      // v1.2.29: 버튼은 항상 누를 수 있게 두고(제출 중만 잠금), 부족한 항목은 onSubmit 에서 막으며 명확히 안내합니다.
      submitBtn.disabled = submitting;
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
      // v1.2.29: 날씨 미선택이면 제출을 막고 "날씨를 선택해 주세요." 안내 + 날씨 선택 영역으로 스크롤/포커스
      if (!f.weather) {
        if (weatherErrorEl) { weatherErrorEl.textContent = "날씨를 선택해 주세요."; weatherErrorEl.hidden = false; }
        if (weatherCardEl) {
          try { weatherCardEl.scrollIntoView({ behavior: "smooth", block: "center" }); } catch { weatherCardEl.scrollIntoView(); }
        }
        if (firstWeatherChipEl) { try { firstWeatherChipEl.focus({ preventScroll: true }); } catch {} }
        updateSubmitState();
        return;
      }
      const remainingNow = state.templates.filter((t) => !f.checkedIds.has(t.id)).length;
      const msgsRemainingNow = msgs.filter((_, i) => !f.checkedMsg.has(i)).length;
      const confirmOkNow = isConfirmValid(f.confirmInput);
      if (!f.workerName.trim() || state.templates.length === 0 || remainingNow > 0 || msgsRemainingNow > 0 || !confirmOkNow) {
        updateSubmitState();
        return;
      }
      const sub = round.submission;
      submitting = true; dialogError = null; updateSubmitState();
      const checkedList = state.templates.filter((t) => f.checkedIds.has(t.id));
      const res = await core.submitChecklist(session, {
        date: subDate,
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
    openNewsVideoModal(item, { onClose, vehicleMode: true });
  }

  function resolveNewsVideoId(item) { return resolveNewsVideoIdShared(item); }

  // 서비스워커(알림 클릭) 메시지 수신용 핸들러 — 다른 화면으로 이동하면 app.js 가 정리
  window.__honamOpenCheck = () => runOpenCheck();
  window.__honamOpenDisaster = () => runOpenDisaster();

  /* ---------------- v1.2.4: 차량 삭제·비활성 → 즉시 강제 로그아웃 ----------------
     내 vehicles/{vehicleId} 문서를 실시간 구독(onSnapshot):
      · 문서가 삭제됨(!exists) 또는 active === false 감지 즉시
      · 팝업 안내 "관리자에 의해 차량 등록이 해제(삭제)되어 로그아웃되었습니다."
      · localStorage 세션 · bindings/{uid} · 웹 푸시 구독 해제 → 로그인 화면으로 강제 이동 */
  let forceLoggedOut = false;
  const handleVehicleRevoked = (title = "차량 등록 해제", msg = "관리자에 의해 차량 등록이 해제(삭제)되어 로그아웃되었습니다.", hint = "다시 이용하려면 지사팀장에게 차량 재등록을 요청하세요.") => {
    if (forceLoggedOut) return;
    forceLoggedOut = true;
    (async () => {
      try { await disableWebPush(); } catch {}
      try { await core.forceLogoutVehicle(msg); } catch {}
      try { await onLogout(); } catch {}
      // v1.2.20: 강제 로그아웃 직전에 열려 있던 모달(정기점검 안내 팝업 등)이 로그인 화면을 가리지 않도록 정리
      try { const mr = document.getElementById("modalRoot"); if (mr) clear(mr); } catch {}
      // 로그인 화면이 그려진 뒤 안내 팝업·토스트 표시 (모달은 body 에 붙어 화면 전환 후에도 유지됨)
      setTimeout(() => {
        try { toast(msg, "error"); } catch {}
        try {
          showModal({
            title,
            body: el("div", {}, [
              el("div", { style: { fontWeight: "700" }, text: msg }),
              el("div", { class: "small muted mt6", text: hint }),
            ]),
            actions: [{ label: "확인", kind: "primary" }],
            dismissable: false,
          });
        } catch {}
      }, 80);
    })();
  };
  // v1.2.20: 1차량 = 1기기 잠금 — 이 기기 deviceId 로 고정되어 있는데 다른 기기 값으로 바뀌면(소팀장 [기기 초기화] 후 다른 기기가 먼저 묶음) 즉시 로그아웃 + 안내
  const myDeviceId = core.getDeviceId();
  const unsubVehicleDoc = core.observeVehicle(vehicleId, (v) => {
    if (!v || v.active !== true) { handleVehicleRevoked(); return; }
    if (v.boundDeviceId && v.boundDeviceId !== myDeviceId) {
      handleVehicleRevoked("기기 연결 해제", core.VEHICLE_DEVICE_LOCKED_MESSAGE, "이 기기에서는 더 이상 사용할 수 없습니다. 기기를 바꾸셨다면 소팀장에게 [기기 초기화]를 요청해 주세요.");
    }
  });

  /* ---------------- v1.2.23: 긴급 안전 메시지 — 미확인 시 자동 팝업(닫기 불가) + 확인 ----------------
     v1.2.24: 확인 방식 2종 — ackMode === "button" 이면 입력창 없이 [확인 완료] 버튼만 누르면 확인(ackText "버튼 확인"),
              ackMode === "text"(또는 필드 없음)이면 기존처럼 안내 문구를 직접 입력(공백 무관)해야 [확인 완료] 활성화
     · 차량이 대상(targetVehicleIds)이고 내 상태가 pending 인 긴급 메시지를 실시간 구독
     · 닫기(X) 없음 → acked 저장 → 팝업 닫힘 + 반복 푸시 중단 */
  let urgentModal = null;
  let urgentModalMsgId = null;
  function closeUrgentModal() {
    if (urgentModal) { try { urgentModal.close(); } catch {} }
    urgentModal = null; urgentModalMsgId = null;
  }
  function openUrgentModal(msg) {
    if (urgentModalMsgId === msg.id) return;
    closeUrgentModal();
    urgentModalMsgId = msg.id;
    const buttonMode = msg.ackMode === "button";
    const input = buttonMode ? null : el("input", {
      type: "text", class: "input urgent-ack-input", placeholder: "여기에 직접 입력해 주세요",
      autocomplete: "off", autocapitalize: "off", autocorrect: "off", spellcheck: "false",
      "aria-label": "확인 문구 입력",
    });
    const confirmBtn = el("button", { type: "button", class: "btn btn-primary btn-block btn-big", text: "확인 완료", disabled: !buttonMode });
    let busy = false;
    const canConfirm = () => buttonMode || core.isUrgentAckValid(input.value);
    const refresh = () => { confirmBtn.disabled = busy || !canConfirm(); };
    if (input) input.addEventListener("input", refresh);
    confirmBtn.addEventListener("click", async () => {
      if (busy || !canConfirm()) return;
      busy = true; refresh(); confirmBtn.textContent = "확인 중…";
      const r = await core.ackUrgentMessage(msg.id, vehicleId, buttonMode ? "" : input.value, msg.ackMode);
      busy = false;
      if (r.ok) {
        try { toast("긴급 안전 메시지 확인 완료! 반복 알림이 중지됩니다.", "ok"); } catch {}
        closeUrgentModal();
        urgentList = urgentList.filter((m) => m.id !== msg.id);
        if (urgentList.length) openUrgentModal(urgentList[0]);
        try { refreshAppBadge(); } catch {}
      } else {
        confirmBtn.textContent = "확인 완료";
        refresh();
        try { toast(r.message || "확인 처리에 실패했습니다.", "error"); } catch {}
      }
    });
    const sentAt = msg.createdAt ? formatStampSec(msg.createdAt) : "";
    const senderLine = [msg.createdByName, sentAt].filter(Boolean).join(" · ");
    const body = el("div", { class: "urgent-modal-body" }, [
      el("div", { class: "urgent-badge", text: "🚨 긴급 안전 메시지" }),
      el("div", { class: "urgent-title", text: msg.title }),
      senderLine ? el("div", { class: "small muted mt6", text: `보낸 사람: ${senderLine}` }) : null,
      el("div", { class: "urgent-body-text", text: msg.body }),
      buttonMode
        ? el("div", { class: "urgent-guide mt10", text: "확인 후 아래 [확인 완료] 버튼을 눌러 주세요." })
        : el("div", { class: "urgent-guide mt10", text: "아래 문구를 직접 입력해야 확인 버튼이 켜집니다" }),
      buttonMode ? null : el("div", { class: "urgent-ack-phrase", text: URGENT_ACK_TEXT }),
      input ? el("div", { class: "mt6" }, [input]) : null,
      el("div", { class: "mt10" }, [confirmBtn]),
    ]);
    urgentModal = showModal({ title: "🚨 긴급 안전 메시지 도착", body, actions: [], dismissable: false });
    if (input) setTimeout(() => { try { input.focus(); } catch {} }, 50);
  }
  function syncUrgentModal(list) {
    urgentList = (list || []).filter((m) => m && m.targets[vehicleId] && m.targets[vehicleId].status === "pending");
    if (!urgentList.length) { closeUrgentModal(); return; }
    if (!urgentModal || urgentModalMsgId !== urgentList[0].id) openUrgentModal(urgentList[0]);
  }
  const unsubUrgent = core.observeUrgentMessagesForVehicle(vehicleId, branchId, (list) => {
    if (forceLoggedOut) return;
    syncUrgentModal(list);
    // v1.2.34: 미확인 긴급 메시지 수가 바뀌면 아이콘 배지도 즉시 재동기화
    try { refreshAppBadge(); } catch {}
  });

  await load();

  // v1.2.32: 교대 시간 경계(07:00 · 19:00)와 정시 마감(10:00 · 21:00)을 30초마다 확인 — 회차가 바뀌면 새 회차 문서 1 read 확인, 상태만 바뀌면 화면만 갱신
  const pledgeTimer = setInterval(() => {
    if (forceLoggedOut || state.loading) return;
    const round = pledgeRoundAt(new Date());
    if (!pledgeState.round) return;
    if (round.roundKey !== pledgeState.round.roundKey) { checkPledge(new Date()).catch(() => {}); return; }
    if (round.status !== pledgeState.round.status) {
      pledgeState.round = round;
      if (pledgeGateOpen()) render();
    }
  }, 30000);

  // v1.2.12: GPS 위치 기반 날씨 — 홈·안전뉴스 탭에서 20분 캐시로 불러오고, 갱신되면 화면 다시 그림 (로그인·새로고침 시 첫 화면은 항상 '홈')
  const weatherOff = onWeatherChange(() => {
    if (!state.loading && !forceLoggedOut && (state.tab === "home" || state.tab === "news")) render();
  });
  loadWeather().catch(() => {});

  /* ---------------- v1.2.5: 알림 일정 실시간 구독 ----------------
     관리자가 발송 완료·예정·놓침 알림을 [삭제]하는 순간,
     열려 있는 차량 홈·안전체크 탭에서도 새로고침 없이 즉시 사라집니다.
     해당 회차 작성 모달을 열고 있었다면 안전하게 닫고 "관리자가 해당 알림을 삭제했습니다" 안내를 표시합니다. */
  const scheduleSigOf = (list) => (list || [])
    .map((s) => `${s.id}|${s.status}|${s.sentAt || 0}|${(s.safetyMessages || []).join("\u241F")}`)
    .join("\n");
  let lastScheduleSig = scheduleSigOf(state.allSchedules);
  const unsubSchedules = core.observeSchedules(branchId, (list) => {
    if (forceLoggedOut) return;
    const sig = scheduleSigOf(list);
    const changed = sig !== lastScheduleSig;
    lastScheduleSig = sig;
    // 1) 열려 있던 모달의 알림(스케줄)이 삭제됐는지 먼저 확인
    if (activeDialog && activeDialog.scheduleId && !list.some((s) => s.id === activeDialog.scheduleId)) {
      const dlg = activeDialog;
      activeDialog = null;
      try { dlg.close(); } catch {}
      const notice = "관리자가 해당 알림을 삭제했습니다.";
      state.allSchedules = list;
      state.schedules = list.filter((x) => x.date === todayStr && core.scheduleTargetsVehicle(x, vehicleId)).sort((a, b) => String(a.time).localeCompare(String(b.time)));
      state.message = null; state.info = notice;
      if (!state.loading) render();
      try { toast(notice, "error"); } catch {}
      return;
    }
    // 2) 홈·안전체크 탭 회차 목록 즉시 갱신
    state.allSchedules = list;
    state.schedules = list.filter((x) => x.date === todayStr && core.scheduleTargetsVehicle(x, vehicleId)).sort((a, b) => String(a.time).localeCompare(String(b.time)));
    if (changed && !state.loading) render();
  });

  // v1.2.26: 내 정기점검 기록 실시간 구독 — 관리자가 [삭제]하거나 다른 기기에서 수정하면
  //  홈 미제출 팝업·정기점검 탭(미제출 복귀)·제출기록 목록이 새로고침 없이 즉시 갱신됩니다.
  // v1.2.36: 관리자 답변(adminReply*) 변경도 실시간 반영 시그니처에 포함 — 답변 작성·수정·삭제 즉시 대원 화면 갱신
  const inspSigOf = (list) => (list || []).map((i) => `${i.id}|${i.createdAtMs || 0}|${i.hasIssue ? 1 : 0}|${i.notes || ""}|${i.adminReply || ""}|${i.adminReplyBy || ""}|${i.adminReplyAtMs || 0}`).join("\n");
  let lastInspSig = inspSigOf(state.inspections);
  const unsubInspections = core.observeVehicleInspections(branchId, vehicleId, (list) => {
    if (forceLoggedOut) return;
    const sig = inspSigOf(list);
    const changed = sig !== lastInspSig;
    lastInspSig = sig;
    state.inspections = list || [];
    if (changed && !state.loading) {
      render();
      // 미제출로 돌아간 항목이 생기면 홈의 미제출 안내 팝업도 다시 계산합니다('오늘 그만 보기'를 눌렀으면 표시 안 함).
      if (state.tab === "home" && !dialogOpen && !permGate().open) maybeShowMonthlyInspectionPopup();
    }
  });

  // v1.2.31: 세부 탭 좌우 스와이프 전환 (뉴스·정기점검 그룹의 2개 이상 세부 탭)
  const detachSubTabSwipe = attachSubTabSwipe(root, {
    getSubs: () => groupOfTab(state.tab).subs,
    getActiveKey: () => state.tab,
    onSelect: (k) => selectTab(k),
  });
  return () => {
    try { clearBadgeCounter(vehicleBadgeCounter); } catch {}
    try { clearInterval(pledgeTimer); } catch {}
    try { if (upcomingTimer) clearTimeout(upcomingTimer); } catch {}
    try { window.removeEventListener("popstate", onPledgePopState); } catch {}
    try { detachSubTabSwipe(); } catch {}
    try { unsubVehicleDoc(); } catch {}
    try { unsubSchedules(); } catch {}
    try { unsubInspections(); } catch {}
    try { unsubUrgent(); } catch {}
    try { closeUrgentModal(); } catch {}
    try { weatherOff(); } catch {}
    try { if (!forceLoggedOut) window.__honamOpenCheck = null; } catch {}
    try { if (!forceLoggedOut) window.__honamOpenDisaster = null; } catch {}
  };
}
