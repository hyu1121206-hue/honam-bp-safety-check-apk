// 호남안전ON v1.2.19 — 정기점검 미제출 자동 팝업 날짜 경계 단위 테스트 (Node 18+)
//   사용: node tools/test_v1219_popup_boundaries.mjs
//   규칙:
//     - 매월 1~2일(KST): 사다리(매월 미제출) + 차량용 소화기(1·4·7·10월 · 해당 분기 미제출)
//     - 매월 15일~말일(KST): 블랙박스(해당 월 미제출 · 펌웨어 업데이트 확인 후 등록 안내)
//     - 그 외 날짜(3~14일): 팝업 없음 · 이미 제출한 항목은 제외
import { mkdtempSync, cpSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { pathToFileURL } from "node:url";

const dir = mkdtempSync(join(tmpdir(), "honam1219-"));
cpSync("docs/app/js/config.js", join(dir, "config.js"));
cpSync("docs/app/js/util.js", join(dir, "util.js"));
writeFileSync(join(dir, "package.json"), JSON.stringify({ type: "module" }));
const u = await import(pathToFileURL(join(dir, "util.js")).href);

const NOTICE = "펌웨어 업데이트 확인 후 등록해 주세요 (이상 시 언제든 미리 등록 가능)";
let fail = 0;

// [설명, ISO 시각, 팝업일 여부, 블랙박스 팝업일 여부, 기존 점검 기록, 기대 대상(순서대로)]
const cases = [
  ["2027-01-01 00:00 KST (미제출)", "2027-01-01T00:00:00+09:00", true, false, [], ["ladder", "extinguisher"]],
  ["2027-01-01 00:00 KST (블랙박스 미리 제출됨)", "2027-01-01T00:00:00+09:00", true, false, [{ type: "blackbox", month: "2027-01" }], ["ladder", "extinguisher"]],
  ["2027-01-02 23:59 KST", "2027-01-02T23:59:59+09:00", true, false, [], ["ladder", "extinguisher"]],
  ["2027-01-03 00:00 KST", "2027-01-03T00:00:00+09:00", false, false, [], []],
  ["2027-01-14 23:59 KST", "2027-01-14T23:59:59+09:00", false, false, [], []],
  ["2027-01-15 00:00 KST", "2027-01-15T00:00:00+09:00", true, true, [], ["blackbox"]],
  ["2027-01-20 12:00 KST", "2027-01-20T12:00:00+09:00", true, true, [], ["blackbox"]],
  ["2027-01-31 23:59 KST", "2027-01-31T23:59:59+09:00", true, true, [], ["blackbox"]],
  ["2027-01-15 (블랙박스 제출 완료)", "2027-01-15T09:00:00+09:00", true, true, [{ type: "blackbox", month: "2027-01" }], []],
  ["2027-01-15 (사다리·소화기만 제출)", "2027-01-15T09:00:00+09:00", true, true,
    [{ type: "ladder", month: "2027-01" }, { type: "extinguisher", quarter: "2027-Q1" }], ["blackbox"]],
  ["2027-02-01 (비분기월)", "2027-02-01T00:00:00+09:00", true, false, [], ["ladder"]],
  ["2027-02-15 (비분기월)", "2027-02-15T00:00:00+09:00", true, true, [], ["blackbox"]],
  ["2027-02-28 23:59", "2027-02-28T23:59:59+09:00", true, true, [], ["blackbox"]],
  ["2027-04-01 (분기월)", "2027-04-01T00:00:00+09:00", true, false, [], ["ladder", "extinguisher"]],
  ["2027-04-15 (분기월 · 블랙박스만)", "2027-04-15T00:00:00+09:00", true, true, [], ["blackbox"]],
  ["2027-10-02 (분기월)", "2027-10-02T23:59:59+09:00", true, false, [], ["ladder", "extinguisher"]],
  ["2027-12-31 (블랙박스 제출 완료)", "2027-12-31T23:59:59+09:00", true, true, [{ type: "blackbox", month: "2027-12" }], []],
  ["UTC 2027-01-14T14:59:59Z (= 2027-01-14 23:59 KST)", "2027-01-14T14:59:59Z", false, false, [], []],
  ["UTC 2027-01-14T15:00:00Z (= 2027-01-15 00:00 KST)", "2027-01-14T15:00:00Z", true, true, [], ["blackbox"]],
  ["2027-01-01 (전달 블랙박스 기록은 이번 달로 인정 안 함)", "2027-01-01T00:00:00+09:00", true, false,
    [{ type: "blackbox", month: "2026-12" }], ["ladder", "extinguisher"]],
  ["2027-01-15 (전달 블랙박스 기록은 이번 달로 인정 안 함)", "2027-01-15T00:00:00+09:00", true, true,
    [{ type: "blackbox", month: "2026-12" }], ["blackbox"]],
];

for (const [label, iso, wantPopupDay, wantBbDay, insp, want] of cases) {
  const d = new Date(iso);
  const popupDay = u.isMonthlyInspectionPopupDay(d);
  const bbDay = u.isBlackboxPopupDay(d);
  const got = u.pendingMonthlyInspectionTypes(insp, d);
  const ok = popupDay === wantPopupDay && bbDay === wantBbDay && JSON.stringify(got) === JSON.stringify(want);
  if (!ok) fail += 1;
  console.log(`${ok ? "PASS" : "FAIL"} | ${label} | popupDay=${popupDay} bbDay=${bbDay} pending=[${got.join(",")}] (want [${want.join(",")}])`);
}

const noticeOk = u.BLACKBOX_POPUP_NOTICE === NOTICE;
if (!noticeOk) fail += 1;
console.log(`${noticeOk ? "PASS" : "FAIL"} | BLACKBOX_POPUP_NOTICE = "${u.BLACKBOX_POPUP_NOTICE}"`);

console.log(fail === 0 ? "ALL PASS (v1.2.19 popup boundary tests)" : `FAILED ${fail}`);
process.exit(fail === 0 ? 0 : 1);
