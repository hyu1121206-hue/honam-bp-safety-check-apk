// v1.2.0 정기점검 관리자 화면 — [블랙박스 점검] · [사다리 점검] · [차량용 소화기 점검] 각각 별도 메뉴(소팀장 · 본부 · 마스터 공용)
//  - 본부/마스터: 상단 소팀 필터 칩(전체 + 각 소팀명) · 전체 선택 시에도 소팀별 섹션으로 구분
//  - 각 소팀 헤더 요약: 남원BP소팀 · 대상 N대 · 완료 X · 불량 Y · 미제출 Z
//  - 블랙박스/사다리: 월 선택(이전/다음 달) · 소화기: 분기 선택(이전/다음 분기)
//  - 점검 카드(또는 현황 탭 차량 배지) 클릭 → 상세 모달(전체 항목 · 기타 메모 · 사진 확대/다운로드/공유)
//  - 월별/분기별 엑셀(CSV) 다운로드 (UTF-8 BOM · BP소팀 열 · 선택한 소팀 필터 반영)
import {
  INSPECTION_TYPES, INSPECTION_BAD_VALUES, MAX_INSPECTION_PHOTOS,
} from "./config.js";
import {
  el, clear, card, banner, button, Pill, toast, showModal, confirmDialog, monthKey, monthLabel, plusMonths,
  photoSrc, downloadBlob, formatClock, formatCallSign, formatStamp, textArea,
  inspectionType, inspectionIssues, inspectionItemLines, inspectionBadge,
  inspectionPhotoFileName, buildInspectionCsv, inspectionCsvFileName,
  downloadPhotoBase64, sharePhotoBase64,
  currentQuarter, quarterLabel, plusQuarters, kstParts, kstDateStr,
} from "./util.js";
import { INSPECTION_RULE_TEXT } from "./safetyculture.js";
import * as core from "./core.js";

/**
 * v1.2.26: 정기점검 기록 [삭제] 확인 팝업 — 관리자(mode="admin") · 차량(mode="vehicle") 공용
 *  · 차량·소팀장·본부·마스터 모두 [삭제] 가능 (권한은 Firestore 규칙이 서버에서 강제)
 *  · 실시간 구독(onSnapshot)이 켜져 있어 삭제 즉시 목록·집계·현황 배지·차량 화면이 새로고침 없이 갱신됩니다.
 */
export function openDeleteInspectionConfirm(insp, opts = {}) {
  if (!insp || !insp.id) return;
  const { mode = "admin", branchName = "", session = null, onDeleted = null } = opts;
  const schema = inspectionType(insp.type);
  const cs = `${formatCallSign(insp.callsign)}${insp.area ? ` [${insp.area}]` : ""}`;
  const isVehicle = mode === "vehicle";
  const body = el("div", {}, [
    el("div", { style: { fontWeight: "800" }, text: `${cs} · ${schema.menuLabel}${branchName ? ` · ${branchName}` : ""}` }),
    el("div", { class: "small muted mt6", text: `제출 일시: ${insp.date} ${formatClock(insp.createdAtMs)}` }),
    el("div", { class: "small mt10", style: { color: "var(--red)", fontWeight: "800", lineHeight: "1.5" }, text: isVehicle
      ? "이 점검 기록을 삭제할까요? 삭제하면 관리자 현황·집계에서도 함께 삭제됩니다."
      : "삭제하면 관리자 집계와 차량 앱의 제출 기록에서도 함께 삭제됩니다. 계속할까요?" }),
  ]);
  showModal({
    title: "점검 기록 삭제",
    body,
    actions: [
      { label: "취소", kind: "outline" },
      { label: "삭제", kind: "danger", onClick: async () => {
        const r = await core.deleteInspection(isVehicle ? session : null, insp);
        if (!r || !r.ok) { toast((r && r.message) || "점검 기록을 삭제하지 못했습니다.", "error"); return true; } // true = 팝업 유지
        toast("점검 기록을 삭제했습니다.", "ok");
        if (typeof onDeleted === "function") { try { onDeleted(); } catch {} }
        return undefined;
      } },
    ],
  });
}

/** 현재 월("YYYY-MM") — KST 기준 */
export function currentMonthKst() {
  const p = kstParts();
  return `${p.y}-${String(p.m).padStart(2, "0")}`;
}

/* ======================= v1.2.36: 정기점검 관리자 답변(피드백) ======================= */
/** 답변이 있을 때만 깔끔한 말풍선 박스로 표시 (관리자·대원 공용) */
export function buildInspectionReplyBubble(insp) {
  if (!insp || !insp.adminReply) return null;
  const meta = [insp.adminReplyBy || "관리자", insp.adminReplyAtMs ? formatStamp(insp.adminReplyAtMs) : ""].filter(Boolean).join(" · ");
  return el("div", { class: "reply-bubble mt6", "data-admin-reply": "1" }, [
    el("div", { class: "reply-bubble-head", text: `💬 관리자 답변${meta ? " · " + meta : ""}` }),
    el("div", { class: "reply-bubble-text", text: insp.adminReply }),
  ]);
}
/** 관리자 답변 작성·수정·삭제 모달 — 소팀장·본부·마스터만 저장 가능(규칙이 서버에서도 강제) */
export function openInspectionReplyModal(insp, { session = null, branchName = "", onDone = null } = {}) {
  if (!insp || !insp.id) return;
  const ta = textArea({ placeholder: "점검 내용에 대한 답변·지시를 입력하세요 (1000자 이내)", maxlength: "1000" });
  ta.value = insp.adminReply || "";
  const errEl = el("div", { class: "banner banner-error", hidden: true });
  let busy = false;
  const cs = `${formatCallSign(insp.callsign)}${insp.area ? ` [${insp.area}]` : ""}`;
  const body = el("div", {}, [
    el("div", { class: "small muted mb6", text: `${branchName ? branchName + " · " : ""}${cs} · ${insp.date} ${inspectionType(insp.type).menuLabel}` }),
    ta,
    el("div", { class: "mt6" }, [errEl]),
    insp.adminReply ? el("div", { class: "mt6" }, [button("답변 삭제", async () => {
      if (busy) return;
      const ok = await confirmDialog("답변 삭제", "이 정기점검의 관리자 답변을 삭제할까요?", { okLabel: "삭제", danger: true });
      if (!ok) return;
      busy = true;
      const r = await core.deleteInspectionReply(session, insp);
      busy = false;
      if (!r.ok) { errEl.textContent = r.message || "답변을 삭제하지 못했습니다."; errEl.hidden = false; return; }
      toast("답변을 삭제했습니다.", "ok");
      modal.close();
      if (typeof onDone === "function") { try { onDone(); } catch {} }
    }, "outline", { class: "btn btn-outline btn-sm", style: { color: "var(--red)" } })]): null,
  ]);
  const modal = showModal({
    title: insp.adminReply ? "정기점검 답변 수정" : "정기점검 답변 작성",
    body,
    actions: [
      { label: "취소", kind: "outline" },
      { label: "저장", kind: "primary", onClick: async () => {
        if (busy) return true;
        const text = String(ta.value || "").trim();
        if (!text) { errEl.textContent = "답변 내용을 입력하세요."; errEl.hidden = false; return true; }
        busy = true;
        const r = await core.saveInspectionReply(session, insp, text);
        busy = false;
        if (!r.ok) { errEl.textContent = r.message || "답변을 저장하지 못했습니다."; errEl.hidden = false; return true; }
        toast(insp.adminReply ? "답변을 수정했습니다." : "답변을 작성했습니다.", "ok");
        if (typeof onDone === "function") { try { onDone(); } catch {} }
        return undefined;
      } },
    ],
  });
}

/** 점검 사진 확대 모달 — 다운로드(저장) · 공유 */
export function openInspectionPhotoModal(insp, index) {
  const b64 = (insp.photos || [])[index];
  if (!b64) return;
  const fileName = inspectionPhotoFileName(insp, index);
  const body = el("div", {}, [
    el("img", { class: "photo-zoom", src: photoSrc(b64), alt: "정기점검 사진" }),
    el("div", { class: "small muted mt6", text: `${formatCallSign(insp.callsign)}${insp.area ? ` [${insp.area}]` : ""} · ${insp.date} · ${inspectionType(insp.type).label} 사진 ${index + 1}/${insp.photos.length}` }),
    el("div", { class: "row mt10" }, [
      button("⬇ 사진 다운로드(저장)", () => { downloadPhotoBase64(b64, fileName); toast("사진을 저장했습니다.", "ok"); }, "primary", { class: "btn btn-primary grow" }),
      button("📤 공유", () => sharePhotoBase64(b64, fileName, `${inspectionType(insp.type).menuLabel} 사진`), "outline", { class: "btn btn-outline grow" }),
    ]),
    el("div", { class: "small muted mt6", text: "공유는 카카오톡·드라이브 등 이 기기의 공유 기능을 사용합니다. 공유 기능이 없는 브라우저에서는 사진으로 저장됩니다." }),
  ]);
  showModal({ title: `${inspectionType(insp.type).menuLabel} 사진`, body, actions: [{ label: "닫기", kind: "outline" }] });
}

/** 소팀 필터 칩 — "전체" + 각 소팀명. selected = "all" | branchId */
export function buildBranchFilterChips(branches, selected, onSelect) {
  const row = el("div", { class: "row row-wrap", style: { marginBottom: "8px" } });
  row.appendChild(el("button", { type: "button", class: `chip${selected === "all" ? " selected" : ""}`, text: "전체", on: { click: () => onSelect("all") } }));
  for (const b of branches) {
    row.appendChild(el("button", { type: "button", class: `chip${selected === b.id ? " selected" : ""}`, text: b.displayTeamName, on: { click: () => onSelect(b.id) } }));
  }
  return row;
}

/**
 * 소팀별 점검 요약(파티션): 대상 N대 = 완료 + 불량 + 미제출
 *  vehicles: 그 소팀 차량들 · inspectionsByVehicle: vehicleId → 그 기간/종류 점검 목록
 */
export function summarizeInspectionStatus(vehicles, inspectionsByVehicle) {
  let done = 0, issue = 0, none = 0;
  for (const v of vehicles) {
    const list = inspectionsByVehicle.get(v.id) || [];
    if (!list.length) none++;
    else if (list.some((i) => inspectionIssues(i).length > 0)) issue++;
    else done++;
  }
  return { target: vehicles.length, done, issue, none };
}

/**
 * 관리자 정기점검 탭 렌더러 (점검 종류별 별도 메뉴).
 * @param host 내용을 그릴 컨테이너
 * @param opts { token, isAlive, type: "blackbox"|"ladder"|"extinguisher", onlyBranchId (소팀장이면 지사 ID, 본부/마스터는 null), branch (소팀장 지사 객체), branches (전체 지사 목록, 선택) }
 */
export async function renderInspectionAdminTab(host, opts = {}) {
  const { token = 0, isAlive = () => true, onlyBranchId = null, type = INSPECTION_TYPES[0].key, session = null, onReplyChanged = null } = opts;
  const schema = inspectionType(type);
  const isQuarter = schema.period === "quarter";
  const state = {
    period: isQuarter ? currentQuarter() : currentMonthKst(),
    branchFilter: onlyBranchId || "all", // 소팀장은 자기 지사 고정 · 본부/마스터는 '전체' 또는 지사 ID
    loading: true, message: null, branches: [], vehicles: [], inspections: [],
  };
  const rootEl = el("div", {});
  host.appendChild(rootEl);

  // ---- 지사·차량 목록 (대상 차량 수 계산용) ----
  let branches = opts.branches || [];
  if (!branches.length) {
    try {
      if (onlyBranchId && opts.branch) branches = [opts.branch];
      else branches = (await core.listBranches()).filter((b) => b.active);
    } catch { branches = []; }
  }
  if (onlyBranchId) branches = branches.filter((b) => b.id === onlyBranchId);
  const vehicles = [];
  for (const b of branches) {
    const list = await core.listVehicles(b.id).catch(() => []);
    for (const v of list.filter((x) => x.active)) vehicles.push({ ...v, branchName: b.displayTeamName });
  }
  state.branches = branches; state.vehicles = vehicles;
  const branchNameById = Object.fromEntries(branches.map((b) => [b.id, b.displayTeamName]));
  const myBranch = onlyBranchId ? (branches[0] || opts.branch || null) : null;
  const multiBranch = !onlyBranchId && branches.length > 1;

  // v1.2.26: 실시간 구독(onSnapshot) — 관리자·차량이 점검 기록을 삭제/제출/수정하면 목록·상단 집계가 새로고침 없이 즉시 갱신됩니다.
  let unsubLive = null;
  function subscribeLive() {
    if (unsubLive) { try { unsubLive(); } catch {} unsubLive = null; }
    const onData = (list) => {
      if (!isAlive()) { try { if (unsubLive) unsubLive(); } catch {} return; }
      state.inspections = list || [];
      state.loading = false;
      render();
    };
    const onErr = () => {
      if (!isAlive()) return;
      state.loading = false;
      state.message = "정기점검 기록을 실시간으로 불러오지 못했습니다. 새로고침을 눌러 다시 시도해 주세요.";
      render();
    };
    unsubLive = isQuarter
      ? core.observeInspectionsByQuarter(state.period, type, onlyBranchId, onData, onErr)
      : core.observeInspectionsByMonth(state.period, type, onlyBranchId, onData, onErr);
  }
  async function load() {
    state.loading = true; state.message = null;
    render();
    subscribeLive();
  }

  function render() {
    if (!isAlive()) return;
    clear(rootEl);

    // ---- 소팀 필터 칩 (본부·마스터) ----
    if (multiBranch) {
      rootEl.appendChild(buildBranchFilterChips(branches, state.branchFilter, (id) => { state.branchFilter = id; render(); }));
    }

    const periodText = isQuarter ? quarterLabel(state.period) : monthLabel(`${state.period}-01`);
    const periodUnit = isQuarter ? "분기" : "달";
    // ---- 월/분기 선택 ----
    rootEl.appendChild(el("div", { class: "row" }, [
      button(`◀ 이전 ${periodUnit}`, () => {
        state.period = isQuarter ? plusQuarters(state.period, -1) : monthKey(plusMonths(`${state.period}-01`, -1));
        load();
      }, "outline", { class: "btn btn-outline btn-sm" }),
      el("strong", { class: "grow", style: { textAlign: "center" }, text: `${periodText} · ${schema.menuLabel || schema.label}` }),
      button(`다음 ${periodUnit} ▶`, () => {
        state.period = isQuarter ? plusQuarters(state.period, 1) : monthKey(plusMonths(`${state.period}-01`, 1));
        load();
      }, "outline", { class: "btn btn-outline btn-sm" }),
    ]));

    if (state.message) rootEl.appendChild(banner(state.message, "error"));
    if (state.loading) {
      rootEl.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" }), "불러오는 중…"]));
      return;
    }

    // ---- 필터 적용 범위 ----
    const filterId = onlyBranchId || state.branchFilter;
    const scopeBranches = filterId === "all" ? branches : branches.filter((b) => b.id === filterId);
    const scopeBranchIds = new Set(scopeBranches.map((b) => b.id));
    const scopeVehicles = vehicles.filter((v) => scopeBranchIds.has(v.branchId));
    const insps = (state.inspections || []).filter((i) => scopeBranchIds.has(i.branchId));

    // 차량별 점검 목록
    const inspByVehicle = new Map();
    for (const insp of insps) {
      if (!inspByVehicle.has(insp.vehicleId)) inspByVehicle.set(insp.vehicleId, []);
      inspByVehicle.get(insp.vehicleId).push(insp);
    }

    // ---- 요약 카운트 (선택한 소팀 범위) ----
    const totalSum = summarizeInspectionStatus(scopeVehicles, inspByVehicle);
    const scopeName = filterId === "all" ? "전체" : (branchNameById[filterId] || "");
    const sumCard = card(
      el("div", { class: "row row-between" }, [
        el("div", { class: "title", style: { margin: 0 }, text: `${schema.icon} ${schema.menuLabel || schema.label} 현황${filterId === "all" ? "" : " · " + scopeName}` }),
        button("새로고침", () => load(), "outline", { class: "btn btn-outline btn-sm" }),
      ]),
      el("div", { class: "small mt6", style: { fontWeight: "800", color: "var(--royal)" }, text: `대상 ${totalSum.target}대 · 완료 ${totalSum.done}대 · 불량 ${totalSum.issue}대 · 미제출 ${totalSum.none}대` }),
      el("div", { class: "small muted", text: isQuarter
        ? `분기 점검 (1·4·7·10월) · ${INSPECTION_RULE_TEXT.extinguisher} · 미제출 알림 팝업 1~10일 · 제출은 이번 분기 점검을 1건 이상 올린 차량(재점검 포함)입니다.`
        : (type === "blackbox"
          ? `월 1회 정기점검 · ${INSPECTION_RULE_TEXT.blackbox} · 미제출 알림 팝업 15일~말일 · 제출은 이번 달 점검을 1건 이상 올린 차량(재점검 포함)입니다.`
          : `월 1회 정기점검 · ${INSPECTION_RULE_TEXT.ladder} (매월 1~2일 미제출 알림 팝업) · 제출은 이번 달 점검을 1건 이상 올린 차량(재점검 포함)입니다.`) }),
    );
    // ---- 월별/분기별 엑셀(CSV) — 현재 소팀 필터 반영 ----
    sumCard.appendChild(el("div", { class: "mt10" }, [button(
      `${periodText} ${schema.menuLabel || schema.label} 엑셀(CSV) 다운로드 · ${scopeName}`,
      () => {
        if (!insps.length) { toast(`${periodText}에 내려받을 정기점검 기록이 없습니다.`, "info"); return; }
        const csv = buildInspectionCsv(insps, { type, month: state.period, branchNames: branchNameById });
        const targetBranch = filterId === "all" ? null : scopeBranches[0] || null;
        downloadBlob(inspectionCsvFileName(targetBranch, state.period, type), csv);
        toast("엑셀(CSV) 파일을 만들었습니다.", "ok");
      },
      "outline", { class: "btn btn-outline btn-block" },
    )]));
    rootEl.appendChild(sumCard);

    if (!scopeBranches.length) {
      rootEl.appendChild(el("div", { class: "empty", text: "등록된 소팀이 없습니다." }));
      return;
    }

    // ---- 소팀별 섹션 (전체 선택 시에도 소팀별로 구분) ----
    for (const branch of scopeBranches) {
      const bVehicles = scopeVehicles.filter((v) => v.branchId === branch.id);
      const sum = summarizeInspectionStatus(bVehicles, inspByVehicle);
      const header = el("div", { class: "section-title", style: { marginTop: "14px" }, text: `${branch.displayTeamName} · 대상 ${sum.target}대 · 완료 ${sum.done} · 불량 ${sum.issue} · 미제출 ${sum.none}` });
      rootEl.appendChild(header);

      const bInsps = insps.filter((i) => i.branchId === branch.id)
        .sort((a, b) => String(a.callsign).localeCompare(String(b.callsign)) || (b.createdAtMs || 0) - (a.createdAtMs || 0));
      const unsubmitted = bVehicles.filter((v) => !inspByVehicle.has(v.id));
      if (unsubmitted.length) {
        const names = unsubmitted.slice(0, 12).map((v) => v.displayCallSign).join(", ") + (unsubmitted.length > 12 ? ` 외 ${unsubmitted.length - 12}대` : "");
        rootEl.appendChild(el("div", { class: "small", style: { color: "var(--red)", fontWeight: "700", padding: "0 2px 8px" }, text: `${isQuarter ? "이번 분기" : "이번 달"} 미제출(${unsubmitted.length}대): ${names}` }));
      }
      if (!bInsps.length) {
        rootEl.appendChild(el("div", { class: "empty", text: `${branch.displayTeamName}에 제출된 ${schema.menuLabel || schema.label} 기록이 없습니다.` }));
        continue;
      }

      for (const insp of bInsps) {
        const issues = inspectionIssues(insp);
        const vehicle = bVehicles.find((v) => v.id === insp.vehicleId) || { id: insp.vehicleId, callsign: insp.callsign, area: insp.area, driverName: "" };
        const openDetail = () => openVehicleInspectionDetailModal(vehicle, inspByVehicle.get(insp.vehicleId) || [insp], { branchName: branch.displayTeamName, type, session, onReplyChanged });
        const c = card(
          el("div", {
            class: "row row-between", role: "button", tabindex: "0", style: { cursor: "pointer" },
            on: { click: openDetail, keydown: (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); openDetail(); } } },
          }, [
            el("div", { class: "grow" }, [
              el("strong", { class: "title", style: { margin: 0 }, text: `${formatCallSign(insp.callsign)}${insp.area ? ` [${insp.area}]` : ""}` }),
              el("div", { class: "small muted", text: `${branch.displayTeamName} · ${insp.date} ${formatClock(insp.createdAtMs)}` }),
            ]),
            inspectionBadge(insp),
          ]),
        );
        if (insp.type === "blackbox") {
          c.appendChild(el("div", { class: "row row-wrap mt6" }, [
            Pill.blue(`종류 ${insp.blackboxType || "-"}`),
            Pill.gray(`버전 일자 ${insp.versionDate || "-"}`),
          ]));
        }
        if (insp.type === "extinguisher" && insp.items && insp.items.spares) {
          c.appendChild(el("div", { class: "row row-wrap mt6" }, [Pill.blue(`예비 차량용 소화기 ${insp.items.spares}대`)]));
        }
        if (issues.length) {
          c.appendChild(el("div", { class: "mt6" }, [
            el("div", { class: "small", style: { color: "var(--red)", fontWeight: "800" }, text: "이상 항목" }),
            ...issues.map((x) => el("div", { class: "small", style: { color: "var(--red)" }, text: `• ${x.label} → ${x.value}` })),
          ]));
        }
        if (insp.notes) c.appendChild(el("div", { class: "small mt6", text: "기타: " + insp.notes }));
        const replyBox = buildInspectionReplyBubble(insp);
        if (replyBox) c.appendChild(replyBox);
        const photos = insp.photos || [];
        if (photos.length) {
          c.appendChild(el("div", { class: "row row-wrap mt6" }, photos.slice(0, MAX_INSPECTION_PHOTOS).map((b64, idx) => el("img", {
            class: "photo-thumb-lg", src: photoSrc(b64), alt: `정기점검 사진 ${idx + 1}`,
            on: { click: (e) => { e.stopPropagation(); openInspectionPhotoModal(insp, idx); } },
          }))));
          c.appendChild(el("div", { class: "small muted mt6", text: `사진 ${photos.length}장 · 카드를 누르면 전체 항목·사진 다운로드/공유` }));
        } else {
          c.appendChild(el("div", { class: "small muted mt6", text: "카드를 누르면 전체 항목·상세 보기" }));
        }
        // v1.2.26: 카드 우측 하단 [삭제] — 확인 팝업 후 삭제, 실시간 구독으로 목록·집계 즉시 갱신
        // v1.2.36: 관리자 답변 [답변 작성]/[수정]/[삭제] — 대원 화면에 실시간 반영
        const replyRow = el("div", { class: "row row-wrap mt6", style: { justifyContent: "flex-end" } });
        if (session && session.role && session.role !== "vehicle") {
          replyRow.appendChild(el("button", {
            type: "button", class: "btn btn-tonal btn-sm insp-reply-btn", text: insp.adminReply ? "💬 답변 수정" : "💬 답변 작성",
            "aria-label": `${formatCallSign(insp.callsign)} ${schema.menuLabel} 관리자 답변 ${insp.adminReply ? "수정" : "작성"}`,
            on: { click: (e) => { e.stopPropagation(); openInspectionReplyModal(insp, { session, branchName: branch.displayTeamName, onDone: onReplyChanged }); } },
          }));
        }
        replyRow.appendChild(el("button", {
          type: "button", class: "btn btn-outline btn-sm insp-del-btn", text: "삭제",
          style: { color: "var(--red)", borderColor: "var(--red)", fontWeight: "800" },
          "aria-label": `${formatCallSign(insp.callsign)} ${schema.menuLabel} 기록 삭제`,
          on: { click: (e) => { e.stopPropagation(); openDeleteInspectionConfirm(insp, { mode: "admin", branchName: branch.displayTeamName }); } },
        }));
        c.appendChild(replyRow);
        rootEl.appendChild(c);
      }
    }
  }

  await load();
  return () => { try { if (unsubLive) unsubLive(); } catch {} unsubLive = null; };
}

/* ======================= v1.2.0: 현황 탭 — 차량별 3종 점검 배지 + 상세 모달 ======================= */
/** 이번 기간(월/분기)의 해당 종류 점검 목록 (최신순) */
export function inspectionsInCurrentPeriod(inspections, type, now = new Date()) {
  const period = type === "extinguisher" ? currentQuarter(now) : kstDateStr(now).slice(0, 7);
  return (inspections || []).filter((i) => i.type === type && (type === "extinguisher" ? i.quarter === period : i.month === period))
    .sort((a, b) => (b.createdAtMs || 0) - (a.createdAtMs || 0));
}
/** 차량의 3종 점검 상태: { type, label, status: "done"|"issue"|"none", latest, list } */
export function vehicleInspectionStatuses(vehicleInspections, now = new Date()) {
  return INSPECTION_TYPES.map((t) => {
    const list = inspectionsInCurrentPeriod(vehicleInspections, t.key, now);
    const latest = list[0] || null;
    const hasIssue = list.some((i) => inspectionIssues(i).length > 0);
    return { type: t.key, label: t.label, schema: t, status: latest ? (hasIssue ? "issue" : "done") : "none", latest, list };
  });
}
/**
 * 현황 탭 차량 카드 — 3종 점검 완료 여부 배지 (블랙박스: 완료/불량/미제출 · 사다리: … · 소화기: …)
 * 배지를 누르면 해당 차량의 점검 상세 모달(전체 항목 · 사진 확대/다운로드/공유)이 열립니다.
 */
export function buildVehicleInspectionBadges(vehicle, vehicleInspections, { branchName = "", now = new Date(), session = null } = {}) {
  const statuses = vehicleInspectionStatuses(vehicleInspections, now);
  const row = el("div", { class: "row row-wrap mt6" });
  for (const st of statuses) {
    const text = `${st.label}: ${st.status === "done" ? "완료" : st.status === "issue" ? "불량" : "미제출"}`;
    const cls = st.status === "done" ? "pill-green" : st.status === "issue" ? "pill-red" : "pill-gray";
    row.appendChild(el("button", {
      type: "button", class: `pill ${cls}`, text, "aria-label": `눌러서 ${st.schema.menuLabel} 상세 보기`,
      style: { border: 0, cursor: "pointer", fontFamily: "inherit" },
      on: { click: () => openVehicleInspectionDetailModal(vehicle, vehicleInspections, { branchName, type: st.type, session }) },
    }));
  }
  return row;
}

/** 차량 점검 상세 모달 — 전체 항목별 결과 · 기타 메모 · 사진 확대/다운로드/공유 (+ v1.2.36 관리자 답변) */
export function openVehicleInspectionDetailModal(vehicle, vehicleInspections, { branchName = "", type = null, branchId = "", session = null, onReplyChanged = null } = {}) {
  const now = new Date();
  const cs = formatCallSign((vehicle && vehicle.callsign) || "") + (vehicle && vehicle.area ? ` [${vehicle.area}]` : "");
  const dn = String((vehicle && vehicle.driverName) || "").trim();
  const dnShown = dn && dn !== (vehicle.callsign || "") && dn !== formatCallSign(vehicle.callsign || "") && dn !== cs ? dn : "";
  const body = el("div", {});
  body.appendChild(el("div", { class: "small muted mb6", text: `${branchName ? branchName + " · " : ""}${cs}${dnShown ? " · " + dnShown : ""}` }));
  const types = type ? INSPECTION_TYPES.filter((t) => t.key === type) : INSPECTION_TYPES;
  let anyRecord = false;
  for (const schema of types) {
    const isQ = schema.period === "quarter";
    const inPeriod = inspectionsInCurrentPeriod(vehicleInspections, schema.key, now);
    const allOfType = (vehicleInspections || []).filter((i) => i.type === schema.key).sort((a, b) => (b.createdAtMs || 0) - (a.createdAtMs || 0));
    const list = inPeriod.length ? inPeriod : allOfType.slice(0, 1);
    const periodText = isQ ? quarterLabel(currentQuarter(now)) : monthLabel(`${kstDateStr(now).slice(0, 7)}-01`);
    const sec = card(
      el("div", { class: "row row-between" }, [
        el("div", { class: "title", style: { margin: 0 }, text: `${schema.icon} ${schema.menuLabel}` }),
        inPeriod.length
          ? (inPeriod.some((i) => inspectionIssues(i).length > 0) ? Pill.red("불량") : Pill.green("완료"))
          : Pill.gray("미제출"),
      ]),
      el("div", { class: "small muted", text: `${periodText} 기준 · ${inPeriod.length ? `제출 ${inPeriod.length}건` : (allOfType.length ? "이번 기간 미제출 · 최근 기록 표시" : "제출 기록 없음")}` }),
    );
    if (!list.length) {
      sec.appendChild(el("div", { class: "small muted mt6", text: "아직 점검 기록이 없습니다." }));
    } else {
      anyRecord = true;
      for (const insp of list) {
        const issues = inspectionIssues(insp);
        const block = el("div", { class: "item mt10" }, [
          el("div", { class: "row row-between" }, [
            el("strong", { text: `${insp.date} ${formatClock(insp.createdAtMs)}` }),
            inspectionBadge(insp),
          ]),
        ]);
        if (insp.type === "blackbox") {
          block.appendChild(el("div", { class: "row row-wrap mt6" }, [
            Pill.blue(`블랙박스 종류 ${insp.blackboxType || "-"}`), Pill.gray(`버전 일자 ${insp.versionDate || "-"}`),
          ]));
        }
        const box = el("div", { class: "msg-box mt6" });
        inspectionItemLines(insp).forEach((l) => box.appendChild(el("div", { class: "item-line" }, [
          el("span", { class: "k2", text: l.label }),
          el("span", { class: `v2${INSPECTION_BAD_VALUES.includes(l.value) ? " bad" : ""}`, text: l.value || "-" }),
        ])));
        block.appendChild(box);
        if (issues.length) block.appendChild(el("div", { class: "small mt6", style: { color: "var(--red)", fontWeight: "800" }, text: `이상 ${issues.length}건: ` + issues.map((x) => `${x.label}=${x.value}`).join(" · ") }));
        if (insp.notes) block.appendChild(el("div", { class: "small mt6", text: "기타: " + insp.notes }));
        const photos = insp.photos || [];
        if (photos.length) {
          block.appendChild(el("div", { class: "field-label mt6", text: `첨부 사진 ${photos.length}장 (눌러서 확대)` }));
          block.appendChild(el("div", { class: "row row-wrap mt6" }, photos.map((b64, idx) => el("img", {
            class: "photo-thumb-lg", src: photoSrc(b64), alt: `점검 사진 ${idx + 1}`, on: { click: () => openInspectionPhotoModal(insp, idx) },
          }))));
          photos.forEach((b64, idx) => {
            const fileName = inspectionPhotoFileName(insp, idx);
            block.appendChild(el("div", { class: "row mt6" }, [
              button(`⬇ 사진${idx + 1} 다운로드`, () => { downloadPhotoBase64(b64, fileName); toast("사진을 저장했습니다.", "ok"); }, "primary", { class: "btn btn-primary btn-sm grow" }),
              button(`📤 사진${idx + 1} 공유`, () => sharePhotoBase64(b64, fileName, `${schema.menuLabel} 사진`), "outline", { class: "btn btn-outline btn-sm grow" }),
            ]));
          });
        }
        // v1.2.26: 상세 모달에도 빨간 [삭제] — 확인 팝업 후 삭제하고 모달을 닫습니다.
        block.appendChild(el("div", { class: "row mt6", style: { justifyContent: "flex-end" } }, [
          button("삭제", () => openDeleteInspectionConfirm(insp, { mode: "admin", branchName, onDeleted: () => { try { modal.close(); } catch {} } }), "danger", { class: "btn btn-danger btn-sm" }),
        ]));
        // v1.2.36: 관리자 답변 말풍선 + [답변 작성]/[수정] 버튼
        const rb = buildInspectionReplyBubble(insp);
        if (rb) block.appendChild(rb);
        if (session && session.role && session.role !== "vehicle") {
          block.appendChild(el("div", { class: "row mt6", style: { justifyContent: "flex-end" } }, [
            button(insp.adminReply ? "💬 답변 수정" : "💬 답변 작성", () => openInspectionReplyModal(insp, { session, branchName, onDone: onReplyChanged }), "tonal", { class: "btn btn-tonal btn-sm insp-reply-btn" }),
          ]));
        }
        sec.appendChild(block);
      }
    }
    body.appendChild(sec);
  }
  if (!anyRecord) body.appendChild(el("div", { class: "small muted mt6", text: "아직 제출된 정기점검이 없습니다." }));
  const modal = showModal({ title: `${cs} · 점검 상세`, body, actions: [{ label: "닫기", kind: "outline" }] });
}
