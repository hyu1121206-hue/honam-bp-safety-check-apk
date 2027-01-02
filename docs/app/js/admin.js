// 본부 관리자(HQ) · 마스터 화면 — 현황 / 지사·소팀장 / 본부 관리자 / 체크리스트 / 발송 로그 / 배포 관리 / 보안 관리
import { MAX_SAFETY_MESSAGES } from "./config.js";
import {
  el, clear, card, banner, button, Pill, toast, showModal, confirmDialog, field, textInput, textArea,
  dayLabel, today, plusDays, minusDay, formatClock, formatStamp, prettyPhone, normalizePhone,
  monthLabel, monthKey, plusMonths, daysOfMonth, buildPeriodCsv, periodFileName, downloadBlob,
  routeError, photoSrc, latestSubmissionByVehicle, groupSubmissionsByVehicle,
  newsViewBadge, newsViewRecentLine, vehicleTitle, joinDistinct,
} from "./util.js";
import * as core from "./core.js";
import { vehicleJoinPill, vehicleLoginPill, vehicleLoginMeta, loginLogButton } from "./loginlog.js";
import { branchRoundSummary, branchStatusBadge, roundStatusSummary, roundsOfVehicle } from "./rounds.js";
import { buildVehicleCardSections, setAllVehicleCardsExpanded, vehicleVersionInfo, buildTodayNoticeAccordion } from "./vehiclecard.js";
import { renderChecklistEditor } from "./checklist.js";
import { renderSecurityBlocksTab, renderSecurityAdminTab } from "./security.js";
import { openSendLinkModal, buildManagerMessage, buildHqMessage } from "./messages.js";
import {
  renderInspectionAdminTab, buildVehicleInspectionBadges, vehicleInspectionStatuses, buildBranchFilterChips,
} from "./inspection.js";
import { renderAdminNewsTab } from "./news.js";
import { renderDisasterTab } from "./disaster.js"; // v1.2.25: ⚠️ 중대재해 알림
import { renderUrgentSendTab, renderUrgentResultsTab } from "./urgent.js";
import { renderAdminScheduleTab } from "./adminschedule.js";
// v1.2.32: 오늘안전다짐(관리자 안내 박스 · 세부 탭 · 차량 카드 칩)
import { buildPledgeNoticeCard, renderPledgeAdminTab } from "./pledgeui.js";
import { mapPledges, pledgesForVehicleDay, pledgeRoundAt } from "./pledge.js";
import { buildBottomNav, buildSubTabs, attachSubTabSwipe } from "./nav.js";
import { buildSafetyCultureCard } from "./safetyculture.js";
// v1.2.34: 홈 화면 아이콘 미확인 알림 배지
import { setBadgeCounter, clearBadgeCounter, refreshAppBadge, setManagerBadgeParts, getManagerBadgeCount, resetManagerBadgeParts, countBadgeUnsubmittedRounds, countPendingInspectionBadgesForVehicles } from "./badge.js";
// v1.2.36: 현황 > 요약 오늘 날씨 1줄 (기존 GPS 날씨 모듈 재사용)
import { loadWeather, onWeatherChange, weatherOneLineEl, openWeatherDetailModal } from "./weather.js";

export async function renderAdmin(root, { session, onLogout }) {
  const isMaster = session.role === "master";
  // v1.2.27: 하단 내비 5탭 고정 + 상단 세부 탭 (현황 / 알림 / 점검 / 뉴스 / 관리)
  //   · 마스터 전용 탭(발송 로그·배포 관리·보안 관리)도 각 그룹 안에 빠짐없이 유지
  //   · '지사·소팀장' · '본부 관리자' 관리 탭은 관리 그룹으로 이동
  // v1.2.35: 메뉴 정리 — 알림의 [즉시발송처리 결과](마스터는 + 발송 로그)를 [발송 내역] 필터 칩으로 통합 · 관리에 [미리보기] 추가
  const NAV_GROUPS = isMaster ? [
    { key: "status", label: "현황", subs: [{ key: "summary", label: "요약" }, { key: "check", label: "안전체크" }, { key: "pledges", label: "오늘안전다짐" }] },
    { key: "alert", label: "알림", subs: [{ key: "schedule", label: "안전 점검스케줄" }, { key: "urgentSend", label: "🚨 긴급 발송" }, { key: "history", label: "발송 내역" }] },
    { key: "inspect", label: "점검", subs: [{ key: "ladder", label: "사다리 점검" }, { key: "blackbox", label: "블랙박스 점검" }, { key: "extinguisher", label: "차량용 소화기 점검" }] },
    { key: "news", label: "뉴스", subs: [{ key: "news", label: "안전뉴스" }, { key: "disaster", label: "중대재해" }] },
    { key: "manage", label: "관리", subs: [{ key: "branches", label: "지사·소팀장" }, { key: "hqAdmins", label: "본부 관리자" }, { key: "release", label: "배포 관리" }, { key: "security", label: "보안 관리" }, { key: "preview", label: "미리보기" }] },
  ] : [
    { key: "status", label: "현황", subs: [{ key: "summary", label: "요약" }, { key: "check", label: "안전체크" }, { key: "pledges", label: "오늘안전다짐" }] },
    { key: "alert", label: "알림", subs: [{ key: "schedule", label: "안전 점검스케줄" }, { key: "urgentSend", label: "🚨 긴급 발송" }, { key: "history", label: "발송 내역" }] },
    { key: "inspect", label: "점검", subs: [{ key: "ladder", label: "사다리 점검" }, { key: "blackbox", label: "블랙박스 점검" }, { key: "extinguisher", label: "차량용 소화기 점검" }] },
    { key: "news", label: "뉴스", subs: [{ key: "news", label: "안전뉴스" }, { key: "disaster", label: "중대재해" }] },
    { key: "manage", label: "관리", subs: [{ key: "branches", label: "지사·소팀장" }, { key: "hqAdmins", label: "본부 관리자" }, { key: "security", label: "보안 잠금" }, { key: "preview", label: "미리보기" }] },
  ];
  // v1.2.35: 발송 내역 필터 ("urgent" 긴급 결과 | "logs" 발송 로그(마스터))
  let adminHistoryFilter = "urgent";
  const groupOfSub = (k) => NAV_GROUPS.find((g) => g.subs.some((s) => s.key === k)) || NAV_GROUPS[0];
  // v1.2.25: 중대재해 알림 푸시 클릭(?go=disaster) → 뉴스 > [중대재해] 직행
  let initialSub = "summary";
  try { if (new URLSearchParams(location.search).get("go") === "disaster") initialSub = "disaster"; } catch {}
  let sub = initialSub, groupKey = groupOfSub(initialSub).key, tabToken = 0, tabCleanup = null;
  // v1.2.36: 현황 > 안전체크 소팀 필터 (요약에서 소팀 카드 클릭 시 그 소팀으로 이동)
  let adminBranchFilter = "all";
  const lastSubByGroup = { [groupKey]: sub };

  clear(root);
  const barTitle = el("div", { class: "bar-title", text: isMaster ? "호남안전ON · 마스터" : "호남안전ON · 본부" });
  const barSub = el("div", { class: "bar-sub", text: isMaster ? joinDistinct(session.name, "개발자 마스터 (최고 권한)") : joinDistinct(session.name, "본부 관리자") });
  const bar = el("header", { class: "app-bar" }, [
    el("div", { class: "bar-text" }, [barTitle, barSub]),
    el("button", { type: "button", class: "bar-btn", text: "로그아웃", on: { click: onLogout } }),
  ]);
  const tabsEl = el("div", {});
  const contentEl = el("div", { class: "page page-with-bottomnav" });
  const bottomHost = el("div", {});
  root.appendChild(bar); root.appendChild(tabsEl); root.appendChild(contentEl); root.appendChild(bottomHost);

  // v1.2.34: 홈 화면 아이콘 미확인 알림 배지 — 이미 불러온 데이터 기준(추가 Firestore 읽기 0)
  const adminBadgeCounter = () => getManagerBadgeCount();
  setBadgeCounter(adminBadgeCounter);

  function renderTabs() {
    const g = NAV_GROUPS.find((x) => x.key === groupKey) || NAV_GROUPS[0];
    clear(tabsEl);
    tabsEl.appendChild(buildSubTabs(g.subs, sub, selectSub));
  }
  function renderBottomNav() {
    clear(bottomHost);
    bottomHost.appendChild(buildBottomNav(NAV_GROUPS.map((g) => ({ key: g.key, label: g.label })), groupKey, selectGroup));
  }
  function selectGroup(k) {
    if (k === groupKey) return;
    try { if (sub === "disaster") { setManagerBadgeParts({ newDisasterAlerts: 0 }); refreshAppBadge(); } } catch {}
    groupKey = k;
    const g = NAV_GROUPS.find((x) => x.key === k) || NAV_GROUPS[0];
    sub = lastSubByGroup[k] || g.subs[0].key;
    lastSubByGroup[k] = sub;
    renderTabs(); renderBottomNav(); switchTab();
  }
  function selectSub(k) {
    if (k === sub) return;
    try { if (sub === "disaster") { setManagerBadgeParts({ newDisasterAlerts: 0 }); refreshAppBadge(); } } catch {}
    sub = k;
    lastSubByGroup[groupKey] = k;
    renderTabs(); switchTab();
  }

  // v1.2.31: 세부 탭 좌우 스와이프 전환 (알림·점검·뉴스·관리 그룹의 2개 이상 세부 탭)
  const detachSubTabSwipe = attachSubTabSwipe(root, {
    getSubs: () => (NAV_GROUPS.find((x) => x.key === groupKey) || NAV_GROUPS[0]).subs,
    getActiveKey: () => sub,
    onSelect: (k) => selectSub(k),
  });

  async function switchTab() {
    if (tabCleanup) { try { tabCleanup(); } catch {} tabCleanup = null; }
    clear(contentEl);
    const token = ++tabToken;
    let cleanup = null;
    if (sub === "summary") cleanup = await renderOverviewTab(contentEl, token, () => token === tabToken, session, isMaster, () => selectSub("pledges"), { mode: "summary", branchFilter: adminBranchFilter, onBranchFilterChange: (id) => { adminBranchFilter = id; }, onOpenCheck: (branchId) => { if (branchId) adminBranchFilter = branchId; selectSub("check"); }, onOpenPledges: () => selectSub("pledges"), onOpenInspect: () => selectGroup("inspect") });
    else if (sub === "check") cleanup = await renderOverviewTab(contentEl, token, () => token === tabToken, session, isMaster, () => selectSub("pledges"), { mode: "check", branchFilter: adminBranchFilter, onBranchFilterChange: (id) => { adminBranchFilter = id; }, onOpenPledges: () => selectSub("pledges") });
    else if (sub === "pledges") cleanup = await renderPledgeAdminTab(contentEl, { isAlive: () => token === tabToken, onlyBranchId: null });
    else if (sub === "branches") cleanup = await renderBranchesTab(contentEl, { token, session, isMaster });
    else if (sub === "hqAdmins") cleanup = await renderHqAdminsTab(contentEl, { token, session, isMaster });
    else if (sub === "schedule") {
      // v1.2.23(추가): 본부·마스터도 소팀장과 동일한 안전 점검스케줄 알림 발송 폼(소팀장별 그룹 체크·2열 그리드) + 점검 항목 관리
      contentEl.appendChild(el("div", { class: "section-title", text: "안전 점검스케줄 · 알림 발송" }));
      const schedHost = el("div", {});
      contentEl.appendChild(schedHost);
      cleanup = await renderAdminScheduleTab(schedHost, { session, isAlive: () => token === tabToken });
      contentEl.appendChild(el("hr", { class: "divider" }));
      // v1.2.27: 점검 항목 관리는 자기 전용 host 에 그립니다(예전에는 contentEl 을 clear 해서 위 발송 폼이 지워졌음)
      const checklistHost = el("div", {});
      contentEl.appendChild(checklistHost);
      await renderChecklistEditor(checklistHost, {
        session, onlyBranchId: null,
        title: "안전 점검스케줄 · 점검 항목 관리",
        note: "위 폼에서 소팀·차량을 골라 날짜·시각·안전 문구 알림을 발송하고, 여기서는 모든 지사·차량에 공통 적용되는 체크리스트 문항을 관리합니다.",
      });
    }
    else if (sub === "urgentSend") cleanup = await renderUrgentSendTab(contentEl, { session, onlyBranchId: null, isAlive: () => token === tabToken });
    else if (sub === "urgentResults") cleanup = await renderUrgentResultsTab(contentEl, { session, onlyBranchId: null, isAlive: () => token === tabToken });
    else if (sub === "history") cleanup = await renderAdminHistoryTab(contentEl, token, isMaster);
    else if (sub === "preview") renderAdminPreviewTab(contentEl);
    else if (sub === "news") cleanup = await renderAdminNewsTab(contentEl, { isAlive: () => token === tabToken });
    else if (sub === "disaster") await renderDisasterTab(contentEl, { isAlive: () => token === tabToken });
    else if (sub === "blackbox" || sub === "ladder" || sub === "extinguisher") cleanup = await renderInspectionAdminTab(contentEl, { token, isAlive: () => token === tabToken, type: sub, onlyBranchId: null, session, onReplyChanged: () => { if (tabCleanup) { try { tabCleanup(); } catch {} tabCleanup = null; } switchTab(); } });
    else if (sub === "pushLogs" && isMaster) cleanup = await renderPushLogsTab(contentEl);
    else if (sub === "release" && isMaster) await renderAppReleaseTab(contentEl);
    else if (sub === "security" && isMaster) await renderSecurityAdminTab(contentEl, { session, isAlive: () => token === tabToken });
    else await renderSecurityBlocksTab(contentEl, { session, isAlive: () => token === tabToken });
    if (token === tabToken && typeof cleanup === "function") tabCleanup = cleanup;
  }

  // v1.2.35: 알림 > 발송 내역 — [즉시발송처리 결과](+ 마스터 [발송 로그])를 상단 필터 칩으로 통합
  async function renderAdminHistoryTab(host, token, master) {
    const filters = master ? [["urgent", "긴급 결과"], ["logs", "발송 로그"]] : [["urgent", "긴급 결과"]];
    if (!filters.some(([k]) => k === adminHistoryFilter)) adminHistoryFilter = "urgent";
    const chips = el("div", { class: "wrap-gap hist-filter", role: "tablist", "aria-label": "발송 내역 필터" });
    for (const [k, lb] of filters) {
      chips.appendChild(el("button", {
        type: "button", class: `chip${adminHistoryFilter === k ? " selected" : ""}`, text: lb, "data-history-filter": k,
        on: { click: () => { if (adminHistoryFilter === k) return; adminHistoryFilter = k; if (tabCleanup) { try { tabCleanup(); } catch {} tabCleanup = null; } switchTab(); } },
      }));
    }
    host.appendChild(chips);
    let cleanup = null;
    if (adminHistoryFilter === "logs" && master) cleanup = await renderPushLogsTab(host);
    else cleanup = await renderUrgentResultsTab(host, { session, onlyBranchId: null, isAlive: () => token === tabToken });
    return cleanup;
  }

  // v1.2.35: 관리 > 미리보기 — 새 대원 홈의 '오늘의 안전문화' 카드 미리보기 (읽기 전용)
  function renderAdminPreviewTab(host) {
    host.appendChild(el("div", { class: "section-title", text: "미리보기 · 대원 홈 오늘의 안전문화" }));
    host.appendChild(buildSafetyCultureCard({ variant: "vehicle", onGoNews: null }));
    host.appendChild(el("div", { class: "small muted mt10", text: "실제 대원 홈에서는 날씨 1줄 · 예약 예정 카드와 함께 표시되며, [오늘 안전사고 뉴스 확인하기]를 누르면 뉴스 탭으로 이동합니다." }));
  }

  renderTabs();
  renderBottomNav();
  switchTab();
  return () => { try { clearBadgeCounter(adminBadgeCounter); } catch {} try { resetManagerBadgeParts(); } catch {} try { detachSubTabSwipe(); } catch {} if (tabCleanup) { try { tabCleanup(); } catch {} } };
}

/* ================= 현황 (마스터·본부 공용) ================= */
async function renderOverviewTab(host, token, isAlive = () => true, session = {}, isMaster = false, onOpenPledges = null, opts = {}) {
  const mode = opts.mode || "check"; // v1.2.36: "summary" 요약 | "check" 안전체크
  const state = { date: today(), loading: true, message: null, branches: [], vehiclesByBranch: new Map(), submissions: [], schedules: new Map(), receipts: [], newsViews: [], inspections: [], pledges: [], branchFilter: opts.branchFilter || "all", csvMode: "daily", csvBusy: false, csvError: null,
    // v1.2.8: 소팀 카드 접기/펼치기(아코디언) — 소팀이 2곳 이상이면 첫 소팀만 펼치고 나머지는 접힘
    collapsed: new Set(), accordionInit: false,
    // v1.2.9: 실시간 조회 절약 모드 (system_config/security_policy.economyMode — 필드 없으면 기본 ON)
    economy: true };

  // v1.2.9: 실시간 조회 절약 모드(economyMode)
  //   ON  → [현황]에서 접혀 있는 소팀의 차량·일정·제출·수신 기록 실시간 구독을 끄고, 펼친 소팀만 구독
  //   OFF → v1.2.8과 같은 전체 지사 실시간 구독
  let liveUnsubs = [];
  let liveKey = "";
  const teardownLive = () => { for (const u of liveUnsubs) { try { u(); } catch {} } liveUnsubs = []; liveKey = ""; };
  const expandedBranchIds = () => {
    const act = state.branches.filter((b) => b.active);
    if (state.branchFilter !== "all") return act.filter((b) => b.id === state.branchFilter).map((b) => b.id);
    return act.filter((b) => !state.collapsed.has(b.id)).map((b) => b.id);
  };
  // v1.2.6: 현황 탭 실시간 구독 — daily_schedules · submissions · push_receipts (선택한 날짜) · vehicles
  //   관리자가 발송 알림을 [삭제]하는 즉시 차량 카드의 X / N회·회차 배지가 새로고침 없이 갱신
  const syncLiveSubs = () => {
    const ids = expandedBranchIds();
    const key = `${state.economy ? "eco" : "full"}|${state.date}|${ids.join(",")}`;
    try { window.__honamLiveSubs = { economy: state.economy, date: state.date, branches: ids, listeners: liveUnsubs.length, mode: state.economy ? "economy" : "full" }; } catch {}
    if (key === liveKey) return;
    teardownLive();
    liveKey = key;
    const alive = () => isAlive();
    if (!state.economy) {
      liveUnsubs.push(core.observeAllVehicles((list) => {
        if (!alive()) return;
        const vMap = new Map();
        for (const b of state.branches) vMap.set(b.id, []);
        for (const v of (list || [])) { if (!vMap.has(v.branchId)) vMap.set(v.branchId, []); vMap.get(v.branchId).push(v); }
        state.vehiclesByBranch = vMap;
        if (!state.loading) render();
      }));
      liveUnsubs.push(core.observeSchedulesOnDate(state.date, (list) => {
        if (!alive()) return;
        const m = new Map();
        for (const b of state.branches) m.set(b.id, []);
        for (const s of (list || [])) {
          if (!m.has(s.branchId)) m.set(s.branchId, []);
          m.get(s.branchId).push(s);
        }
        for (const arr of m.values()) arr.sort((a, b) => String(a.time).localeCompare(String(b.time)));
        state.schedules = m;
        if (!state.loading) render();
      }));
      liveUnsubs.push(core.observeSubmissionsOnDate(state.date, (list) => {
        if (!alive()) return;
        state.submissions = list || [];
        if (!state.loading) render();
      }));
      liveUnsubs.push(core.observePushReceiptsOnDate(state.date, (list) => {
        if (!alive()) return;
        state.receipts = list || [];
        if (!state.loading) render();
      }));
      // v1.2.32: 오늘안전다짐 실시간 구독 (전체) — 계약 모드 OFF
      liveUnsubs.push(core.observePledgesOnDate(state.date, (list) => {
        if (!alive()) return;
        state.pledges = list || [];
        if (!state.loading) render();
      }));
    } else {
      // 절약 모드 ON: 펼친 소팀 1곳당 4개 구독(차량·일정·제출·수신 기록)만 연결
      for (const bid of ids) {
        liveUnsubs.push(core.observeVehicles(bid, (list) => {
          if (!alive()) return;
          const m = new Map(state.vehiclesByBranch); m.set(bid, list || []); state.vehiclesByBranch = m;
          if (!state.loading) render();
        }));
        liveUnsubs.push(core.observeSchedulesOfBranchOnDate(bid, state.date, (list) => {
          if (!alive()) return;
          const m = new Map(state.schedules); m.set(bid, (list || []).slice().sort((a, b) => String(a.time).localeCompare(String(b.time)))); state.schedules = m;
          if (!state.loading) render();
        }));
        liveUnsubs.push(core.observeSubmissionsOfBranchOnDate(bid, state.date, (list) => {
          if (!alive()) return;
          state.submissions = [...state.submissions.filter((s) => s.branchId !== bid), ...(list || [])];
          if (!state.loading) render();
        }));
        liveUnsubs.push(core.observePushReceiptsOfBranchOnDate(bid, state.date, (list) => {
          if (!alive()) return;
          state.receipts = [...state.receipts.filter((r) => r.branchId !== bid), ...(list || [])];
          if (!state.loading) render();
        }));
        // v1.2.32: 오늘안전다짐 실시간 구독(펼친 소팀만) — 접힌 소팀은 구독 안 함(무료 한도 절약)
        liveUnsubs.push(core.observePledgesOfBranchOnDate(bid, state.date, (list) => {
          if (!alive()) return;
          state.pledges = [...state.pledges.filter((p) => p.branchId !== bid), ...(list || [])];
          if (!state.loading) render();
        }));
      }
    }
    try { window.__honamLiveSubs.listeners = liveUnsubs.length; } catch {}
  };

  const load = async () => {
    state.loading = true; state.message = null;
    try {
      const pol = await core.getSecurityPolicy().catch(() => null);
      state.economy = pol ? pol.economyMode !== false : true;
      const bs = await core.listBranches();
      const vMap = new Map();
      for (const b of bs) vMap.set(b.id, await core.listVehicles(b.id).catch(() => []));
      // v1.2.8: 첫 로드 시 아코디언 기본 상태 — 소팀이 2곳 이상이면 첫 소팀만 펼치고 나머지는 접힘
      if (!state.accordionInit) {
        const activeIds = bs.filter((b) => b.active).map((b) => b.id);
        state.collapsed = new Set(activeIds.length > 1 ? activeIds.slice(1) : []);
        state.accordionInit = true;
      }
      const subs = await core.listSubmissionsOnDate(state.date).catch(() => []);
      // v1.2.4: 그날 알림 회차 전체(주간·야간 등 여러 건) — 차량별 X / N회 완료 배지에 사용
      const schedMap = new Map();
      for (const b of bs.filter((x) => x.active)) {
        const list = await core.listSchedulesOnDate(b.id, state.date).catch(() => []);
        schedMap.set(b.id, list);
      }
      const recs = await core.listPushReceiptsOnDate(state.date).catch(() => []);
      const nvs = await core.listNewsViewsOnDate(state.date).catch(() => []);
      const insps = await core.listInspectionsForOverview(null).catch(() => []);
      const pls = await core.listPledgesOnDate(state.date).catch(() => []);
      state.branches = bs; state.vehiclesByBranch = vMap; state.submissions = subs; state.schedules = schedMap; state.receipts = recs; state.newsViews = nvs; state.inspections = insps; state.pledges = pls;
    } catch (e) { state.message = routeError(e); }
    state.loading = false; render();
  };

  const rootEl = el("div", {});
  host.appendChild(rootEl);

  const csvBlock = (activeBranches, activeVehicles) => {
    const area = el("div", {});
    const draw = () => {
      clear(area);
      area.appendChild(el("div", { class: "wrap-gap" }, [
        el("button", { type: "button", class: `chip${state.csvMode === "daily" ? " selected" : ""}`, text: "일별 엑셀", on: { click: () => { state.csvMode = "daily"; state.csvError = null; draw(); } } }),
        el("button", { type: "button", class: `chip${state.csvMode === "monthly" ? " selected" : ""}`, text: "월별 엑셀", on: { click: () => { state.csvMode = "monthly"; state.csvError = null; draw(); } } }),
      ]));
      if (state.csvMode === "monthly") {
        area.appendChild(el("div", { class: "row mt6" }, [
          button("◀ 이전 달", () => { state.date = plusMonths(state.date, -1); state.csvError = null; load(); }, "outline", { class: "btn btn-outline btn-sm" }),
          el("strong", { class: "grow", style: { textAlign: "center" }, text: monthLabel(state.date) }),
          button("다음 달 ▶", () => { state.date = plusMonths(state.date, 1); state.csvError = null; load(); }, "outline", { class: "btn btn-outline btn-sm" }),
        ]));
      }
      area.appendChild(el("div", { class: "mt6" }, [button(
        state.csvBusy ? "엑셀(CSV) 만드는 중…" : (state.csvMode === "monthly" ? `${monthLabel(state.date)} 월별 엑셀(CSV) 다운로드` : `${state.date} 일별 엑셀(CSV) 다운로드`) + (activeBranches.length > 1 ? " · 전체 지사" : ""),
        async () => {
          const monthly = state.csvMode === "monthly";
          const dates = monthly ? daysOfMonth(state.date).filter((d) => d <= today()) : [state.date];
          if (!dates.length) { state.csvError = "아직 데이터가 없는 달입니다. [이전 달]을 눌러 지난달을 선택하세요."; draw(); return; }
          state.csvBusy = true; state.csvError = null; draw();
          try {
            const data = {};
            for (const d of dates) data[d] = await core.loadCsvDayData(d, activeBranches);
            const csv = buildPeriodCsv(dates, activeBranches, activeVehicles, data);
            const key = monthly ? monthKey(state.date) : state.date;
            downloadBlob(periodFileName(null, key), csv);
            toast("엑셀(CSV) 파일을 만들었습니다.", "ok");
          } catch (e) { state.csvError = routeError(e); }
          state.csvBusy = false; draw();
        }, "outline", { class: "btn btn-outline btn-block" })]));
      if (state.csvError) area.appendChild(banner(state.csvError, "error"));
    };
    draw();
    return area;
  };

  let unsubWeather = null;
  const render = () => {
    clear(rootEl);
    if (mode === "summary") {
      rootEl.appendChild(el("div", { class: "row row-between" }, [
        el("div", { class: "title", style: { margin: 0 }, text: dayLabel(state.date) + " 요약" }),
        button("새로고침", () => { try { core.clearQueryCache(); } catch {} load(); }, "outline", { class: "btn btn-outline btn-sm" }),
      ]));
    } else {
      rootEl.appendChild(el("div", { class: "row" }, [
        button("◀ 이전날", () => { state.date = minusDay(state.date); load(); }, "outline", { class: "btn btn-outline btn-sm" }),
        el("strong", { class: "grow", style: { textAlign: "center" }, text: dayLabel(state.date) }),
        button("다음날 ▶", () => { state.date = plusDays(state.date, 1); load(); }, "outline", { class: "btn btn-outline btn-sm" }),
      ]));
      if (typeof onOpenPledges === "function") rootEl.appendChild(buildPledgeNoticeCard({ onOpen: onOpenPledges }));
    }
    if (state.message) rootEl.appendChild(banner(state.message, "error"));
    if (state.loading) { rootEl.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" })])); return; }

    const allActiveBranches = state.branches.filter((b) => b.active);
    if (state.branchFilter !== "all" && !allActiveBranches.some((b) => b.id === state.branchFilter)) state.branchFilter = "all";
    // v1.2.0: 본부·마스터 — 소팀 필터 칩 (전체 + 각 소팀명) · 전체 선택 시에도 소팀별 섹션으로 구분
    if (allActiveBranches.length > 1) {
      rootEl.appendChild(buildBranchFilterChips(allActiveBranches, state.branchFilter, (id) => { state.branchFilter = id; if (typeof opts.onBranchFilterChange === "function") opts.onBranchFilterChange(id); state.csvError = null; state.message = null; render(); }));
    }
    // v1.2.9: 절약 모드 상태 표시 — 접힌 소팀은 실시간 구독을 하지 않습니다
    if (allActiveBranches.length > 0) {
      const expandedIds = expandedBranchIds();
      rootEl.appendChild(el("div", { class: "small", id: "economy-mode-status", style: { marginBottom: "6px", fontWeight: "700", color: state.economy ? "var(--green)" : "var(--muted)" },
        text: state.economy
          ? `⚡ 절약 모드 ON — 펼친 소팀 ${expandedIds.length}/${allActiveBranches.length}곳만 실시간 구독 (접힌 소팀 ${allActiveBranches.length - expandedIds.length}곳 구독 안 함)`
          : `● 실시간 전체 구독 — 절약 모드 OFF (소팀 ${allActiveBranches.length}곳 모두 구독)` }));
    }
    // v1.2.8: 소팀 카드 아코디언 — 전체 펼치기/전체 접기 토글 (소팀이 2곳 이상이고 '전체' 볼 때)
    const allCollapsed = allActiveBranches.length > 0 && allActiveBranches.every((b) => state.collapsed.has(b.id));
    if (allActiveBranches.length > 1 && state.branchFilter === "all") {
      rootEl.appendChild(el("div", { class: "row row-between", style: { marginBottom: "8px" } }, [
        el("span", { class: "small muted", text: `소팀 ${allActiveBranches.length}곳 · 소팀 머리글을 눌러 접기/펼치기` }),
        button(allCollapsed ? "전체 펼치기" : "전체 접기", () => {
          if (allCollapsed) { for (const b of allActiveBranches) state.collapsed.delete(b.id); }
          else { for (const b of allActiveBranches) state.collapsed.add(b.id); }
          render();
        }, "outline", { class: "btn btn-outline btn-sm" }),
      ]));
    }
    const activeBranches = state.branchFilter === "all" ? allActiveBranches : allActiveBranches.filter((b) => b.id === state.branchFilter);
    const activeVehicles = activeBranches.flatMap((b) => (state.vehiclesByBranch.get(b.id) || []).filter((v) => v.active));
    const activeIds = new Set(activeVehicles.map((v) => v.id));
    const inspByVehicle = new Map();
    for (const insp of (state.inspections || [])) {
      if (!activeIds.has(insp.vehicleId)) continue;
      if (!inspByVehicle.has(insp.vehicleId)) inspByVehicle.set(insp.vehicleId, []);
      inspByVehicle.get(insp.vehicleId).push(insp);
    }
    const submittedIds = new Set();
    const receiptByVehicle = new Map(state.receipts.map((r) => [r.vehicleId, r]));
    const newsViewByVehicle = new Map((state.newsViews || []).map((n) => [n.vehicleId, n]));
    const subsAllByVehicle = groupSubmissionsByVehicle(state.submissions);
    // v1.2.32: 접힘 차량 카드 주간/야간 안전다짐 칩
    const pledgeMap = mapPledges((state.pledges || []).filter((p) => activeBranches.some((b) => b.id === p.branchId)));
    // v1.2.8: 상단 전체 제출 현황도 회차 기준 — 실제 미제출 회차가 있는 차량은 제출로 세지 않는다(모순 수정)
    // v1.2.10: 그날 이 차량 대상 스케줄이 0건이면 '미제출'이 아니라 '발송 알림 없음'(회색)으로 따로 집계
    // v1.2.18: 삭제된 회차의 예전 제출은 제외 — 현재 살아 있는 회차에 scheduleId 가 엄격히 짝지어진 제출만 인정
    let done = 0, noAlarm = 0;
    for (const v of activeVehicles) {
      const vRounds = roundsOfVehicle(v.branchId, state.date, v.id, state.schedules.get(v.branchId) || [], subsAllByVehicle.get(v.id) || []);
      const vst = roundStatusSummary(vRounds);
      if (vRounds.some((r) => r.submission)) submittedIds.add(v.id);
      if (!vRounds.length) { noAlarm += 1; continue; }
      if (vst.unsubmitted === 0 && vst.submittedAny > 0) done += 1;
    }
    // v1.2.34: 관리자(본부·마스터) 홈 화면 아이콘 배지 — 지금 불러온 오늘 데이터 기준 미제출 회차 + 현재 교대 오늘안전다짐 미작성(추가 읽기 0)
    try {
      if (state.date !== today()) {
        setManagerBadgeParts({ unsubmittedRounds: 0, missingPledges: 0, missingInspections: 0 });
      } else {
        const allVeh = allActiveBranches.flatMap((b) => (state.vehiclesByBranch.get(b.id) || []).filter((v) => v.active));
        const allPledgeMap = mapPledges(state.pledges || []);
        let unsubTotal = 0;
        const nowMs = Date.now();
        for (const v of allVeh) {
          const vRounds = roundsOfVehicle(v.branchId, state.date, v.id, state.schedules.get(v.branchId) || [], subsAllByVehicle.get(v.id) || [])
            .filter((r) => r.schedule && !r.isSubmitted && r.schedule.status === "sent");
          // v1.2.36: 주·야간 교대 시간 기준 배지 (주간 알림은 19:00까지 · 야간 알림은 07:00까지)
          unsubTotal += countBadgeUnsubmittedRounds(vRounds, nowMs, state.date);
        }
        const pr = pledgeRoundAt(new Date());
        let missPledge = 0;
        if (pr.shiftDate === state.date) {
          for (const v of allVeh) if (!allPledgeMap.get(`${v.branchId}_${v.id}_${pr.shiftDate}_${pr.shift}`)) missPledge += 1;
        }
        // v1.2.36: 정기점검 미제출 배지 (소화기 1·4·7·10월 1~10일 +1 · 블랙박스 15일~말일 +1)
        const missingInspections = countPendingInspectionBadgesForVehicles(state.inspections || [], allVeh, nowMs);
        setManagerBadgeParts({ unsubmittedRounds: unsubTotal, missingPledges: missPledge, missingInspections });
      }
      refreshAppBadge();
    } catch {}
    const total = activeVehicles.length;
    const targetTotal = total - noAlarm;
    const receivedCount = activeVehicles.filter((v) => receiptByVehicle.has(v.id)).length;
    const sentVehicleIds = activeVehicles.filter((v) => (state.schedules.get(v.branchId) || []).some((s) => s.isSent)).map((v) => v.id);
    const notReceived = sentVehicleIds.filter((id) => !receiptByVehicle.has(id) && !submittedIds.has(id)).length;
    const rate = targetTotal ? Math.round((done / targetTotal) * 100) : 0;

    // ---- v1.2.36: 현황 > 요약 모드 (KPI 3칸 + 오늘 날씨 1줄 + 오늘의 안전문화 + 소팀 요약 카드 · 차량 카드 0장) ----
    if (mode === "summary") {
      const allVeh = allActiveBranches.flatMap((b) => (state.vehiclesByBranch.get(b.id) || []).filter((v) => v.active));
      const pm = mapPledges(state.pledges || []);
      const pr = pledgeRoundAt(new Date());
      let pDone = 0, pTotal = 0;
      const shifts = (state.date === today() && pr.shiftDate === state.date) ? [pr.shift] : ["day", "night"];
      for (const v of allVeh) for (const sh of shifts) { pTotal += 1; if (pm.get(`${v.branchId}_${v.id}_${state.date}_${sh}`)) pDone += 1; }
      const outdatedAllS = allVeh.filter((v) => vehicleVersionInfo(v).outdated);
      const kpiHost = el("div", { class: "kpi-row", "data-kpi-row": "1" });
      const mkKpi = (key, label, value, subText, tone, onClick) => el("button", { type: "button", class: `kpi-box kpi-${tone}`, "data-kpi": key, on: { click: onClick } }, [
        el("span", { class: "kpi-label", text: label }), el("strong", { class: "kpi-value", text: value }), subText ? el("span", { class: "kpi-sub", text: subText }) : null,
      ]);
      kpiHost.appendChild(mkKpi("check", "안전체크", `${done}/${targetTotal}`, targetTotal && done < targetTotal ? `미제출 ${targetTotal - done}` : "", "check", () => { if (typeof opts.onOpenCheck === "function") opts.onOpenCheck(null); }));
      kpiHost.appendChild(mkKpi("pledge", "안전다짐", `${pDone}/${pTotal}`, pTotal && pDone < pTotal ? `미작성 ${pTotal - pDone}` : "", "pledge", () => { if (typeof onOpenPledges === "function") onOpenPledges(); }));
      const inspDoneS = allVeh.filter((v) => vehicleInspectionStatuses((state.inspections || []).filter((i) => i.vehicleId === v.id)).every((x) => x.status === "done")).length;
      const inspTotalS = allVeh.length;
      kpiHost.appendChild(mkKpi("inspect", "정기점검", `${inspDoneS}/${inspTotalS}`, inspTotalS && inspDoneS < inspTotalS ? `미완료 ${inspTotalS - inspDoneS}` : "", "inspect", () => { if (typeof opts.onOpenInspect === "function") opts.onOpenInspect(); }));
      rootEl.appendChild(kpiHost);

      // 구버전 N대 — 1대 이상 있을 때만 KPI 아래 얇은 1줄 배너 (0대면 완전히 숨김)
      if (outdatedAllS.length > 0) {
        rootEl.appendChild(el("div", { class: "card noti-update-bar outdated-banner", "data-outdated-banner": "1", style: { padding: "8px 12px", marginBottom: "8px" } }, [
          el("div", { class: "row row-between" }, [
            el("span", { class: "small", style: { fontWeight: "800", color: "var(--amber)" }, text: `구버전 ${outdatedAllS.length}대` }),
            button("알림 보내기", async () => {
              const labels = outdatedAllS.map((v) => vehicleTitle(v)).join(", ");
              const ok = await confirmDialog("구버전 업데이트 알림", `구버전 차량 ${outdatedAllS.length}대(${labels})에 최신 버전 업데이트 알림을 보냅니다. 다음 스케줄러 실행(1분 이내)에 1회 발송됩니다.`, { okLabel: "업데이트 알림 보내기" });
              if (!ok) return;
              const r = await core.requestManualUpdateNotice(outdatedAllS.map((v) => v.id), `${isMaster ? "마스터" : "본부 관리자"} ${session.name || ""}`.trim());
              if (r.ok) toast(`구버전 ${r.queued}대에 업데이트 알림을 요청했습니다. 다음 실행(1분 이내)에 1회 발송됩니다.`, "ok");
              else toast(r.message || "업데이트 알림을 요청하지 못했습니다.", "error");
            }, "tonal", { class: "btn btn-tonal btn-sm" }),
          ]),
        ]));
      }

      // v1.2.36(추가): 오늘 날씨 1줄 카드 — 대원 홈과 동일한 기존 GPS 날씨 모듈 재사용
      const weatherHost = el("div", { "data-admin-weather": "1" });
      const drawWeather = () => { clear(weatherHost); weatherHost.appendChild(weatherOneLineEl({ onDetail: openWeatherDetailModal })); };
      drawWeather();
      rootEl.appendChild(weatherHost);
      if (unsubWeather) { try { unsubWeather(); } catch {} }
      unsubWeather = onWeatherChange(() => { if (isAlive()) drawWeather(); });
      loadWeather().catch(() => {});

      rootEl.appendChild(buildSafetyCultureCard({ variant: "admin", compact: true, onGoNews: null }));

      if (!allActiveBranches.length) rootEl.appendChild(el("div", { class: "empty", text: "등록된 지사가 없습니다. [지사·소팀장] 탭에서 먼저 등록하세요." }));
      for (const branch of allActiveBranches) {
        const vehicles = (state.vehiclesByBranch.get(branch.id) || []).filter((v) => v.active);
        const branchSubs = state.submissions.filter((s) => s.branchId === branch.id);
        const subsByVehicle = groupSubmissionsByVehicle(branchSubs);
        const dayScheds = state.schedules.get(branch.id) || [];
        const brSum = branchRoundSummary(vehicles, { branchId: branch.id, date: state.date, schedules: dayScheds, submissionsByVehicle: subsByVehicle });
        const brBadge = branchStatusBadge(brSum, { hasSchedule: dayScheds.length > 0 });
        const openCheck = () => { if (typeof opts.onOpenCheck === "function") opts.onOpenCheck(branch.id); };
        rootEl.appendChild(card(
          el("div", { class: "row row-between", role: "button", tabindex: "0", style: { cursor: "pointer" }, on: { click: openCheck, keydown: (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); openCheck(); } } } }, [
            el("div", { class: "grow" }, [
              el("strong", { class: "title", style: { margin: 0 }, text: branch.displayTeamName }),
              el("div", { class: "small muted", text: `${vehicles.length}대 · 안전메시지 체크 ${brSum.doneSlots}/${brSum.sentSlots}회 완료 · 미제출 ${brSum.unsubmittedVehicles}대` }),
            ]),
            el("span", { class: `pill ${brBadge.cls}`, text: brBadge.text }),
          ]),
          el("div", { class: "mt6" }, [button("안전체크에서 보기 →", openCheck, "outline", { class: "btn btn-outline btn-sm btn-block" })]),
        ));
      }
      return;
    }

    const sum = card(
      el("div", { class: "row row-between" }, [
        el("div", { class: "title", style: { margin: 0 }, text: "전체 제출 현황" }),
        button("새로고침", () => { try { core.clearQueryCache(); } catch {} load(); }, "outline", { class: "btn btn-outline btn-sm" }),
      ]),
      el("div", { class: "small mt6", text: `${state.date} · 등록 차량 ${total}대 · 발송 대상 ${targetTotal}대 중 ${done}대 제출 (${rate}%)` }),
      el("div", { class: "progress" }, [el("div", { class: "progress-bar", style: { width: rate + "%" } })]),
      el("div", { class: "small muted", text: `미제출 ${targetTotal - done}대 · 발송 알림 없음 ${noAlarm}대 · 지사 ${activeBranches.length}곳` }),
      el("div", { class: "small muted", text: `가입 완료 ${activeVehicles.filter((v) => v.joinCompleted).length}대 · 미가입 ${activeVehicles.filter((v) => !v.joinCompleted).length}대 · 로그인 중 ${activeVehicles.filter((v) => v.isLoggedIn).length}대` }),
      el("div", { class: "mt6", style: { fontWeight: "800", color: "var(--royal)" }, text: `대상 ${total}대 · 수신 ${receivedCount}대 · 제출 ${done}대 · 미수신 ${notReceived}대` }),
      el("div", { class: "small muted", text: "수신 = 푸시 수신·알림 열람·체크리스트 화면 열기 기록 있음 / 미수신 = 발송 완료 후 수신 기록 없음(발송 전 소팀 제외)" }),
    );
    sum.appendChild(el("div", { class: "mt10" }, [csvBlock(activeBranches, activeVehicles)]));
    rootEl.appendChild(sum);

    // v1.2.31: 마스터·본부 수동 [🔄 업데이트 알림 보내기] — 현재 선택(소팀 필터 칩) 범위의 구버전 차량 전체에 일괄 요청
    const outdatedAll = activeVehicles.filter((v) => vehicleVersionInfo(v).outdated);
    const outdatedByBranch = activeBranches
      .map((b) => ({ b, n: (state.vehiclesByBranch.get(b.id) || []).filter((v) => v.active && vehicleVersionInfo(v).outdated).length }))
      .filter((x) => x.n > 0);
    if (activeBranches.length) {
      const scopeName = state.branchFilter === "all" ? "전체" : (activeBranches[0].displayTeamName || "선택 소팀");
      const scopePrefix = state.branchFilter === "all" ? "" : `${scopeName} `;
      const requestedBy = `${isMaster ? "마스터" : "본부 관리자"} ${session.name || ""}`.trim();
      const bar = el("div", { class: "card noti-update-bar", id: "manual-update-bar" }, [
        el("div", { class: "row row-between" }, [
          el("span", { class: "small", style: { fontWeight: "800", color: outdatedAll.length ? "var(--amber)" : "var(--muted)" }, text: outdatedAll.length ? `구버전 차량 ${outdatedAll.length}대 · 소팀 ${outdatedByBranch.length}곳` : "구버전 차량 없음 (모두 최신 버전)" }),
        ]),
        outdatedByBranch.length ? el("div", { class: "small muted mt6", text: "구버전 보유 소팀: " + outdatedByBranch.map((x) => `${x.b.displayTeamName} ${x.n}대`).join(" · ") + " — 위 소팀 필터 칩으로 소팀별 선택" }) : null,
        el("div", { class: "mt6" }, [button(
          `🔄 ${scopePrefix}구버전 전체 업데이트 알림 (${outdatedAll.length}대)`,
          async () => {
            if (!outdatedAll.length) { toast("업데이트 알림을 보낼 구버전 차량이 없습니다.", "info"); return; }
            const labels = outdatedAll.map((v) => vehicleTitle(v)).join(", ");
            const ok = await confirmDialog("구버전 전체 업데이트 알림", `${scopeName} 구버전 차량 ${outdatedAll.length}대(${labels})에 최신 버전 업데이트 알림을 보냅니다. 다음 스케줄러 실행(1분 이내)에 1회 발송됩니다.`, { okLabel: "업데이트 알림 보내기" });
            if (!ok) return;
            const r = await core.requestManualUpdateNotice(outdatedAll.map((v) => v.id), requestedBy);
            if (r.ok) toast(`구버전 ${r.queued}대에 업데이트 알림을 요청했습니다. 다음 실행(1분 이내)에 1회 발송됩니다.`, "ok");
            else toast(r.message || "업데이트 알림을 요청하지 못했습니다.", "error");
          },
          "tonal", { class: "btn btn-tonal btn-block v-manual-update-all", disabled: !outdatedAll.length },
        )]),
      ]);
      rootEl.appendChild(bar);
    }

    // v1.2.21: 차량 카드 컴팩트 아코디언 — 기본 접힘 요약 · [전체 펼치기]/[전체 접기]
    if (activeVehicles.length) {
      rootEl.appendChild(el("div", { class: "row row-between", style: { marginBottom: "8px" } }, [
        el("span", { class: "small muted", text: "차량 카드 ▼ 상세" }),
        el("div", { class: "row" }, [
          button("전체 펼치기", () => { setAllVehicleCardsExpanded(activeVehicles.map((v) => v.id), true); render(); }, "outline", { class: "btn btn-outline btn-sm" }),
          button("전체 접기", () => { setAllVehicleCardsExpanded(activeVehicles.map((v) => v.id), false); render(); }, "outline", { class: "btn btn-outline btn-sm" }),
        ]),
      ]));
    }

    if (!activeBranches.length) rootEl.appendChild(el("div", { class: "empty", text: "등록된 지사가 없습니다. [지사·소팀장] 탭에서 먼저 등록하세요." }));

    for (const branch of activeBranches) {
      const vehicles = (state.vehiclesByBranch.get(branch.id) || []).filter((v) => v.active);
      const branchSubs = state.submissions.filter((s) => s.branchId === branch.id);
      const subsByVehicle = groupSubmissionsByVehicle(branchSubs);
      const dayScheds = state.schedules.get(branch.id) || [];
      const sched = core.pickScheduleOnDate(dayScheds) || dayScheds[0] || null;
      // v1.2.8: 실제 회차 기준 상태 배지(미제출 N대 / 진행중 / 전원 제출 / 발송 전) — '전원 제출'과 '미제출 1' 모순 수정
      const brSum = branchRoundSummary(vehicles, { branchId: branch.id, date: state.date, schedules: dayScheds, submissionsByVehicle: subsByVehicle });
      const brBadge = branchStatusBadge(brSum, { hasSchedule: dayScheds.length > 0 });
      const collapsed = state.branchFilter === "all" && state.collapsed.has(branch.id);
      // v1.2.0: 소팀별 정기점검 요약 — 대상 N대 · 완료 X · 불량 Y · 미제출 Z
      let iDone = 0, iIssue = 0, iNone = 0;
      for (const v of vehicles) {
        const sts = vehicleInspectionStatuses(inspByVehicle.get(v.id) || []);
        if (sts.some((s) => s.status === "issue")) iIssue++;
        else if (sts.every((s) => s.status === "done")) iDone++;
        else iNone++;
      }
      const schedText = !sched ? "알림 일정 없음 (미발송)" : sched.isSent ? `알림 ${sched.time} 발송 완료` + (sched.sentAt ? " " + formatClock(sched.sentAt) : "") : sched.isMissed ? `알림 ${sched.time} 놓침` : `알림 ${sched.time} 예정 (아직 발송 전)`;
      const c = card();
      const toggle = () => { if (state.collapsed.has(branch.id)) state.collapsed.delete(branch.id); else state.collapsed.add(branch.id); render(); };
      const headMain = el("div", { class: "grow" }, [
        el("strong", { class: "title", style: { margin: 0 }, text: branch.displayTeamName }),
        el("div", { class: "small muted", text: branch.hasManager ? `소팀장 ${branch.managerDisplayTitle} · ${prettyPhone(branch.managerPhone || "")}` : "소팀장 미지정" }),
        el("div", { class: "branch-summary-row" }, [
          el("span", { class: "summary-badge", text: `정기점검 · 대상 ${vehicles.length}대 · 완료 ${iDone} · 불량 ${iIssue} · 미제출 ${iNone}` }),
        ]),
        el("div", { class: "small", style: { fontWeight: "700", color: sched && sched.isSent ? "var(--green)" : sched && sched.isMissed ? "var(--red)" : "var(--muted)" }, text: schedText }),
      ]);
      if (collapsed) {
        headMain.appendChild(el("div", { class: "small muted", style: { marginTop: "2px" }, text: `안전메시지 체크 ${brSum.doneSlots} / ${brSum.sentSlots}회 완료 · 미제출 ${brSum.unsubmittedVehicles}대 · 예정 ${brSum.pendingSlots}회` + (vehicles.length - brSum.targetVehicles > 0 ? ` · 발송 알림 없음 ${vehicles.length - brSum.targetVehicles}대` : "") }));
      }
      const head = el("div", {
        class: "branch-head", role: "button", tabindex: "0", "aria-expanded": collapsed ? "false" : "true",
        on: { click: toggle, keydown: (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); toggle(); } } },
      }, [
        headMain,
        el("div", { class: "branch-head-badges" }, [
          el("span", { class: `pill ${brBadge.cls}`, text: brBadge.text }),
          el("span", { class: "branch-arrow", text: collapsed ? "▼" : "▲", "aria-hidden": "true" }),
        ]),
      ]);
      c.appendChild(head);
      if (!collapsed) {
        c.appendChild(el("div", { class: "small muted", style: { marginTop: "4px" }, text: "정기점검(블랙박스·사다리 이번 달 · 소화기 이번 분기) 3종 모두 제출 시 '완료', 불량 1건 이상은 '불량'" }));
        c.appendChild(el("div", { class: "progress" }, [el("div", { class: "progress-bar", style: { width: (brSum.targetVehicles ? Math.round((brSum.submittedVehicles / brSum.targetVehicles) * 100) : 0) + "%" } }) ]));
        // v1.2.31: 소팀별 오늘의 알림 카드 — 기본 접힘 아코디언(본부·마스터도 동일)
        c.appendChild(el("div", { style: { marginTop: "8px" } }, [buildTodayNoticeAccordion(dayScheds, vehicles, {
          key: `admin:${branch.id}:${state.date}`,
          title: state.date === today() ? "오늘의 알림" : `${state.date}의 알림`,
          isToday: state.date === today(),
        })]));
        if (!vehicles.length) c.appendChild(el("div", { class: "empty", text: "등록된 차량이 없습니다." }));
        for (const v of [...vehicles].sort((a, b) => String(a.callsign).localeCompare(String(b.callsign)))) {
          const vCard = buildVehicleCardSections(v, {
            branchId: branch.id, date: state.date, branchName: branch.displayTeamName,
            schedules: dayScheds, submissions: subsByVehicle.get(v.id) || [],
            receipt: receiptByVehicle.get(v.id) || null,
            newsView: newsViewByVehicle.get(v.id) || null,
            inspections: inspByVehicle.get(v.id) || [],
            // v1.2.32: 접힘 카드 주간/야간 다짐 칩
            pledges: pledgesForVehicleDay(pledgeMap, branch.id, v.id, state.date),
            // v1.2.31: 개별 카드 [🔄 업데이트 알림 보내기] — 본부/마스터 요청자 표시
            requestedBy: `${isMaster ? "마스터" : "본부 관리자"} ${session.name || ""}`.trim(),
            session,
            // v1.2.20: 본부/마스터 [기기 초기화] — 1차량=1기기 고정 해제(다음 로그인 기기 1대로 재고정)
            onResetDevice: async (veh) => {
              if (!veh || !veh.boundDeviceId) return;
              const ok = await confirmDialog("기기 초기화", "이 차량의 기기 연결을 초기화합니다. 다음 로그인하는 기기 1대로 다시 고정됩니다.", { okLabel: "기기 초기화" });
              if (!ok) return;
              const r = await core.resetVehicleDevice(veh.id);
              if (!r.ok) { toast(r.message || "기기 초기화 실패", "error"); return; }
              toast("기기 연결을 초기화했습니다.", "ok");
              const list = state.vehiclesByBranch.get(branch.id) || [];
              const next = new Map(state.vehiclesByBranch);
              next.set(branch.id, list.map((x) => (x.id === veh.id ? { ...x, boundDeviceId: "", boundAt: null, isLoggedIn: false } : x)));
              state.vehiclesByBranch = next;
              render();
            },
          });
          c.appendChild(el("div", { class: "item" }, [vCard]));
        }
      }
      rootEl.appendChild(c);
    }
    syncLiveSubs();
  };
  await load();
  // v1.2.26: 정기점검 3종 실시간 구독 — 관리자·차량이 점검 기록을 삭제/제출/수정하면 현황 배지·소팀 요약(완료/불량/미제출) 즉시 갱신
  const unsubInsps = core.observeInspectionsForOverview(null, (list) => {
    if (!isAlive()) return;
    state.inspections = list || [];
    if (!state.loading) render();
  });
  // v1.2.9: 절약 모드 값 실시간 반영 — 다른 마스터·본부 기기에서 ON/OFF를 바꿔도 즉시 구독 방식이 바뀝니다.
  const unsubPolicy = core.observeSecurityPolicy((p) => {
    if (!isAlive()) return;
    const eco = p ? p.economyMode !== false : true;
    if (eco !== state.economy) { state.economy = eco; if (!state.loading) render(); }
  });
  return () => { try { unsubInsps(); } catch {} try { unsubPolicy(); } catch {} try { if (unsubWeather) unsubWeather(); } catch {} try { unsubWeather = null; } catch {} teardownLive(); };
}

/* ================= 지사·소팀장 ================= */
async function renderBranchesTab(host, { token, session, isMaster }) {
  const state = { branches: [], apkUrl: "", message: null, info: null, loading: true, apkSaving: false, token };
  const rootEl = el("div", {});
  host.appendChild(rootEl);
  let alive = true;
  // v1.2.16: 마스터/본부가 소팀장 PIN 4자리를 **방금 지정·저장한 직후** 초대 문자에 넣기 위한 메모리 평문 PIN (branchId → PIN).
  //  Firestore branches 에는 managerPinHash(SHA-256)만 저장되어 복원할 수 없으므로 이 탭이 살아 있는 동안(직후)에만 포함합니다.
  const pinMemo = new Map();

  const loadApk = async () => { state.apkUrl = await core.getApkDownloadUrl().catch(() => ""); };
  await loadApk();

  const render = () => {
    if (!alive || token !== state.token) return;
    clear(rootEl);
    if (state.message) rootEl.appendChild(banner(state.message, "error"));
    if (state.info) rootEl.appendChild(banner(state.info, "ok"));

    // APK 배포 링크
    const urlIn = textInput({ placeholder: "https://...", value: state.apkUrl });
    urlIn.addEventListener("input", () => { state.apkUrl = urlIn.value; });
    rootEl.appendChild(card(
      el("div", { class: "title", text: "APK 배포 링크 (가입·배포 문자에 자동 포함)" }),
      el("div", { class: "small muted mb6", text: "안드로이드 APK 직다운로드 주소입니다. 선택 페이지·아이폰 웹앱 주소는 문자에 자동으로 함께 들어갑니다." }),
      field("APK 다운로드 URL", urlIn),
      button(state.apkSaving ? "저장 중…" : "배포 링크 저장", async () => {
        state.apkSaving = true;
        const r = await core.saveApkDownloadUrl(state.apkUrl);
        state.apkSaving = false;
        if (r.ok) { state.info = "APK 다운로드 링크를 저장했습니다."; state.message = null; } else { state.message = r.message; state.info = null; }
        render();
      }, "primary", { class: "btn btn-primary" }),
    ));

    rootEl.appendChild(el("div", { class: "row row-between mt10" }, [
      el("div", { class: "grow" }, [
        el("div", { class: "title", style: { margin: 0 }, text: "지사 · 소팀장 권한" }),
        el("div", { class: "small muted", text: "소팀명 · 소팀장 이름 · 핸드폰번호를 등록하면 소팀장이 앱에서 신청 → 마스터 승인 후 권한이 켜집니다." }),
      ]),
      button("＋ 지사", () => openBranchDialog(null), "primary", { class: "btn btn-primary btn-sm" }),
    ]));

    if (state.loading) { rootEl.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" })])); return; }
    if (!state.branches.length) rootEl.appendChild(el("div", { class: "empty", text: "등록된 지사가 없습니다. [＋ 지사]를 눌러 소팀명과 소팀장 이름·핸드폰번호를 등록하세요." }));

    for (const branch of state.branches) {
      const statusPill = !branch.hasManager ? Pill.gray("미지정") : branch.isApproved ? Pill.green("승인됨") : branch.isRejected ? Pill.red("거절됨") : branch.isApprovalWaiting ? Pill.amber("승인 대기(신청함)") : Pill.amber("승인 대기(신청 전)");
      const c = card(el("div", { class: "row row-between" }, [
        el("div", { class: "grow" }, [
          el("strong", { class: "title", style: { margin: 0 }, text: branch.displayTeamName }),
          branch.hasManager ? el("div", { class: "small", text: `소팀장 ${branch.managerDisplayTitle} · ${prettyPhone(branch.managerPhone || "")}` }) : el("div", { class: "small muted", text: "소팀장 미지정" }),
          !branch.active ? el("div", { class: "mt6" }, [Pill.gray("사용 안 함")]) : null,
        ]),
        statusPill,
      ]));
      if (branch.isApprovalWaiting) {
        c.appendChild(el("div", { class: "small mt6", style: { color: branch.requestPhoneMatches ? "var(--green)" : "var(--red)" }, text: `신청 번호 ${prettyPhone(branch.requestedPhone || "")} · ${branch.requestPhoneMatches ? "사전 등록 번호와 일치" : "사전 등록 번호와 불일치"} · 신청 ${formatStamp(branch.requestedAt)}` }));
      }
      if (branch.isApproved && branch.approvedAt) c.appendChild(el("div", { class: "small muted", text: "승인 " + formatStamp(branch.approvedAt) }));

      const row = el("div", { class: "row row-wrap mt10" });
      if (isMaster && branch.isApprovalWaiting) {
        row.appendChild(button("승인", async () => {
          const r = await core.approveManager(branch.id);
          if (r.ok) { toast("가입을 승인했습니다. 권한이 바로 켜집니다.", "ok"); state.info = `${branch.displayTeamName} 소팀장 가입을 승인했습니다.`; state.message = null; render(); }
          else { state.message = r.message; state.info = null; render(); }
        }, "primary", { class: "btn btn-primary btn-sm" }));
        row.appendChild(button("거절", async () => {
          const ok = await confirmDialog("가입 거절", `${branch.displayTeamName} 소팀장 신청을 거절할까요?`, { okLabel: "거절", danger: true });
          if (!ok) return;
          const r = await core.rejectManager(branch.id);
          if (r.ok) { state.info = "거절했습니다."; state.message = null; render(); } else { state.message = r.message; render(); }
        }, "outline", { class: "btn btn-outline btn-sm" }));
      }
      row.appendChild(button("수정", () => openBranchDialog(branch), "outline", { class: "btn btn-outline btn-sm" }));
      if (branch.hasManager) row.appendChild(button("배포 링크", () => openSendLinkModal({
        title: `${branch.displayTeamName} 소팀장 초대 링크`, phone: branch.managerPhone,
        // v1.2.16: 안드로이드·아이폰 방법을 한 번에 안내(링크 종류 칩 없음) · PIN은 방금 지정한 직후에만
        build: () => buildManagerMessage(branch.displayTeamName, branch.managerDisplayTitle, branch.managerPhone, pinMemo.get(branch.id) || null),
        kinds: [], initialKind: "manager",
      }), "tonal", { class: "btn btn-tonal btn-sm" }));
      row.appendChild(button("삭제", async () => {
        const ok = await confirmDialog("지사 삭제", `'${branch.displayTeamName}' 지사를 삭제할까요?\n등록된 소팀장 권한도 함께 해제됩니다.`, { okLabel: "삭제", danger: true });
        if (!ok) return;
        const r = await core.deleteBranch(branch.id);
        if (r.ok) { toast("지사를 삭제했습니다.", "ok"); state.info = "지사를 삭제했습니다."; state.message = null; render(); }
        else { state.message = r.message; state.info = null; render(); }
      }, "ghost", { class: "btn btn-ghost btn-sm", style: { color: "var(--red)" } }));
      c.appendChild(row);
      rootEl.appendChild(c);
    }
  };

  function openBranchDialog(branch) {
    let name = branch ? branch.name : "", title = branch ? branch.managerTitle : "", phone = branch ? prettyPhone(branch.managerPhone || "") : "", pin = "", active = branch ? branch.active : true;
    const errEl = el("div", { class: "banner banner-error", hidden: true });
    const nameIn = textInput({ placeholder: "예: 광주BP소팀, 남원BP소팀", maxlength: "40" }); nameIn.value = name; nameIn.addEventListener("input", () => { name = nameIn.value; });
    const titleIn = textInput({ placeholder: "예: 홍길동", maxlength: "30" }); titleIn.value = title; titleIn.addEventListener("input", () => { title = titleIn.value; });
    const phoneIn = el("input", { type: "tel", class: "input", placeholder: "010-1234-5678", inputmode: "tel" }); phoneIn.value = phone; phoneIn.addEventListener("input", () => { phone = phoneIn.value; });
    const pinIn = el("input", { type: "password", class: "input", inputmode: "numeric", maxlength: "4", placeholder: branch ? "변경할 때만 입력" : "선택 (없으면 비워두세요)" });
    pinIn.addEventListener("input", () => { pinIn.value = pinIn.value.replace(/\D/g, "").slice(0, 4); pin = pinIn.value; });
    const actChk = el("input", { type: "checkbox", checked: active }); actChk.addEventListener("change", () => { active = actChk.checked; });
    const body = el("div", {}, [
      field("① 소팀명 (필수)", nameIn, "DB branches.name — 예: 남원BP소팀"),
      field("② 소팀장 이름 (필수)", titleIn, "예: 홍길동"),
      field("③ 소팀장 핸드폰번호 (필수)", phoneIn, "번호를 비우고 저장하면 소팀장 권한이 회수됩니다."),
      field(branch ? "새 PIN 4자리 (변경 시에만)" : "PIN 4자리 (선택)", pinIn, "PIN은 저장 후 찾을 수 없으니 안전하게 전달하세요."),
      el("label", { class: "check-row" }, [actChk, el("span", { text: "사용 중 (끄면 이 지사는 발송 대상에서 제외)" })]),
      el("div", { class: "mt6" }, [errEl]),
    ]);
    showModal({
      title: branch ? "지사 · 소팀장 수정" : "지사 · 소팀장 등록",
      body,
      actions: [
        { label: "취소", kind: "outline" },
        { label: "저장", kind: "primary", onClick: async () => {
          const r = await core.saveBranch(branch ? branch.id : null, name, title, phone, pin, active);
          if (!r.ok) { errEl.textContent = r.message || "저장 실패"; errEl.hidden = false; return true; }
          // v1.2.16: 방금 지정한 PIN 평문(4자리)을 메모리에 보관 → 바로 이어서 [배포 링크]를 누르면 초대 문자에 포함
          const savedId = (r.branch && r.branch.id) || (branch && branch.id) || null;
          if (savedId) {
            if (!phone.trim()) pinMemo.delete(savedId);
            else if (pin) pinMemo.set(savedId, pin);
          }
          toast("저장했습니다.", "ok");
          state.info = "지사 정보를 저장했습니다. [배포 링크]로 소팀장에게 초대 문자를 보내세요."; state.message = null;
          render();
        } },
      ],
    });
  }

  const unsub = core.observeBranches((list) => { state.branches = list; state.loading = false; render(); });
  render();
  return () => { alive = false; try { unsub(); } catch {} };
}

/* ================= 본부 관리자 (최대 3명) ================= */
async function renderHqAdminsTab(host, { token, session, isMaster }) {
  const state = { admins: [], loading: true, message: null, info: null, token };
  const rootEl = el("div", {});
  host.appendChild(rootEl);
  let alive = true;
  let unsub = null;

  function openHqDialog(admin) {
    let name = admin ? admin.name : "", phone = admin ? prettyPhone(admin.phone) : "", pin = "";
    const errEl = el("div", { class: "banner banner-error", hidden: true });
    const nameIn = textInput({ placeholder: "예: 홍길동", maxlength: "30" }); nameIn.value = name; nameIn.addEventListener("input", () => { name = nameIn.value; });
    const phoneIn = el("input", { type: "tel", class: "input", placeholder: "010-1234-5678", inputmode: "tel" }); phoneIn.value = phone; phoneIn.disabled = !!admin; phoneIn.addEventListener("input", () => { phone = phoneIn.value; });
    const pinIn = el("input", { type: "password", class: "input", inputmode: "numeric", maxlength: "4", placeholder: admin ? "변경할 때만 입력" : "선택 (없으면 비워두세요)" });
    pinIn.addEventListener("input", () => { pinIn.value = pinIn.value.replace(/\D/g, "").slice(0, 4); pin = pinIn.value; });
    const body = el("div", {}, [
      field("이름 (필수)", nameIn),
      field("핸드폰번호 (필수)", phoneIn, admin ? "번호는 변경할 수 없습니다." : "핸드폰번호가 본부 관리자 문서 ID 입니다."),
      field("PIN 4자리 (선택)", pinIn),
      el("div", { class: "mt6" }, [errEl]),
    ]);
    showModal({
      title: admin ? "본부 관리자 수정" : "본부 관리자 추가",
      body,
      actions: [
        { label: "취소", kind: "outline" },
        { label: "저장", kind: "primary", onClick: async () => {
          const r = admin ? await core.updateHqAdmin(admin.phone, name, pin) : await core.addHqAdmin(name, phone, pin);
          if (!r.ok) { errEl.textContent = r.message || "저장 실패"; errEl.hidden = false; return true; }
          toast("저장했습니다.", "ok");
          state.info = admin ? "본부 관리자 정보를 수정했습니다." : "본부 관리자를 추가했습니다. [초대 링크 보내기]로 가입 안내를 보내세요.";
          state.message = null; render();
        } },
      ],
    });
  }

  const render = () => {
    if (!alive || token !== state.token) return;
    clear(rootEl);
    rootEl.appendChild(el("div", { class: "row row-between" }, [
      el("div", { class: "grow" }, [
        el("div", { class: "title", style: { margin: 0 }, text: "본부 관리자 (최대 3명)" }),
        el("div", { class: "small muted", text: `현재 ${state.admins.length}/3명 · 전체 지사·통계·체크리스트 관리 권한` + (isMaster ? " · 마스터가 이름+번호로 사전 등록 → 초대 → 가입 신청 → 승인" : "") }),
      ]),
      isMaster ? button("＋ 추가", () => openHqDialog(null), "primary", { class: "btn btn-primary btn-sm", disabled: state.admins.length >= 3 }) : null,
    ]));
    if (state.message) rootEl.appendChild(banner(state.message, "error"));
    if (state.info) rootEl.appendChild(banner(state.info, "ok"));
    if (state.loading) { rootEl.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" })])); return; }
    if (!state.admins.length) rootEl.appendChild(el("div", { class: "empty", text: "등록된 본부 관리자가 없습니다." }));

    for (const admin of state.admins) {
      const statusPill = admin.isApproved ? Pill.green("승인됨") : admin.isRejected ? Pill.red("거절됨") : admin.isApprovalWaiting ? Pill.amber("승인 대기(신청함)") : Pill.amber("승인 대기(신청 전)");
      const c = card(el("div", { class: "row row-between" }, [
        el("div", { class: "grow" }, [
          el("div", { class: "row row-wrap" }, [el("strong", { class: "title", style: { margin: 0 }, text: admin.name }), session.role === "hq" && admin.phone === session.phone ? Pill.blue("나") : null]),
          el("div", { class: "small muted", text: `${prettyPhone(admin.phone)} · PIN ${admin.pinHash ? "설정됨" : "없음"}` }),
        ]),
        statusPill,
      ]));
      if (admin.isApprovalWaiting) c.appendChild(el("div", { class: "small mt6", style: { color: admin.requestPhoneMatches ? "var(--green)" : "var(--red)" }, text: `신청 번호 ${prettyPhone(admin.requestedPhone || "")} · 사전 등록 번호와 ${admin.requestPhoneMatches ? "일치" : "불일치"} · 신청 ${formatStamp(admin.requestedAt)}` }));
      if (admin.isApproved && admin.approvedAt) c.appendChild(el("div", { class: "small muted", text: "승인 " + formatStamp(admin.approvedAt) }));
      if (isMaster) {
        const row = el("div", { class: "row row-wrap mt10" });
        if (admin.isApprovalWaiting) {
          row.appendChild(button("승인", async () => {
            const r = await core.approveHqAdmin(admin.phone);
            if (r.ok) { toast("승인했습니다.", "ok"); state.info = `${admin.name} 님의 가입을 승인했습니다.`; state.message = null; render(); }
            else { state.message = r.message; render(); }
          }, "primary", { class: "btn btn-primary btn-sm" }));
          row.appendChild(button("거절", async () => {
            const r = await core.rejectHqAdmin(admin.phone);
            if (r.ok) { state.info = "거절했습니다."; state.message = null; render(); } else { state.message = r.message; render(); }
          }, "outline", { class: "btn btn-outline btn-sm" }));
        }
        row.appendChild(button("수정", () => openHqDialog(admin), "outline", { class: "btn btn-outline btn-sm" }));
        row.appendChild(button("초대 링크 보내기", () => openSendLinkModal({
          title: `${admin.name} 본부 관리자 초대 링크`, phone: admin.phone,
          build: (kind, apkUrl) => buildHqMessage(admin.name, admin.phone, apkUrl, kind),
        }), "tonal", { class: "btn btn-tonal btn-sm" }));
        row.appendChild(button("삭제", async () => {
          const ok = await confirmDialog("본부 관리자 삭제", `'${admin.name}' 본부 관리자를 삭제할까요?`, { okLabel: "삭제", danger: true });
          if (!ok) return;
          const r = await core.removeHqAdmin(admin.phone, session.phone);
          if (r.ok) { toast("삭제했습니다.", "ok"); state.info = "삭제했습니다."; state.message = null; render(); }
          else { state.message = r.message; render(); }
        }, "ghost", { class: "btn btn-ghost btn-sm", style: { color: "var(--red)" } }));
        c.appendChild(row);
      }
      rootEl.appendChild(c);
    }
    rootEl.appendChild(el("div", { class: "small muted mt10", text: isMaster ? "개발자 마스터 계정은 Firebase 콘솔의 system_config/master_admin 문서에서 관리합니다." : "본부 관리자 등록·초대·승인은 마스터만 할 수 있습니다." }));
  };
  unsub = core.observeHqAdmins((list) => { state.admins = list; state.loading = false; render(); });
  render();
  return () => { alive = false; try { if (unsub) unsub(); } catch {} };
}

/* ================= 발송 로그 (마스터) ================= */
async function renderPushLogsTab(host) {
  host.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" })]));
  const logs = await core.listPushLogs(30).catch(() => null);
  clear(host);
  host.appendChild(el("div", { class: "title", text: "푸시 발송 로그 (최근 30건)" }));
  if (logs == null) { host.appendChild(banner("발송 로그를 불러오지 못했습니다.", "error")); return null; }
  if (!logs.length) host.appendChild(el("div", { class: "empty", text: "발송 기록이 없습니다." }));
  for (const l of logs) {
    host.appendChild(card(
      el("div", { class: "row row-between" }, [
        el("strong", { text: `${l.date || "-"} ${l.time || ""}` }),
        l.status === "sent" || l.status === "success" ? Pill.green(l.status) : Pill.gray(l.status || "-"),
      ]),
      el("div", { class: "small muted mt6", text: `대상 ${l.targetCount}대 · 성공 ${l.sentCount} · 실패 ${l.failedCount}` + (l.webTargetCount > 0 ? ` · 웹푸시 대상 ${l.webTargetCount}/성공 ${l.webSentCount}` : "") + ` · 안전 문구 ${l.messageCount}개` }),
      l.safetyMessage ? el("div", { class: "small", text: l.safetyMessage + (l.messageCount > 1 ? ` 외 ${l.messageCount - 1}건` : "") }) : null,
      l.note ? el("div", { class: "small muted", text: l.note }) : null,
    ));
  }
  return null;
}

/* ================= 배포 관리 (마스터) ================= */
async function renderAppReleaseTab(host) {
  host.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" })]));
  const info = await core.getAppRelease().catch(() => null);
  clear(host);
  host.appendChild(el("div", { class: "title", text: "앱 배포 관리 (system_config/app_release)" }));
  host.appendChild(el("div", { class: "small muted mb6", text: "새 APK 를 올리고 버전 숫자·링크를 바꾸면 모든 안드로이드 폰에 업데이트 안내가 즉시 뜹니다. updatedAt 은 항상 숫자(밀리초)로 저장됩니다." }));
  if (info) {
    host.appendChild(card(
      el("div", { class: "small muted", text: "현재 배포 정보" }),
      el("div", { class: "kv" }, [el("span", { class: "k", text: "버전" }), el("span", { class: "v", text: `${info.latestVersionName} (versionCode ${info.latestVersionCode})` })]),
      el("div", { class: "kv" }, [el("span", { class: "k", text: "최소 버전" }), el("span", { class: "v", text: String(info.minRequiredVersionCode) })]),
      el("div", { class: "kv" }, [el("span", { class: "k", text: "강제 업데이트" }), el("span", { class: "v", text: info.forceUpdate ? "켜짐" : "꺼짐" })]),
      el("div", { class: "kv" }, [el("span", { class: "k", text: "갱신 시각" }), el("span", { class: "v", text: formatStamp(info.updatedAt) + ` (${info.updatedAt == null ? "없음" : typeof info.updatedAt})` })]),
      el("div", { class: "kv" }, [el("span", { class: "k", text: "SHA-256" }), el("span", { class: "v small", text: info.sha256 || "-" })]),
    ));
  } else host.appendChild(banner("배포 정보를 불러오지 못했습니다.", "error"));

  const codeIn = el("input", { type: "number", class: "input", value: info ? String(info.latestVersionCode) : "", min: "1" });
  const nameIn = textInput({ placeholder: "예: 1.0.6", maxlength: "30" }); nameIn.value = info ? info.latestVersionName : "";
  const minIn = el("input", { type: "number", class: "input", value: info ? String(info.minRequiredVersionCode) : "1", min: "1" });
  const urlIn = textInput({ placeholder: "https://...apk", maxlength: "500", value: info ? info.apkDownloadUrl : "" });
  const shaIn = textInput({ placeholder: "64자리 16진수 (비워도 됨)", maxlength: "64", value: info ? info.sha256 : "" });
  const forceChk = el("input", { type: "checkbox", checked: info ? info.forceUpdate : false });
  const notesTa = textArea({ placeholder: "예: 권한 배포 링크에 안드로이드·아이폰 선택 다운로드 페이지 연결", maxlength: "1000" }); notesTa.value = info ? info.releaseNotes : "";
  const errEl = el("div", { class: "banner banner-error", hidden: true });
  const okEl = el("div", { class: "banner banner-ok", hidden: true });
  host.appendChild(card(
    el("div", { class: "title", text: "배포 정보 수정" }),
    el("div", { class: "row" }, [el("div", { class: "grow" }, [field("versionCode (정수)", codeIn)]), el("div", { class: "grow" }, [field("버전 이름", nameIn)])]),
    field("최소 요구 versionCode", minIn),
    field("APK 다운로드 URL (https)", urlIn),
    field("APK SHA-256 (소문자 hex)", shaIn),
    el("label", { class: "check-row" }, [forceChk, el("span", { text: "강제 업데이트 (닫기 불가)" })]),
    field("변경 사항 (releaseNotes)", notesTa),
    errEl, okEl,
    el("div", { class: "mt10" }, [button("배포 정보 저장", async () => {
      errEl.hidden = true; okEl.hidden = true;
      const r = await core.saveAppRelease({
        latestVersionCode: Number(codeIn.value), latestVersionName: nameIn.value, minRequiredVersionCode: Number(minIn.value) || 1,
        apkDownloadUrl: urlIn.value, sha256Hex: shaIn.value, forceUpdate: forceChk.checked, releaseNotes: notesTa.value,
      });
      if (r.ok) { okEl.textContent = "저장했습니다. (updatedAt 숫자로 기록됨)"; okEl.hidden = false; toast("배포 정보를 저장했습니다.", "ok"); }
      else { errEl.textContent = r.message || "저장 실패"; errEl.hidden = false; }
    }, "primary", { class: "btn btn-primary btn-block" })]),
  ));
  return null;
}
