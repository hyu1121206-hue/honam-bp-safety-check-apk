// v1.2.16: 안전뉴스 5건 = 공식 방송사 영상 뉴스 4건 + 5번째 '🌤️ 날씨·기상 안전뉴스' (GPS 현재 날씨·최저/최고·안전 수칙)
//  · 차량(홈 · 안전뉴스 탭) · 소팀장(지사팀장) · 본부 · 마스터 [안전뉴스] 탭이 같은 컴포넌트를 공유합니다.
import { el, card, button, Pill, showModal, formatClock, newsViewDistinct, newsViewSummary } from "./util.js";
import { NEWS_VIEW_TARGET } from "./config.js";
import * as core from "./core.js";
import {
  loadWeather, onWeatherChange, weatherCardEl, openWeatherDetailModal, getWeatherState,
  weatherInfo, weatherSummaryShort, weatherTipShort, fmtTemp, WEATHER_FALLBACK,
} from "./weather.js";

export const WEATHER_NEWS_TITLE = "🌤️ 날씨·기상 안전뉴스";
export const WEATHER_NEWS_SOURCE = "날씨·기상";
export const NEWS_TOTAL = 5; // v1.2.16: 영상 뉴스 4 + 날씨·기상 안전뉴스 1

export function newsTotal(items) { return (Array.isArray(items) ? items.length : 0) + 1; }
export function videoCount(items) { return Array.isArray(items) ? items.length : 0; }
export function newsCountBadge(items) { return Pill.blue(`안전뉴스 ${newsTotal(items)}건`); }

/* ---------------- 영상 뉴스 카드 (1~4번째) ---------------- */
export function videoNewsCard({ item, idx, total, onPlay }) {
  const n = total || NEWS_TOTAL;
  const c = card(el("div", { class: "row row-wrap" }, [
    Pill.blue(item.source || "뉴스"),
    item.region ? Pill.gray(item.region) : null,
    el("span", { class: "small muted", style: { marginLeft: "auto" }, text: `${idx + 1}/${n}` }),
  ]));
  c.classList.add("news-item");
  c.appendChild(el("div", { class: "title mt6", style: { fontSize: "15px" }, text: item.title || "안전 뉴스" }));
  if (item.summary) c.appendChild(el("div", { class: "small", text: item.summary }));
  c.appendChild(el("div", { class: "mt6" }, [
    button("▶ 공식 영상 재생", () => onPlay(item), "primary", { class: "btn btn-primary btn-block" }),
  ]));
  if (item.youtubeUrl) {
    c.appendChild(el("div", { class: "mt6" }, [
      el("a", { href: item.youtubeUrl, target: "_blank", rel: "noopener noreferrer", class: "small", text: "유튜브 앱·브라우저에서 열기 ↗" }),
    ]));
  }
  return c;
}

/* ---------------- 마지막 카드: 🌤️ 날씨·기상 안전뉴스 (v1.2.16: 5번째) ---------------- */
export function weatherNewsCard({ idx = NEWS_TOTAL - 1, total = NEWS_TOTAL, onOpenDetail } = {}) {
  const s = getWeatherState();
  const d = s.data;
  const c = card(el("div", { class: "row row-wrap" }, [
    Pill.amber("날씨·기상"),
    d ? (d.source.label === WEATHER_FALLBACK.label ? Pill.gray("남원(기본)") : Pill.blue("현재 위치 · GPS")) : null,
    el("span", { class: "small muted", style: { marginLeft: "auto" }, text: `${idx + 1}/${total}` }),
  ]));
  c.classList.add("news-item", "news-weather-card", "card-clickable");
  c.setAttribute("role", "button");
  c.tabIndex = 0;
  c.setAttribute("aria-label", "오늘의 날씨·기상 안전뉴스 자세히 보기");
  const open = () => onOpenDetail && onOpenDetail();
  c.addEventListener("click", open);
  c.addEventListener("keydown", (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); open(); } });

  c.appendChild(el("div", { class: "title mt6", style: { fontSize: "15px" }, text: "🌤️ 날씨·기상 안전뉴스" }));
  if (d) {
    const info = weatherInfo(d.code);
    c.appendChild(el("div", { class: "weather-news-summary" }, [
      el("span", { class: "weather-news-emoji", text: info.emoji, "aria-hidden": "true" }),
      el("strong", { text: `${info.label} ${fmtTemp(d.tempC)}` }),
      el("span", { class: "small muted", text: `최저 ${fmtTemp(d.minC)} / 최고 ${fmtTemp(d.maxC)}` }),
    ]));
    c.appendChild(el("div", { class: "small weather-tip mt6", text: weatherTipShort(d) }));
    if (d.precipProb != null || d.feelsC != null) {
      c.appendChild(el("div", { class: "small muted mt6", text: [
        d.feelsC != null ? `체감 ${fmtTemp(d.feelsC)}` : null,
        d.precipProb != null ? `강수확률 ${Math.round(d.precipProb)}%` : null,
        `${d.source.label}`,
      ].filter(Boolean).join(" · ") }));
    }
  } else if (s.status === "error") {
    c.appendChild(el("div", { class: "small muted mt6", text: "날씨 정보를 불러오지 못했습니다. 눌러서 기상청 날씨누리에서 확인하세요." }));
  } else {
    c.appendChild(el("div", { class: "small muted mt6", text: "위치를 확인하고 오늘의 날씨를 불러오는 중입니다." }));
  }
  c.appendChild(el("div", { class: "small mt6 tap-hint", style: { color: "var(--royal)", fontWeight: "700" }, text: "눌러서 오늘의 날씨 안전뉴스 자세히 보기 ▸" }));
  return c;
}

/* ---------------- 안전뉴스 탭 본문 (차량 · 관리자 공용) ---------------- */
export function newsHeaderCard({ items, date, newsView = null, vehicleMode = false, title = "오늘의 안전 뉴스" }) {
  const vc = videoCount(items), tc = newsTotal(items);
  const watched = !!(newsView && newsView.viewCount > 0);
  const children = [
    el("div", { class: "row row-between" }, [
      el("div", { class: "title", style: { margin: 0 }, text: title }),
      items && items.length ? Pill.blue(`안전뉴스 ${tc}건`) : Pill.gray("준비 중"),
    ]),
    el("div", { class: "small muted mt6", text: items && items.length
      ? `공식 방송사 뉴스 영상 ${vc}건 + 🌤️ 날씨·기상 안전뉴스 1건 = ${tc}건 · ${date || ""}`
      : "오늘의 공식 방송사 교통·안전사고 뉴스 영상을 불러오는 중입니다. (🌤️ 날씨·기상 안전뉴스는 바로 볼 수 있습니다)" }),
  ];
  if (vehicleMode) {
    children.push(el("div", { class: "small mt6", style: { color: "var(--red)", fontWeight: "700" }, text: "※ 출발 전·정차 중에만 시청해 주세요" }));
    children.push(el("div", { class: "small muted mt6", text: "※ 재생 열람 횟수 기준 · 주행 중(GPS 15km/h 이상)에는 재생이 자동 차단됩니다." }));
  }
  if (vehicleMode) {
    children.push(el("div", { class: "row row-wrap mt6" }, [
      watched ? Pill.blue(`오늘 내 시청 ${newsViewSummary(newsView).split(" ")[0]} (${newsView.viewCount}회)`) : Pill.gray("오늘 내 시청 0건 (0회)"),
      watched ? el("span", { class: "small muted", text: `최근 재생 ${formatClock(newsView.lastViewedAtMs)}` }) : null,
    ]));
  }
  return card(...children);
}

export function renderNewsBody(host, { items, date, newsView = null, vehicleMode = false, title = "오늘의 안전 뉴스", onPlayVideo, onOpenDetail }) {
  const list = Array.isArray(items) ? items : [];
  const total = newsTotal(list);
  const openDetail = onOpenDetail || openWeatherDetailModal;
  host.appendChild(newsHeaderCard({ items: list, date, newsView, vehicleMode, title }));
  if (!list.length && !vehicleMode) {
    host.appendChild(el("div", { class: "empty", text: "오늘의 공식 방송사 뉴스 영상이 아직 없습니다. 날씨·기상 안전뉴스는 아래에서 볼 수 있습니다." }));
  }
  list.forEach((item, idx) => {
    host.appendChild(videoNewsCard({ item, idx, total, onPlay: (it) => onPlayVideo && onPlayVideo(it) }));
  });
  host.appendChild(weatherNewsCard({ idx: list.length, total, onOpenDetail: openDetail }));
  return total;
}

/* ---------------- 차량 홈: 오늘의 안전 뉴스 5건 카드 (영상 4 + 날씨 1) ---------------- */
export function buildHomeNewsCard({ items, newsView, onGoNews, onOpenDetail }) {
  const list = Array.isArray(items) ? items : [];
  const total = newsTotal(list);
  const nvCount = newsView && newsView.viewCount ? newsView.viewCount : 0;
  const nvDone = nvCount > 0 ? newsViewDistinct(newsView) : 0;
  const c = card();
  c.classList.add("home-news-card");
  c.appendChild(el("div", { class: "row row-between" }, [
    el("div", { class: "title", style: { margin: 0 }, text: `📺 오늘의 안전 뉴스 (${total}건)` }),
    nvCount > 0 ? Pill.blue(`오늘 시청 ${nvDone}/${NEWS_VIEW_TARGET}건`) : Pill.gray(`오늘 시청 0/${NEWS_VIEW_TARGET}건`),
  ]));
  c.appendChild(el("div", { class: "small muted mt6", text: `공식 방송사 뉴스 영상 ${list.length}건 + 🌤️ 날씨·기상 안전뉴스 1건 = ${total}건` }));
  const rows = el("div", { class: "news-home-rows mt6" });
  list.forEach((item, idx) => {
    const row = el("div", {
      class: "news-home-row", role: "button", tabindex: "0", "aria-label": `안전 뉴스 ${idx + 1}: ${item.title || ""} — 안전뉴스 탭으로 이동`,
      on: {
        click: () => onGoNews && onGoNews(),
        keydown: (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); onGoNews && onGoNews(); } },
      },
    }, [
      el("span", { class: "news-home-idx", text: String(idx + 1) }),
      el("span", { class: "news-home-title", text: `${item.source ? `[${item.source}] ` : ""}${item.title || "안전 뉴스"}` }),
      el("span", { class: "news-home-arrow", text: "▸", "aria-hidden": "true" }),
    ]);
    rows.appendChild(row);
  });
  const s = getWeatherState();
  const d = s.data;
  const wRow = el("div", {
    class: "news-home-row news-home-weather", role: "button", tabindex: "0", "aria-label": `${list.length + 1}번째 뉴스 — 날씨·기상 안전뉴스 자세히 보기`,
    on: {
      click: () => (onOpenDetail ? onOpenDetail() : openWeatherDetailModal()),
      keydown: (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); onOpenDetail ? onOpenDetail() : openWeatherDetailModal(); } },
    },
  }, [
    el("span", { class: "news-home-idx news-home-idx-weather", text: String(list.length + 1) }),
    el("span", { class: "news-home-title", text: d ? `🌤️ 날씨·기상 안전뉴스 — ${weatherSummaryShort(d)}` : "🌤️ 날씨·기상 안전뉴스 — 오늘의 날씨·안전 수칙" }),
    el("span", { class: "news-home-arrow", text: "▸", "aria-hidden": "true" }),
  ]);
  rows.appendChild(wRow);
  c.appendChild(rows);
  c.appendChild(el("div", { class: "small muted mt6", text: `영상 뉴스를 누르면 안전뉴스 탭으로, ${list.length + 1}번째 날씨 뉴스를 누르면 오늘의 날씨 안전뉴스가 열립니다.` }));
  return c;
}

/* ---------------- 공식 뉴스 영상 재생 팝업 (공용 · v1.2.13 로딩·오류 폴백 보강) ---------------- */
export function openNewsVideoModal(item, { onClose = null, vehicleMode = false } = {}) {
  const videoId = resolveNewsVideoId(item);
  const body = el("div", {});
  if (vehicleMode) body.appendChild(el("div", { class: "banner banner-error", style: { fontWeight: "700", margin: "0 0 8px" }, text: "※ 출발 전·정차 중에만 시청해 주세요" }));
  let cleanupPlayer = null;
  if (videoId) {
    const wrap = el("div", { class: "news-video-wrap" });
    const loading = el("div", { class: "news-video-ov", role: "status", "aria-live": "polite" }, [
      el("div", { class: "news-video-spinner", "aria-hidden": "true" }),
      el("div", { class: "news-video-ov-text", text: "영상 불러오는 중…" }),
    ]);
    let settled = false; // 플레이어 응답을 받았는지
    let failed = false;
    let timer = null;
    let iframe = null;
    let onMessage = null;

    const showFallback = (reason) => {
      if (failed) return;
      failed = true;
      try { clearTimeout(timer); } catch {}
      if (onMessage) { window.removeEventListener("message", onMessage); onMessage = null; }
      if (frame && frame.parentNode) frame.parentNode.removeChild(frame);
      wrap.replaceChildren(
        el("img", {
          src: `https://i.ytimg.com/vi/${encodeURIComponent(videoId)}/hqdefault.jpg`,
          alt: "영상 썸네일", class: "news-video-thumb",
          on: { error: (e) => { try { e.target.style.display = "none"; } catch {} } },
        }),
        el("div", { class: "news-video-fb" }, [
          el("div", { class: "news-video-fb-title", text: "방송사 정책으로 앱 내 재생이 제한된 영상입니다" }),
          el("div", { class: "news-video-fb-hint", text: "아래 버튼으로 유튜브에서 바로 시청해 주세요." }),
          el("a", { href: item.youtubeUrl || `https://www.youtube.com/watch?v=${encodeURIComponent(videoId)}`, target: "_blank", rel: "noopener noreferrer", class: "btn btn-primary btn-block", text: "▶ 유튜브에서 바로 재생 ↗" }),
        ]),
      );
      try { wrap.dataset.fallback = reason || "error"; } catch {}
    };

    const markSettled = () => {
      if (settled || failed) return;
      settled = true;
      try { clearTimeout(timer); } catch {}
      loading.remove();
    };

    const onFallbackClick = () => { try { if (onMessage) { window.removeEventListener("message", onMessage); onMessage = null; } } catch {} };

    const frame = el("iframe", {
      class: "news-video-frame",
      src: `https://www.youtube.com/embed/${encodeURIComponent(videoId)}?autoplay=1&playsinline=1&rel=0&enablejsapi=1&origin=${encodeURIComponent((() => { try { return location.origin && location.origin !== "null" ? location.origin : "https://honam-safety-on.web.app"; } catch { return "https://honam-safety-on.web.app"; } })())}`,
      title: item.title || "공식 뉴스 영상",
      allow: "accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share",
      allowfullscreen: true,
      referrerpolicy: "strict-origin-when-cross-origin",
      loading: "eager",
      on: {
        load: () => {
          // YouTube IFrame API 와 같은 'listening' 핸드셰이크 — 보내야 플레이어가 상태/오류(onError) 메시지를 보내 줍니다.
          for (const ms of [0, 600, 1500]) {
            setTimeout(() => {
              try { if (frame.contentWindow) frame.contentWindow.postMessage(JSON.stringify({ event: "listening", id: "honam-news-player", channel: "widget" }), "https://www.youtube.com"); } catch {}
            }, ms);
          }
          // iframe 로드 후 1.2초 안에 오류가 없으면 로딩 안내를 숨김 (재생 불가 영상은 onError/타임아웃이 폴백 처리)
          setTimeout(() => { if (!failed) markSettled(); }, 1200);
        },
      },
    });
    iframe = frame;
    wrap.appendChild(frame);
    wrap.appendChild(loading);
    body.appendChild(wrap);

    // YouTube IFrame API 가 보내는 postMessage 로 오류(onError) 감지 — 재생 불가 영상은 썸네일+유튜브 바로 열기 폴백으로 전환
    onMessage = (e) => {
      // 다른 창/다른 모달의 YouTube iframe 이 보낸 메시지는 무시 (e.source 로 이 플레이어의 iframe 인지 확인)
      try { if (e.source && e.source !== iframe.contentWindow) return; } catch {}
      try {
        const host = new URL(e.origin).hostname;
        if (!/(^|\.)youtube(-nocookie)?\.com$/.test(host)) return;
      } catch { return; }
      let msg = e.data;
      if (typeof msg === "string") { try { msg = JSON.parse(msg); } catch { return; } }
      if (!msg || typeof msg !== "object") return;
      if (msg.event === "onError") { showFallback("youtube-error"); return; }
      if (msg.event === "onReady" || msg.event === "initialDelivery" || msg.event === "infoDelivery" || msg.event === "onStateChange") markSettled();
    };
    window.addEventListener("message", onMessage);
    // 12초 안에 iframe 로드/플레이어 응답이 없으면(네트워크 차단 등) 까만 화면 대신 폴백을 보여 줍니다.
    timer = setTimeout(() => { if (!settled && !failed) showFallback("timeout"); }, 12000);

    cleanupPlayer = () => {
      try { clearTimeout(timer); } catch {}
      if (onMessage) { try { window.removeEventListener("message", onMessage); } catch {} onMessage = null; }
      try { if (iframe) iframe.src = "about:blank"; } catch {}
      onFallbackClick();
    };
  }
  body.appendChild(el("div", { class: "row row-wrap mt6" }, [Pill.blue(item.source || "뉴스"), item.region ? Pill.gray(item.region) : null]));
  body.appendChild(el("div", { class: "title mt6", style: { fontSize: "15px" }, text: item.title }));
  if (item.summary) body.appendChild(el("div", { class: "small", text: item.summary }));
  if (item.youtubeUrl) {
    body.appendChild(el("div", { class: "mt10" }, [
      el("a", { href: item.youtubeUrl, target: "_blank", rel: "noopener noreferrer", class: "btn btn-outline btn-block", text: "유튜브 앱·브라우저에서 열기 ↗" }),
    ]));
  }
  showModal({ title: "공식 뉴스 영상", body, actions: [{ label: "닫기", kind: "outline" }], onClose: () => { try { if (cleanupPlayer) cleanupPlayer(); } catch {} if (onClose) onClose(); } });
}

export function resolveNewsVideoId(item) {
  if (item && item.videoId) return String(item.videoId);
  const url = (item && item.youtubeUrl) || "";
  const m = String(url).match(/(?:v=|youtu\.be\/|embed\/|shorts\/)([A-Za-z0-9_-]{6,})/);
  return m ? m[1] : "";
}

/* ---------------- 소팀장 · 본부 · 마스터 [안전뉴스] 탭 (대원이 보는 화면 그대로 미리보기) ---------------- */
export async function renderAdminNewsTab(host, { isAlive = () => true } = {}) {
  const state = { loading: true, items: [], date: "", message: null };
  let weatherOff = null;

  const draw = () => {
    if (!isAlive()) return;
    host.replaceChildren();
    host.appendChild(el("div", { class: "row row-between" }, [
      el("div", {}, [
        el("div", { class: "title", style: { margin: 0 }, text: "📰 안전뉴스 (대원 화면 미리보기)" }),
        el("div", { class: "small muted", text: "대원(차량) 앱의 [안전뉴스] 탭에 보이는 것과 같은 화면입니다. 오늘의 안전뉴스(영상 4건 + 날씨·기상 1건 = 5건) + GPS 날씨 카드." }),
      ]),
    ]));
    host.appendChild(el("div", { class: "mt6" }, [weatherCardEl({ onDetail: openWeatherDetailModal })]));
    if (state.loading) {
      host.appendChild(el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" }), "안전뉴스를 불러오는 중…"]));
      return;
    }
    renderNewsBody(host, {
      items: state.items,
      date: state.date,
      vehicleMode: false,
      onPlayVideo: (it) => openNewsVideoModal(it, { vehicleMode: false }),
      onOpenDetail: openWeatherDetailModal,
    });
    host.appendChild(el("div", { class: "small muted mt10", text: "※ 안전뉴스 등록·수정·교체는 매일 자동 발행 일정으로 처리됩니다. 이 탭은 대원 화면과 같은 내용을 그대로 보여 줍니다." }));
  };

  weatherOff = onWeatherChange(draw);
  loadWeather().catch(() => {});
  draw();
  try {
    const news = await core.getSafetyNews();
    state.items = (news && news.items) || [];
    state.date = (news && news.date) || "";
  } catch { state.items = []; }
  state.loading = false;
  draw();

  return () => { try { if (weatherOff) weatherOff(); } catch {} };
}
