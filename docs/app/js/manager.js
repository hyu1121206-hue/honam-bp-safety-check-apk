// 지사팀장(소팀장) 화면 — 오늘 현황 / 안전 점검스케줄(점검 항목 관리 포함) / 요청 리스트 / 차량 관리 / 정기점검 / 보안 잠금
import { MAX_SAFETY_MESSAGES, MAX_SAFETY_MESSAGE_LENGTH, DEFAULT_SAFETY_MESSAGES, QUICK_TIMES, seasonalSafetyTemplate } from "./config.js";
import {
  el, clear, card, banner, button, Pill, toast, showModal, confirmDialog, field, textInput,
  dayLabel, today, plusDays, minusDay, formatClock, formatStamp, prettyPhone, normalizePhone,
  isValidPhone, isValidDate, isValidTime, parseMinutes, nowMinutes, monthLabel, monthKey,
  plusMonths, daysOfMonth, buildPeriodCsv, periodFileName, downloadBlob, routeError,
  photoSrc, latestSubmissionByVehicle, groupSubmissionsByVehicle,
  newsViewBadge, newsViewRecentLine, vehicleTitle, joinDistinct,
} from "./util.js";
import * as core from "./core.js";
import { renderChecklistEditor, buildSafetyMessageEditor } from "./checklist.js";
import { renderSecurityBlocksTab } from "./security.js";
import { openSendLinkModal, buildVehicleMessage } from "./messages.js";
import { buildWebPushCard } from "./webpush.js";
import { renderInspectionAdminTab, buildVehicleInspectionBadges, vehicleInspectionStatuses } from "./inspection.js";
import { vehicleJoinPill, vehicleLoginPill, vehicleDevicePill, vehicleLoginMeta, loginLogButton } from "./loginlog.js";
import { roundsOfVehicle, roundStatusSummary, openRoundDetailModal } from "./rounds.js";
import { buildVehicleCardSections, setAllVehicleCardsExpanded, vehicleVersionInfo, buildTodayNoticeAccordion } from "./vehiclecard.js";
import { renderAdminNewsTab } from "./news.js";
import { renderDisasterTab } from "./disaster.js"; // v1.2.25: ⚠️ 중대재해 알림
import { renderUrgentSendTab, renderUrgentResultsTab } from "./urgent.js";
// v1.2.32: 오늘안전다짐(관리자 안내 박스 · 세부 탭 · 차량 카드 칩)
import { buildPledgeNoticeCard, renderPledgeAdminTab } from "./pledgeui.js";
import { mapPledges, pledgesForVehicleDay, pledgeRoundAt } from "./pledge.js";
import { buildBottomNav, buildSubTabs, attachSubTabSwipe } from "./nav.js";
// v1.2.35: 오늘의 안전문화 컴팩트 카드 (주간/야간 작성 시간 · 이달 정기점검 · 슬로건 · 뉴스 확인)
import { buildSafetyCultureCard } from "./safetyculture.js";
// v1.2.34: 홈 화면 아이콘 미확인 알림 배지
import { setBadgeCounter, clearBadgeCounter, refreshAppBadge, setManagerBadgeParts, getManagerBadgeCount, resetManagerBadgeParts, countBadgeUnsubmittedRounds, countPendingInspectionBadgesForVehicles } from "./badge.js";
// v1.2.36: 현황 > 요약 오늘 날씨 1줄 (기존 GPS 날씨 모듈 재사용 · 추가 비용 0원)
import { loadWeather, onWeatherChange, weatherOneLineEl, openWeatherDetailModal } from "./weather.js";

export async function renderManager(root, { session, onLogout }) {
  const branchId = session.branchId;
  // v1.2.27: 하단 내비 5탭 고정 + 상단 세부 탭 (현황 / 알림 / 점검 / 뉴스 / 관리) · 가로 스크롤 0
  // v1.2.35: 메뉴 정리 — 현황(오늘 현황·오늘안전다짐) / 알림(스케줄·긴급 발송·발송 내역) / 관리(차량 관리·보안 잠금)
  //  · 차량 관리: 현황 → 관리로 이동 · 요청 리스트 + 즉시발송처리 결과 → 발송 내역(상단 필터 칩 전체/점검 요청/긴급 결과)으로 통합
  const NAV_GROUPS = [
    { key: "status", label: "현황", subs: [{ key: "summary", label: "요약" }, { key: "check", label: "안전체크" }, { key: "pledges", label: "오늘안전다짐" }] },
    { key: "alert", label: "알림", subs: [{ key: "schedule", label: "안전 점검스케줄" }, { key: "urgentSend", label: "🚨 긴급 발송" }, { key: "history", label: "발송 내역" }] },
    { key: "inspect", label: "점검", subs: [{ key: "ladder", label: "사다리 점검" }, { key: "blackbox", label: "블랙박스 점검" }, { key: "extinguisher", label: "차량용 소화기 점검" }] },
    { key: "news", label: "뉴스", subs: [{ key: "news", label: "안전뉴스" }, { key: "disaster", label: "중대재해" }] },
    { key: "manage", label: "관리", subs: [{ key: "vehicles", label: "차량 관리" }, { key: "security", label: "보안 잠금" }] },
  ];
  // v1.2.36: 발송 내역 2탭 세그먼트 ("requests" 스케줄 발송 | "urgent" 긴급 발송)
  let historyFilter = "requests";
  // v1.2.36: 현황 > 안전체크 필터 칩 ("all" 전체 | "unsubmitted" 미제출 | "done" 완료)
  let checkFilter = "all";
  const groupOfSub = (k) => NAV_GROUPS.find((g) => g.subs.some((s) => s.key === k)) || NAV_GROUPS[0];
  // v1.2.25: 중대재해 알림 푸시 클릭(?go=disaster) → 뉴스 > [중대재해] 직행
  let initialSub = "summary";
  try { if (new URLSearchParams(location.search).get("go") === "disaster") initialSub = "disaster"; } catch {}
  let branch = null, loading = true, sub = initialSub, groupKey = groupOfSub(initialSub).key, lastPopupKey = null, renderedKey = "", tabToken = 0, tabCleanup = null;
  // v1.2.29: 오늘 현황 날짜 선택기에서 고른 날짜(기본 오늘 · null=오늘) — 상단 제출 현황·차량 카드·CSV 가 모두 이 날짜 기준
  let todayViewDate = null;
  // v1.2.29: 오늘 현황 엑셀 모드("daily"|"monthly") — 날짜를 바꿔 화면을 다시 그려도 고른 모드를 유지
  let todayCsvMode = "daily";
  const lastSubByGroup = { [groupKey]: sub };

  clear(root);
  const barTitle = el("div", { class: "bar-title", text: "호남안전ON · 지사팀장" });
  const barSub = el("div", { class: "bar-sub", text: session.name });
  // v1.2.35: 상단 파란 헤더 정리 — PIN 변경 · 로그아웃을 [더보기 ≡] 메뉴 1개로 (기능 접근 100% 동일)
  const pinBtn = el("button", { type: "button", class: "more-item", role: "menuitem", text: "PIN 변경", hidden: true, on: { click: () => { pinMenuOpen(false); if (branch) openPinDialog(branch); } } });
  const logoutBtn = el("button", { type: "button", class: "more-item", role: "menuitem", text: "로그아웃", on: { click: () => { pinMenuOpen(false); onLogout(); } } });
  const moreMenu = el("div", { class: "more-menu", role: "menu", hidden: true }, [pinBtn, logoutBtn]);
  const moreBtn = el("button", { type: "button", class: "bar-btn bar-more-btn", text: "≡", "aria-label": "더보기 메뉴", "aria-haspopup": "menu", "aria-expanded": "false" });
  function pinMenuOpen(open) {
    moreMenu.hidden = !open;
    moreBtn.setAttribute("aria-expanded", open ? "true" : "false");
  }
  moreBtn.addEventListener("click", (e) => { e.stopPropagation(); pinMenuOpen(moreMenu.hidden); });
  moreMenu.addEventListener("click", (e) => e.stopPropagation());
  const closeMoreOnDoc = () => { if (!moreMenu.hidden) pinMenuOpen(false); };
  if (typeof document !== "undefined") document.addEventListener("click", closeMoreOnDoc);
  const bar = el("header", { class: "app-bar app-bar-more" }, [
    el("div", { class: "bar-text" }, [barTitle, barSub]),
    moreBtn, moreMenu,
  ]);
  const tabsEl = el("div", { hidden: true });
  const contentEl = el("div", { class: "page page-with-bottomnav" });
  const bottomHost = el("div", { hidden: true });
  root.appendChild(bar); root.appendChild(tabsEl); root.appendChild(contentEl); root.appendChild(bottomHost);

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
    // v1.2.34: 중대재해 탭을 떠나면 새 중대재해 알림 배지 몫을 0으로
    try { if (sub === "disaster") { setManagerBadgeParts({ newDisasterAlerts: 0 }); refreshAppBadge(); } } catch {}
    groupKey = k;
    const g = NAV_GROUPS.find((x) => x.key === k) || NAV_GROUPS[0];
    sub = lastSubByGroup[k] || g.subs[0].key;
    lastSubByGroup[k] = sub;
    renderedKey = "";
    onBranchUpdate();
  }
  function selectSub(k) {
    if (k === sub) return;
    try { if (sub === "disaster") { setManagerBadgeParts({ newDisasterAlerts: 0 }); refreshAppBadge(); } } catch {}
    sub = k;
    lastSubByGroup[groupKey] = k;
    renderedKey = "";
    onBranchUpdate();
  }

  if (!branchId) {
    contentEl.appendChild(card(el("p", { text: "지사 정보가 연결되어 있지 않습니다.\n마스터에게 지사팀장 권한을 다시 요청하세요." }), button("로그아웃", onLogout, "primary", { class: "btn btn-primary btn-block" })));
    return () => {};
  }

  // v1.2.34: 홈 화면 아이콘 미확인 알림 배지 — 지금 불러온 데이터 기준(추가 Firestore 읽기 0)
  const managerBadgeCounter = () => getManagerBadgeCount();
  setBadgeCounter(managerBadgeCounter);

  // v1.2.31: 세부 탭 좌우 스와이프 전환 (현황·알림·점검·뉴스 그룹의 2개 이상 세부 탭)
  const detachSubTabSwipe = attachSubTabSwipe(root, {
    getSubs: () => (NAV_GROUPS.find((x) => x.key === groupKey) || NAV_GROUPS[0]).subs,
    getActiveKey: () => sub,
    onSelect: (k) => selectSub(k),
  });

  async function renderTabContent() {
    if (tabCleanup) { try { tabCleanup(); } catch {} tabCleanup = null; }
    if (sub !== "check") { todayViewDate = null; todayCsvMode = "daily"; } // v1.2.36: 안전체크 탭을 떠나면 날짜·엑셀 모드는 기본값으로 초기화
    clear(contentEl);
    const token = ++tabToken;
    let cleanup = null;
    if (sub === "summary") cleanup = await renderSummaryTab(contentEl, token);
    else if (sub === "check") cleanup = await renderCheckTab(contentEl, token);
    else if (sub === "schedule") await renderScheduleTab(contentEl, token, goRequestsTab);
    else if (sub === "requests") cleanup = await renderRequestsTab(contentEl, token);
    else if (sub === "history") cleanup = await renderHistoryTab(contentEl, token);
    else if (sub === "urgentSend") cleanup = await renderUrgentSendTab(contentEl, { session, onlyBranchId: branchId, isAlive: () => token === tabToken });
    else if (sub === "urgentResults") cleanup = await renderUrgentResultsTab(contentEl, { session, onlyBranchId: branchId, isAlive: () => token === tabToken });
    else if (sub === "vehicles") cleanup = await renderVehiclesTab(contentEl, token);
    else if (sub === "pledges") cleanup = await renderPledgeAdminTab(contentEl, { isAlive: () => token === tabToken, onlyBranchId: branchId, branch });
    else if (sub === "blackbox" || sub === "ladder" || sub === "extinguisher") cleanup = await renderInspectionAdminTab(contentEl, { token, isAlive: () => token === tabToken, type: sub, onlyBranchId: branchId, branch, session, onReplyChanged: () => { renderedKey = ""; onBranchUpdate(); } });
    else if (sub === "news") cleanup = await renderAdminNewsTab(contentEl, { isAlive: () => token === tabToken });
    else if (sub === "disaster") await renderDisasterTab(contentEl, { isAlive: () => token === tabToken });
    else await renderSecurityBlocksTab(contentEl, { session, isAlive: () => token === tabToken });
    if (token === tabToken && typeof cleanup === "function") tabCleanup = cleanup;
  }

  // v1.2.6: 스케줄 등록 성공 → 성공 토스트와 함께 [요청 리스트] 탭으로 자동 이동
  function goRequestsTab() {
    groupKey = "alert"; sub = "history"; lastSubByGroup.alert = "history"; historyFilter = "requests";
    renderedKey = "";
    onBranchUpdate();
  }

  // v1.2.36: 알림 > 발송 내역 — [스케줄 발송] | [긴급 발송] 2탭(세그먼트) + 긴급 발송 미확인 숫자 배지
  async function renderHistoryTab(host, token) {
    const pendingUrgent = await core.countPendingUrgentOnDate(today(), branchId).catch(() => 0);
    if (token !== tabToken) return;
    const seg = el("div", { class: "seg-tabs", role: "tablist", "aria-label": "발송 내역 2탭" });
    for (const [k, lb] of [["requests", "스케줄 발송"], ["urgent", "긴급 발송"]]) {
      const btn = el("button", {
        type: "button", class: `seg-tab${historyFilter === k ? " selected" : ""}`, "data-history-filter": k,
        "aria-selected": historyFilter === k ? "true" : "false",
        on: { click: () => { if (historyFilter === k) return; historyFilter = k; renderedKey = ""; onBranchUpdate(); } },
      }, [el("span", { text: lb })]);
      if (k === "urgent" && pendingUrgent > 0) btn.appendChild(el("span", { class: "seg-badge", text: String(pendingUrgent), "data-urgent-pending": String(pendingUrgent) }));
      seg.appendChild(btn);
    }
    host.appendChild(seg);
    const cleanups = [];
    if (historyFilter === "requests") {
      const c = await renderRequestsTab(host, token);
      if (typeof c === "function") cleanups.push(c);
    } else {
      const c = await renderUrgentResultsTab(host, { session, onlyBranchId: branchId, isAlive: () => token === tabToken });
      if (typeof c === "function") cleanups.push(c);
    }
    return () => { for (const c of cleanups) { try { c(); } catch {} } };
  }

  function showReapprovalModal(b) {
    const waiting = b.isApprovalWaiting;
    const body = el("div", {}, [
      el("div", { class: "row row-wrap mb6" }, [el("strong", { text: b.displayTeamName }), waiting ? Pill.amber("승인 대기(신청함)") : (b.isRejected ? Pill.red("거절됨") : Pill.amber("승인 대기(신청 전)"))]),
      el("p", { class: "pre", text: b.isRejected
        ? "지사·소팀장 정보가 변경되었거나 마스터 승인이 해제되었습니다.\n아래 [재승인 요청하기] 버튼을 눌러 마스터 승인을 받아 주세요."
        : waiting
          ? "재승인 요청이 접수되어 마스터 승인 대기 중입니다.\n마스터가 승인하면 화면이 바로 열립니다."
          : "아직 마스터 승인 전입니다.\n아래 [재승인 요청하기] 버튼을 눌러 마스터 승인을 받아 주세요." }),
      !waiting ? el("p", { class: "small muted", text: "마스터가 [지사·소팀장] 화면에서 승인하면 바로 사용할 수 있습니다." }) : null,
    ]);
    const actions = [];
    if (!waiting) {
      actions.push({ label: "재승인 요청하기", kind: "primary", onClick: async () => {
        const r = await core.requestBranchApproval(b.id, session.phone);
        if (r.ok) toast("재승인 요청을 보냈습니다. 마스터 승인을 기다려 주세요.", "ok");
        else toast(r.message || "재승인 요청에 실패했습니다.", "error");
      } });
    }
    actions.push({ label: waiting ? "확인" : "닫기", kind: "outline" });
    showModal({ title: "마스터 재승인이 필요합니다", body, actions });
  }

  function renderPending(b) {
    clear(contentEl);
    contentEl.appendChild(banner("마스터 재승인이 필요합니다. 승인되면 화면이 바로 열립니다.", "info"));
    contentEl.appendChild(card(
      el("div", { class: "title", text: b.displayTeamName + " · " + (b.isRejected ? "신청 거절" : "승인 대기") }),
      el("div", { class: "small muted", text: joinDistinct(b.managerDisplayTitle, prettyPhone(session.phone)) }),
      el("hr", { class: "divider" }),
      el("div", { class: "kv" }, [el("span", { class: "k", text: "상태" }), el("span", { class: "v" }, [b.isRejected ? Pill.red("거절됨 — 재승인 요청 필요") : (b.isApprovalWaiting ? Pill.amber("승인 대기(신청함)") : Pill.amber("승인 대기(신청 전)"))])]),
      b.isApprovalWaiting ? el("div", { class: "kv" }, [el("span", { class: "k", text: "신청 시각" }), el("span", { class: "v", text: formatStamp(b.requestedAt) })]) : null,
      el("div", { class: "small muted mt10", text: b.isRejected
        ? "지사·소팀장 정보가 변경되었거나 마스터 승인이 해제되었습니다. 아래 [재승인 요청하기] 버튼을 눌러 마스터 승인을 받아 주세요."
        : "소팀장 권한은 마스터가 승인해야 켜집니다. 아래 [재승인 요청하기] 버튼을 눌러 주세요." }),
      el("div", { class: "mt10" }, [
        button(b.isApprovalWaiting ? "재승인 요청 다시 보내기" : "재승인 요청하기", async () => {
          const r = await core.requestBranchApproval(b.id, session.phone);
          if (r.ok) toast("재승인 요청을 보냈습니다. 마스터 승인을 기다려 주세요.", "ok");
          else toast(r.message || "재승인 요청에 실패했습니다.", "error");
        }, "primary", { class: "btn btn-primary btn-block btn-big" }),
      ]),
    ));
    contentEl.appendChild(el("div", { class: "small muted", style: { textAlign: "center" }, text: "승인 대기 중에는 차량 등록·알림 설정을 사용할 수 없습니다." }));
  }

  function openPinDialog(b) {
    const hasPin = !!b.managerPinHash;
    let cur = "", n1 = "", n2 = "";
    const mkPin = (setter, placeholder) => {
      const i = el("input", { type: "password", class: "input", inputmode: "numeric", maxlength: "4", autocomplete: "off", placeholder: placeholder || "숫자 4자리" });
      i.addEventListener("input", () => { i.value = i.value.replace(/\D/g, "").slice(0, 4); setter(i.value); });
      return i;
    };
    const curIn = mkPin((v) => { cur = v; });
    const n1In = mkPin((v) => { n1 = v; });
    const n2In = mkPin((v) => { n2 = v; });
    const errEl = el("div", { class: "banner banner-error", hidden: true });
    const body = el("div", {}, [
      el("div", { class: "small muted mb6 pre", text: hasPin ? "현재 PIN을 확인한 뒤 새 PIN으로 변경합니다.\nPIN은 SHA-256 해시로만 저장되며 평문은 저장되지 않습니다." : "아직 PIN이 설정되지 않았습니다. 새 PIN만 입력하면 바로 설정됩니다." }),
      hasPin ? field("현재 PIN 4자리", curIn) : null,
      field("새 PIN 4자리", n1In),
      field("새 PIN 확인", n2In),
      el("div", { class: "mt6" }, [errEl]),
    ]);
    showModal({
      title: "내 PIN 변경",
      body,
      actions: [
        { label: "취소", kind: "outline" },
        { label: "저장", kind: "primary", onClick: async () => {
          const showErr = (t) => { errEl.textContent = t; errEl.hidden = false; return true; };
          if (hasPin && !/^\d{4}$/.test(cur)) return showErr("현재 PIN 4자리를 입력하세요.");
          if (!/^\d{4}$/.test(n1)) return showErr("새 PIN은 숫자 4자리로 입력하세요.");
          if (n1 !== n2) return showErr("새 PIN과 새 PIN 확인이 일치하지 않습니다.");
          if (hasPin && n1 === cur) return showErr("현재 PIN과 다른 새 PIN을 입력하세요.");
          const r = await core.changeManagerPin(b.id, cur, n1);
          if (!r.ok) return showErr(r.message || "PIN 변경에 실패했습니다.");
          toast("PIN을 변경했습니다. 다음 로그인부터 새 PIN을 입력하세요.", "ok");
        } },
      ],
    });
  }

  function onBranchUpdate() {
    if (loading) { clear(contentEl); contentEl.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" }), "불러오는 중…"])); return; }
    if (!branch) {
      clear(contentEl); tabsEl.hidden = true; bottomHost.hidden = true;
      contentEl.appendChild(card(el("p", { text: "지사 정보를 찾을 수 없습니다. 마스터에게 문의하세요." }), button("로그아웃", onLogout, "primary", { class: "btn btn-primary btn-block" })));
      return;
    }
    barTitle.textContent = `${branch.displayTeamName} · 안전체크`;
    barSub.textContent = joinDistinct(branch.managerDisplayTitle, session.name);
    pinBtn.hidden = !branch.isApproved;

    if (!branch.isApproved) {
      tabsEl.hidden = true; bottomHost.hidden = true;
      const key = `${branch.approvalStatus}|${branch.requestedAt}|${branch.approvedAt}`;
      const sameKey = renderedKey === "pending|" + key;
      if (!sameKey) { renderPending(branch); renderedKey = "pending|" + key; }
      if (lastPopupKey !== key) { lastPopupKey = key; showReapprovalModal(branch); }
      return;
    }
    // 승인됨
    const key = `approved|${groupKey}|${sub}|${branch.managerDisplayTitle}|${branch.managerPhone}|${branch.displayTeamName}`;
    tabsEl.hidden = false; bottomHost.hidden = false;
    renderTabs();
    renderBottomNav();
    if (renderedKey === key) return;
    renderedKey = key;
    lastPopupKey = null;
    renderTabContent();
  }

  /* ================= 탭 1: 현황 — v1.2.36 소분류 3개 (요약 · 안전체크 · 오늘안전다짐) =================
   *  · 요약: KPI 3칸(안전체크·안전다짐·구버전) + 오늘 날씨 1줄 + 오늘의 알림 1줄 접힘 + 오늘의 안전문화 (차량 카드 0장)
   *  · 안전체크: 날짜 선택기 + 일별/월별 엑셀 + 필터 칩(미제출/완료/전체) + 깔끔한 접힘 차량 카드(회차별 표시)
   *  · 오늘안전다짐: 기존 탭 유지 */
  async function loadBranchDayData(viewDate) {
    const [vehicles, subs, schedules, newsViews, inspections, receipts, pledges] = await Promise.all([
      core.listVehicles(branchId).catch(() => []),
      core.listSubmissionsOfBranchOnDate(branchId, viewDate).catch(() => []),
      core.listSchedulesOnDate(branchId, viewDate).catch(() => []),
      core.listNewsViewsOnDate(viewDate, branchId).catch(() => []),
      core.listInspectionsForOverview(branchId).catch(() => []),
      core.listPushReceiptsOfBranchOnDate(branchId, viewDate).catch(() => []),
      core.listPledgesOfBranchOnDate(branchId, viewDate).catch(() => []),
    ]);
    return {
      vehicles: (vehicles || []).filter((v) => v.active),
      subs: subs || [],
      schedules: (schedules || []).slice().sort((a, b) => String(a.time).localeCompare(String(b.time))),
      newsViews: newsViews || [],
      inspections: inspections || [],
      receipts: receipts || [],
      pledges: pledges || [],
    };
  }

  function dayStats(vehicles, subs, schedules, viewDate, pledges, inspections, nowMs = Date.now()) {
    const subsByVehicle = groupSubmissionsByVehicle(subs);
    const byVehicle = new Map();
    let doneV = 0, targetV = 0, unsubmittedV = 0, noAlarmV = 0;
    for (const v of vehicles) {
      const vRounds = roundsOfVehicle(branchId, viewDate, v.id, schedules, subsByVehicle.get(v.id) || []);
      const vst = roundStatusSummary(vRounds);
      let status = "none";
      if (vRounds.length) {
        targetV += 1;
        if (vst.unsubmitted > 0) { status = "unsubmitted"; unsubmittedV += 1; }
        else if (vst.submittedAny > 0) { status = "done"; doneV += 1; }
        else status = "pending";
      } else noAlarmV += 1;
      byVehicle.set(v.id, { rounds: vRounds, st: vst, status });
    }
    const outdated = vehicles.filter((v) => vehicleVersionInfo(v).outdated);
    const roundNow = pledgeRoundAt(new Date(nowMs));
    const pm = mapPledges(pledges);
    let pledgeDone = 0, pledgeTotal = 0;
    const shifts = (viewDate === today() && roundNow.shiftDate === viewDate) ? [roundNow.shift] : ["day", "night"];
    for (const v of vehicles) for (const sh of shifts) { pledgeTotal += 1; if (pm.get(`${branchId}_${v.id}_${viewDate}_${sh}`)) pledgeDone += 1; }
    const missingInspections = viewDate === today() ? countPendingInspectionBadgesForVehicles(inspections, vehicles, nowMs) : 0;
    return { doneV, targetV, unsubmittedV, noAlarmV, outdated, pledgeDone, pledgeTotal, missingInspections, byVehicle };
  }

  function applyManagerBadge(stats, vehicles, pledges, viewDate, nowMs = Date.now()) {
    if (viewDate !== today()) {
      setManagerBadgeParts({ unsubmittedRounds: 0, missingPledges: 0, missingInspections: 0 });
      try { refreshAppBadge(); } catch {}
      return;
    }
    let unsubmittedRounds = 0;
    for (const v of vehicles) {
      const info = stats.byVehicle.get(v.id);
      if (!info) continue;
      const sentRounds = info.rounds.filter((r) => r.schedule && !r.isSubmitted && r.schedule.status === "sent");
      unsubmittedRounds += countBadgeUnsubmittedRounds(sentRounds, nowMs, viewDate); // v1.2.36: 주·야간 교대 시간 기준(19:00/07:00 리셋)
    }
    const round = pledgeRoundAt(new Date(nowMs));
    let missingPledges = 0;
    if (round.shiftDate === viewDate) {
      const pm = mapPledges(pledges);
      for (const v of vehicles) if (!pm.get(`${branchId}_${v.id}_${round.shiftDate}_${round.shift}`)) missingPledges += 1;
    }
    setManagerBadgeParts({ unsubmittedRounds, missingPledges, missingInspections: stats.missingInspections || 0 });
    try { refreshAppBadge(); } catch {}
  }

  function buildKpiButton(key, label, value, subText, tone, onClick) {
    return el("button", { type: "button", class: `kpi-box kpi-${tone}`, "data-kpi": key, on: { click: onClick } }, [
      el("span", { class: "kpi-label", text: label }),
      el("strong", { class: "kpi-value", text: value }),
      subText ? el("span", { class: "kpi-sub", text: subText }) : null,
    ]);
  }

  function confirmUpdateNotice(outdated, requestedBy) {
    if (!outdated.length) { toast("모든 차량이 최신 버전입니다.", "info"); return; }
    const labels = outdated.map((v) => vehicleTitle(v)).join(", ");
    confirmDialog("구버전 업데이트 알림", `구버전 차량 ${outdated.length}대(${labels})에 최신 버전 업데이트 알림을 보냅니다. 다음 스케줄러 실행(1분 이내)에 1회 발송됩니다.`, { okLabel: "업데이트 알림 보내기" }).then(async (ok) => {
      if (!ok) return;
      const r = await core.requestManualUpdateNotice(outdated.map((v) => v.id), requestedBy);
      if (r.ok) toast(`구버전 ${r.queued}대에 업데이트 알림을 요청했습니다. 다음 실행(1분 이내)에 1회 발송됩니다.`, "ok");
      else toast(r.message || "업데이트 알림을 요청하지 못했습니다.", "error");
    });
  }

  async function renderSummaryTab(host, token) {
    const t0 = today();
    let data = { vehicles: [], subs: [], schedules: [], newsViews: [], inspections: [], receipts: [], pledges: [] };
    let message = null;
    host.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" })]));
    try { data = await loadBranchDayData(t0); } catch (e) { message = routeError(e); }
    if (token !== tabToken) return;
    clear(host);
    const { vehicles, subs, schedules, inspections, pledges } = data;
    const stats = dayStats(vehicles, subs, schedules, t0, pledges, inspections);
    const requestedByText = () => (branch ? `${branch.displayTeamName} 소팀장 ${session.name || ""}`.trim() : (session.name || "소팀장"));

    host.appendChild(el("div", { class: "row row-between" }, [
      el("div", { class: "title", style: { margin: 0 }, text: dayLabel(t0) + " 요약" }),
      button("새로고침", () => { try { core.clearQueryCache(); } catch {} renderedKey = ""; onBranchUpdate(); }, "outline", { class: "btn btn-outline btn-sm" }),
    ]));
    if (message) host.appendChild(banner(message, "error"));

    // v1.2.36(추가 확정): KPI 3칸 — 안전체크(→안전체크 탭+미제출 필터) · 안전다짐(→오늘안전다짐 탭) · 정기점검(이달 정기점검 완료 현황 → 점검 탭)
    const kpiHost = el("div", { class: "kpi-row", "data-kpi-row": "1" });
    kpiHost.appendChild(buildKpiButton("check", "안전체크", `${stats.doneV}/${stats.targetV}`, stats.targetV && stats.doneV < stats.targetV ? `미제출 ${stats.targetV - stats.doneV}` : "", "check", () => { checkFilter = "unsubmitted"; selectSub("check"); }));
    kpiHost.appendChild(buildKpiButton("pledge", "안전다짐", `${stats.pledgeDone}/${stats.pledgeTotal}`, stats.pledgeTotal && stats.pledgeDone < stats.pledgeTotal ? `미작성 ${stats.pledgeTotal - stats.pledgeDone}` : "", "pledge", () => selectSub("pledges")));
    const inspDoneNow = vehicles.filter((v) => vehicleInspectionStatuses(inspections.filter((i) => i.vehicleId === v.id)).every((x) => x.status === "done")).length;
    const inspTotalNow = vehicles.length;
    kpiHost.appendChild(buildKpiButton("inspect", "정기점검", `${inspDoneNow}/${inspTotalNow}`, inspTotalNow && inspDoneNow < inspTotalNow ? `미완료 ${inspTotalNow - inspDoneNow}` : "", "inspect", () => selectGroup("inspect")));
    host.appendChild(kpiHost);

    // 구버전 N대 — 1대 이상 있을 때만 KPI 아래 얇은 1줄 배너 (0대면 완전히 숨김)
    if (stats.outdated.length > 0) {
      host.appendChild(el("div", { class: "card noti-update-bar outdated-banner", "data-outdated-banner": "1", style: { padding: "8px 12px", marginBottom: "8px" } }, [
        el("div", { class: "row row-between" }, [
          el("span", { class: "small", style: { fontWeight: "800", color: "var(--amber)" }, text: `구버전 ${stats.outdated.length}대` }),
          button("알림 보내기", () => confirmUpdateNotice(stats.outdated, requestedByText()), "tonal", { class: "btn btn-tonal btn-sm" }),
        ]),
      ]));
    }

    // v1.2.36(추가): 오늘 날씨 1줄 카드 — 대원 홈과 동일한 기존 GPS 날씨 모듈 재사용 (KPI 아래 · 안전문화 위)
    const weatherHost = el("div", { "data-admin-weather": "1" });
    const drawWeather = () => { clear(weatherHost); weatherHost.appendChild(weatherOneLineEl({ onDetail: openWeatherDetailModal })); };
    drawWeather();
    host.appendChild(weatherHost);
    const unsubWeather = onWeatherChange(() => { if (token === tabToken) drawWeather(); });
    loadWeather().catch(() => {});

    // 오늘의 알림 — 기본 1줄 접힘 (완료 X · 예정 Y ▾)
    host.appendChild(buildTodayNoticeAccordion(schedules, vehicles, { key: `manager:${branchId}:${t0}`, title: "오늘의 알림", isToday: true }));

    // 오늘의 안전문화 컴팩트 카드
    host.appendChild(buildSafetyCultureCard({ variant: "admin", compact: true, onGoNews: () => selectSub("news") }));

    applyManagerBadge(stats, vehicles, pledges, t0);
    return () => { try { unsubWeather(); } catch {} };
  }

  async function renderCheckTab(host, token) {
    const t0 = today();
    const viewDate = todayViewDate || t0;
    const isToday = viewDate === t0;
    const shortDay = dayLabel(viewDate).replace(/^(오늘|어제|내일) · /, "");
    const setViewDate = (d) => {
      const v = String(d || "").slice(0, 10);
      if (!v) return;
      todayViewDate = v === t0 ? null : v;
      renderedKey = "";
      onBranchUpdate();
    };
    let vehicles = [], subs = [], todaySchedules = [], newsViews = [], inspections = [], receipts = [], pledges = [];
    let message = null;
    host.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" })]));
    try {
      const d = await loadBranchDayData(viewDate);
      vehicles = d.vehicles; subs = d.subs; todaySchedules = d.schedules; newsViews = d.newsViews;
      inspections = d.inspections; receipts = d.receipts; pledges = d.pledges;
    } catch (e) { message = routeError(e); }
    if (token !== tabToken) return;
    clear(host);
    if (message) host.appendChild(banner(message, "error"));
    const newsViewMap = new Map((newsViews || []).map((n) => [n.vehicleId, n]));
    const requestedByText = () => (branch ? `${branch.displayTeamName} 소팀장 ${session.name || ""}`.trim() : (session.name || "소팀장"));

    host.appendChild(el("div", { class: "row row-between" }, [
      el("div", { class: "title", style: { margin: 0 }, text: dayLabel(viewDate) + " 안전체크" }),
      button("새로고침", () => { try { core.clearQueryCache(); } catch {} renderedKey = ""; onBranchUpdate(); }, "outline", { class: "btn btn-outline btn-sm" }),
    ]));

    // ---- 날짜 선택기 (◀ 이전날 · 오늘 · 다음날 ▶) ----
    host.appendChild(el("div", { class: "row mt6", style: { gap: "6px" } }, [
      button("◀ 이전날", () => setViewDate(minusDay(viewDate)), "outline", { class: "btn btn-outline btn-sm grow" }),
      button(isToday ? "오늘" : "오늘로", () => setViewDate(t0), isToday ? "tonal" : "outline", { class: "btn " + (isToday ? "btn-tonal" : "btn-outline") + " btn-sm grow", disabled: isToday }),
      button("다음날 ▶", () => { if (viewDate < t0) setViewDate(plusDays(viewDate, 1)); }, "outline", { class: "btn btn-outline btn-sm grow", disabled: viewDate >= t0 }),
    ]));

    // ---- 제출 현황 + 일별/월별 엑셀(CSV) ----
    const csvState = { mode: todayCsvMode, busy: false, error: null };
    const csvArea = el("div", {});
    const renderCsvArea = () => {
      clear(csvArea);
      csvArea.appendChild(el("div", { class: "wrap-gap" }, [
        el("button", { type: "button", class: `chip${csvState.mode === "daily" ? " selected" : ""}`, text: "일별 엑셀", on: { click: () => { csvState.mode = "daily"; todayCsvMode = "daily"; csvState.error = null; renderCsvArea(); } } }),
        el("button", { type: "button", class: `chip${csvState.mode === "monthly" ? " selected" : ""}`, text: "월별 엑셀", on: { click: () => { csvState.mode = "monthly"; todayCsvMode = "monthly"; csvState.error = null; renderCsvArea(); } } }),
      ]));
      if (csvState.mode === "monthly") {
        const curMonth = monthKey(viewDate), thisMonth = monthKey(t0);
        csvArea.appendChild(el("div", { class: "row mt6" }, [
          button("◀ 이전 달", () => setViewDate(plusMonths(viewDate, -1)), "outline", { class: "btn btn-outline btn-sm" }),
          el("strong", { class: "grow", style: { textAlign: "center" }, text: monthLabel(viewDate) }),
          button("다음 달 ▶", () => { if (curMonth < thisMonth) setViewDate(plusMonths(viewDate, 1)); }, "outline", { class: "btn btn-outline btn-sm", disabled: curMonth >= thisMonth }),
        ]));
      }
      csvArea.appendChild(el("div", { class: "mt6" }, [button(
        csvState.busy ? "엑셀(CSV) 만드는 중…" : (csvState.mode === "monthly" ? `${monthLabel(viewDate)} 월별 엑셀(CSV) 다운로드` : `${viewDate} 일별 엑셀(CSV) 다운로드`) + " · " + branch.displayTeamName,
        async () => {
          const monthly = csvState.mode === "monthly";
          const dates = monthly ? daysOfMonth(viewDate).filter((d) => d <= today()) : [viewDate];
          if (!dates.length) { csvState.error = "아직 데이터가 없는 달입니다. [이전 달]을 눌러 지난달을 선택하세요."; renderCsvArea(); return; }
          csvState.busy = true; csvState.error = null; renderCsvArea();
          try {
            const csvData = {};
            for (const d of dates) csvData[d] = await core.loadCsvDayData(d, [branch], branchId);
            const csv = buildPeriodCsv(dates, [branch], vehicles, csvData);
            const key = monthly ? monthKey(viewDate) : viewDate;
            downloadBlob(periodFileName(branch, key), csv);
            toast("엑셀(CSV) 파일을 만들었습니다.", "ok");
          } catch (e) { csvState.error = routeError(e); }
          csvState.busy = false; renderCsvArea();
        }, "outline", { class: "btn btn-outline btn-block" })]));
      if (csvState.error) csvArea.appendChild(banner(csvState.error, "error"));
    };
    const joinSummaryEl = el("div", { class: "small muted" });
    const sumTitleEl = el("strong");
    const sumBarEl = el("div", { class: "progress-bar", style: { width: "0%" } });
    const sumCard = card(sumTitleEl, el("div", { class: "progress" }, [sumBarEl]), joinSummaryEl);
    sumCard.appendChild(el("div", { class: "mt10" }, [csvArea]));
    renderCsvArea();
    host.appendChild(sumCard);

    // ---- 필터 칩: 미제출 N · 완료 N · 전체 N ----
    const filterHost = el("div", { class: "wrap-gap mt10", role: "tablist", "aria-label": "안전체크 필터" });
    host.appendChild(filterHost);

    const updateSummary = () => {
      let doneNow = 0, noAlarmNow = 0;
      for (const v of vehicles) {
        const vSubs = subs.filter((s) => s.vehicleId === v.id);
        const vRounds = roundsOfVehicle(branchId, viewDate, v.id, todaySchedules, vSubs);
        if (!vRounds.length) { noAlarmNow += 1; continue; }
        const vst = roundStatusSummary(vRounds);
        if (vst.unsubmitted === 0 && vst.submittedAny > 0) doneNow += 1;
      }
      const targetNow = vehicles.length - noAlarmNow;
      const pctNow = targetNow ? Math.round((doneNow / targetNow) * 100) : 0;
      sumTitleEl.textContent = (isToday ? "오늘 제출 현황" : `${shortDay} 제출 현황`) + `  ${doneNow}/${targetNow}` + (noAlarmNow ? ` · 발송 알림 없음 ${noAlarmNow}대` : "");
      sumBarEl.style.width = pctNow + "%";
      joinSummaryEl.textContent = `가입 완료 ${vehicles.filter((v) => v.joinCompleted).length}대 · 미가입 ${vehicles.filter((v) => !v.joinCompleted).length}대`;
    };

    const currentStats = () => dayStats(vehicles, subs, todaySchedules, viewDate, pledges, inspections);

    const drawFilterChips = () => {
      clear(filterHost);
      const st = currentStats();
      const total = vehicles.length;
      const done = st.doneV;
      const miss = st.unsubmittedV;
      for (const [k, lb, n] of [["unsubmitted", "미제출", miss], ["done", "완료", done], ["all", "전체", total]]) {
        filterHost.appendChild(el("button", {
          type: "button", class: `chip${checkFilter === k ? " selected" : ""}`, text: `${lb} ${n}`, "data-check-filter": k,
          "aria-selected": checkFilter === k ? "true" : "false",
          on: { click: () => { if (checkFilter === k) return; checkFilter = k; drawFilterChips(); drawCards(); } },
        }));
      }
    };

    // v1.2.2/v1.2.6: 차량 카드 — 접힘 상태엔 차량명+상태 점+회차 표시만, 보조 칩은 펼쳤을 때만
    const cardsHost = el("div", { class: "mt10" });
    host.appendChild(cardsHost);

    const drawCards = () => {
      clear(cardsHost);
      const subsByVehicle = groupSubmissionsByVehicle(subs);
      const receiptByVehicle = new Map((receipts || []).map((r) => [r.vehicleId, r]));
      if (!vehicles.length) cardsHost.appendChild(el("div", { class: "empty", text: "등록된 차량이 없습니다. [차량 관리] 탭에서 호출부호(예: 592호)와 담당지역(예: 무주), 블루넷(로그인) 번호로 차량을 먼저 등록하세요." }));
      const st = currentStats();
      const sorted = [...vehicles].sort((a, b) => Number(a.joinCompleted) - Number(b.joinCompleted) || String(a.callsign).localeCompare(String(b.callsign)));
      const filtered = sorted.filter((v) => {
        if (checkFilter === "all") return true;
        const info = st.byVehicle.get(v.id);
        if (checkFilter === "unsubmitted") return info && info.status === "unsubmitted";
        if (checkFilter === "done") return info && info.status === "done";
        return true;
      });
      if (!filtered.length) cardsHost.appendChild(el("div", { class: "empty", text: checkFilter === "unsubmitted" ? "미제출 차량이 없습니다." : checkFilter === "done" ? "완료된 차량이 없습니다." : "표시할 차량이 없습니다." }));
      const pledgeMap = mapPledges(pledges);
      for (const v of filtered) {
        cardsHost.appendChild(card(buildVehicleCardSections(v, {
          branchId, date: viewDate, branchName: branch ? branch.displayTeamName : "",
          schedules: todaySchedules, submissions: subsByVehicle.get(v.id) || [],
          receipt: receiptByVehicle.get(v.id) || null,
          newsView: newsViewMap.get(v.id) || null,
          inspections: inspections.filter((i) => i.vehicleId === v.id),
          pledges: pledgesForVehicleDay(pledgeMap, branchId, v.id, viewDate),
          requestedBy: requestedByText(),
          session,
        })));
      }
    };
    drawFilterChips();
    drawCards();

    const redrawAll = () => { updateSummary(); drawFilterChips(); drawCards(); applyManagerBadge(currentStats(), vehicles, pledges, viewDate); };

    const unsubVehicles = core.observeVehicles(branchId, (list) => {
      if (token !== tabToken) { try { unsubVehicles(); } catch {} return; }
      vehicles = (list || []).filter((v) => v.active);
      redrawAll();
    });
    const unsubSchedules = core.observeSchedules(branchId, (list) => {
      if (token !== tabToken) { try { unsubSchedules(); } catch {} return; }
      todaySchedules = (list || []).filter((s) => s.date === viewDate).sort((a, b) => String(a.time).localeCompare(String(b.time)));
      redrawAll();
    });
    const unsubSubs = core.observeSubmissionsOfBranchOnDate(branchId, viewDate, (list) => {
      if (token !== tabToken) { try { unsubSubs(); } catch {} return; }
      subs = list || [];
      redrawAll();
    });
    const unsubReceipts = core.observePushReceiptsOfBranchOnDate(branchId, viewDate, (list) => {
      if (token !== tabToken) { try { unsubReceipts(); } catch {} return; }
      receipts = list || [];
      drawCards();
    });
    const unsubInsps = core.observeInspectionsForOverview(branchId, (list) => {
      if (token !== tabToken) { try { unsubInsps(); } catch {} return; }
      inspections = list || [];
      redrawAll();
    });
    const unsubPledges = core.observePledgesOfBranchOnDate(branchId, viewDate, (list) => {
      if (token !== tabToken) { try { unsubPledges(); } catch {} return; }
      pledges = list || [];
      redrawAll();
    });
    updateSummary();
    applyManagerBadge(currentStats(), vehicles, pledges, viewDate);
    return () => { try { unsubVehicles(); } catch {} try { unsubSchedules(); } catch {} try { unsubSubs(); } catch {} try { unsubReceipts(); } catch {} try { unsubInsps(); } catch {} try { unsubPledges(); } catch {} };
  }

  /* ================= 탭 2: 안전 점검스케줄 (v1.0.8 스케줄 시작 · v1.2.3 계절×주야 자동 문구 · v1.2.5 점검 항목 관리 통합 · v1.2.6 요청 리스트 별도 탭 분리) ================= */
  async function renderScheduleTab(host, token, onGoRequests) {
    const initTpl = seasonalSafetyTemplate(today(), "", 0);
    const state = {
      schedules: [], loading: true, message: null, info: null,
      selectedDate: today(), time: "", msgs: [...initTpl.messages], saving: false,
      // v1.2.3: 계절×주야 자동 템플릿 — 사용자가 문구를 직접 수정하기 전에는 날짜/시각 변경 시 자동으로 다시 채운다
      autoFilled: true, templateKey: initTpl.key, templateNote: null,
      // v1.2.5: 🔄 자동 문구 채우기 변주 인덱스 (누를 때마다 (idx + 1) % 변주 수 로 순환) + 하단 점검 항목 관리 펼침
      variantIndex: 0, showChecklist: false,
      showRandom: false, rangeStart: "04:00", rangeEnd: "06:00", generating: false,
      // v1.2.7: 발송 대상 차량 — 기본은 미선택(0대), 관리자가 직접 체크한 차량에게만 발송
      vehicles: [], selectedVehicleIds: new Set(),
    };
    try { state.schedules = await core.listSchedules(branchId); } catch (e) { state.message = routeError(e); }
    try { state.vehicles = (await core.listVehicles(branchId)).filter((v) => v.active).sort((a, b) => String(a.callsign).localeCompare(String(b.callsign))); } catch (e) { state.vehicles = []; }
    if (token !== tabToken) return;
    state.loading = false;

    const rootEl = el("div", {});
    host.appendChild(rootEl);

    const dayNightPill = (t) => (core.isDaytime(t) ? Pill.amber("☀ 주간") : Pill.blue("🌙 야간"));

    const reload = async () => {
      try { state.schedules = await core.listSchedules(branchId); } catch (e) { state.message = routeError(e); }
    };

    const render = () => {
      if (token !== tabToken) return;
      clear(rootEl);
      const tNow = today();
      if (state.selectedDate < tNow) state.selectedDate = tNow;
      // v1.2.3: 날짜·발송 시각이 바뀌면 계절×주야 템플릿 재적용 (수정 전에만 자동 · 수정 후에는 🔄 버튼)
      // v1.2.5: 계절·주야가 바뀌면 변주 인덱스를 처음(0)으로 되돌립니다.
      if (state.autoFilled && seasonalSafetyTemplate(state.selectedDate, state.time, 0).key !== state.templateKey) {
        state.variantIndex = 0;
      }
      const tpl = seasonalSafetyTemplate(state.selectedDate, state.time, state.variantIndex);
      // v1.2.7: 발송 대상 차량 — 활성 차량 중 관리자가 체크한 차량만(기본 0대 미선택 · 1대 이상 필수)
      const activeVehicles = state.vehicles || [];
      const selectedVehicles = activeVehicles.filter((v) => state.selectedVehicleIds.has(v.id));
      const selectedCount = selectedVehicles.length;
      const targetIds = selectedVehicles.map((v) => v.id);
      const allSelected = activeVehicles.length > 0 && selectedCount === activeVehicles.length;
      const targetOk = selectedCount > 0;
      if (state.autoFilled && tpl.key !== state.templateKey) {
        state.msgs = [...tpl.messages];
        state.templateKey = tpl.key;
        state.templateNote = `계절·주야가 바뀌어 안전 문구를 '${tpl.title}' 템플릿으로 자동으로 채웠습니다.`;
      }
      const tplOutdated = !state.autoFilled && tpl.key !== state.templateKey;
      rootEl.appendChild(el("div", { class: "title", text: "안전 점검스케줄 · 스케줄 시작" }));
      rootEl.appendChild(el("div", { class: "small muted mb6", text: `발송 대상 차량(맨 위에서 직접 체크), 날짜와 시각(주간·야간 모두 가능), 안전 문구(최대 ${MAX_SAFETY_MESSAGES}개)를 정하고 [스케줄 시작]을 누르면 체크한 차량에게만 그 날짜·시각에 안전점검 알림이 발송됩니다.` }));
      if (state.message) rootEl.appendChild(banner(state.message, "error"));
      if (state.info) rootEl.appendChild(banner(state.info, "ok"));

      const form = card();
      // ---- ① v1.2.7: 발송 대상 차량 선택 (맨 위 상단 · 기본 미선택 0대 · 직접 체크 · 1대 이상 필수) ----
      const targetBox = el("div", {});
      targetBox.appendChild(el("div", { class: "row row-between" }, [
        el("div", { class: "field-label", style: { margin: 0 }, text: "① 발송 대상 차량 선택 (직접 체크)" }),
        button(allSelected ? "전체 해제" : "전체 선택", () => {
          state.selectedVehicleIds = allSelected ? new Set() : new Set(activeVehicles.map((v) => v.id));
          render();
        }, "outline", { class: "btn btn-outline btn-sm" }),
      ]));
      targetBox.appendChild(el("div", { class: "field-hint", text: "체크한 차량에게만 알림이 발송됩니다. 기본은 미선택(0대)이며, 1대 이상 체크해야 [스케줄 시작]을 누를 수 있습니다." }));
      if (!activeVehicles.length) {
        targetBox.appendChild(el("div", { class: "small mt6", style: { color: "var(--red)", fontWeight: "700" }, text: "사용 중인 차량이 없습니다. [차량 관리] 탭에서 차량을 먼저 등록하세요." }));
      } else {
        // v1.2.23(추가): 발송 차량 체크박스 2열 그리드
        const targetList = el("div", { class: "mt6 veh-grid" });
        for (const v of activeVehicles) {
          const chk = el("input", { type: "checkbox", checked: state.selectedVehicleIds.has(v.id) });
          chk.addEventListener("change", () => {
            if (chk.checked) state.selectedVehicleIds.add(v.id); else state.selectedVehicleIds.delete(v.id);
            render();
          });
          targetList.appendChild(el("label", { class: "check-row veh-grid-item" }, [chk, el("span", { class: "grow veh-grid-name", title: vehicleTitle(v), text: vehicleTitle(v) })]));
        }
        targetBox.appendChild(targetList);
      }
      targetBox.appendChild(el("div", { class: "small mt6", style: { fontWeight: "700", color: targetOk ? "var(--royal)" : "var(--red)" }, text: targetOk ? `발송 대상: 선택 ${selectedCount}대${allSelected ? " (전체)" : ""}` : "발송할 차량을 1대 이상 선택하세요." }));
      form.appendChild(targetBox);

      // ---- ② 날짜 선택 (오늘부터 · 과거 날짜 불가) ----
      form.appendChild(el("div", { class: "field-label mt10", text: "② 날짜 선택" }));
      form.appendChild(el("div", { class: "row mt6" }, [
        el("button", { type: "button", class: "btn btn-outline btn-sm", text: "◀ 이전 날", disabled: state.selectedDate <= tNow, on: { click: () => { if (state.selectedDate > tNow) { state.selectedDate = minusDay(state.selectedDate); render(); } } } }),
        el("div", { class: "grow", style: { textAlign: "center" } }, [
          el("strong", { text: dayLabel(state.selectedDate) }),
          el("div", { class: "small muted", text: state.selectedDate }),
        ]),
        el("button", { type: "button", class: "btn btn-outline btn-sm", text: "다음 날 ▶", on: { click: () => { state.selectedDate = plusDays(state.selectedDate, 1); render(); } } }),
      ]));
      const dateIn = el("input", { type: "date", class: "input", value: state.selectedDate, min: tNow });
      dateIn.addEventListener("change", () => {
        const v = dateIn.value;
        if (!v) return;
        state.selectedDate = v < tNow ? tNow : v;
        render();
      });
      form.appendChild(el("div", { class: "mt6" }, [field("달력에서 날짜 선택", dateIn)]));
      form.appendChild(el("div", { class: "small muted", text: `오늘(${tNow})부터 선택할 수 있습니다. 과거 날짜는 선택할 수 없습니다.` }));

      // ---- ③ 발송 시각 (주간·야간 제한 없음 + 자동 배지) ----
      form.appendChild(el("div", { class: "field-label mt10", text: "③ 발송 시각 선택 (주간·야간 모두 가능)" }));
      const timeIn = el("input", { type: "time", class: "input", value: state.time });
      timeIn.addEventListener("change", () => { state.time = timeIn.value; render(); });
      form.appendChild(el("div", { class: "row mt6" }, [
        el("div", { class: "grow" }, [field("발송 시각 선택", timeIn)]),
        state.time ? el("div", { style: { alignSelf: "center" } }, [dayNightPill(state.time)]) : null,
      ]));
      form.appendChild(el("div", { class: "row row-wrap mt6" }, QUICK_TIMES.map((t) => el("button", { type: "button", class: `chip${state.time === t ? " selected" : ""}`, text: t, on: { click: () => { state.time = t; render(); } } }))));
      form.appendChild(el("div", { class: "small muted mt6", text: "☀ 주간 = 07:00~18:59 · 🌙 야간 = 19:00~06:59 (배지는 자동 표시)" }));
      const timePassedToday = state.time && state.selectedDate === tNow && (parseMinutes(state.time) ?? 0) <= nowMinutes();
      const dupTime = state.time && state.schedules.some((s) => s.date === state.selectedDate && s.time === state.time);
      if (timePassedToday) form.appendChild(el("div", { class: "small mt6", style: { color: "var(--red)", fontWeight: "700" }, text: "오늘은 이미 지난 시각입니다. 더 늦은 시각을 선택하세요." }));
      if (dupTime) form.appendChild(el("div", { class: "small mt6", style: { color: "var(--red)", fontWeight: "700" }, text: `이미 같은 날짜·시각(${state.selectedDate} ${state.time})에 예약이 있습니다. [요청 리스트] 탭에서 취소 후 다시 등록하세요.` }));

      // ---- ④ 안전 문구 (v1.2.5 최대 7개) + 계절×주야 자동 템플릿(v1.2.7 변주 5세트 · 40세트 순환) + 템플릿 ----
      form.appendChild(el("div", { class: "mt10" }, [
        el("div", { class: "row row-between" }, [
          el("div", { class: "grow" }, [
            el("div", { class: "field-label", style: { margin: 0 }, text: `계절·주야 자동 템플릿: ${tpl.title}` }),
            el("div", { class: "field-hint", text: `선택한 날짜의 계절과 발송 시각(☀ 주간 07:00~18:59 / 🌙 야간 19:00~06:59)에 맞춰 안전 문구 ${MAX_SAFETY_MESSAGES}칸을 채웁니다. 🔄 버튼을 누를 때마다 변주 세트(${tpl.variantCount}종 · 계절×주야 40세트)가 바뀝니다.` }),
          ]),
        ]),
        el("div", { class: "mt6" }, [button("🔄 계절·주야 자동 문구 채우기", () => {
          const next = seasonalSafetyTemplate(state.selectedDate, state.time, state.variantIndex + 1);
          state.variantIndex = next.variantIndex;
          state.msgs = [...next.messages];
          state.autoFilled = true;
          state.templateKey = next.key;
          state.templateNote = `'${next.title}' 템플릿으로 안전 문구 ${MAX_SAFETY_MESSAGES}칸을 채웠습니다.`;
          state.message = null;
          render();
          toast(`'${next.title}' 템플릿을 채웠습니다.`, "ok");
        }, "tonal", { class: "btn btn-tonal btn-block" })]),
        state.templateNote ? el("div", { class: "small mt6", style: { color: "var(--green)", fontWeight: "700" }, text: state.templateNote }) : null,
        tplOutdated ? el("div", { class: "small mt6", style: { color: "var(--red)", fontWeight: "700" }, text: `날짜·시각에 맞는 '${tpl.title}' 템플릿이 있습니다. 이미 수정한 문구가 있어 자동으로 바꾸지 않았습니다 — [🔄 계절·주야 자동 문구 채우기]를 누르면 새 템플릿으로 채워집니다.` }) : null,
      ]));
      form.appendChild(el("div", { class: "mt6" }, [buildSafetyMessageEditor({
        messages: state.msgs, label: `④ 안전 문구 (최대 ${MAX_SAFETY_MESSAGES}개)`,
        onChange: (next, quiet) => {
          state.msgs = next;
          state.autoFilled = false;
          state.templateNote = null;
          if (!quiet) render();
        },
      })]));
      const messagesBlank = !state.msgs.some((m) => m.trim());
      if (messagesBlank) form.appendChild(el("div", { class: "small mt6", style: { color: "var(--red)", fontWeight: "700" }, text: "안전 문구를 최소 1개 입력하세요." }));

      const canStart = state.time && !timePassedToday && !dupTime && !messagesBlank && targetOk && !state.saving;
      form.appendChild(button(state.saving ? "등록 중…" : "스케줄 시작", async () => {
        if (state.saving) return;
        const valid = state.msgs.map((x) => x.trim()).filter(Boolean);
        if (!isValidTime(state.time)) { state.message = "발송 시각을 선택하세요. (예: 04:30)"; state.info = null; render(); return; }
        if (!valid.length) { state.message = "안전 문구를 최소 1개 입력하세요."; state.info = null; render(); return; }
        if (!targetIds.length) { state.message = "발송할 차량을 1대 이상 선택하세요."; state.info = null; render(); return; }
        state.saving = true;
        const r = await core.requestSchedule(branchId, state.selectedDate, state.time, valid, 5, 6, targetIds);
        state.saving = false;
        if (!r.ok) { state.message = r.message || "등록 실패"; state.info = null; render(); return; }
        state.message = null;
        state.info = `${dayLabel(state.selectedDate)} ${state.time} (${core.isDaytime(state.time) ? "주간" : "야간"}) 스케줄을 등록했습니다.`;
        const okMsg = state.info;
        state.time = "";
        state.selectedVehicleIds = new Set(); // v1.2.7: 등록 후 발송 대상은 다시 미선택(0대)으로 초기화
        state.autoFilled = true; // v1.2.3: 등록 후에는 다시 오늘 날짜 기준 자동 템플릿으로 초기화
        state.templateNote = null;
        toast(okMsg + " [요청 리스트]에서 확인하세요.", "ok");
        // v1.2.6: 스케줄 등록 성공 → 성공 토스트와 함께 [요청 리스트] 탭으로 자동 이동
        if (typeof onGoRequests === "function") { onGoRequests(); return; }
        await reload();
        render();
      }, "primary", { class: "btn btn-primary btn-block btn-big mt10", disabled: !canStart }));
      if (!canStart && !state.saving) {
        form.appendChild(el("div", { class: "small muted mt6", text: !targetOk ? "발송할 차량을 1대 이상 선택하세요." : !state.time ? "발송 시각을 선택하면 [스케줄 시작]을 누를 수 있습니다." : messagesBlank ? "안전 문구를 입력하면 [스케줄 시작]을 누를 수 있습니다." : timePassedToday ? "오늘 지난 시각은 등록할 수 없습니다." : "이미 같은 날짜·시각 예약이 있습니다." }));
      }
      rootEl.appendChild(form);

      // ---- 보조: 7일치 랜덤 자동 생성 ----
      rootEl.appendChild(el("div", { class: "mt10" }, [button(state.showRandom ? "보조 · 7일치 랜덤 자동 생성 닫기" : "보조 · 7일치 랜덤 자동 생성", () => { state.showRandom = !state.showRandom; render(); }, "outline", { class: "btn btn-outline btn-block" })]));
      if (state.showRandom) {
        const startIn = el("input", { type: "time", class: "input", value: state.rangeStart });
        startIn.addEventListener("change", () => { state.rangeStart = startIn.value; });
        const endIn = el("input", { type: "time", class: "input", value: state.rangeEnd });
        endIn.addEventListener("change", () => { state.rangeEnd = endIn.value; });
        rootEl.appendChild(card(
          el("div", { class: "title", text: "범위 내 랜덤 자동 생성 (오늘부터 7일)" }),
          el("div", { class: "small muted mt6", text: `①에서 체크한 발송 대상 차량(${selectedCount}대)에게만 발송됩니다. ④에 입력한 안전 문구로 오늘부터 7일치 시각을 무작위로 만듭니다. 이미 예약이 있는 날은 기존 예약을 덮지 않고 추가됩니다.` }),
          el("div", { class: "row mt6" }, [el("div", { class: "grow" }, [field("시작 시각", startIn)]), el("div", { class: "grow" }, [field("종료 시각", endIn)])]),
          el("div", { class: "mt6" }, [button(state.generating ? "생성 중…" : "7일치 랜덤 시각 생성", async () => {
            state.rangeStart = startIn.value; state.rangeEnd = endIn.value;
            const s = parseMinutes(state.rangeStart), e = parseMinutes(state.rangeEnd);
            if (s == null || e == null || s > e) { state.message = "시간 범위를 확인하세요. 시작이 종료보다 늦을 수 없습니다."; state.info = null; render(); return; }
            if (e - s < 1) { state.message = "랜덤으로 만들려면 범위를 2분 이상으로 넓혀 주세요."; state.info = null; render(); return; }
            if (!targetIds.length) { state.message = "발송할 차량을 1대 이상 선택하세요."; state.info = null; render(); return; }
            state.generating = true; state.message = null; state.info = null;
            const r = await core.generateRandomSchedules(branchId, state.rangeStart, state.rangeEnd, tNow, 7, state.msgs, 5, 6, targetIds);
            state.generating = false;
            if (r.ok) {
              state.info = "7일치 시각을 만들었습니다: " + r.created.map((c) => `${c.date.slice(5)} ${c.time}`).join(", ");
              await reload();
            } else state.message = r.message || "생성 실패";
            render();
          }, "primary", { class: "btn btn-primary btn-block" })]),
        ));
      }

      // ---- v1.2.6: 요청 리스트는 별도 [요청 리스트] 탭으로 분리 (이 탭에는 스케줄 등록 + 하단 📋 기본 점검 항목 관리만) ----

      // ---- v1.2.5: 📋 기본 점검 항목 관리 (기존 [점검 항목 관리] 탭을 이 하단으로 통합 · 접기/펼치기) ----
      rootEl.appendChild(el("div", { class: "section-title mt10", text: "📋 기본 점검 항목 관리" }));
      rootEl.appendChild(el("div", { class: "small muted mb6", text: "차량이 매일 체크하는 공통 체크리스트 문항입니다. [펼치기]를 누르면 항목을 추가·수정·숨김할 수 있습니다." }));
      rootEl.appendChild(el("div", { class: "mt6" }, [button(state.showChecklist ? "점검 항목 관리 접기 ▲" : "점검 항목 관리 펼치기 ▼", () => { state.showChecklist = !state.showChecklist; render(); }, "outline", { class: "btn btn-outline btn-block" })]));
      if (state.showChecklist) {
        const clHost = el("div", { class: "mt6" });
        rootEl.appendChild(clHost);
        renderChecklistEditor(clHost, {
          session, onlyBranchId: branchId, branch,
          title: "기본 점검 항목 관리",
          note: "위 [안전 점검스케줄]에서 날짜·시각·안전 문구를 설정하고, 여기서는 모든 지사·차량 공통 체크리스트 문항을 관리합니다.",
        });
      }
    };
    render();
  }

  /* ================= 탭 2-2: 요청 리스트 (v1.2.6 — 안전 점검스케줄에서 별도 탭으로 분리 · 실시간 구독) ================= */
  async function renderRequestsTab(host, token) {
    // v1.2.15: 날짜 선택기 — 기본 오늘(KST) · 선택한 날짜의 daily_schedules만 실시간 구독해 표시
    // v1.2.29: 그 날짜의 submissions 도 실시간 구독해 회차별 제출/미제출 현황 표시
    const state = { date: today(), schedules: [], submissions: [], loading: true, message: null, info: null, vehicles: [] };
    const rootEl = el("div", {});
    host.appendChild(rootEl);

    const dayNightPill = (t) => (core.isDaytime(t) ? Pill.amber("☀ 주간") : Pill.blue("🌙 야간"));
    const timeKey = (t) => { const m = parseMinutes(t); return m == null ? 99999 : m; };
    const byDateTimeAsc = (a, b) => String(a.date).localeCompare(String(b.date)) || timeKey(a.time) - timeKey(b.time);
    const byDateTimeDesc = (a, b) => String(b.date).localeCompare(String(a.date)) || timeKey(b.time) - timeKey(a.time);

    // v1.2.11: 발송/예약 알림 카드 아코디언 — 헤더(시각·주야·상태·대상·▼/▲)를 누르면 접힘/펼침.
    //   기본값: 발송 완료·놓침은 접힘, 알림 예정(발송 전)은 펼침.
    const expandedMap = new Map();
    const isExpanded = (s) => {
      if (!expandedMap.has(s.id)) expandedMap.set(s.id, s.status === "scheduled");
      return expandedMap.get(s.id);
    };
    const targetShort = (s) => core.scheduleTargetsAll(s) ? "대상: 전체" : `대상: ${(s.targetVehicleIds || []).length}대`;

    // ---- v1.2.29: 회차별 대상 차량·제출 현황 ----
    //   제출은 scheduleId 엄격 매칭(core.submissionMatchesSchedule)만 인정 — 삭제 후 같은 ID 로 다시 만든 회차의 예전 제출 제외
    const matchedSubsOf = (s) => (state.submissions || []).filter((sub) => core.submissionMatchesSchedule(sub, s));
    const targetVehiclesOf = (s) => {
      const active = state.vehicles || [];
      if (core.scheduleTargetsAll(s)) return active.slice();
      return (s.targetVehicleIds || []).map((id) => active.find((v) => v.id === id) || { id, callsign: id, area: "", driverName: "" });
    };
    const submitInfoOf = (s) => {
      const targets = targetVehiclesOf(s);
      const matched = matchedSubsOf(s);
      const targetIds = new Set(targets.map((v) => v.id));
      const subByVehicle = new Map();
      for (const sub of matched) if (targetIds.has(sub.vehicleId) && !subByVehicle.has(sub.vehicleId)) subByVehicle.set(sub.vehicleId, sub);
      const extras = matched.filter((sub) => !targetIds.has(sub.vehicleId));
      return { targets, matched, subByVehicle, extras, total: targets.length, done: subByVehicle.size };
    };
    // 헤더 요약 배지 — 발송 전 / 미제출 N / 제출 N/M (전원 완료 초록 · 일부 주황 · 전원 미제출 빨강)
    const submitSummaryPill = (s, info) => {
      if (s.status === "scheduled") return Pill.gray("발송 전");
      if (s.isMissed && info.done === 0) return Pill.red("발송 놓침");
      if (info.total <= 0) return null;
      if (info.done === 0) return Pill.red(`미제출 ${info.total}`);
      if (info.done >= info.total) return Pill.green(`제출 ${info.done}/${info.total}`);
      return Pill.amber(`제출 ${info.done}/${info.total}`);
    };
    const submitInfoLabel = (s, info) => {
      if (s.status === "scheduled") return "대원 확인 현황 (발송 전)";
      if (s.isMissed && info.done === 0) return "대원 확인 현황 (발송 놓침)";
      return `대원 확인 현황 (제출 ${info.done}/${info.total})`;
    };
    // 대상 차량 1줄 — ✅ 제출 + MM-DD HH:MM(탭 → 제출 상세) / ⏳ 미제출 / ⏰ 발송 전 / ⚠ 발송 놓침
    const targetRow = (s, v, sub) => {
      const name = vehicleTitle(v) || v.callsign || v.id || "";
      const isWaiting = s.status === "scheduled";
      const isMissedRow = !sub && !isWaiting && s.isMissed;
      const stateText = sub ? "제출" : (isWaiting ? "발송 전" : (isMissedRow ? "발송 놓침" : "미제출"));
      const cls = sub ? "is-done" : (isWaiting ? "is-waiting" : "is-pending");
      const timeTxt = sub ? formatStamp(sub.submittedAt) : "";
      const inner = [
        el("span", { class: "req-sub-icon", text: sub ? "✅" : (isWaiting ? "⏰" : (isMissedRow ? "⚠" : "⏳")), "aria-hidden": "true" }),
        el("span", { class: "req-sub-name", text: name }),
        el("span", { class: "req-sub-state", text: `· ${stateText}` }),
      ];
      if (sub) {
        inner.push(el("span", { class: "req-sub-time", text: timeTxt || "-" }));
        inner.push(el("span", { class: "req-sub-arrow", text: "›", "aria-hidden": "true" }));
        return el("button", {
          type: "button", class: `req-sub-row ${cls}`, "data-vehicle-id": v.id, "data-submitted": "1",
          "aria-label": `${name} ${stateText} ${timeTxt} — 제출 상세 보기`,
          on: { click: () => openRoundDetailModal(v, { schedule: s, submission: sub, time: s.time, messages: (s.safetyMessages && s.safetyMessages.length) ? s.safetyMessages : (sub.safetyMessages || []) }, { branchName: branch ? (branch.displayTeamName || branch.name || "") : "", date: s.date || state.date }) },
        }, ...inner);
      }
      return el("div", { class: `req-sub-row ${cls}`, "data-vehicle-id": v.id, "data-submitted": "0" }, ...inner);
    };

    const scheduleCard = (s) => {
      const open = isExpanded(s);
      const toggle = () => { expandedMap.set(s.id, !isExpanded(s)); render(); };
      const isPlanned = s.status === "scheduled";
      const pillEl = s.isSent ? Pill.green("발송 완료" + (s.sentAt ? " " + formatClock(s.sentAt) : "")) : s.isMissed ? Pill.red("놓침") : Pill.blue("예정");
      const subInfo = submitInfoOf(s);
      const c = card(
        el("div", { class: "small muted", text: `${dayLabel(s.date)} (${s.date})` }),
        el("div", {
          class: "row row-between acc-head", role: "button", tabindex: "0", "aria-expanded": String(open),
          on: {
            click: toggle,
            keydown: (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); toggle(); } },
          },
        }, [
          el("div", { class: "row row-wrap grow" }, [
            el("strong", { style: { fontSize: "20px", color: "var(--royal)" }, text: s.time }),
            dayNightPill(s.time),
            pillEl,
            core.scheduleTargetsAll(s) ? Pill.gray(targetShort(s)) : Pill.blue(targetShort(s)),
            submitSummaryPill(s, subInfo),
          ]),
          el("span", { class: "acc-arrow", text: open ? "▲" : "▼", "aria-hidden": "true" }),
        ]),
      );
      if (open) {
        const body = el("div", { class: "acc-body" });
        body.appendChild(el("div", { class: "field-label", text: `안전 문구 ${s.safetyMessages.length}개` }));
        (s.safetyMessages || []).forEach((m, i) => body.appendChild(el("div", { class: "small", text: `${i + 1}. ${m}` })));
        // v1.2.7: 발송 대상 배지 — "대상: 전체" 또는 "대상: 선택 N대 (999호, 998호)"
        const targetLabel = `대상: ${core.scheduleTargetLabel(s, state.vehicles)}`;
        body.appendChild(el("div", { class: "row row-wrap mt6" }, [
          core.scheduleTargetsAll(s) ? Pill.gray(targetLabel) : Pill.blue(targetLabel),
        ]));
        // v1.2.29: 대상 차량(대원)별 확인/미확인 목록 — 제출 시각·미제출 구분 · 실시간 갱신
        if (subInfo.total > 0 || subInfo.extras.length) {
          body.appendChild(el("div", { class: "field-label mt10", text: submitInfoLabel(s, subInfo) }));
          const rows = el("div", { class: "req-sub-rows" });
          subInfo.targets.forEach((v) => rows.appendChild(targetRow(s, v, subInfo.subByVehicle.get(v.id) || null)));
          subInfo.extras.forEach((sub) => rows.appendChild(targetRow(s, { id: sub.vehicleId, callsign: sub.callsign || sub.vehicleId, area: "", driverName: sub.driverName || "" }, sub)));
          body.appendChild(rows);
        }
        body.appendChild(el("div", { class: "row row-wrap mt6" }, [
          isPlanned ? button("취소", async () => {
            const ok = await confirmDialog("예약 취소", `${dayLabel(s.date)} ${s.time} (${core.isDaytime(s.time) ? "주간" : "야간"}) 예약을 취소할까요?\n취소하면 그 시각에 알림이 발송되지 않습니다.\n취소하면 해당 회차의 대원 제출 기록도 함께 숨겨집니다(삭제).`, { okLabel: "예약 취소", danger: true });
            if (!ok) return;
            const r = await core.deleteSchedule(s);
            if (!r.ok) { state.message = r.message || "취소 실패"; state.info = null; render(); return; }
            state.message = null;
            state.info = `${dayLabel(s.date)} ${s.time} 예약을 취소했습니다.`;
            render(); // v1.2.6: 실시간 구독(onSnapshot)이 목록을 즉시 갱신
          }, "outline", { class: "btn btn-outline btn-sm" })
          // v1.2.4: 발송 완료·놓침 알림도 관리자(소팀장·본부·마스터)가 [삭제]할 수 있습니다.
          : button("삭제", async () => {
            const ok = await confirmDialog("알림 삭제", `${dayLabel(s.date)} ${s.time} (${core.isDaytime(s.time) ? "주간" : "야간"}) ${s.isSent ? "발송 완료" : "놓침"} 알림을 삭제할까요?\n삭제한 알림은 다시 복구할 수 없습니다.\n삭제하면 해당 회차의 대원 제출 기록도 함께 숨겨집니다(삭제).`, { okLabel: "삭제", danger: true });
            if (!ok) return;
            const r = await core.deleteSchedule(s);
            if (!r.ok) { state.message = r.message || "삭제 실패"; state.info = null; render(); return; }
            state.message = null;
            state.info = `${dayLabel(s.date)} ${s.time} 알림을 삭제했습니다.`;
            render();
          }, "outline", { class: "btn btn-outline btn-sm" }),
        ]));
        c.appendChild(body);
      }
      return c;
    };

    const render = () => {
      if (token !== tabToken) return;
      clear(rootEl);
      const tNow = today();
      rootEl.appendChild(el("div", { class: "title", text: "요청 리스트" }));
      rootEl.appendChild(el("div", { class: "small muted mb6", text: "선택한 날짜의 스케줄 발송 내역입니다. 예정은 [취소], 발송·놓침은 [삭제]할 수 있습니다." }));
      // ---- v1.2.15: 날짜 선택기 (◀ 이전날 · 날짜(달력) · 다음날 ▶ · 오늘) ----
      const dateIn = el("input", {
        type: "date", class: "input", value: state.date,
        "aria-label": "요청 리스트 날짜 선택",
        style: { textAlign: "center", fontWeight: "700", color: "var(--royal)", paddingLeft: "4px", paddingRight: "4px", minWidth: "0" },
      });
      dateIn.addEventListener("change", () => {
        const v = dateIn.value;
        if (!v) { render(); return; }
        setDate(v);
      });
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
      if (state.loading) return rootEl.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" }), "불러오는 중…"]));
      const list = state.schedules.filter((s) => s.id);
      if (!list.length) { rootEl.appendChild(el("div", { class: "empty", text: "이 날짜에 등록된 안전 알림 요청이 없습니다." })); return; }
      // v1.2.11: 아코디언 전체 펼치기 / 전체 접기
      rootEl.appendChild(el("div", { class: "row row-wrap mb6" }, [
        button("전체 펼치기", () => { list.forEach((s) => expandedMap.set(s.id, true)); render(); }, "outline", { class: "btn btn-outline btn-sm" }),
        button("전체 접기", () => { list.forEach((s) => expandedMap.set(s.id, false)); render(); }, "outline", { class: "btn btn-outline btn-sm" }),
      ]));
      const upcoming = list.filter((s) => s.status === "scheduled").sort(byDateTimeAsc);
      const sent = list.filter((s) => s.status === "sent").sort(byDateTimeDesc);
      const missed = list.filter((s) => s.status !== "scheduled" && s.status !== "sent" && s.isMissed).sort(byDateTimeDesc);
      const etc = list.filter((s) => s.status !== "scheduled" && s.status !== "sent" && !s.isMissed).sort(byDateTimeDesc);
      if (upcoming.length) {
        rootEl.appendChild(el("div", { class: "field-label mt10", text: `예정 (${upcoming.length}건)` }));
        upcoming.forEach((s) => rootEl.appendChild(scheduleCard(s)));
      }
      if (sent.length) {
        rootEl.appendChild(el("div", { class: "field-label mt10", text: `발송 완료 (${sent.length}건)` }));
        sent.forEach((s) => rootEl.appendChild(scheduleCard(s)));
      }
      if (missed.length || etc.length) {
        const rest = [...missed, ...etc].sort(byDateTimeDesc);
        rootEl.appendChild(el("div", { class: "field-label mt10", text: `놓침 (${rest.length}건)` }));
        rest.forEach((s) => rootEl.appendChild(scheduleCard(s)));
      }
    };

    // v1.2.15: 선택한 날짜의 daily_schedules만 실시간 구독(onSnapshot) — 날짜를 바꾸면 이전 구독을 해지하고 새 날짜로 다시 구독
    // v1.2.29: 같은 날짜의 submissions 도 함께 실시간 구독 — 대원이 제출·삭제하면 새로고침 없이 즉시 반영
    let unsub = null, unsubSubs = null;
    const subscribe = () => {
      if (unsub) { try { unsub(); } catch {} unsub = null; }
      if (unsubSubs) { try { unsubSubs(); } catch {} unsubSubs = null; }
      const date = state.date;
      unsub = core.observeSchedulesOfBranchOnDate(branchId, date, (list) => {
        if (token !== tabToken) { try { unsub && unsub(); } catch {} return; }
        if (date !== state.date) return; // 날짜 변경 직후 늦게 도착한 이전 날짜 응답은 무시
        state.schedules = (list || []).filter((s) => s.id);
        state.loading = false;
        render();
      }, (err) => {
        if (date !== state.date) return;
        state.loading = false;
        state.message = routeError(err);
        render();
      });
      unsubSubs = core.observeSubmissionsOfBranchOnDate(branchId, date, (list) => {
        if (token !== tabToken) { try { unsubSubs && unsubSubs(); } catch {} return; }
        if (date !== state.date) return;
        state.submissions = list || [];
        render();
      }, (err) => { console.warn("observeSubmissionsOfBranchOnDate", err && err.code); });
    };
    const setDate = (d) => {
      const v = String(d || "").slice(0, 10);
      if (!v || v === state.date) return;
      state.date = v;
      state.schedules = [];
      state.submissions = [];
      state.loading = true;
      state.message = null;
      state.info = null;
      expandedMap.clear();
      render();
      subscribe();
    };

    render();
    // v1.2.7: 대상 차량 호출부호 표시용 — 활성 차량 목록 실시간 구독
    const unsubVehicles = core.observeVehicles(branchId, (list) => {
      state.vehicles = (list || []).filter((v) => v.active);
      if (token === tabToken) render();
    });
    subscribe();
    return () => { try { unsub && unsub(); } catch {} try { unsubSubs && unsubSubs(); } catch {} try { unsubVehicles(); } catch {} };
  }

  /* ================= 탭 3: 차량 관리 ================= */
  function openVehicleDialog(vehicle, savedCb) {
    let callsign = vehicle ? vehicle.callsign : "", area = vehicle ? vehicle.area : "", driverName = vehicle ? (vehicle.driverName || "") : "";
    let phone = vehicle ? prettyPhone(vehicle.phone) : "", pin = "", clearPin = false, active = vehicle ? vehicle.active : true;
    // v1.2.18: 통화 가능 번호(선택 · 📞 전화 연결 전용) — 로그인(블루넷) 번호와 별개, 비어 있으면 null 저장
    let contactPhone = vehicle && vehicle.contactPhone ? prettyPhone(vehicle.contactPhone) : "";
    const errEl = el("div", { class: "banner banner-error", hidden: true });
    const csIn = textInput({ placeholder: "예: 592호", maxlength: "20" }); csIn.value = callsign; csIn.addEventListener("input", () => { callsign = csIn.value; });
    const areaIn = textInput({ placeholder: "예: 무주", maxlength: "20" }); areaIn.value = area; areaIn.addEventListener("input", () => { area = areaIn.value; });
    const dnIn = textInput({ placeholder: "예: 홍길동", maxlength: "30" }); dnIn.value = driverName; dnIn.addEventListener("input", () => { driverName = dnIn.value; });
    const phIn = el("input", { type: "tel", class: "input", placeholder: "010-1234-5678", inputmode: "tel" }); phIn.value = phone; phIn.addEventListener("input", () => { phone = phIn.value; });
    const cpIn = el("input", { type: "tel", class: "input", placeholder: "예: 063-123-4567 (비우면 블루넷 번호로 연결)", inputmode: "tel" }); cpIn.value = contactPhone; cpIn.addEventListener("input", () => { contactPhone = cpIn.value; });
    // v1.2.11: [📇 주소록에서 불러오기] — Contacts Picker API(navigator.contacts.select) 지원 브라우저(Android Chrome 등)에서
    //   연락처를 고르면 이름·전화번호(+82→0 정리, 010-XXXX-XXXX)를 자동 입력합니다. 미지원 환경은 안내 토스트만 표시합니다.
    // v1.2.18: 블루넷(로그인) 번호 칸과 통화 가능 번호 칸이 같은 선택기를 각자 씁니다.
    const pickContact = async () => {
      if (!(navigator.contacts && typeof navigator.contacts.select === "function")) {
        toast("이 브라우저는 주소록 불러오기를 지원하지 않습니다. 번호를 직접 입력해 주세요.", "error");
        return null;
      }
      try {
        const list = await navigator.contacts.select(["name", "tel"], { multiple: false });
        const c = list && list[0];
        if (!c) return null;
        const rawName = Array.isArray(c.name) ? (c.name.find((n) => n && n.trim()) || "") : (c.name || "");
        const rawTel = Array.isArray(c.tel) ? (c.tel.find((t) => t && t.trim()) || "") : (c.tel || "");
        const digits = normalizePhone(rawTel);
        if (!digits) {
          toast("연락처에서 전화번호를 읽지 못했습니다. 번호를 직접 입력해 주세요.", "error");
          return null;
        }
        return { name: String(rawName || "").trim(), digits };
      } catch (e) {
        if (e && e.name === "AbortError") return null; // 사용자가 선택 창을 닫은 경우
        toast("주소록을 불러오지 못했습니다. 번호를 직접 입력해 주세요.", "error");
        return null;
      }
    };
    const contactBtn = el("button", {
      type: "button", class: "btn btn-outline btn-sm", text: "📇 주소록에서 불러오기",
      on: { click: async () => {
        const picked = await pickContact();
        if (!picked) return;
        phone = prettyPhone(picked.digits);
        phIn.value = phone;
        if (picked.name) { driverName = picked.name.slice(0, 30); dnIn.value = driverName; }
        toast("주소록에서 불러왔습니다.", "ok");
      } },
    });
    const callContactBtn = el("button", {
      type: "button", class: "btn btn-outline btn-sm", text: "📇 주소록에서 불러오기 (통화 가능 번호)",
      on: { click: async () => {
        const picked = await pickContact();
        if (!picked) return;
        contactPhone = prettyPhone(picked.digits);
        cpIn.value = contactPhone;
        toast("주소록에서 통화 가능 번호를 불러왔습니다.", "ok");
      } },
    });
    const pinIn = el("input", { type: "password", class: "input", inputmode: "numeric", maxlength: "4", placeholder: vehicle ? "변경할 때만 입력" : "선택 (없으면 비워두세요)" });
    pinIn.addEventListener("input", () => { pinIn.value = pinIn.value.replace(/\D/g, "").slice(0, 4); pin = pinIn.value; });
    let clearChk = null;
    if (vehicle) {
      clearChk = el("input", { type: "checkbox" });
      clearChk.addEventListener("change", () => { clearPin = clearChk.checked; pinIn.disabled = clearPin; });
    }
    const actChk = el("input", { type: "checkbox", checked: active });
    actChk.addEventListener("change", () => { active = actChk.checked; });

    const body = el("div", {}, [
      el("div", { class: "row" }, [el("div", { class: "grow" }, [field("호출부호 (필수)", csIn)]), el("div", { class: "grow" }, [field("담당지역", areaIn)])]),
      field("대상자 이름 (선택)", dnIn),
      el("div", { class: "row row-wrap mt6", style: { marginBottom: "4px" } }, [contactBtn]),
      field("블루넷(로그인) 번호 (필수 · 가입 인증 기준)", phIn),
      field("통화 가능 번호 (선택 · 📞 전화 연결용)", cpIn),
      el("div", { class: "row row-wrap", style: { marginBottom: "4px" } }, [callContactBtn]),
      el("div", { class: "small muted", text: "통화 가능 번호를 넣으면 📞 전화 버튼이 이 번호로 연결됩니다. 비워 두면 블루넷(로그인) 번호로 연결됩니다. (로그인 인증과는 무관)" }),
      field(vehicle ? "새 PIN 4자리 (변경 시에만)" : "PIN 4자리 (선택)", pinIn),
      vehicle ? el("label", { class: "check-row" }, [clearChk, el("span", { text: "PIN 사용 안 함" })]) : null,
      el("label", { class: "check-row" }, [actChk, el("span", { text: "사용 중 (끄면 로그인·알림 대상에서 제외)" })]),
      el("div", { class: "small muted", text: vehicle ? "블루넷(로그인) 번호를 바꾸면 기존 가입이 해제되므로 새 번호로 [가입 링크 보내기]를 다시 보내야 합니다." : "등록 후 [가입 링크 보내기]로 대상자에게 가입 안내를 보내세요." }),
      el("div", { class: "mt6" }, [errEl]),
    ]);
    showModal({
      title: vehicle ? "차량 수정" : "차량 등록 (사전 등록)",
      body,
      actions: [
        { label: "취소", kind: "outline" },
        { label: "저장", kind: "primary", onClick: async () => {
          let pinParam = null;
          if (!vehicle) pinParam = pin ? pin : null;
          else if (clearPin) pinParam = "";
          else if (pin) pinParam = pin;
          const r = await core.saveVehicle(branchId, vehicle ? vehicle.id : null, callsign, area, driverName, phone, contactPhone, pinParam, active);
          if (!r.ok) { errEl.textContent = r.message || "저장 실패"; errEl.hidden = false; return true; }
          toast(vehicle ? "차량 정보를 수정했습니다." : "차량을 등록했습니다.", "ok");
          // v1.2.14: 방금 지정한 PIN 평문(4자리) · "" = PIN 해제 · null = 변경 안 함(평문 알 수 없음)
          const justPin = pinParam == null ? null : (pinParam === "" ? "" : pinParam);
          savedCb(r.id || (vehicle && vehicle.id) || null, justPin);
        } },
      ],
    });
  }

  async function renderVehiclesTab(host, token) {
    let vehicles = [], message = null, info = null, loading = true;
    // v1.2.14: 소팀장이 차량 등록/수정에서 **방금 지정한** PIN 4자리(메모리 평문) — 차량 id → PIN.
    //  Firestore 에는 pinHash(SHA-256)만 저장되어 복원할 수 없으므로, 이 탭이 살아 있는 동안(직후)에만
    //  가입 안내 문자에 `· PIN 번호: ...` 줄을 넣습니다. 탭을 벗어나거나 새로고침하면 사라집니다.
    const pinMemo = new Map();
    const rememberPin = (id, justPin) => {
      if (!id || justPin == null) return;
      if (justPin === "") pinMemo.delete(id); else pinMemo.set(id, justPin);
    };
    const rootEl = el("div", {});
    host.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" })]));
    const reload = async () => {
      try { vehicles = await core.listVehicles(branchId); message = null; } catch (e) { message = routeError(e); }
      loading = false; render();
    };
    const render = () => {
      if (token !== tabToken) return;
      clear(host);
      host.appendChild(rootEl);
      clear(rootEl);
      rootEl.appendChild(el("div", { class: "row row-between" }, [
        el("div", { class: "grow" }, [
          el("div", { class: "title", style: { margin: 0 }, text: "차량 등록 (사전 등록)" }),
          el("div", { class: "small muted", text: "호출부호(예: 592호) + 담당지역(예: 무주) + 블루넷(로그인) 번호로 미리 등록해야 해당 차량이 가입할 수 있습니다." }),
        ]),
        button("＋ 차량", () => openVehicleDialog(null, async (id, justPin) => { rememberPin(id, justPin); await reload(); info = "차량을 등록했습니다. [가입 링크 보내기]로 대상자에게 안내를 보내세요."; render(); }), "primary", { class: "btn btn-primary btn-sm" }),
      ]));
      if (message) rootEl.appendChild(banner(message, "error"));
      if (info) rootEl.appendChild(banner(info, "ok"));
      if (loading) { rootEl.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" })])); return; }
      if (!vehicles.length) rootEl.appendChild(el("div", { class: "empty", text: "등록된 차량이 없습니다. [＋ 차량]을 눌러 호출부호와 담당지역, 블루넷(로그인) 번호를 등록하세요." }));
      const sorted = [...vehicles].sort((a, b) => Number(a.joinCompleted) - Number(b.joinCompleted) || String(a.callsign).localeCompare(String(b.callsign)));
      for (const v of sorted) {
        const loginMeta = vehicleLoginMeta(v);
        const c = card(
          el("div", { class: "title", style: { margin: 0 }, text: vehicleTitle(v) }),
          el("div", { class: "small muted", text: "블루넷(로그인): " + prettyPhone(v.phone) }),
          v.contactPhone ? el("div", { class: "small", style: { fontWeight: "700", color: "var(--royal)" }, text: "통화: " + prettyPhone(v.contactPhone) }) : null,
          el("div", { class: "row row-wrap mt6" }, [
            vehicleJoinPill(v), vehicleLoginPill(v), vehicleDevicePill(v), v.pinHash ? Pill.gray("PIN 있음") : Pill.gray("PIN 없음"), !v.active ? Pill.gray("사용 안 함") : null,
          ]),
          loginMeta ? el("div", { class: "small muted mt6", text: loginMeta }) : null,
          v.registeredAt ? el("div", { class: "small muted", text: "가입일 " + formatStamp(v.registeredAt) }) : null,
        );
        c.appendChild(el("div", { class: "row row-wrap mt10" }, [
          button("가입 링크 보내기", () => openSendLinkModal({
            title: `${v.displayCallSign} 가입 링크 보내기`, phone: v.phone,
            // v1.2.14: 웹앱 전용 링크 하나만 안내(링크 종류 칩 없음 · kinds: []) · PIN은 방금 지정한 직후에만
            build: () => buildVehicleMessage(branch.displayTeamName, v.callsign, v.area, v.phone, pinMemo.get(v.id) || null),
            kinds: [], initialKind: "vehicle_web",
          }), "primary", { class: "btn btn-primary btn-sm btn-block" }),
        ]));
        // v1.2.20: [기기 초기화] 버튼을 더해도 [가입 링크 보내기]가 좁아지지 않도록 동작 버튼을 아랫줄로 분리
        c.appendChild(el("div", { class: "row row-wrap mt6" }, [
          loginLogButton(v, branchId, { class: "btn btn-outline btn-sm" }),
          // v1.2.20: 1차량 = 1기기 잠금 — 기기를 바꿄을 때 소팀장이 고정을 해제(다음 로그인 기기 1대로 재고정)
          button("기기 초기화", async () => {
            if (!v.boundDeviceId) { toast("아직 연결된 기기가 없습니다.", "info"); return; }
            const ok = await confirmDialog("기기 초기화", "이 차량의 기기 연결을 초기화합니다. 다음 로그인하는 기기 1대로 다시 고정됩니다.", { okLabel: "기기 초기화" });
            if (!ok) return;
            const r = await core.resetVehicleDevice(v.id);
            if (r.ok) { toast("기기 연결을 초기화했습니다.", "ok"); info = "기기 연결을 초기화했습니다. 다음 로그인하는 기기 1대로 다시 고정됩니다."; message = null; await reload(); }
            else { message = r.message || "기기 초기화 실패"; render(); }
          }, "outline", { class: "btn btn-outline btn-sm", disabled: !v.boundDeviceId }),
          button("수정", () => openVehicleDialog(v, async (id, justPin) => { rememberPin(id || v.id, justPin); await reload(); info = "차량 정보를 수정했습니다."; render(); }), "outline", { class: "btn btn-outline btn-sm" }),
          button("삭제", async () => {
            const ok = await confirmDialog("차량 삭제", `'${v.displayCallSign}' 차량을 삭제할까요?\n지금까지의 제출 기록은 남지만, 이 차량은 더 이상 로그인·알림을 받을 수 없습니다.`, { okLabel: "삭제", danger: true });
            if (!ok) return;
            const r = await core.deleteVehicle(v.id);
            if (r.ok) { pinMemo.delete(v.id); toast("차량을 삭제했습니다.", "ok"); info = "차량을 삭제했습니다."; message = null; await reload(); }
            else { message = r.message || "삭제 실패"; render(); }
          }, "ghost", { class: "btn btn-ghost btn-sm", style: { color: "var(--red)" } }),
        ]));
        rootEl.appendChild(c);
      }
    };
    // v1.2.2: 실시간 구독(onSnapshot) — 차량이 로그인/로그아웃하면 새로고침 없이 배지가 초록·빨강으로 바로 바뀝니다.
    const unsubVehicles = core.observeVehicles(branchId, (list) => {
      if (token !== tabToken) { try { unsubVehicles(); } catch {} return; }
      vehicles = list || []; loading = false; message = null; render();
    });
    setTimeout(() => { if (loading && token === tabToken) { loading = false; render(); } }, 4000);
    return () => { try { unsubVehicles(); } catch {} };
  }

  const unsub = core.observeBranch(branchId, (b) => { branch = b; loading = false; onBranchUpdate(); });
  // 첫 로드 실패(권한 등) 대비
  setTimeout(() => { if (loading) { loading = false; onBranchUpdate(); } }, 4000);
  return () => { try { clearBadgeCounter(managerBadgeCounter); } catch {} try { resetManagerBadgeParts(); } catch {} try { detachSubTabSwipe(); } catch {} try { document.removeEventListener("click", closeMoreOnDoc); } catch {} try { unsub(); } catch {} if (tabCleanup) { try { tabCleanup(); } catch {} tabCleanup = null; } };
}
