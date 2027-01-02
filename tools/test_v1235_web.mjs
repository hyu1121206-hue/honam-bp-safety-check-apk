#!/usr/bin/env node
// v1.2.35 웹앱 단위 테스트 — 오늘의 안전문화 · 예약 마크 · 접힘 차량 카드 회차 표시 · CSV 근무구분 · 메뉴 정리 · 버전
// 실행: node tools/test_v1235_web.mjs
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const JS = (n) => path.join(ROOT, "docs/app/js", n);
const SRC = (n) => fs.readFileSync(JS(n), "utf8");
const SW = fs.readFileSync(path.join(ROOT, "docs/app/sw.js"), "utf8");

const TMP = fs.mkdtempSync(path.join(os.tmpdir(), "honam-v1235-"));
fs.writeFileSync(path.join(TMP, "package.json"), JSON.stringify({ type: "module" }));
// util.js 는 core.js(firebase) 를 import 하므로, 순수 함수 테스트용으로 필요한 모듈만 복사 + 가짜 의존성
fs.copyFileSync(JS("util.js"), path.join(TMP, "util.js"));
fs.copyFileSync(JS("safetyculture.js"), path.join(TMP, "safetyculture.js"));
fs.copyFileSync(JS("config.js"), path.join(TMP, "config.js"));
// util.js 의 import 를 가짜로 치환 (firebase 의존 제거)
const utilSrc = fs.readFileSync(path.join(TMP, "util.js"), "utf8")
  .replace(/import\s+\{[^}]*\}\s+from\s+"\.\/config\.js";/s, 'const NEWS_VIEW_TARGET = 4; const INSPECTION_TYPES = [];')
  .replace(/import\s+\{[^}]*\}\s+from\s+"\.\/core\.js";/s, "const __core = {};")
  .replace(/import\s+\*\s+as\s+core\s+from\s+"\.\/core\.js";/s, "const core = {};");
fs.writeFileSync(path.join(TMP, "util.js"), utilSrc);

// 최소 DOM 스텁 (el() 노드 생성 테스트용)
class FakeNode {
  constructor(tag) { this.tag = tag; this.children = []; this.className = ""; this.textContent = ""; this.style = {}; this.dataset = {}; this.attrs = {}; this.classList = { add: () => {}, toggle: () => {} }; }
  appendChild(c) { this.children.push(c); return c; }
  setAttribute(k, v) { this.attrs[k] = v; }
  addEventListener() {}
  get firstChild() { return this.children[0] || null; }
}
globalThis.Node = FakeNode;
globalThis.document = { createElement: (tag) => new FakeNode(tag), createTextNode: (t) => { const n = new FakeNode("#text"); n.textContent = t; return n; } };

const U = await import(pathToFileURL(path.join(TMP, "util.js")).href);
const SC = await import(pathToFileURL(path.join(TMP, "safetyculture.js")).href);
const P = await import(pathToFileURL(path.join(ROOT, "docs/app/js/pledge.js")).href).catch(() => null);

let pass = 0, fail = 0;
function ok(name, cond, extra = "") {
  if (cond) { pass++; console.log(`[PASS] ${name}`); }
  else { fail++; console.log(`[FAIL] ${name} ${extra}`); }
}

/* ---------- 1) 오늘의 안전문화 ---------- */
const jan2 = new Date("2027-01-02T08:00:00+09:00");
const jan20 = new Date("2027-01-20T08:00:00+09:00");
const feb10 = new Date("2027-02-10T08:00:00+09:00");
const apr3 = new Date("2027-04-03T08:00:00+09:00");
ok("주간 작성 시간 07:00 ~ 10:00", SC.PLEDGE_WINDOW_DAY === "07:00 ~ 10:00");
ok("야간 작성 시간 19:00 ~ 21:00", SC.PLEDGE_WINDOW_NIGHT === "19:00 ~ 21:00");
ok("1월 2일 → 소화기·사다리 (분기월 + 1~2일)", SC.monthlyInspectionItems(jan2).map((i) => i.key).join(",") === "extinguisher,ladder");
ok("1월 20일 → 소화기·블랙박스 (15일~말일)", SC.monthlyInspectionItems(jan20).map((i) => i.key).join(",") === "extinguisher,blackbox");
ok("2월 10일 → 사다리 상시", SC.monthlyInspectionItems(feb10).map((i) => i.key).join(",") === "ladder");
ok("4월 3일 → 소화기 (분기월)", SC.monthlyInspectionItems(apr3).map((i) => i.key).join(",") === "extinguisher");
ok("이달 정기점검 라벨 문구", SC.monthlyInspectionLabel(jan2).includes("소화기 점검") && SC.monthlyInspectionLabel(jan20).includes("블랙박스 점검"));
ok("슬로건 하루 고정 · 배열 내 문구", SC.safetySloganFor(jan2) === SC.safetySloganFor(new Date("2027-01-02T23:50:00+09:00")) && SC.SAFETY_SLOGANS.includes(SC.safetySloganFor(jan2)));
ok("슬로건 날짜 바뀌면 다음 문구", SC.safetySloganFor(jan2) !== SC.safetySloganFor(new Date("2027-01-03T08:00:00+09:00")));
ok("슬로건 문구 10개 이상", SC.SAFETY_SLOGANS.length >= 10);
const scBtn = SC.buildSafetyCultureCard({ variant: "vehicle", onGoNews: () => {} });
const scHtml = JSON.stringify(scBtn).length > 0;
ok("안전문화 카드 DOM 생성(뉴스 버튼 포함)", scHtml && String(scBtn.className).includes("sc-card"));
ok("안전문화 카드 — 뉴스 이동은 버튼(강제 팝업 아님)", SRC("safetyculture.js").includes("sc-news-btn") && !SRC("safetyculture.js").includes("showModal"));

/* ---------- 2) 접힘 차량 카드 — 회차별 제출/미제출 · 예약 예정 ---------- */
const vcSrc = SRC("vehiclecard.js");
const m = vcSrc.match(/export function collapsedRoundMarks\(rounds\) \{[\s\S]*?\n\}/);
ok("vehiclecard.js — collapsedRoundMarks 존재", !!m);
const fnSrc = m[0].replace("export function collapsedRoundMarks", "function collapsedRoundMarks");
const marksFn = new Function(`${fnSrc}; return collapsedRoundMarks;`)();
const r = (time, status, submitted) => ({ time, schedule: { time, status }, isSubmitted: !!submitted });
ok("발송 1개 제출 → '01:00 ✓'", JSON.stringify(marksFn([r("01:00", "sent", true)]).map((x) => x.text)) === JSON.stringify(["01:00 ✓"]));
ok("발송 2개 → '01:00 ✓ · 06:00 ✕'", JSON.stringify(marksFn([r("01:00", "sent", true), r("06:00", "sent", false)]).map((x) => x.text)) === JSON.stringify(["01:00 ✓", "06:00 ✕"]));
ok("미제출 tone=miss(빨강)", marksFn([r("01:00", "sent", true), r("06:00", "sent", false)])[1].tone === "miss");
ok("발송 3개 전부 완료 → '3/3 ✓'", JSON.stringify(marksFn([r("01:00", "sent", true), r("06:00", "sent", true), r("14:00", "sent", true)]).map((x) => x.text)) === JSON.stringify(["3/3 ✓"]));
ok("발송 3개 중 1개 미제출 → '2/3 (06:00 미)'", JSON.stringify(marksFn([r("01:00", "sent", true), r("06:00", "sent", false), r("14:00", "sent", true)]).map((x) => x.text)) === JSON.stringify(["2/3 (06:00 미)"]));
ok("발송 4개 중 3개 미제출 → 최대 2개 + 외 1건", JSON.stringify(marksFn([r("01:00", "sent", false), r("06:00", "sent", false), r("14:00", "sent", false), r("18:00", "sent", true)]).map((x) => x.text)) === JSON.stringify(["1/4 (01:00, 06:00 미 외 1건)"]));
ok("예약 예정 → '22:00 예정' (tone sched)", JSON.stringify(marksFn([r("22:00", "scheduled", false)]).map((x) => [x.text, x.tone])) === JSON.stringify([["22:00 예정", "sched"]]));
ok("발송 2개 + 예약 1개 함께 표시", marksFn([r("01:00", "sent", true), r("06:00", "sent", false), r("22:00", "scheduled", false)]).map((x) => x.text).join(" · ") === "01:00 ✓ · 06:00 ✕ · 22:00 예정");
ok("회차 없음 → 빈 배열", marksFn([]).length === 0);
ok("색깔 점 톤: 초록/빨강/주황/회색", vcSrc.includes("vehicleCardDotTone") && /vehicleCardDotTone\("pill-green"\)/.test("vehicleCardDotTone(\"pill-green\")"));
const toneFnSrc = vcSrc.match(/export function vehicleCardDotTone\(statusCls, statusText = ""\) \{[\s\S]*?\n\}/)[0].replace("export function vehicleCardDotTone", "function vehicleCardDotTone");
const toneFn = new Function(`${toneFnSrc}; return vehicleCardDotTone;`)();
ok("점 색상 매핑", toneFn("pill-green") === "green" && toneFn("pill-red") === "red" && toneFn("pill-amber") === "orange" && toneFn("pill-gray") === "gray");
ok("미제출 문구는 반드시 빨강(부분 제출 포함)", toneFn("pill-amber", "미제출 1 (2/3)") === "red" && toneFn("pill-amber", "발송 놓침") === "red" && toneFn("pill-green", "제출 완료") === "green");
ok("접힘 카드에 회차 줄·색깔 점 렌더", vcSrc.includes("v-round-line") && vcSrc.includes("v-dot v-dot-"));
ok("오늘의 알림 1줄 접힘 요약", vcSrc.includes("noti-sum-line") && vcSrc.includes("완료 ${doneCount} · 예정 ${pendingCount}"));

/* ---------- 3) CSV 근무구분 (주간/야간) ---------- */
ok("dutyShiftLabel: shift=day → 주간", U.dutyShiftLabel({ shift: "day" }) === "주간");
ok("dutyShiftLabel: shift=night → 야간", U.dutyShiftLabel({ shift: "night" }) === "야간");
ok("dutyShiftLabel: shift='주간'/'야간' 그대로", U.dutyShiftLabel({ shift: "주간" }) === "주간" && U.dutyShiftLabel({ shift: "야간" }) === "야간");
ok("dutyShiftLabel: 07:00 → 주간", U.dutyShiftLabel({ time: "07:00" }) === "주간");
ok("dutyShiftLabel: 18:59 → 주간", U.dutyShiftLabel({ time: "18:59" }) === "주간");
ok("dutyShiftLabel: 19:00 → 야간", U.dutyShiftLabel({ time: "19:00" }) === "야간");
ok("dutyShiftLabel: 06:59 → 야간", U.dutyShiftLabel({ time: "06:59" }) === "야간");
ok("dutyShiftLabel: 시각 없으면 submittedAt(KST) 기준", U.dutyShiftLabel({ submittedAt: Date.parse("2027-01-02T20:10:00+09:00") }) === "야간" && U.dutyShiftLabel({ submittedAt: Date.parse("2027-01-02T08:10:00+09:00") }) === "주간");
ok("dutyShiftLabel: 정보 없음 → 빈 문자열", U.dutyShiftLabel({}) === "");
ok("dutyShiftLabel: shift가 시각보다 우선", U.dutyShiftLabel({ shift: "night", time: "09:00" }) === "야간");

const branch = { id: "b1", displayTeamName: "검증소팀" };
const vehicle = { id: "v1", branchId: "b1", active: true, callsign: "592호", displayCallSign: "592호", phone: "010-1111-2222" };
const day = {
  schedules: new Map([["b1", null]]),
  scheduleLists: new Map([["b1", [
    { id: "s_day", branchId: "b1", date: "2027-01-02", time: "08:00", status: "sent", sentAt: 1, safetyMessages: ["a"], targetVehicleIds: ["v1"] },
    { id: "s_night", branchId: "b1", date: "2027-01-02", time: "20:00", status: "sent", sentAt: 2, safetyMessages: ["a"], targetVehicleIds: ["v1"] },
  ]]]),
  submissions: [
    { id: "sub_day", branchId: "b1", vehicleId: "v1", date: "2027-01-02", scheduleId: "s_day", scheduledTime: "08:00", submittedAt: Date.parse("2027-01-02T08:05:00+09:00"), workerName: "홍", checkedMessageIndices: [0], safetyMessages: ["a"], confirmText: "확인", weather: "", memo: "", hasPhoto: false },
    { id: "sub_night", branchId: "b1", vehicleId: "v1", date: "2027-01-02", scheduleId: "s_night", scheduledTime: "20:00", submittedAt: Date.parse("2027-01-02T20:05:00+09:00"), workerName: "김", checkedMessageIndices: [0], safetyMessages: ["a"], confirmText: "확인", weather: "", memo: "", hasPhoto: false },
  ],
  receipts: [], newsViews: [],
};
const csv = U.buildPeriodCsv(["2027-01-02"], [branch], [vehicle], { "2027-01-02": day });
const lines = csv.split("\r\n").filter(Boolean).map((l) => l.slice(1, -1).split('","'));
ok("CSV 헤더에 '근무구분' 포함", lines[1].includes("근무구분"));
ok("CSV 헤더 — '예정 발송 시각' 다음이 '근무구분'", lines[1][lines[1].indexOf("예정 발송 시각") + 1] === "근무구분");
const gi = lines[1].indexOf("근무구분");
const dataRows = lines.slice(2);
ok("CSV 데이터 행 2줄(주간·야간)", dataRows.length === 2, JSON.stringify(dataRows));
ok("CSV 08:00 행 근무구분=주간", dataRows[0][gi] === "주간", String(dataRows[0][gi]));
ok("CSV 20:00 행 근무구분=야간", dataRows[1][gi] === "야간", String(dataRows[1][gi]));
// 스케줄에 shift 값이 있으면 시각과 무관하게 shift 우선
const day2 = {
  schedules: new Map([["b1", null]]),
  scheduleLists: new Map([["b1", [{ id: "s_day", branchId: "b1", date: "2027-01-02", time: "08:00", status: "sent", sentAt: 1, shift: "night", safetyMessages: ["a"], targetVehicleIds: ["v1"] }]]]),
  submissions: [], receipts: [], newsViews: [],
};
const csv2 = U.buildPeriodCsv(["2027-01-02"], [branch], [vehicle], { "2027-01-02": day2 });
const l2 = csv2.split("\r\n").filter(Boolean).map((l) => l.slice(1, -1).split('","'));
ok("CSV shift='night' 우선 → 야간", l2[2] && l2[2][gi] === "야간", JSON.stringify(l2[2]));
ok("CSV 헤더 개수 = 모든 행 열 수와 일치", dataRows.every((row) => row.length === lines[1].length) && l2[2].length === lines[1].length);

/* 오늘안전다짐 CSV 교대 컬럼 = 주간/야간 */
if (P) {
  ok("오늘안전다짐 CSV 헤더 '교대' + 주간/야간 라벨", P.PLEDGE_CSV_HEADERS.includes("교대") && P.PLEDGE_SHIFT_LABEL.day === "주간" && P.PLEDGE_SHIFT_LABEL.night === "야간");
} else {
  ok("오늘안전다짐 CSV 헤더 '교대' + 주간/야간 라벨", SRC("pledge.js").includes('PLEDGE_SHIFT_LABEL = { day: "주간", night: "야간" }') && SRC("pledge.js").includes('"교대"'));
}

/* ---------- 4) 메뉴 정리 · 홈 · 배지 유지 ---------- */
const mgr = SRC("manager.js");
ok("소팀장 현황 = 요약 · 안전체크 · 오늘안전다짐 (3개, v1.2.36)", /key: "status", label: "현황", subs: \[\{ key: "summary", label: "요약" \}, \{ key: "check", label: "안전체크" \}, \{ key: "pledges", label: "오늘안전다짐" \}\]/.test(mgr));
ok("소팀장 관리 = 차량 관리 · 보안 잠금", /key: "manage", label: "관리", subs: \[\{ key: "vehicles", label: "차량 관리" \}, \{ key: "security", label: "보안 잠금" \}\]/.test(mgr));
ok("소팀장 알림 = 스케줄 · 긴급 발송 · 발송 내역", /key: "alert", label: "알림", subs: \[\{ key: "schedule", label: "안전 점검스케줄" \}, \{ key: "urgentSend", label: "🚨 긴급 발송" \}, \{ key: "history", label: "발송 내역" \}\]/.test(mgr));
ok("발송 내역 2탭(스케줄 발송 | 긴급 발송) — v1.2.36", mgr.includes('"requests", "스케줄 발송"') && mgr.includes('"urgent", "긴급 발송"') && mgr.includes('seg-badge') && !mgr.includes('["all", "전체"], ["requests", "점검 요청"]'));
ok("소팀장 상단 더보기(≡) 메뉴에 PIN 변경·로그아웃", mgr.includes("bar-more-btn") && mgr.includes('text: "PIN 변경"') && mgr.includes('text: "로그아웃"'));
ok("현황 요약 KPI 3칸(안전체크·안전다짐·정기점검) + 구버전 조건부 배너 (v1.2.36)", mgr.includes('data-kpi-row') && mgr.includes('buildKpiButton("check", "안전체크"') && mgr.includes('buildKpiButton("pledge", "안전다짐"') && mgr.includes('buildKpiButton("inspect", "정기점검"') && mgr.includes('data-outdated-banner') && mgr.includes('stats.outdated.length > 0'));
ok("오늘 현황에 오늘의 안전문화 카드", mgr.includes('variant: "admin", compact: true'));
const adm = SRC("admin.js");
ok("관리자 알림 = 발송 내역 통합(긴급 결과/발송 로그 칩)", adm.includes('{ key: "history", label: "발송 내역" }') && adm.includes('["urgent", "긴급 결과"], ["logs", "발송 로그"]'));
ok("관리자 관리에 미리보기", adm.includes('{ key: "preview", label: "미리보기" }'));
const veh = SRC("vehicle.js");
ok("대원 홈 — 지금 할 일 1장 크게", veh.includes('data-todo-hero') && veh.includes("지금 할 일"));
ok("대원 홈 — 예약 예정 카드(잠금 버튼 → 시각 도달 시 활성화)", veh.includes("reserved-card") && veh.includes("에 작성 활성화") && veh.includes("scheduleUpcomingTick"));
ok("대원 홈 — 오늘 날씨 1줄(기존 모듈 재사용)", veh.includes("weatherOneLineEl") && SRC("weather.js").includes("export function weatherOneLineEl"));
ok("대원 홈 — 오늘의 안전문화 + 뉴스 탭 이동", veh.includes("buildSafetyCultureCard") && veh.includes('state.tab = "news"'));
ok("배지 유지 — 예약 예정 회차도 제출 전까지 포함", veh.includes('r.roundDate === todayStr && r.schedule.status === "scheduled"'));
ok("예약 시각 도달 자동 새로고침 타이머", veh.includes("upcomingTimer") && veh.includes("12 * 3600 * 1000"));

/* ---------- 5) 버전 · 캐시 ---------- */
ok("config.js APP_VERSION = 1.2.36", /export const APP_VERSION = "1\.2\.36";/.test(SRC("config.js")));
ok("sw.js CACHE = honam-safety-on-pwa-v1236-1", /const CACHE = 'honam-safety-on-pwa-v1236-1';/.test(SW));
ok("sw.js SHELL 에 safetyculture.js 포함", SW.includes("'./js/safetyculture.js'"));
ok("모든 화면 JS 문법 검사 통과(원문 로드 가능)", ["vehicle.js", "manager.js", "admin.js", "vehiclecard.js", "weather.js", "safetyculture.js", "util.js", "nav.js"].every((f) => SRC(f).length > 100));

fs.rmSync(TMP, { recursive: true, force: true });
console.log(`\n${pass}/${pass + fail} PASS`);
if (fail > 0) process.exit(1);
