// 보안 잠금(본부·소팀장) / 보안 관리(마스터) 화면
import { el, clear, card, banner, button, Pill, toast, formatStamp, confirmDialog, routeError } from "./util.js";
import * as core from "./core.js";

function blockCard(block, session, onChange) {
  const can = core.canUnlockBlock(block, session);
  const blocking = block.isCurrentlyBlocking;
  // v1.2.27: 차량 차단은 '남원BP소팀 · 595호 [남원]'처럼 누구인지 한눈에 표시 (없으면 '차량 (번호 미확인)')
  const who = block.targetLabel || block.roleLabel;
  return card(
    el("div", { class: "row row-between" }, [
      el("strong", { text: who }),
      blocking ? Pill.red("차단 중") : (block.isExpired ? Pill.amber("기간 만료") : Pill.gray("해제됨")),
    ]),
    el("div", { class: "small muted mt6", text: `UID ${block.uid.slice(0, 8)}… · ${block.reason || "사유 없음"}` }),
    el("div", { class: "small muted", text: `차단 ${formatStamp(block.blockedAt)}` + (block.lockedUntil ? ` · 잠금 종료 ${formatStamp(block.lockedUntil)}` : "") + (block.permanent ? " · 영구" : "") }),
    block.active && can ? el("div", { class: "mt6" }, [button("잠금 해제", async () => {
      const ok = await confirmDialog("자동 잠금 해제", `${who} 계정(UID ${block.uid.slice(0, 8)}…)의 잠금을 해제할까요?\n사유: ${block.reason}`, { okLabel: "해제" });
      if (!ok) return;
      const r = await core.unlockSecurityBlock(block, session);
      if (r.ok) { toast("잠금을 해제했습니다.", "ok"); onChange(); } else toast(r.message, "error");
    }, "outline", { class: "btn btn-outline btn-sm" })]) : null,
  );
}

export async function renderSecurityBlocksTab(container, { session, isAlive = () => true }) {
  let blocks = [], loading = true, message = null;
  async function load() {
    loading = true;
    blocks = await core.listSecurityBlocks(session);
    loading = false;
    if (!isAlive()) return;
    render();
  }
  function render() {
    if (!isAlive()) return;
    clear(container);
    container.appendChild(el("div", { class: "row row-between" }, [
      el("div", { class: "title", text: "자동 잠금(차단) 목록" }),
      button("새로고침", load, "outline", { class: "btn btn-outline btn-sm" }),
    ]));
    container.appendChild(el("div", { class: "small muted mb6", text: session.role === "hq"
      ? "본부 관리자는 본부·소팀장·차량 자동 잠금을 해제할 수 있습니다. 마스터·미상 차단은 마스터만 해제할 수 있습니다."
      : "소팀장은 같은 소팀 차량의 자동 잠금만 해제할 수 있습니다." }));
    if (message) container.appendChild(banner(message, "error"));
    if (loading) { container.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" })])); return; }
    const active = blocks.filter((b) => b.isCurrentlyBlocking);
    const others = blocks.filter((b) => !b.isCurrentlyBlocking);
    if (!blocks.length) container.appendChild(el("div", { class: "empty", text: "차단 기록이 없습니다." }));
    if (active.length) container.appendChild(el("div", { class: "section-title", text: `현재 차단 중 ${active.length}건` }));
    for (const b of active) container.appendChild(blockCard(b, session, load));
    if (others.length) container.appendChild(el("div", { class: "section-title", text: "지난 차단 기록" }));
    for (const b of others) container.appendChild(blockCard(b, session, load));
  }
  await load();
}

export async function renderSecurityAdminTab(container, { session, isAlive = () => true }) {
  let policy = null, logs = [], blocks = [], loading = true, message = null, info = null, saving = false;
  // v1.2.9: 마스터 원터치 DB 최적화·정리 · 절약 모드 상태 점검 리포트
  let report = null, optimizing = false;
  async function load() {
    loading = true;
    try {
      const [p, l, b, rep] = await Promise.all([
        core.getSecurityPolicy().catch(() => null),
        core.listSecurityAuditLogs(50).catch(() => []),
        core.listSecurityBlocks(session).catch(() => []),
        core.getDbHealthReport().catch(() => null),
      ]);
      policy = p; logs = l; blocks = b; if (rep) report = rep;
    } catch (e) { message = routeError(e); }
    loading = false;
    if (!isAlive()) return;
    render();
  }
  function render() {
    if (!isAlive()) return;
    clear(container);
    if (message) container.appendChild(banner(message, "error"));
    if (info) container.appendChild(banner(info, "ok"));
    if (loading) { container.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" })])); return; }
    const on = !!(policy && policy.maintenanceMode);
    const unread = logs.filter((l) => l.createdAt > ((policy && policy.lastReadAt) || 0)).length;

    // ---- 마스터 전용 잠금 모드 ----
    const toggle = el("input", { type: "checkbox", checked: on });
    toggle.addEventListener("change", async () => { toggle.checked = on; });
    container.appendChild(card(
      el("div", { class: "title", text: "마스터 전용 잠금 모드 (점검 모드)" }),
      el("div", { class: "small muted", text: "켜면 마스터를 제외한 모든 사용자의 로그인·업무 데이터 접근이 서버에서 차단됩니다." }),
      el("div", { class: "row row-between mt10" }, [
        el("strong", { text: on ? "현재: 켜짐 (마스터 외 접근 차단)" : "현재: 꺼짐 (정상 운영)" }),
        button(on ? "잠금 모드 끄기" : "잠금 모드 켜기", async () => {
          const next = !on;
          if (next) {
            const ok = await confirmDialog("마스터 전용 잠금 모드", "잠금 모드를 켜면 마스터를 제외한 모든 사용자가 앱을 쓸 수 없습니다.\n계속할까요?", { okLabel: "켜기", danger: true });
            if (!ok) return;
          }
          saving = true;
          const r = await core.setMaintenanceMode(next);
          saving = false;
          if (r.ok) { info = next ? "잠금 모드를 켰습니다." : "잠금 모드를 껐습니다."; message = null; await load(); }
          else { message = r.message; render(); }
        }, on ? "outline" : "danger", { class: `btn btn-${on ? "outline" : "danger"} btn-sm` }),
      ]),
    ));

    // ---- v1.2.9: ⚡ DB 최적화 · 절약 모드 (마스터 전용) ----
    const ecoOn = !!(policy && policy.economyMode);
    const rep = report;
    const reportBlock = el("div", { class: "mt10", id: "db-health-report" }, rep ? [
      el("div", { class: "row row-between" }, [
        el("strong", { class: "small", text: "상태 점검 결과" }),
        rep.status.level === "green" ? Pill.green(rep.status.label) : rep.status.level === "amber" ? Pill.amber(rep.status.label) : Pill.red(rep.status.label),
      ]),
      el("div", { class: "small muted mt6", text: `등록 차량 ${rep.vehiclesActive}대 (전체 ${rep.vehiclesTotal}대 · 비활성 ${rep.vehiclesTotal - rep.vehiclesActive}대) · 소팀 ${rep.branchesActive}곳 (전체 ${rep.branchesTotal}곳)` }),
      el("div", { class: "small muted", text: `총 로그 ${rep.logsTotal.toLocaleString()}건 — 로그인 기록 ${rep.loginLogsTotal.toLocaleString()}건 · 푸시 수신 기록 ${rep.receiptsTotal.toLocaleString()}건` }),
      el("div", { class: "small mt6", style: { fontWeight: "700" }, text: `오늘 추정 쓰기 ${rep.todayWrites.toLocaleString()}건 / ${rep.writesLimit.toLocaleString()} (${rep.writesPct}%) · 오늘 추정 읽기 약 ${rep.estReads.toLocaleString()}건 / ${rep.readsLimit.toLocaleString()} (${rep.readsPct}%)` }),
      el("div", { class: "progress" }, [el("div", { class: "progress-bar", style: { width: Math.min(100, Math.max(rep.readsPct, rep.writesPct)) + "%" } })]),
      el("div", { class: "small muted", text: `무료 Spark 한도 기준 추정치(실제 사용량은 Firebase 콘솔 확인) · 읽기 추정 = 현황 1회 로드 ${rep.perOpenReads}건 × 3회 + 오늘 쓰기 × 관리자 기기 ${rep.adminDevices}대` }),
      el("div", { class: "small muted mt6", text: `점검: 만료된 자동 잠금 ${rep.expiredBlocks}건 · 비활성/고아 차량 ${rep.orphanVehicles}대 · 오늘 고아 수신 기록 ${rep.orphanTodayReceipts}건 · 오늘 중복 문서 ${rep.duplicateTodaySubs}건` }),
      el("div", { class: "small muted", text: `정리 대상은 ${rep.retentionDays}일 지난 로그인 기록 · 푸시 수신 기록뿐입니다. 차량 · 지사 · 제출 · 정기점검 · 일정 · 설정 등 운영·점검 원본은 절대 삭제하지 않습니다.` }),
    ] : [el("div", { class: "small muted", text: "상태 점검 결과를 불러오지 못했습니다. 아래 [새로고침]을 누르면 다시 불러옵니다." })]);

    container.appendChild(card(
      el("div", { class: "title", text: "⚡ DB 최적화 · 절약 모드" }),
      el("div", { class: "small muted", text: "실시간 조회 절약 모드 — 켜면 마스터/본부 [현황] 탭에서 접혀 있는 소팀의 차량·제출·수신 기록 실시간 구독을 끄고, 소팀을 펼칠 때만 구독합니다. (무료 Spark 읽기 50,000건/일 절약 · 기본 ON)" }),
      el("div", { class: "row row-between mt10" }, [
        el("strong", { text: ecoOn ? "절약 모드: 켜짐 (접힌 소팀 실시간 구독 안 함)" : "절약 모드: 꺼짐 (전체 소팀 실시간 구독)" }),
        button(ecoOn ? "절약 모드 끄기" : "절약 모드 켜기", async () => {
          if (saving) return;
          saving = true; render();
          const r = await core.setEconomyMode(!ecoOn);
          saving = false;
          if (r.ok) {
            info = !ecoOn ? "절약 모드를 켰습니다. 마스터/본부 현황 탭에서 접힌 소팀은 실시간 구독하지 않습니다." : "절약 모드를 껐습니다. 모든 소팀을 실시간 구독합니다.";
            message = null; await load();
          } else { message = r.message; render(); }
        }, ecoOn ? "outline" : "primary", { class: `btn btn-${ecoOn ? "outline" : "primary"} btn-sm`, disabled: saving }),
      ]),
      reportBlock,
      el("div", { class: "mt10" }, [button(optimizing ? "정리 중…" : "⚡ 지금 DB 최적화·정리", async () => {
        if (optimizing) return;
        const ok = await confirmDialog("⚡ DB 최적화·정리", "30일 지난 기록만 안전하게 정리합니다.\n\n• vehicle_login_logs (차량 로그인 기록) — 30일 초과분 삭제\n• push_receipts (푸시 수신 기록) — 30일 초과분 삭제\n\n차량 · 지사 · 제출 · 정기점검 · 일정 · 설정 등 운영 원본은 절대 삭제하지 않습니다.\n지금 실행할까요?", { okLabel: "정리 실행", danger: true });
        if (!ok) return;
        optimizing = true; render();
        const r = await core.optimizeDatabase();
        optimizing = false;
        if (r.ok) {
          if (r.report) report = r.report;
          info = `⚡ DB 정리 완료 — 30일 지난 로그인 기록 ${r.deletedLoginLogs}건 · 푸시 수신 기록 ${r.deletedPushReceipts}건 삭제 (${r.cutoffDate} 이전)`;
          message = null;
          toast(`DB 정리 완료 · 로그인 기록 ${r.deletedLoginLogs}건 · 푸시 수신 기록 ${r.deletedPushReceipts}건`, "ok");
          render();
        } else { message = r.message; render(); }
      }, "danger", { class: "btn btn-danger btn-block", disabled: optimizing })]),
    ));

    // ---- 보안 기록 ----
    container.appendChild(el("div", { class: "row row-between mt10" }, [
      el("div", { class: "section-title", style: { margin: 0 }, text: `보안 기록 ${logs.length}건` + (unread ? ` · 미확인 ${unread}건` : "") }),
      button("모두 확인", async () => {
        const r = await core.markSecurityLogsRead();
        if (r.ok) { toast("모두 확인 처리했습니다.", "ok"); await load(); } else toast(r.message, "error");
      }, "outline", { class: "btn btn-outline btn-sm" }),
    ]));
    if (!logs.length) container.appendChild(el("div", { class: "empty", text: "보안 기록이 없습니다." }));
    for (const l of logs) {
      container.appendChild(card(
        el("div", { class: "row row-between" }, [
          el("div", { class: "row row-wrap" }, [
            el("strong", { text: l.eventLabel }),
            // v1.2.27: '남원BP소팀 · 595호 [남원]'처럼 소팀명·호출부호 표시 (없으면 '차량 (번호 미확인)')
            el("span", { class: "small", style: { fontWeight: "700", color: "var(--royal)" }, text: l.targetLabel || l.roleLabel || l.targetRole || "-" }),
          ]),
          l.createdAt > ((policy && policy.lastReadAt) || 0) ? Pill.red("새 기록") : Pill.gray("확인됨"),
        ]),
        el("div", { class: "small", text: l.detail }),
        el("div", { class: "small muted mt6", text: `${formatStamp(l.createdAt)} · UID ${(l.uid || "").slice(0, 8)}…` }),
      ));
    }

    // ---- 차단 UID ----
    container.appendChild(el("div", { class: "section-title", text: "차단(자동 잠금) UID" }));
    if (!blocks.length) container.appendChild(el("div", { class: "empty", text: "차단 기록이 없습니다." }));
    for (const b of blocks) container.appendChild(blockCard(b, session, load));
    container.appendChild(el("div", { class: "mt10" }, [button("새로고침", load, "outline", { class: "btn btn-outline btn-block" })]));
  }
  await load();
}
