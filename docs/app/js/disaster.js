// v1.2.25: ⚠️ 중대재해 알림 — 차량(대원) · 소팀장(지사팀장) · 본부 · 마스터 [중대재해] 탭이 같은 컴포넌트를 공유합니다.
//  데이터: system_config/major_disaster_alerts (GitHub Actions 2시간마다 자동 수집·갱신 · 새 글이 생기면 1회 자동 푸시)
//   · 카드: 발생일 + 사고 유형 배지(색상 구분) + 지역/업종 + 제목 + 1~2줄 요약 + 재발 방지 수칙 강조 박스 + [공식 원문 보기 ↗]
//   · 맨 위: 최근 자동 갱신 시각 · 빈 상태 안내
import { el, card, Pill, button, fullDateTime } from "./util.js";
import * as core from "./core.js";
// v1.2.34: 중대재해 새 알림(lastSeen 이후) 배지 반영
import { markDisasterAlertsViewed, setManagerBadgeParts, refreshAppBadge } from "./badge.js";

// 사고 유형별 배지 색상 — 6개 유형 모두 서로 다른 색 (추락=빨강 / 끼임=주황 / 감전=보라 / 질식=파랑 / 화재·폭발=주황빨강 / 기타=회색)
export const DISASTER_TYPE_STYLE = {
  "추락": { emoji: "⬇️", bg: "#FDE7E7", fg: "#B42318" },
  "끼임": { emoji: "⚙️", bg: "#FFF1D6", fg: "#8A5A00" },
  "감전": { emoji: "⚡", bg: "#EDE9FE", fg: "#5B21B6" },
  "질식": { emoji: "🌫️", bg: "#E1ECFF", fg: "#003594" },
  "화재·폭발": { emoji: "🔥", bg: "#FFE4D6", fg: "#C2410C" },
  "기타": { emoji: "⚠️", bg: "#E9EDF3", fg: "#475467" },
};

export function accidentTypePill(type) {
  const t = String(type || "기타").trim() || "기타";
  const st = DISASTER_TYPE_STYLE[t] || DISASTER_TYPE_STYLE["기타"];
  return el("span", {
    class: "pill disaster-type-pill", text: `${st.emoji} ${t}`,
    style: { backgroundColor: st.bg, color: st.fg },
  });
}

/* ---------------- 중대재해 카드 1건 ---------------- */
export function disasterAlertCard(a) {
  const item = a || {};
  const type = String(item.accidentType || "기타");
  const c = card();
  c.classList.add("disaster-card");
  c.dataset.type = type;

  // ① 발생일 + 사고 유형 배지 + 지역/업종
  c.appendChild(el("div", { class: "row row-wrap disaster-top" }, [
    accidentTypePill(type),
    el("span", { class: "disaster-date", text: item.date || "" }),
    (item.region || item.industry)
      ? el("span", { class: "small muted disaster-loc", text: [item.region, item.industry].filter(Boolean).join(" · ") })
      : null,
  ]));

  // ② 제목 · 1~2줄 요약
  c.appendChild(el("div", { class: "disaster-title", text: item.title || "중대재해 알림" }));
  if (item.summary) c.appendChild(el("div", { class: "small disaster-summary", text: item.summary }));

  // ③ 재발 방지 수칙 강조 박스
  if (item.prevention) {
    c.appendChild(el("div", { class: "disaster-prevention" }, [
      el("div", { class: "disaster-prevention-label", text: "🦺 재발 방지 수칙" }),
      el("div", { class: "disaster-prevention-text", text: item.prevention }),
    ]));
  }

  // ④ 출처 · 공식 원문 보기 ↗
  c.appendChild(el("div", { class: "row row-between disaster-foot" }, [
    el("span", { class: "small muted", text: item.source ? `출처 · ${item.source}` : "" }),
    item.url
      ? el("a", { href: item.url, target: "_blank", rel: "noopener noreferrer", class: "disaster-link", text: "공식 원문 보기 ↗" })
      : null,
  ]));
  return c;
}

/* ---------------- 맨 위: 최근 자동 갱신 시각 · 건수 ---------------- */
export function disasterHeaderCard({ feed, onRefresh = null, busy = false } = {}) {
  const alerts = (feed && Array.isArray(feed.alerts)) ? feed.alerts : [];
  const updated = feed && feed.updatedAt ? fullDateTime(feed.updatedAt) : "";
  const c = card();
  c.classList.add("disaster-header");
  c.appendChild(el("div", { class: "row row-between" }, [
    el("div", { class: "title", style: { margin: 0 }, text: "⚠️ 중대재해 알림" }),
    alerts.length ? Pill.red(`중대재해 ${alerts.length}건`) : Pill.gray("준비 중"),
  ]));
  c.appendChild(el("div", { class: "small muted mt6", text: "최근 산업현장 중대재해 사례와 재발 방지 수칙을 자동으로 모아 보여 줍니다. 2시간마다 자동 갱신되며, 새 소식이 올라오면 앱 알림으로 알려드립니다." }));
  c.appendChild(el("div", { class: "row row-wrap mt6", style: { alignItems: "center", gap: "8px" } }, [
    el("span", { class: "disaster-updated", text: updated ? `🔄 최근 자동 갱신 시각 · ${updated}` : "🔄 최근 자동 갱신 시각 · 아직 없음" }),
    onRefresh ? button(busy ? "불러오는 중…" : "새로고침", onRefresh, "outline", { class: "btn btn-outline btn-sm", disabled: busy }) : null,
  ]));
  c.appendChild(el("div", { class: "small muted mt6", text: "※ 보도·공식 발표 내용을 요약한 참고 자료이며, 사고 조사 결과는 공식 원문에서 확인하세요." }));
  return c;
}

/* ---------------- [중대재해] 탭 본문 (차량 · 소팀장 · 본부 · 마스터 공용) ---------------- */
export async function renderDisasterTab(host, { isAlive = () => true } = {}) {
  const state = { loading: true, busy: false, feed: null, message: null };

  const draw = () => {
    if (!isAlive()) return;
    host.replaceChildren();
    host.appendChild(disasterHeaderCard({ feed: state.feed, onRefresh: () => load(), busy: state.busy }));
    if (state.message) host.appendChild(el("div", { class: "banner banner-error", text: state.message }));
    if (state.loading) {
      host.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" }), "중대재해 알림을 불러오는 중…"]));
      return;
    }
    const alerts = (state.feed && Array.isArray(state.feed.alerts)) ? state.feed.alerts : [];
    if (!alerts.length) {
      host.appendChild(el("div", { class: "empty disaster-empty", text: "아직 등록된 중대재해 알림이 없습니다.\n자동 수집이 완료되면 최신 중대재해 사례가 여기에 표시됩니다." }));
      return;
    }
    host.appendChild(el("div", { class: "disaster-list" }, alerts.map((a) => disasterAlertCard(a))));
  };

  async function load() {
    state.loading = true; state.busy = true; state.message = null;
    draw();
    try {
      const feed = await core.getMajorDisasterAlerts();
      state.feed = feed || { alerts: [], updatedAt: 0 };
      // v1.2.34: 중대재해 새 알림(lastSeen 이후) 건수를 관리자 아이콘 배지에 반영 — 이미 불러온 피드만 사용(추가 읽기 0)
      try {
        const alerts = (state.feed && Array.isArray(state.feed.alerts)) ? state.feed.alerts : [];
        const newCount = markDisasterAlertsViewed(alerts);
        setManagerBadgeParts({ newDisasterAlerts: newCount });
        refreshAppBadge();
      } catch {}
    } catch (e) {
      state.message = "중대재해 알림을 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.";
    }
    state.loading = false; state.busy = false;
    draw();
  }

  await load();
}
