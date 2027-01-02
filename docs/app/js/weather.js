// v1.2.12: GPS 위치 기반 오늘의 날씨 (Open-Meteo · 무료·무인증·API 키 없음) + 도로 안전 한줄 팁 + 상세 팝업
//  · 현재 기온 · 날씨 상태(WMO 코드) · 오늘 최저/최고 · 체감온도 · 강수확률
//  · 위치: navigator.geolocation(GPS) 성공 → '현재 위치 · GPS' / 거부·실패·미지원 → 남원(기본) 좌표로 폴백
//  · 20분 로컬 캐시(localStorage) + [↻] 새로고침
import { el, card, button, Pill, showModal, formatClock, routeError } from "./util.js";

export const WEATHER_FALLBACK = { lat: 35.4164, lon: 127.3904, label: "남원(기본)" };
export const WEATHER_CACHE_KEY = "honam_weather_v1212";
export const WEATHER_CACHE_TTL_MS = 20 * 60 * 1000; // 20분
export const WEATHER_API = "https://api.open-meteo.com/v1/forecast";
export const KMA_HOME_URL = "https://www.weather.go.kr/";
export const KMA_WARNING_URL = "https://www.weather.go.kr/w/weather/warning/now.do";

/* WMO weather_code → 이모지 · 한글 상태 · 안전 안내 그룹 */
export const WMO_WEATHER = {
  0: { emoji: "☀️", label: "맑음", group: "clear" },
  1: { emoji: "🌤️", label: "대체로 맑음", group: "clear" },
  2: { emoji: "⛅", label: "구름 조금", group: "cloud" },
  3: { emoji: "☁️", label: "흐림", group: "cloud" },
  45: { emoji: "🌫️", label: "안개", group: "fog" },
  48: { emoji: "🌫️", label: "짙은 안개(착빙)", group: "fog" },
  51: { emoji: "🌦️", label: "약한 이슬비", group: "drizzle" },
  53: { emoji: "🌦️", label: "이슬비", group: "drizzle" },
  55: { emoji: "🌦️", label: "강한 이슬비", group: "drizzle" },
  56: { emoji: "🌧️", label: "어는 이슬비", group: "snow" },
  57: { emoji: "🌧️", label: "강한 어는 이슬비", group: "snow" },
  61: { emoji: "🌧️", label: "약한 비", group: "rain" },
  63: { emoji: "🌧️", label: "비", group: "rain" },
  65: { emoji: "🌧️", label: "강한 비", group: "rain" },
  66: { emoji: "🌧️", label: "어는 비", group: "snow" },
  67: { emoji: "🌧️", label: "강한 어는 비", group: "snow" },
  71: { emoji: "🌨️", label: "약한 눈", group: "snow" },
  73: { emoji: "❄️", label: "눈", group: "snow" },
  75: { emoji: "❄️", label: "폭설", group: "snow" },
  77: { emoji: "🌨️", label: "눈 알갱이", group: "snow" },
  80: { emoji: "🌦️", label: "약한 소나기", group: "shower" },
  81: { emoji: "🌦️", label: "소나기", group: "shower" },
  82: { emoji: "⛈️", label: "강한 소나기", group: "shower" },
  85: { emoji: "🌨️", label: "약한 눈 소나기", group: "snow" },
  86: { emoji: "🌨️", label: "눈 소나기", group: "snow" },
  95: { emoji: "⛈️", label: "뇌우", group: "thunder" },
  96: { emoji: "⛈️", label: "뇌우(우박)", group: "thunder" },
  99: { emoji: "⛈️", label: "강한 뇌우(우박)", group: "thunder" },
};
export function weatherInfo(code) {
  const c = Number(code);
  return WMO_WEATHER[c] || { emoji: "🌡️", label: "날씨 정보 없음", group: "cloud" };
}

const num = (v) => (typeof v === "number" && Number.isFinite(v) ? v : null);
export function fmtTemp(v) {
  if (v == null) return "-";
  const r = Math.round(v);
  return `${r === 0 ? 0 : r}°C`;
}

/* ---------------- 공유 상태 (차량 홈 · 안전뉴스 탭 · 관리자 안전뉴스 탭) ---------------- */
const state = { status: "idle", loading: false, data: null, source: null, updatedAt: 0, error: null };
const listeners = new Set();
function emit() { for (const fn of Array.from(listeners)) { try { fn(); } catch {} } }

export function getWeatherState() { return state; }
export function onWeatherChange(fn) { listeners.add(fn); return () => listeners.delete(fn); }

function readCache() {
  try {
    const c = JSON.parse(localStorage.getItem(WEATHER_CACHE_KEY) || "null");
    if (!c || !c.data || !c.source) return null;
    return c;
  } catch { return null; }
}
function writeCache(entry) {
  try { localStorage.setItem(WEATHER_CACHE_KEY, JSON.stringify(entry)); } catch {}
}

function locate() {
  return new Promise((resolve) => {
    if (!navigator.geolocation || typeof navigator.geolocation.getCurrentPosition !== "function") { resolve(null); return; }
    let settled = false;
    const finish = (v) => { if (settled) return; settled = true; clearTimeout(timer); resolve(v); };
    const timer = setTimeout(() => finish(null), 8500);
    try {
      navigator.geolocation.getCurrentPosition(
        (pos) => {
          const c = pos && pos.coords;
          if (c && Number.isFinite(c.latitude) && Number.isFinite(c.longitude)) finish({ lat: c.latitude, lon: c.longitude });
          else finish(null);
        },
        () => finish(null),
        { enableHighAccuracy: false, timeout: 8000, maximumAge: 10 * 60 * 1000 }
      );
    } catch { finish(null); }
  });
}

export function buildWeatherUrl(source) {
  const lat = source.lat.toFixed(4), lon = source.lon.toFixed(4);
  return `${WEATHER_API}?latitude=${lat}&longitude=${lon}` +
    "&current=temperature_2m,apparent_temperature,weather_code,precipitation" +
    "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
    "&timezone=Asia%2FSeoul&forecast_days=1";
}

export function parseOpenMeteo(json, source, fetchedAt) {
  const cur = (json && json.current) || {};
  const day = (json && json.daily) || {};
  const maxArr = Array.isArray(day.temperature_2m_max) ? day.temperature_2m_max : [];
  const minArr = Array.isArray(day.temperature_2m_min) ? day.temperature_2m_min : [];
  const probArr = Array.isArray(day.precipitation_probability_max) ? day.precipitation_probability_max : [];
  const dateArr = Array.isArray(day.time) ? day.time : [];
  return {
    source: { lat: source.lat, lon: source.lon, label: source.label },
    fetchedAt,
    currentTime: String(cur.time || ""),
    tempC: num(cur.temperature_2m),
    feelsC: num(cur.apparent_temperature),
    code: num(cur.weather_code),
    precipMm: num(cur.precipitation),
    maxC: num(maxArr[0]),
    minC: num(minArr[0]),
    precipProb: num(probArr[0]),
    date: String(dateArr[0] || ""),
    timezone: String((json && json.timezone) || "Asia/Seoul"),
  };
}

/** 앱 시작 시 1회 호출 — 신선한 캐시(20분)가 있으면 그대로 사용, 아니면 위치 확인 후 Open-Meteo 조회 */
export async function loadWeather({ force = false } = {}) {
  if (state.loading) return state;
  const cached = readCache();
  const cacheFresh = !!(cached && (Date.now() - (cached.fetchedAt || 0)) < WEATHER_CACHE_TTL_MS);
  if (!force && cacheFresh) {
    state.status = "ready"; state.data = cached.data; state.source = cached.source;
    state.updatedAt = cached.fetchedAt; state.error = null;
    emit();
    return state;
  }
  state.loading = true;
  state.error = null;
  if (!state.data) state.status = "loading";
  emit();

  const pos = await locate();
  const source = pos ? { lat: pos.lat, lon: pos.lon, label: "현재 위치 · GPS" } : { ...WEATHER_FALLBACK };
  try {
    const res = await fetch(buildWeatherUrl(source), { cache: "no-store" });
    if (!res.ok) throw new Error("HTTP " + res.status);
    const json = await res.json();
    const data = parseOpenMeteo(json, source, Date.now());
    if (data.tempC == null || data.code == null) throw new Error("날씨 응답이 비어 있습니다.");
    state.status = "ready"; state.data = data; state.source = source; state.updatedAt = data.fetchedAt; state.error = null;
    writeCache({ fetchedAt: data.fetchedAt, source, data });
  } catch (e) {
    state.error = routeError(e) || "날씨를 불러오지 못했습니다.";
    state.status = state.data ? "ready" : "error";
  }
  state.loading = false;
  emit();
  return state;
}

/* ---------------- 안전 문구 ---------------- */
export function weatherTipShort(d) {
  if (!d) return "날씨 정보를 불러오면 오늘의 도로 안전 안내를 보여 드립니다.";
  const g = weatherInfo(d.code).group;
  if (g === "snow") return "❄️ 눈·빙판길 감속 운행 — 급제동 금지, 안전거리 2배";
  if (g === "thunder") return "⛈️ 뇌우·돌풍 주의 — 실외 작업 자제, 안전한 곳 대피";
  if (g === "fog") return "🌫️ 안개 시 저속 운행 — 안개등 켜고 안전거리 확보";
  if (g === "rain" || g === "drizzle" || g === "shower") return "🌧️ 빗길 감속 운행 — 전조등 켜고 안전거리 1.5배";
  if (d.minC != null && d.minC <= -5) return "🥶 한파 주의 — 방한 장비 착용, 빙판길 감속";
  if (d.maxC != null && d.maxC >= 33) return "🥵 폭염 주의 — 수분 섭취, 한낮 실외 작업 자제";
  if (d.precipProb != null && d.precipProb >= 50) return `☔ 강수 확률 ${Math.round(d.precipProb)}% — 우산·우비 챙기기`;
  return "🚗 시야 양호 — 제한속도 준수, 교차로·보행자 확인 철저";
}

/** 오늘의 날씨에 맞는 핵심 운전·현장 안전 수칙 4줄 */
export function weatherTips(d) {
  if (!d) return [];
  const g = weatherInfo(d.code).group;
  let tips;
  if (g === "snow") {
    tips = [
      "눈·빙판길 감속 운행 — 급제동·급회전 금지, 안전거리 평소의 2배",
      "출발 전 창문·전조등·타이어 상태 확인, 충분히 워밍업",
      "계단·사다리 발판 얼음 제거 — 현장 미끄럼 사고 주의",
      "폭설·결빙 시 현장 사진 첨부는 필수입니다.",
    ];
  } else if (g === "thunder") {
    tips = [
      "뇌우·돌풍 주의 — 실외 작업 자제, 안전한 곳으로 대피",
      "차량은 지붕·가로수·전신주에서 떨어진 곳에 정차",
      "우박·강한 소나기 시 시야 확보 — 감속·전조등 켜기",
      "현수막·시설물 등 느슨한 물체 점검",
    ];
  } else if (g === "fog") {
    tips = [
      "안개 시 저속 운행 — 안개등·비상등 켜고 앞차와 충분한 거리",
      "무리한 추월·차선 변경 금지, 신호·표지판 확인 철저",
      "현장 작업 시 형광 조끼 착용 — 차량·동료에게 잘 보이게",
      "출발 전 교통 상황·기상 특보 확인",
    ];
  } else if (g === "rain" || g === "drizzle" || g === "shower") {
    tips = [
      "빗길 감속 운행 — 안전거리 평소보다 1.5배, 급제동 금지",
      "전조등·와이퍼 점검, 수막 현상 주의",
      "우산·방수 장비 챙기고 현장 미끄럼 주의",
      (d.minC != null && d.minC <= 0) ? "기온이 낮아 빙판(블랙아이스)으로 바뀔 수 있습니다." : "출발 전 교통 상황·기상 특보 확인",
    ];
  } else if (d.minC != null && d.minC <= -5) {
    tips = [
      "한파 주의 — 방한 장비 착용, 장시간 실외 작업 자제",
      "차량 배터리·부동액·워밍업 확인",
      "빙판(블랙아이스) 위험 — 교량·그늘진 커브 감속",
      "안전은 무엇보다 중요합니다. 출발 전 주변 상황을 확인하세요.",
    ];
  } else if (d.maxC != null && d.maxC >= 33) {
    tips = [
      "폭염 주의 — 물 자주 마시기, 한낮 실외 작업 자제",
      "차량 실내 온도·차량용 소화기 확인",
      "졸음운전 주의 — 규정대로 휴식",
      "안전은 무엇보다 중요합니다. 출발 전 주변 상황을 확인하세요.",
    ];
  } else {
    tips = [
      "시야 양호 — 제한속도 준수, 교차로·보행자 확인 철저",
      "출발 전 차량 상태(타이어·전조등·블랙박스) 점검",
      "장시간 운행 시 졸음운전 주의 — 규정대로 휴식",
      "안전은 무엇보다 중요합니다. 오늘도 안전 운행하세요.",
    ];
  }
  if (d.precipProb != null && d.precipProb >= 50 && !["snow", "rain", "drizzle", "shower", "thunder"].includes(g)) {
    tips[3] = `강수 확률 ${Math.round(d.precipProb)}% — 우산·방수 장비를 챙기세요.`;
  }
  return tips.slice(0, 4);
}

export function weatherSummaryShort(d) {
  if (!d) return "";
  const info = weatherInfo(d.code);
  return `${info.emoji} ${info.label} ${fmtTemp(d.tempC)} · 최저 ${fmtTemp(d.minC)} / 최고 ${fmtTemp(d.maxC)}`;
}

export function locationPill() {
  const s = getWeatherState();
  if (s.source && s.source.label) {
    return s.source.label === WEATHER_FALLBACK.label ? Pill.amber("남원(기본)") : Pill.blue("현재 위치 · GPS");
  }
  return Pill.gray("위치 확인 중");
}

/* ---------------- UI: 홈·안전뉴스 탭 상단 날씨 카드 ---------------- */
export function weatherCardEl({ onDetail = null } = {}) {
  const s = getWeatherState();
  const node = el("section", { class: "card weather-card", "data-weather-card": "1" });
  if (typeof onDetail === "function") {
    node.classList.add("card-clickable");
    node.setAttribute("role", "button");
    node.tabIndex = 0;
    node.setAttribute("aria-label", "오늘의 날씨 상세 보기");
    node.addEventListener("click", onDetail);
    node.addEventListener("keydown", (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); onDetail(); } });
  }
  const refreshBtn = el("button", {
    type: "button", class: "btn btn-ghost btn-sm weather-refresh", text: "↻", title: "날씨 새로고침", "aria-label": "날씨 새로고침",
    disabled: s.loading,
    on: { click: (e) => { e.stopPropagation(); loadWeather({ force: true }); } },
  });
  node.appendChild(el("div", { class: "row row-between weather-head" }, [
    el("div", { class: "row row-wrap", style: { gap: "6px" } }, [
      el("span", { class: "title", style: { margin: 0 }, text: "🌤️ 오늘의 날씨" }),
      locationPill(),
    ]),
    refreshBtn,
  ]));

  const d = s.data;
  if (d) {
    const info = weatherInfo(d.code);
    node.appendChild(el("div", { class: "weather-main" }, [
      el("div", { class: "weather-emoji", text: info.emoji, "aria-hidden": "true" }),
      el("div", { class: "weather-temp", text: fmtTemp(d.tempC) }),
      el("div", { class: "weather-meta" }, [
        el("div", { class: "weather-state", text: info.label }),
        el("div", { class: "small muted", text: `체감 ${fmtTemp(d.feelsC)}` }),
      ]),
    ]));
    const bits = [];
    bits.push(`최저 ${fmtTemp(d.minC)} / 최고 ${fmtTemp(d.maxC)}`);
    if (d.precipProb != null) bits.push(`강수확률 ${Math.round(d.precipProb)}%`);
    node.appendChild(el("div", { class: "small weather-range", text: bits.join(" · ") }));
    node.appendChild(el("div", { class: "weather-tip", text: weatherTipShort(d) }));
    node.appendChild(el("div", {
      class: "small muted mt6",
      title: `위치 좌표 ${Number(d.source.lat).toFixed(4)}, ${Number(d.source.lon).toFixed(4)} · 출처 Open-Meteo`,
      text: `${d.source.label} · ${formatClock(d.fetchedAt)} 업데이트 · 20분마다 자동 갱신` + (typeof onDetail === "function" ? " · 눌러서 자세히 ▸" : ""),
    }));
  } else if (s.status === "error") {
    node.appendChild(el("div", { class: "small", style: { color: "var(--red)", fontWeight: "700" }, text: "⚠️ 날씨 정보를 불러오지 못했습니다." }));
    node.appendChild(el("div", { class: "small muted mt6", text: s.error || "네트워크 상태를 확인한 뒤 [↻]를 눌러 다시 시도해 주세요." }));
    node.appendChild(el("div", { class: "mt6" }, [
      el("a", { href: KMA_HOME_URL, target: "_blank", rel: "noopener noreferrer", class: "small", text: "기상청 날씨누리에서 확인 ↗" }),
    ]));
  } else {
    node.appendChild(el("div", { class: "small muted mt6", text: "위치를 확인하고 오늘의 날씨를 불러오는 중…" }));
  }
  return node;
}

/* ---------------- v1.2.35: 대원 홈 오늘 날씨 1줄 카드 (기존 GPS 날씨 상태 재사용 · 추가 비용 0원) ---------------- */
export function weatherRiskBadge(d) {
  if (!d) return null;
  const g = weatherInfo(d.code).group;
  if (g === "snow" || g === "fog" || g === "rain" || g === "drizzle" || g === "shower" || g === "thunder") {
    return { text: g === "thunder" ? "⛈️ 뇌우 주의" : g === "fog" ? "🌫️ 안개 주의" : g === "snow" ? "❄️ 결빙·눈 주의" : "🌧️ 강수 주의", cls: "pill-blue" };
  }
  if (d.minC != null && d.minC <= -5) return { text: "🥶 한파 주의", cls: "pill-amber" };
  if (d.maxC != null && d.maxC >= 33) return { text: "🥵 폭염 주의", cls: "pill-amber" };
  if (d.precipProb != null && d.precipProb >= 50) return { text: "☔ 강수 주의", cls: "pill-blue" };
  return null;
}

export function weatherOneLineEl({ onDetail = null } = {}) {
  const s = getWeatherState();
  const d = s.data;
  const info = d ? weatherInfo(d.code) : null;
  const node = el("section", {
    class: "card weather-line-card" + (typeof onDetail === "function" ? " card-clickable" : ""),
    "data-weather-oneline": "1",
    role: typeof onDetail === "function" ? "button" : null,
    tabindex: typeof onDetail === "function" ? "0" : null,
    "aria-label": "오늘 날씨 — 눌러서 자세히 보기",
  });
  if (typeof onDetail === "function") {
    node.addEventListener("click", onDetail);
    node.addEventListener("keydown", (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); onDetail(); } });
  }
  const left = el("div", { class: "wl-main" });
  if (d) {
    left.appendChild(el("span", { class: "wl-emoji", text: info.emoji, "aria-hidden": "true" }));
    left.appendChild(el("strong", { class: "wl-temp", text: fmtTemp(d.tempC) }));
    left.appendChild(el("span", { class: "wl-state", text: info.label }));
    left.appendChild(el("span", { class: "wl-range", text: `최저 ${fmtTemp(d.minC)} / 최고 ${fmtTemp(d.maxC)}` }));
  } else if (s.status === "error") {
    left.appendChild(el("span", { class: "wl-state", text: "⚠️ 날씨 정보를 불러오지 못했어요" }));
  } else {
    left.appendChild(el("span", { class: "wl-state", text: "🌤️ 오늘 날씨 불러오는 중…" }));
  }
  node.appendChild(left);
  const badge = weatherRiskBadge(d);
  if (badge) node.appendChild(el("span", { class: `pill ${badge.cls} wl-badge`, text: badge.text }));
  return node;
}

/* ---------------- UI: 오늘의 날씨 안전뉴스 상세 팝업 ---------------- */
export function openWeatherDetailModal() {
  const s = getWeatherState();
  const d = s.data;
  const body = el("div", { class: "weather-detail" });
  body.appendChild(el("div", { class: "row row-wrap", style: { gap: "6px" } }, [
    locationPill(),
    d ? Pill.blue(`업데이트 ${formatClock(d.fetchedAt)}`) : (s.loading ? Pill.gray("불러오는 중") : null),
  ]));
  if (d) {
    const info = weatherInfo(d.code);
    body.appendChild(el("div", { class: "weather-main mt6" }, [
      el("div", { class: "weather-emoji", text: info.emoji, "aria-hidden": "true" }),
      el("div", { class: "weather-temp", text: fmtTemp(d.tempC) }),
      el("div", { class: "weather-meta" }, [
        el("div", { class: "weather-state", text: info.label }),
        el("div", { class: "small muted", text: `체감 ${fmtTemp(d.feelsC)}` }),
      ]),
    ]));
    const kv = el("div", { class: "mt10" });
    const row = (k, v) => kv.appendChild(el("div", { class: "kv" }, [el("span", { class: "k", text: k }), el("span", { class: "v", text: v })]));
    row("오늘 최저 / 최고", `${fmtTemp(d.minC)} / ${fmtTemp(d.maxC)}`);
    row("체감 온도", fmtTemp(d.feelsC));
    row("강수확률", d.precipProb != null ? `${Math.round(d.precipProb)}%` : "-");
    row("강수량(현재)", d.precipMm != null ? `${d.precipMm} mm` : "-");
    row("위치", `${d.source.label} (${Number(d.source.lat).toFixed(4)}, ${Number(d.source.lon).toFixed(4)})`);
    if (d.currentTime) row("관측 시각", String(d.currentTime).replace("T", " "));
    body.appendChild(kv);

    body.appendChild(el("div", { class: "field-label mt10", text: "핵심 운전·현장 안전 수칙" }));
    const tips = el("div", { class: "weather-tip-list" });
    weatherTips(d).forEach((t, i) => tips.appendChild(el("div", { class: "weather-tip-row", text: `${i + 1}. ${t}` })));
    body.appendChild(tips);
    body.appendChild(el("div", { class: "small muted mt6", text: "날씨 데이터: Open-Meteo 무료 공개 API (API 키 없음) · 위치를 허용하지 않으면 남원(기본) 기준입니다." }));
  } else if (s.status === "error") {
    body.appendChild(el("div", { class: "banner banner-error mt6", text: "⚠️ 날씨 정보를 불러오지 못했습니다. " + (s.error || "") }));
  } else {
    body.appendChild(el("div", { class: "small muted mt6", text: "위치를 확인하고 오늘의 날씨를 불러오는 중…" }));
  }

  body.appendChild(el("div", { class: "field-label mt10", text: "기상청 공식 날씨 안내" }));
  body.appendChild(el("div", { class: "row row-wrap", style: { gap: "6px" } }, [
    el("a", { href: KMA_HOME_URL, target: "_blank", rel: "noopener noreferrer", class: "btn btn-outline btn-sm", text: "기상청 날씨누리 ↗" }),
    el("a", { href: KMA_WARNING_URL, target: "_blank", rel: "noopener noreferrer", class: "btn btn-outline btn-sm", text: "기상청 기상특보 ↗" }),
  ]));

  const actions = [];
  if (!s.loading) actions.push({ label: "↻ 날씨 새로고침", kind: "outline", onClick: async ({ close }) => { close(); await loadWeather({ force: true }); openWeatherDetailModal(); return true; } });
  actions.push({ label: "닫기", kind: "outline" });
  showModal({ title: "🌤️ 오늘의 날씨 안전뉴스", body, actions });
}
