// 보안 잠금(본부·소팀장) / 보안 관리(마스터) 화면
import { el, clear, card, banner, button, Pill, toast, formatStamp, confirmDialog, routeError } from "./util.js";
import * as core from "./core.js";

function blockCard(block, session, onChange) {
  const can = core.canUnlockBlock(block, session);
  const blocking = block.isCurrentlyBlocking;
  return card(
    el("div", { class: "row row-between" }, [
      el("strong", { text: block.roleLabel }),
      blocking ? Pill.red("차단 중") : (block.isExpired ? Pill.amber("기간 만료") : Pill.gray("해제됨")),
    ]),
    el("div", { class: "small muted mt6", text: `UID ${block.uid.slice(0, 8)}… · ${block.reason || "사유 없음"}` }),
    el("div", { class: "small muted", text: `차단 ${formatStamp(block.blockedAt)}` + (block.lockedUntil ? ` · 잠금 종료 ${formatStamp(block.lockedUntil)}` : "") + (block.permanent ? " · 영구" : "") }),
    block.active && can ? el("div", { class: "mt6" }, [button("잠금 해제", async () => {
      const ok = await confirmDialog("자동 잠금 해제", `${block.roleLabel} 계정(UID ${block.uid.slice(0, 8)}…)의 잠금을 해제할까요?\n사유: ${block.reason}`, { okLabel: "해제" });
      if (!ok) return;
      const r = await core.unlockSecurityBlock(block, session);
      if (r.ok) { toast("잠금을 해제했습니다.", "ok"); onChange(); } else toast(r.message, "error");
    }, "outline", { class: "btn btn-outline btn-sm" })]) : null,
  );
}

export async function renderSecurityBlocksTab(container, { session }) {
  let blocks = [], loading = true, message = null;
  async function load() {
    loading = true;
    blocks = await core.listSecurityBlocks(session);
    loading = false;
    render();
  }
  function render() {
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

export async function renderSecurityAdminTab(container, { session }) {
  let policy = null, logs = [], blocks = [], loading = true, message = null, info = null, saving = false;
  async function load() {
    loading = true;
    try {
      const [p, l, b] = await Promise.all([
        core.getSecurityPolicy().catch(() => null),
        core.listSecurityAuditLogs(50).catch(() => []),
        core.listSecurityBlocks(session).catch(() => []),
      ]);
      policy = p; logs = l; blocks = b;
    } catch (e) { message = routeError(e); }
    loading = false;
    render();
  }
  function render() {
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
          el("strong", { text: l.eventLabel }),
          l.createdAt > ((policy && policy.lastReadAt) || 0) ? Pill.red("새 기록") : Pill.gray("확인됨"),
        ]),
        el("div", { class: "small muted mt6", text: `${formatStamp(l.createdAt)} · 대상 ${l.targetRole || "-"} · UID ${(l.uid || "").slice(0, 8)}…` }),
        el("div", { class: "small", text: l.detail }),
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
