// v1.2.27: 하단 고정 내비 5탭 + 상단 세부 탭 (소팀장·본부·마스터 공통)
// v1.2.30: 대원(차량) 화면 하단 5탭(홈·안전체크·뉴스·정기점검·제출기록)에 같은 컴포넌트·아이콘 스타일 사용
import { el } from "./util.js";

// 깔끔한 단색/아웃라인 벡터 아이콘 (선택 시 currentColor = #2563EB)
const ICONS = {
  // v1.2.30: 대원(차량) 하단 내비 5탭 — news·inspect 는 관리자(뉴스·점검)와 같은 아이콘
  home: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M3.5 10.5 12 3.5l8.5 7"/><path d="M5.5 9.5V19a1.5 1.5 0 0 0 1.5 1.5h10a1.5 1.5 0 0 0 1.5-1.5V9.5"/><path d="M9.5 20.5v-5.5h5v5.5"/></svg>',
  check: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="8.5"/><path d="m8.3 12.3 2.6 2.6 4.9-5"/></svg>',
  history: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="8.5"/><path d="M12 7.3V12l3.1 1.9"/></svg>',
  status: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="3.5" y="3.5" width="7" height="7" rx="1.6"/><rect x="13.5" y="3.5" width="7" height="7" rx="1.6"/><rect x="3.5" y="13.5" width="7" height="7" rx="1.6"/><rect x="13.5" y="13.5" width="7" height="7" rx="1.6"/></svg>',
  alert: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M18 8.5a6 6 0 0 0-12 0c0 6.5-2.5 6.5-2.5 8.5h17c0-2-2.5-2-2.5-8.5"/><path d="M10 20.5a2.2 2.2 0 0 0 4 0"/></svg>',
  inspect: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M9 4h6a1 1 0 0 1 1 1v1.5H8V5a1 1 0 0 1 1-1z"/><path d="M8 5.5H7a2 2 0 0 0-2 2V19a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V7.5a2 2 0 0 0-2-2h-1"/><path d="m9 14 2 2 4-4"/></svg>',
  news: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4 5h13a2 2 0 0 1 2 2v12H6a2 2 0 0 1-2-2z"/><path d="M19 9.5h1a1 1 0 0 1 1 1V19a2 2 0 0 1-2 2"/><path d="M7.5 9h6M7.5 12.5h6M7.5 16h4"/></svg>',
  manage: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12.22 2.2h-.44a2 2 0 0 0-2 2v.18a2 2 0 0 1-1 1.73l-.43.25a2 2 0 0 1-2 0l-.15-.08a2 2 0 0 0-2.73.73l-.22.38a2 2 0 0 0 .73 2.73l.15.1a2 2 0 0 1 1 1.72v.51a2 2 0 0 1-1 1.74l-.15.09a2 2 0 0 0-.73 2.73l.22.38a2 2 0 0 0 2.73.73l.15-.08a2 2 0 0 1 2 0l.43.25a2 2 0 0 1 1 1.73v.18a2 2 0 0 0 2 2h.44a2 2 0 0 0 2-2v-.18a2 2 0 0 1 1-1.73l.43-.25a2 2 0 0 1 2 0l.15.08a2 2 0 0 0 2.73-.73l.22-.39a2 2 0 0 0-.73-2.73l-.15-.08a2 2 0 0 1-1-1.74v-.5a2 2 0 0 1 1-1.74l.15-.09a2 2 0 0 0 .73-2.73l-.22-.38a2 2 0 0 0-2.73-.73l-.15.08a2 2 0 0 1-2 0l-.43-.25a2 2 0 0 1-1-1.73V4.2a2 2 0 0 0-2-2z"/><circle cx="12" cy="12" r="3"/></svg>',
};

export function buildBottomNav(groups, activeKey, onSelect) {
  const nav = el("nav", { class: "bottom-nav", "aria-label": "주요 메뉴" });
  for (const g of groups) {
    const selected = g.key === activeKey;
    const btn = el("button", {
      type: "button",
      class: `bottom-nav-btn${selected ? " active" : ""}`,
      "aria-current": selected ? "page" : null,
      "data-nav": g.key,
      on: { click: () => onSelect(g.key) },
    });
    const icon = el("span", { class: "bn-icon" });
    icon.innerHTML = ICONS[g.key] || "";
    btn.appendChild(icon);
    btn.appendChild(el("span", { class: "bn-label", text: g.label }));
    nav.appendChild(btn);
  }
  return nav;
}

export function buildSubTabs(subs, activeKey, onSelect) {
  const nav = el("nav", { class: "tabs subtabs", "aria-label": "세부 메뉴" });
  for (const s of subs) {
    nav.appendChild(el("button", {
      type: "button",
      class: `tab${s.key === activeKey ? " active" : ""}`,
      "data-sub": s.key,
      text: s.label,
      on: { click: () => onSelect(s.key) },
    }));
  }
  return nav;
}

/* ======================= v1.2.31: 세부 탭 좌우 스와이프 전환 =======================
 *  · 세부 탭이 2개 이상인 그룹(현황 · 알림 · 점검 · 뉴스 · 관리 및 차량 뉴스 · 정기점검)에서만 동작합니다.
 *  · 가로 이동 거리 ≥ 60px AND |dx| > |dy| × 1.5 일 때만 전환 → 세로 스크롤 방해 금지.
 *  · input · textarea · select · table · .table-wrap · 가로 스크롤 요소(scrollWidth > clientWidth) ·
 *    모달 · 상단 세부탭 줄 · 하단 내비에서 시작한 터치는 제외.
 *  · 첫 탭에서 오른쪽 / 마지막 탭에서 왼쪽 스와이프는 무시합니다.
 *  · 반환값은 이벤트 해지 함수입니다.  */
const SWIPE_MIN_DISTANCE_PX = 60;
const SWIPE_HORIZONTAL_RATIO = 1.5;
const SWIPE_EXCLUDE_SELECTOR = "input, textarea, select, option, table, .table-wrap, [contenteditable], [contenteditable='true'], .modal-overlay, .modal, .tabs, .bottom-nav, .app-bar, [data-swipe-ignore]";

function isSwipeExcludedTarget(target, rootEl) {
  if (!target || typeof target.closest !== "function") return false;
  if (target.closest(SWIPE_EXCLUDE_SELECTOR)) return true;
  let node = target;
  while (node && node !== rootEl && node.nodeType === 1) {
    const tag = node.tagName;
    if (tag === "INPUT" || tag === "TEXTAREA" || tag === "SELECT" || tag === "TABLE" || tag === "OPTION") return true;
    if (node.classList && (node.classList.contains("table-wrap") || node.classList.contains("modal-overlay"))) return true;
    if (typeof window !== "undefined" && window.getComputedStyle) {
      const ox = window.getComputedStyle(node).overflowX;
      if ((ox === "auto" || ox === "scroll") && node.scrollWidth > node.clientWidth + 1) return true;
    }
    node = node.parentElement;
  }
  return false;
}

export function attachSubTabSwipe(rootEl, { getSubs, getActiveKey, onSelect } = {}) {
  if (!rootEl || typeof rootEl.addEventListener !== "function") return () => {};
  let start = null;
  const onStart = (e) => {
    if (!e.touches || e.touches.length !== 1) { start = null; return; }
    const t = e.touches[0];
    if (isSwipeExcludedTarget(e.target, rootEl)) { start = null; return; }
    start = { x: t.clientX, y: t.clientY, id: t.identifier };
  };
  const onEnd = (e) => {
    const s = start; start = null;
    if (!s) return;
    let t = null;
    if (e.changedTouches && e.changedTouches.length) {
      for (const c of e.changedTouches) { if (c.identifier === s.id) { t = c; break; } }
      if (!t) t = e.changedTouches[0];
    }
    if (!t) return;
    const dx = t.clientX - s.x, dy = t.clientY - s.y;
    if (Math.abs(dx) < SWIPE_MIN_DISTANCE_PX) return;
    if (Math.abs(dx) <= Math.abs(dy) * SWIPE_HORIZONTAL_RATIO) return;
    const subs = (typeof getSubs === "function" ? getSubs() : []) || [];
    if (subs.length < 2) return;
    const active = typeof getActiveKey === "function" ? getActiveKey() : "";
    const idx = subs.findIndex((x) => x.key === active);
    if (idx < 0) return;
    const nextIdx = dx < 0 ? idx + 1 : idx - 1; // 왼쪽 스와이프 → 다음 탭 · 오른쪽 스와이프 → 이전 탭
    if (nextIdx < 0 || nextIdx >= subs.length) return;
    if (e.cancelable) { try { e.preventDefault(); } catch {} } // 스와이프 뒤 버튼 클릭(아코디언 토글 등)이 겹치지 않게
    if (typeof onSelect === "function") onSelect(subs[nextIdx].key);
  };
  const onCancel = () => { start = null; };
  rootEl.addEventListener("touchstart", onStart, { passive: true });
  rootEl.addEventListener("touchend", onEnd, { passive: false });
  rootEl.addEventListener("touchcancel", onCancel, { passive: true });
  return () => {
    rootEl.removeEventListener("touchstart", onStart);
    rootEl.removeEventListener("touchend", onEnd);
    rootEl.removeEventListener("touchcancel", onCancel);
  };
}
