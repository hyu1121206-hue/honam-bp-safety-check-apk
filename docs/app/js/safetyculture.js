// v1.2.35: 오늘의 안전문화 — 대원 홈 · 관리자 오늘 현황 공용 컴팩트 카드
//  · 주간근무자 작성 시간(07:00~10:00) · 야간근무자 작성 시간(19:00~21:00) — 지나면 지각 제출
//  · 이달 정기점검 — 해당 월 자동 표시 (1·4·7·10월 소화기 · 15일~말일 블랙박스 · 1~2일 사다리)
//  · 오늘의 안전 한 줄 슬로건 (날짜별 고정 — 매일 같은 문구)
//  · 오늘 안전사고 뉴스 확인 강조 1줄 — 탭하면 뉴스 탭으로 이동 (강제 팝업 아님)
import { el } from "./util.js";

export const PLEDGE_WINDOW_DAY = "07:00 ~ 10:00";
export const PLEDGE_WINDOW_NIGHT = "19:00 ~ 21:00";
// v1.2.36: 대원 안전의식 문구 (대원 홈 오늘의 안전문화 + 오늘안전다짐 안내 공통)
export const SAFETY_AWARENESS_TEXT = "오늘의 안전확인은 꼼꼼히! 규칙적으로 수시로 안전앱을 확인하고 안전의식을 기억해 주세요.";
// v1.2.36: 정기점검 확정 기준 안내 문구 (정기점검 각 탭·오늘의 안전문화·팝업 공통)
export const INSPECTION_RULE_TEXT = {
  ladder: "월 1회",
  blackbox: "월 1회 · 해당 월로 업데이트 후 업로드",
  extinguisher: "분기 점검 (1·4·7·10월) · 내용연한 + 게이지 녹색 확인",
};

export const SAFETY_SLOGANS = [
  "서두르지 않고, 출발 전 한 번 더 확인하기",
  "안전벨트는 출발 전, 확인은 도착 전",
  "오늘의 작은 확인이 내일의 큰 사고를 막습니다",
  "보이지 않으면 서행, 확실할 때만 출발",
  "한 번 더 살피는 습관이 안전을 만듭니다",
  "피곤하면 쉬고, 급하면 더 천천히",
  "빗길·빙판길은 평소보다 두 배 더 조심",
  "뒤차와의 거리, 오늘의 안전거리",
  "현장에서의 3초 확인, 집으로 가는 안전한 길",
  "무리한 출발보다 늦은 출발이 안전합니다",
];

/** KST 기준 연·월·일 (테스트에서 날짜 주입 가능) */
export function kstYmd(now = new Date()) {
  const t = new Date(now.getTime() + 9 * 3600 * 1000);
  return { y: t.getUTCFullYear(), m: t.getUTCMonth() + 1, d: t.getUTCDate(), dow: t.getUTCDay() };
}

/** 이달 정기점검 대상 목록 — 날짜에 맞는 항목만 자동 표시 */
export function monthlyInspectionItems(now = new Date()) {
  const { m, d } = kstYmd(now);
  const out = [];
  if ([1, 4, 7, 10].includes(m)) out.push({ key: "extinguisher", label: "소화기", text: `분기 점검 (1·4·7·10월) · 내용연한+게이지 녹색` });
  if (d >= 15) out.push({ key: "blackbox", label: "블랙박스", text: "월 1회 · 해당 월로 업데이트 후 업로드" });
  if (d <= 2) out.push({ key: "ladder", label: "사다리", text: "월 1회" });
  if (!out.length) out.push({ key: "ladder", label: "사다리", text: "월 1회 · 이번 달 상시 제출" });
  return out;
}

/** 이달 정기점검 한 줄 요약 (예: "소화기 점검 · 1월 전체 제출") */
export function monthlyInspectionLabel(now = new Date()) {
  const items = monthlyInspectionItems(now);
  return items.map((it) => `${it.label} 점검 · ${it.text}`).join(" / ");
}

/** 오늘의 안전 한 줄 슬로건 — 날짜(KST) 기준 하루 하나로 고정 */
export function safetySloganFor(now = new Date()) {
  const { y, m, d } = kstYmd(now);
  const dayOfYear = Math.floor((Date.UTC(y, m - 1, d) - Date.UTC(y, 0, 1)) / 86400000);
  const idx = ((dayOfYear % SAFETY_SLOGANS.length) + SAFETY_SLOGANS.length) % SAFETY_SLOGANS.length;
  return SAFETY_SLOGANS[idx];
}

/**
 * 오늘의 안전문화 컴팩트 카드.
 *  opts: { variant: "vehicle"|"admin", onGoNews: fn|null, compact: boolean }
 *  - onGoNews 를 넘기면: "오늘 안전사고 뉴스 확인하기 →" 강조 줄이 버튼처럼 동작
 */
export function buildSafetyCultureCard({ variant = "vehicle", onGoNews = null, compact = false, now = new Date() } = {}) {
  const items = monthlyInspectionItems(now);
  const inspText = items.map((it) => `${it.label} 점검 · ${it.text}`).join(" / ");
  const wrap = el("section", { class: `card sc-card${compact ? " sc-compact" : ""}`, "data-safety-culture": "1" });

  wrap.appendChild(el("div", { class: "sc-head" }, [
    el("span", { class: "sc-title", text: "🛡️ 오늘의 안전문화" }),
    variant === "admin" ? el("span", { class: "sc-sub", text: "매일 챙겨 보세요" }) : null,
  ]));

  const rows = el("div", { class: "sc-rows" });
  rows.appendChild(el("div", { class: "sc-row sc-day" }, [
    el("span", { class: "sc-k", text: "주간근무자" }),
    el("span", { class: "sc-v", text: PLEDGE_WINDOW_DAY }),
    el("span", { class: "sc-note", text: "지나면 지각 제출" }),
  ]));
  rows.appendChild(el("div", { class: "sc-row sc-night" }, [
    el("span", { class: "sc-k", text: "야간근무자" }),
    el("span", { class: "sc-v", text: PLEDGE_WINDOW_NIGHT }),
    el("span", { class: "sc-note", text: "지나면 지각 제출" }),
  ]));
  rows.appendChild(el("div", { class: "sc-row sc-insp" }, [
    el("span", { class: "sc-k", text: "이달 정기점검" }),
    el("span", { class: "sc-v", text: inspText }),
  ]));
  wrap.appendChild(rows);

  wrap.appendChild(el("div", { class: "sc-slogan", text: `💙 ${safetySloganFor(now)}` }));
  wrap.appendChild(el("div", { class: "sc-awareness", text: `💪 ${SAFETY_AWARENESS_TEXT}` }));

  const newsLine = el(
    onGoNews ? "button" : "div",
    onGoNews
      ? { type: "button", class: "sc-news-btn", on: { click: () => { try { onGoNews(); } catch {} } } }
      : { class: "sc-news-line" },
    [
      el("span", { class: "sc-news-dot", "aria-hidden": "true" }),
      el("span", { class: "sc-news-text", text: "오늘 안전사고 뉴스 확인하기" }),
      el("span", { class: "sc-news-arrow", text: "→", "aria-hidden": "true" }),
    ],
  );
  wrap.appendChild(newsLine);
  return wrap;
}

/** 한 줄 안전 슬로건 단독 카드(관리자용 등) */
export function buildSloganLine(now = new Date()) {
  return el("div", { class: "sc-slogan-line", text: `💙 오늘의 안전 한 줄 · ${safetySloganFor(now)}` });
}
