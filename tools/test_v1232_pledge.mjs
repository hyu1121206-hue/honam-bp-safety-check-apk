#!/usr/bin/env node
// v1.2.32 오늘안전다짐 단위 테스트 — 교대 시간/지각 판정(KST) · 결정적 문서 ID · 입력 검증 · CSV · 파싱
// 실행: node tools/test_v1232_pledge.mjs
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const PLEDGE_SRC = fs.readFileSync(path.join(ROOT, "docs/app/js/pledge.js"), "utf8");
const CONFIG_SRC = fs.readFileSync(path.join(ROOT, "docs/app/js/config.js"), "utf8");
const SW_SRC = fs.readFileSync(path.join(ROOT, "docs/app/sw.js"), "utf8");

// 실제 설정·모듈을 그대로 로드 — docs/app/js 는 브라우저 ESM 이라 임시 폴더(package.json type:module)에 복사해 import
const TMP = fs.mkdtempSync(path.join(os.tmpdir(), "honam-v1232-"));
fs.writeFileSync(path.join(TMP, "package.json"), JSON.stringify({ type: "module" }));
for (const f of ["config.js", "util.js", "pledge.js"]) fs.copyFileSync(path.join(ROOT, "docs/app/js", f), path.join(TMP, f));
const P = await import(pathToFileURL(path.join(TMP, "pledge.js")).href);

let pass = 0, fail = 0;
const results = [];
function ok(name, cond, extra = "") {
  if (cond) { pass++; results.push(`[PASS] ${name}`); }
  else { fail++; results.push(`[FAIL] ${name} ${extra}`); }
  console.log(`[${cond ? "PASS" : "FAIL"}] ${name}${cond ? "" : " — " + extra}`);
}

// ---- 1) 교대 시간/상태 (KST) ----
const at = (iso) => new Date(iso);
const cases = [
  // [입력(KST ISO), 기대 shiftDate, 기대 shift, 기대 status]
  ["2027-01-02T06:59:00+09:00", "2027-01-01", "night", "late"],
  ["2027-01-02T00:00:00+09:00", "2027-01-01", "night", "late"],
  ["2027-01-02T03:30:00+09:00", "2027-01-01", "night", "late"],
  ["2027-01-02T07:00:00+09:00", "2027-01-02", "day", "on_time"],
  ["2027-01-02T08:15:00+09:00", "2027-01-02", "day", "on_time"],
  ["2027-01-02T10:00:00+09:00", "2027-01-02", "day", "on_time"],
  ["2027-01-02T10:00:59+09:00", "2027-01-02", "day", "on_time"],
  ["2027-01-02T10:01:00+09:00", "2027-01-02", "day", "late"],
  ["2027-01-02T12:00:00+09:00", "2027-01-02", "day", "late"],
  ["2027-01-02T18:59:00+09:00", "2027-01-02", "day", "late"],
  ["2027-01-02T19:00:00+09:00", "2027-01-02", "night", "on_time"],
  ["2027-01-02T19:00:01+09:00", "2027-01-02", "night", "on_time"],
  ["2027-01-02T21:00:00+09:00", "2027-01-02", "night", "on_time"],
  ["2027-01-02T21:01:00+09:00", "2027-01-02", "night", "late"],
  ["2027-01-02T23:59:00+09:00", "2027-01-02", "night", "late"],
];
for (const [iso, expDate, expShift, expStatus] of cases) {
  const r = P.pledgeRoundAt(at(iso));
  const label = `${iso} → ${r.shiftDate} ${r.shift} ${r.status}`;
  ok(label, r.shiftDate === expDate && r.shift === expShift && r.status === expStatus,
    `expected ${expDate} ${expShift} ${expStatus}`);
}
// 기기 시간대와 무관하게 KST 기준인지 — 같은 순간을 UTC ISO 로도 표현
{
  const r1 = P.pledgeRoundAt(new Date("2027-01-02T01:00:00Z")); // = 10:00 KST on_time
  const r2 = P.pledgeRoundAt(new Date("2027-01-02T01:01:00Z")); // = 10:01 KST late
  ok("UTC 01:00Z = KST 10:00 on_time", r1.shiftDate === "2027-01-02" && r1.shift === "day" && r1.status === "on_time", JSON.stringify(r1));
  ok("UTC 01:01Z = KST 10:01 late", r2.status === "late", JSON.stringify(r2));
  const r3 = P.pledgeRoundAt(new Date("2026-12-31T15:00:00Z")); // = 2027-01-01 00:00 KST → 2026-12-31 night late
  ok("월 경계 자정: UTC 2026-12-31T15:00Z → 2026-12-31 night late", r3.shiftDate === "2026-12-31" && r3.shift === "night" && r3.status === "late", JSON.stringify(r3));
}
ok("pledgePrevDateStr 월초/연초", P.pledgePrevDateStr("2027-01-01") === "2026-12-31" && P.pledgePrevDateStr("2027-03-01") === "2027-02-28");
ok("pledgeKstClock HH:MM (KST)", P.pledgeKstClock(Date.parse("2027-01-02T08:05:00+09:00")) === "08:05" && P.pledgeKstClock(0) === "");

// ---- 2) 결정적 문서 ID ----
ok("pledgeDocId = {branchId}_{vehicleId}_{shiftDate}_{shift}",
  P.pledgeDocId("zz_p1232_branch", "zz_p1232_v1", "2027-01-02", "night") === "zz_p1232_branch_zz_p1232_v1_2027-01-02_night");
ok("pledgeRoundDocId", P.pledgeRoundDocId("b", "v", P.pledgeRoundAt(at("2027-01-02T20:00:00+09:00"))) === "b_v_2027-01-02_night");

// ---- 3) 근무자 이름 검증 ----
const nameFail = ["", "   ", "김", " 김 ", "12", "!", "가".repeat(21)];
for (const v of nameFail) ok(`이름 차단: ${JSON.stringify(v.slice(0, 8))}`, P.validatePledgeName(v).ok === false);
const nameOk = ["김민", " 홍길동 ", "김 민수", "홍길동", "Kim Min"];
for (const v of nameOk) ok(`이름 통과: ${JSON.stringify(v)}`, P.validatePledgeName(v).ok === true);
ok("이름 앞뒤 공백 제거 저장", P.validatePledgeName("  홍길동  ").value === "홍길동");

// ---- 4) 다짐 문구 검증 (공백 제외 12자 이상 · 직접 타이핑) ----
const textFail = [
  ["", "빈 값"],
  ["안전운전 하겠습니다", "짧은 문구(공백 제외 9자)"],
  ["가나다라마바사아자차카", "11자"],
  ["가 나 다 라 마 바 사 아 자 차 카", "공백 포함 11자(공백 제외)"],
  ["!!!!!!!!!!!!!!!!", "특수문자만"],
  ["가가가가가가가가가가가가가", "동일문자 반복"],
  ["가나가나가나가나가나가나가나", "2글자 반복"],
];
for (const [v, why] of textFail) ok(`문구 차단: ${why} (${JSON.stringify(v)})`, P.validatePledgeText(v).ok === false, JSON.stringify(P.validatePledgeText(v)));
const textOk = [
  "가나다라마바사아자차카타", // 정확히 12자
  "오늘도 안전하게 근무하겠습니다",
  ...P.PLEDGE_EXAMPLES,
];
for (const v of textOk) ok(`문구 통과: ${JSON.stringify(v)}`, P.validatePledgeText(v).ok === true, JSON.stringify(P.validatePledgeText(v)));
ok("두 글자 이름+12자 문구 조합", P.validatePledgeName("김민").ok && P.validatePledgeText("안전운전 조심하겠습니다 매일").ok);
ok("문구 앞뒤 공백 제거 저장", P.validatePledgeText("  오늘도 안전하게 근무하겠습니다  ").value === "오늘도 안전하게 근무하겠습니다");
ok("공백 제외 길이 계산", P.validatePledgeText("가 나 다 라 마 바 사 아 자 차 카 타").length === 12);
ok("예시 5개 고정 문구 확인", P.PLEDGE_EXAMPLES.length === 5 && P.PLEDGE_EXAMPLES[0] === "오늘도 서두르지 않고 안전하게 출동하겠습니다." && P.PLEDGE_EXAMPLES[4] === "현장 작업 전 주변 위험요소부터 먼저 확인하겠습니다.");
ok("취지 안내 문구", P.PLEDGE_INTRO === "규칙적인 안전다짐은 사고 예방의 첫걸음입니다. 근무 시작 전 직접 작성해 주세요.");
ok("관리자 안내 박스 문구", P.PLEDGE_ADMIN_NOTICE === "📋 오늘안전다짐: 주간 07~10시 · 야간 19~21시 (근무자 이름 + 12자 이상 직접 작성 / 시간 경과 시 지각 제출)");

// ---- 5) 파싱 · 맵 · 요약 ----
const docId = "b1_v1_2027-01-02_day";
const parsed = P.parsePledge(docId, {
  branchId: "b1", vehicleId: "v1", callsign: "592호", shiftDate: "2027-01-02", shift: "day",
  workerName: "홍길동", text: "오늘도 안전하게 근무하겠습니다", status: "on_time", createdAtMs: Date.parse("2027-01-02T08:05:00+09:00"), appVersion: "1.2.32",
});
ok("parsePledge", parsed && parsed.id === docId && parsed.workerName === "홍길동" && parsed.status === "on_time");
ok("parsePledge 잘못된 shift 무시", P.parsePledge("x", { branchId: "b", vehicleId: "v", shiftDate: "2027-01-02", shift: "noon" }) === null);
const map = P.mapPledges([parsed, { id: "b1_v2_2027-01-02_night", branchId: "b1", vehicleId: "v2", callsign: "593호", shiftDate: "2027-01-02", shift: "night", workerName: "김민", text: "야간에도 안전하게 근무하겠습니다", status: "late", createdAtMs: Date.parse("2027-01-02T21:15:00+09:00"), appVersion: "1.2.32" }]);
const vehicles = [
  { id: "v1", branchId: "b1", callsign: "592호", active: true, displayCallSign: "592호 [남원]" },
  { id: "v2", branchId: "b1", callsign: "593호", active: true, displayCallSign: "593호 [무주]" },
  { id: "v3", branchId: "b1", callsign: "594호", active: true, displayCallSign: "594호 [순창]" },
];
const fv = P.pledgesForVehicleDay(map, "b1", "v2", "2027-01-02");
ok("pledgesForVehicleDay", fv.day === null && fv.night && fv.night.status === "late");
const sum = P.summarizePledges(vehicles, map, "2027-01-02");
ok("summarizePledges 정시1/지각1/미작성4", sum.onTime === 1 && sum.late === 1 && sum.missing === 4 && sum.total === 6, JSON.stringify(sum));

// ---- 6) CSV ----
const csv = P.buildPledgeCsv(["2027-01-02"], [{ id: "b1", displayTeamName: "검증소팀" }], vehicles, Array.from(map.values()));
const lines = csv.trim().split("\r\n");
ok("CSV 헤더 컬럼", lines[0] === "\"날짜\",\"교대\",\"지사\",\"차량\",\"상태\",\"근무자명\",\"작성시각\",\"다짐문구\"", lines[0]);
ok("CSV 행 수 = 헤더 + 3대×2회차 = 7", lines.length === 7, String(lines.length));
ok("CSV 미작성 차량 포함", csv.includes("\"미작성\"") && lines.filter((l) => l.includes("\"미작성\"")).length === 4);
ok("CSV 정상/지각 상태", csv.includes("\"정상\"") && csv.includes("\"지각\""));
ok("CSV 작성시각 HH:MM (KST)", csv.includes("\"08:05\"") && csv.includes("\"21:15\""), csv);
ok("CSV 지사·차량 표기", csv.includes("\"검증소팀\"") && csv.includes("\"592호 [남원]\""));
ok("CSV 다짐문구 포함", csv.includes("오늘도 안전하게 근무하겠습니다"));
const csvQuote = P.buildPledgeCsv(["2027-01-02"], [{ id: "b1", displayTeamName: "팀" }], [vehicles[0]], [{ branchId: "b1", vehicleId: "v1", shiftDate: "2027-01-02", shift: "day", status: "on_time", workerName: "홍길동", text: "안전 \"최우선\" 으로 운전하겠습니다", createdAtMs: 0 }]);
ok("CSV 따옴표 이스케이프", csvQuote.includes("\"안전 \"\"최우선\"\" 으로 운전하겠습니다\""));
ok("CSV 파일명", P.pledgeCsvFileName({ displayTeamName: "검증소팀" }, "2027-01-02") === "호남안전ON_오늘안전다짐_검증소팀_2027-01-02.csv" && P.pledgeCsvFileName(null, "2027-01") === "호남안전ON_오늘안전다짐_2027-01.csv");

// ---- 7) 버전 · 구성 파일 ----
ok("config.js APP_VERSION = 1.2.33 (v1.2.33 버전 동기화)", /export const APP_VERSION = "1\.2\.33";/.test(CONFIG_SRC));
ok("sw.js 캐시 키 honam-safety-on-pwa-v1233-1 (v1.2.33 버전 동기화)", /const CACHE = 'honam-safety-on-pwa-v1233-1';/.test(SW_SRC));
ok("sw.js SHELL 에 pledge.js·pledgeui.js 포함", SW_SRC.includes("'./js/pledge.js'") && SW_SRC.includes("'./js/pledgeui.js'"));
ok("pledge.js 에 선택 칩/자동 채우기 없음(버튼·onclick 미사용)", !/addEventListener\("click"/.test(PLEDGE_SRC) && !/onclick/i.test(PLEDGE_SRC));

console.log(`\n${pass}/${pass + fail} PASS${fail ? ` · ${fail} FAIL` : ""}`);
if (process.env.TEST_LOG) fs.writeFileSync(process.env.TEST_LOG, results.join("\n") + `\n\n${pass}/${pass + fail} PASS\n`, "utf8");
process.exit(fail ? 1 : 0);
