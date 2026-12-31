// 호남안전ON v1.2.10 — 소화기 점검 기간 경계 단위 테스트 (Node 18+ · Cloud Shell에서 실행)
//   사용: node tools/test_v1210_boundaries.mjs
//   docs/app/js/{config.js, util.js} 를 임시 폴더에 복사해 ESM 으로 불러와 KST 날짜 경계를 검증합니다.
import { mkdtempSync, cpSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { pathToFileURL } from "node:url";

const dir = mkdtempSync(join(tmpdir(), "honam1210-"));
cpSync("docs/app/js/config.js", join(dir, "config.js"));
cpSync("docs/app/js/util.js", join(dir, "util.js"));
writeFileSync(join(dir, "package.json"), JSON.stringify({ type: "module" }));
const u = await import(pathToFileURL(join(dir, "util.js")).href);

// [설명, ISO 시각, 작성·업로드 가능(해당 월 전체), 미제출 자동 팝업(1~2일)]
const cases = [
  ["2027-01-01 00:00 KST", "2027-01-01T00:00:00+09:00", true, true],
  ["2027-01-02 23:59 KST", "2027-01-02T23:59:59+09:00", true, true],
  ["2027-01-03 00:00 KST", "2027-01-03T00:00:00+09:00", true, false],
  ["2027-01-15 12:00 KST", "2027-01-15T12:00:00+09:00", true, false],
  ["2027-01-31 23:59 KST", "2027-01-31T23:59:59+09:00", true, false],
  ["2027-02-01 00:00 KST", "2027-02-01T00:00:00+09:00", false, false],
  ["UTC 2026-12-31T15:00Z (= 2027-01-01 00:00 KST)", "2026-12-31T15:00:00Z", true, true],
  ["UTC 2027-01-31T15:00Z (= 2027-02-01 00:00 KST)", "2027-01-31T15:00:00Z", false, false],
  ["2027-04-01 00:00 KST", "2027-04-01T00:00:00+09:00", true, true],
  ["2027-04-30 23:59 KST", "2027-04-30T23:59:59+09:00", true, false],
  ["2027-05-01 00:00 KST", "2027-05-01T00:00:00+09:00", false, false],
  ["2027-07-02 23:59 KST", "2027-07-02T23:59:59+09:00", true, true],
  ["2027-07-03 00:00 KST", "2027-07-03T00:00:00+09:00", true, false],
  ["2027-10-01 00:00 KST", "2027-10-01T00:00:00+09:00", true, true],
  ["2027-10-31 23:59 KST", "2027-10-31T23:59:59+09:00", true, false],
  ["2027-11-01 00:00 KST", "2027-11-01T00:00:00+09:00", false, false],
  ["2027-12-31 23:59 KST", "2027-12-31T23:59:59+09:00", false, false],
];

let fail = 0;
for (const [label, iso, wantOpen, wantPopup] of cases) {
  const d = new Date(iso);
  const open = u.isExtinguisherOpen(d);
  const popup = u.isExtinguisherPopupDay(d);
  const legacy = u.isExtinguisherActive(d);
  const ok = open === wantOpen && popup === wantPopup && legacy === wantPopup;
  if (!ok) fail += 1;
  console.log(`${ok ? "PASS" : "FAIL"} | ${label} | open=${open} (want ${wantOpen}) · popup=${popup} (want ${wantPopup}) · legacy=${legacy}`);
}

// 다음 분기 안내 문구
const labelCases = [
  ["2027-01-15T12:00:00+09:00", "1월 (진행 중)"],
  ["2027-02-01T00:00:00+09:00", "4월(1~30일)"],
  ["2026-12-31T23:59:00+09:00", "2027년 1월(1~31일)"],
  ["2027-05-01T00:00:00+09:00", "7월(1~31일)"],
  ["2027-11-15T12:00:00+09:00", "2028년 1월(1~31일)"],
];
for (const [iso, want] of labelCases) {
  const got = u.nextExtinguisherPeriodLabel(new Date(iso));
  const ok = got === want;
  if (!ok) fail += 1;
  console.log(`${ok ? "PASS" : "FAIL"} | next label ${iso} = "${got}" (want "${want}")`);
}

console.log(fail === 0 ? "ALL PASS (v1.2.10 boundary tests)" : `FAILED ${fail}`);
process.exit(fail === 0 ? 0 : 1);
