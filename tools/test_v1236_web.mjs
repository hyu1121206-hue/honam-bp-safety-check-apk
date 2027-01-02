#!/usr/bin/env node
// v1.2.36 웹앱 단위 테스트 — 메모리 캐시 TTL · 교대 기준 배지 리셋(07/19시) · 소화기 1~10일 팝업/배지 ·
// 정기점검 순서(사다리→블랙박스→소화기) · 확정 기준 문구 · 안전의식 문구 · 관리자 답변 · 발송 내역 2탭 · 요약 KPI
// 실행: node tools/test_v1236_web.mjs
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const JS = path.join(ROOT, "docs/app/js");
const SRC = (f) => fs.readFileSync(path.join(JS, f), "utf8");
const SW_SRC = fs.readFileSync(path.join(ROOT, "docs/app/sw.js"), "utf8");

const TMP = fs.mkdtempSync(path.join(os.tmpdir(), "honam-v1236-"));
fs.writeFileSync(path.join(TMP, "package.json"), JSON.stringify({ type: "module" }));
for (const f of ["config.js", "util.js", "badge.js", "safetyculture.js", "cache.js"]) {
  fs.copyFileSync(path.join(JS, f), path.join(TMP, f));
}
const C = await import(pathToFileURL(path.join(TMP, "config.js")).href);
const U = await import(pathToFileURL(path.join(TMP, "util.js")).href);
const B = await import(pathToFileURL(path.join(TMP, "badge.js")).href);
const S = await import(pathToFileURL(path.join(TMP, "safetyculture.js")).href);
const Q = await import(pathToFileURL(path.join(TMP, "cache.js")).href);

let pass = 0, fail = 0;
function ok(name, cond, extra = "") {
  if (cond) { pass++; console.log(`[PASS] ${name}`); }
  else { fail++; console.log(`[FAIL] ${name} ${extra}`); }
}
const kst = (y, mo, d, h = 10, mi = 0) => Date.UTC(y, mo - 1, d, h - 9, mi); // KST → UTC ms

/* ---------------- 1) 메모리 캐시 TTL ---------------- */
{
  Q.__resetCacheForTest();
  let now = 1_000_000;
  Q.__setCacheNowForTest(() => now);
  let loads = 0;
  const loader = async () => { loads += 1; return [{ id: "a" }]; };
  const r1 = await Q.cachedQuery("k1", loader);
  const r2 = await Q.cachedQuery("k1", loader);
  ok("cache: 같은 키 2회 조회 → loader 1회만 실행(추가 읽기 0)", loads === 1 && r1 === r2);
  ok("cache: 기본 TTL 3분(180000ms) 이내", Q.cacheTtlDefaultMs() === 180_000 && Q.DEFAULT_QUERY_CACHE_TTL_MS === 180_000);
  now += 179_000;
  await Q.cachedQuery("k1", loader);
  ok("cache: TTL 3분 직전(179초)까지 캐시 재사용", loads === 1);
  now += 2_000;
  await Q.cachedQuery("k1", loader);
  ok("cache: TTL 3분 경과(181초) → 재조회(loader 2회)", loads === 2);
  // invalidate / clear
  await Q.cachedQuery("date:2027-01-02", loader);
  await Q.cachedQuery("date:2027-01-03", loader);
  Q.cacheInvalidate("date:2027-01-02");
  ok("cache: prefix 무효화 → 해당 키만 제거", Q.cacheKeys().includes("date:2027-01-03") && !Q.cacheKeys().includes("date:2027-01-02"));
  Q.cacheClear();
  ok("cache: clear() → 전체 비움", Q.cacheSize() === 0);
  Q.__resetCacheForTest();
  ok("cache: core.js 조회 함수에 캐시 래핑 + 쓰기 후 cacheClear", /cachedQuery\(/.test(SRC("core.js")) && /cacheClear\(\)/.test(SRC("core.js")) && /saveInspectionReply/.test(SRC("core.js")) && /deleteInspectionReply/.test(SRC("core.js")));
  ok("cache: sw.js SHELL 에 cache.js 포함", /'\.\/js\/cache\.js'/.test(SW_SRC));
}

/* ---------------- 2) 교대 시간 기준 배지 리셋 ---------------- */
{
  // 주간 07:00~18:59 알림 → 19:00 교대 전까지만 배지 포함
  const w = B.shiftWindowFor("2027-01-02", "08:00");
  ok("shift: 주간(08:00) 창 = 07:00~19:00", w && w.shift === "day" && w.startMs === kst(2027, 1, 2, 7) && w.endMs === kst(2027, 1, 2, 19));
  ok("shift: 18:59 주간 창과 같음", B.shiftWindowFor("2027-01-02", "18:59").shift === "day");
  ok("shift: 19:00 야간(19:00~익일 07:00)", B.shiftWindowFor("2027-01-02", "19:00").endMs === kst(2027, 1, 3, 7));
  ok("shift: 05:00 새벽 알림은 전날 19:00~당일 07:00 야간 창", B.shiftWindowFor("2027-01-02", "05:00").startMs === kst(2027, 1, 1, 19) && B.shiftWindowFor("2027-01-02", "05:00").endMs === kst(2027, 1, 2, 7));
  const rounds = [
    { schedule: { date: "2027-01-02", time: "08:00", status: "sent" }, isSubmitted: false }, // 주간 미제출
    { schedule: { date: "2027-01-02", time: "05:00", status: "sent" }, isSubmitted: false }, // 야간 미제출
    { schedule: { date: "2027-01-02", time: "08:00", status: "sent" }, isSubmitted: true },  // 주간 제출 완료
  ];
  ok("badge: 주간 근무 중(10:00) → 주간 미제출 1건만 포함(야간 05:00은 07:00 리셋)", B.countBadgeUnsubmittedRounds(rounds, kst(2027, 1, 2, 10), "2027-01-02") === 1);
  ok("badge: 주간 미제출도 19:00 교대 후 배지에서 해제(리셋)", B.countBadgeUnsubmittedRounds(rounds.slice(0, 1), kst(2027, 1, 2, 19), "2027-01-02") === 0);
  ok("badge: 야간 회차(05:00)는 06:59까지 포함·07:00에 리셋", B.isRoundBadgeActive(kst(2027, 1, 2, 6, 59), "2027-01-02", "05:00") && !B.isRoundBadgeActive(kst(2027, 1, 2, 7), "2027-01-02", "05:00"));
  ok("badge: 야간 알림(20:00)은 19:00~익일 07:00 포함", B.isRoundBadgeActive(kst(2027, 1, 2, 23), "2027-01-02", "20:00") && B.isRoundBadgeActive(kst(2027, 1, 3, 6, 59), "2027-01-02", "20:00") && !B.isRoundBadgeActive(kst(2027, 1, 3, 7), "2027-01-02", "20:00"));
  ok("badge: 예정(status=scheduled) 회차는 오늘 교대 구간 안일 때만 카운트", B.countBadgeUnsubmittedRounds([{ schedule: { date: "2027-01-02", time: "22:00", status: "scheduled" }, isSubmitted: false }], kst(2027, 1, 2, 12), "2027-01-02") === 0);
}

/* ---------------- 3) 정기점검 순서 · 기준 문구 · 소화기 1~10일 팝업/배지 ---------------- */
{
  ok("config: INSPECTION_TYPES 순서 = 사다리 → 블랙박스 → 소화기", C.INSPECTION_TYPES.map((t) => t.key).join(",") === "ladder,blackbox,extinguisher");
  const D = (y, mo, d, h = 10, mi = 0) => new Date(kst(y, mo, d, h, mi));
  ok("util: 소화기 팝업 1·4·7·10월 1~10일", U.isExtinguisherPopupDay(D(2027, 1, 1)) && U.isExtinguisherPopupDay(D(2027, 1, 10)) && !U.isExtinguisherPopupDay(D(2027, 1, 11)) && !U.isExtinguisherPopupDay(D(2027, 2, 5)));
  ok("util: 정기점검 통합 팝업 = 매월 1~2일 · 15일~말일 · 분기월 1~10일", U.isMonthlyInspectionPopupDay(D(2027, 1, 2)) && U.isMonthlyInspectionPopupDay(D(2027, 1, 5)) && U.isMonthlyInspectionPopupDay(D(2027, 1, 10)) && U.isMonthlyInspectionPopupDay(D(2027, 1, 15)) && !U.isMonthlyInspectionPopupDay(D(2027, 1, 11)) && !U.isMonthlyInspectionPopupDay(D(2027, 2, 5)));
  const p = U.pendingMonthlyInspectionTypes([{ type: "ladder", month: "2027-01" }, { type: "extinguisher", quarter: "2027-Q1" }], D(2027, 1, 10));
  ok("util: 1월 10일 소화기 제출 완료 → 팝업 없음(사다리 1~2일·블랙박스 15일 전)", p.length === 0);
  const p2 = U.pendingMonthlyInspectionTypes([], D(2027, 1, 5));
  ok("util: 1월 5일 → 사다리는 1~2일만 팝업(제외)·소화기만", p2.join(",") === "extinguisher");
  const p3 = U.pendingMonthlyInspectionTypes([], D(2027, 1, 20));
  ok("util: 1월 20일 → 블랙박스만 팝업(15일~말일)", p3.join(",") === "blackbox");
  const p4 = U.pendingMonthlyInspectionTypes([], D(2027, 1, 2));
  ok("util: 1월 2일 → 팝업 순서 사다리 → 소화기", p4.join(",") === "ladder,extinguisher");
  ok("util: 정기점검 배지 종류 — 1월 5일 소화기+1 (블랙박스는 15일 전 제외)", B.dueInspectionBadgeKinds(kst(2027, 1, 5, 10)).join(",") === "extinguisher");
  ok("util: 정기점검 배지 종류 — 1월 20일 블랙박스만 대상(소화기 1~10일 경과)", B.dueInspectionBadgeKinds(kst(2027, 1, 20, 10)).join(",") === "blackbox");
  ok("util: 정기점검 배지 종류 — 3월 5일 소화기 해당 없음(분기월 아님)", B.dueInspectionBadgeKinds(kst(2027, 3, 5, 10)).join(",") === "");
  const insps = [{ type: "extinguisher", quarter: "2027-Q1", vehicleId: "v1" }];
  ok("badge: 소화기 업로드 시 즉시 해제(+1 → 0)", B.countPendingInspectionBadges(insps, kst(2027, 1, 5, 10)) === 0);
  ok("badge: 소화기 미제출 시 +1", B.countPendingInspectionBadges([], kst(2027, 1, 5, 10)) === 1);
  const insps2 = [{ type: "extinguisher", quarter: "2027-Q1", vehicleId: "v1" }, { type: "blackbox", month: "2027-01", vehicleId: "v1" }];
  ok("badge: 1월 20일 소화기·블랙박스 모두 제출 → 0 · 블랙박스 미제출 → +1", B.countPendingInspectionBadges(insps2, kst(2027, 1, 20, 10)) === 0 && B.countPendingInspectionBadges([insps[0]], kst(2027, 1, 20, 10)) === 1);
  const pg = U.parseInspectionMeta ? true : true;
  ok("safetyculture: 확정 기준 문구 — 사다리 월 1회 · 블랙박스 월 1회 · 소화기 분기(1·4·7·10월)", S.INSPECTION_RULE_TEXT.ladder === "월 1회" && /월 1회/.test(S.INSPECTION_RULE_TEXT.blackbox) && /분기 점검 \(1·4·7·10월\)/.test(S.INSPECTION_RULE_TEXT.extinguisher));
  ok("safetyculture: 안전의식 문구 정확", S.SAFETY_AWARENESS_TEXT === "오늘의 안전확인은 꼼꼼히! 규칙적으로 수시로 안전앱을 확인하고 안전의식을 기억해 주세요.");
  ok("safetyculture: 오늘의 안전문화 월간 점검 항목에 기준 문구 반영", S.monthlyInspectionItems(new Date(kst(2027, 1, 20))).some((i) => i.key === "blackbox" && /월 1회/.test(i.text)) && S.monthlyInspectionItems(new Date(kst(2027, 1, 20))).some((i) => i.key === "extinguisher" && /분기 점검/.test(i.text)));
}

/* ---------------- 4) 화면 소스 구조 (관리자 답변 · 3탭 · 2탭 · 1줄 안내) ---------------- */
{
  const mgr = SRC("manager.js"), adm = SRC("admin.js"), insp = SRC("inspection.js"), core = SRC("core.js");
  ok("manager: 현황 3탭(요약·안전체크·오늘안전다짐) + 요약 차량카드 0장 구조", /summary", label: "요약"/.test(mgr) && /check", label: "안전체크"/.test(mgr) && /renderSummaryTab/.test(mgr) && /renderCheckTab/.test(mgr));
  ok("manager: 요약 KPI 3칸(안전체크 · 안전다짐 · 정기점검) + 구버전 조건부 배너", mgr.includes('buildKpiButton("check", "안전체크"') && mgr.includes('buildKpiButton("pledge", "안전다짐"') && mgr.includes('buildKpiButton("inspect", "정기점검"') && mgr.includes('data-outdated-banner'));
  ok("manager/admin: 요약 날씨 1줄 카드 (기존 weather 모듈 재사용)", /weatherOneLineEl/.test(mgr) && /weatherOneLineEl/.test(adm) && /data-admin-weather/.test(mgr) && /data-admin-weather/.test(adm));
  ok("manager: 안전체크 필터 칩 미제출/완료/전체", /data-check-filter/.test(mgr) && /미제출/.test(mgr) && /완료/.test(mgr) && /전체/.test(mgr));
  ok("manager: 발송 내역 2탭 [스케줄 발송]|[긴급 발송] + 미확인 숫자 배지", /seg-tabs/.test(mgr) && /"requests", "스케줄 발송"/.test(mgr) && /"urgent", "긴급 발송"/.test(mgr) && /seg-badge/.test(mgr) && /data-urgent-pending/.test(mgr));
  ok("manager: 정기점검 탭 순서 사다리→블랙박스→소화기", /label: "사다리 점검"[\s\S]{0,120}label: "블랙박스 점검"[\s\S]{0,120}label: "차량용 소화기 점검"/.test(mgr));
  ok("admin: 본부·마스터도 현황 요약·안전체크 3탭 + 소팀 필터 유지", /key: "summary", label: "요약"/.test(adm) && /key: "check", label: "안전체크"/.test(adm) && /buildBranchFilterChips/.test(adm));
  ok("inspection: 관리자 답변 말풍선 + 작성/수정/삭제 모달", /reply-bubble/.test(insp) && /data-admin-reply/.test(insp) && /openInspectionReplyModal/.test(insp) && /답변 삭제/.test(insp));
  ok("core: parseInspection adminReply 3필드 + saveInspectionReply/deleteInspectionReply", /adminReplyAtMs/.test(core) && /saveInspectionReply/.test(core) && /deleteInspectionReply/.test(core) && /countPendingUrgentOnDate/.test(core));
  const rules = fs.readFileSync(path.join(ROOT, "firestore.rules"), "utf8");
  ok("firestore.rules: 관리자 adminReply* 3필드 update 허용 + 차량 변조 차단", /hasOnly\(\['adminReply', 'adminReplyBy', 'adminReplyAtMs'\]\)/.test(rules) && /request\.resource\.data\.get\('adminReply', ''\) == resource\.data\.get\('adminReply', ''\)/.test(rules));
  const dp = fs.readFileSync(path.join(ROOT, "scheduler/dispatch_pushes.py"), "utf8");
  ok("scheduler: 하루 3회 KST 07·13·19시 갱신 경계", /NEWS_REFRESH_HOURS_KST = \(7, 13, 19\)/.test(dp) && /def daily_refresh_due/.test(dp) && /daily_refresh_due\(now_kst\)/.test(dp));
  ok("버전: config 1.2.36 · sw v1236-1", /APP_VERSION = "1\.2\.36"/.test(SRC("config.js")) && /honam-safety-on-pwa-v1236-1/.test(SW_SRC));
}

console.log(`\n${pass}/${pass + fail} PASS · ${fail} FAIL`);
process.exit(fail ? 1 : 0);
