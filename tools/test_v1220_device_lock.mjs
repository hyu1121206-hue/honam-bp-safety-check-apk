// 호남안전ON v1.2.20 — 1차량 = 1기기 잠금 단위 테스트 (웹 util.js 판정 · Android Models.kt isDeviceLockedBy 와 동일 규칙)
// 실행: node tools/test_v1220_device_lock.mjs  (node 20 · ESM · v1.2.19 테스트와 같은 방식으로 util.js 를 임시 ESM 폴더에 복사해 실행)
import { mkdtempSync, cpSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { pathToFileURL } from "node:url";

const dir = mkdtempSync(join(tmpdir(), "honam1220-"));
cpSync("docs/app/js/config.js", join(dir, "config.js"));
cpSync("docs/app/js/util.js", join(dir, "util.js"));
writeFileSync(join(dir, "package.json"), JSON.stringify({ type: "module" }));
const { VEHICLE_DEVICE_LOCKED_MESSAGE, isVehicleDeviceLocked, needsVehicleDeviceBind } = await import(pathToFileURL(join(dir, "util.js")).href);

let fail = 0;
function check(label, got, want) {
  const ok = got === want;
  if (!ok) fail += 1;
  console.log(`${ok ? "PASS" : "FAIL"} | ${label} | got=${JSON.stringify(got)} want=${JSON.stringify(want)}`);
}

// 1) 안내 문구 — brief 지정 문구와 정확히 일치
check("안내 문구",
  VEHICLE_DEVICE_LOCKED_MESSAGE,
  "이미 다른 기기에 연결된 차량입니다. 기기를 바꾸셨다면 소팀장에게 [기기 초기화]를 요청해 주세요.");

// 2) 판정 함수 케이스
const A = "11111111-aaaa-4bbb-8ccc-111111111111";
const B = "22222222-dddd-4eee-8fff-222222222222";
const cases = [
  ["bound 없음(null) → 차단 아님", null, A, false],
  ["bound 없음(undefined) → 차단 아님", undefined, A, false],
  ["bound 빈 문자열 → 차단 아님", "", A, false],
  ["bound 공백 → 차단 아님", "   ", A, false],
  ["bound = 내 기기 → 차단 아님(같은 기기 재로그인)", A, A, false],
  ["bound = 다른 기기 → 차단", A, B, true],
  ["bound = 다른 기기(내 id 공백) → 차단", A, "", true],
  ["bound = 다른 기기(내 id 공백문자) → 차단", A, "  ", true],
  ["bound 앞뒤 공백은 무시", ` ${A} `, A, false],
];
for (const [label, bound, mine, want] of cases) check(label, isVehicleDeviceLocked(bound, mine), want);

// 3) 최초 1회 고정 필요 여부
check("빈 bound → 최초 고정 필요", needsVehicleDeviceBind(""), true);
check("null bound → 최초 고정 필요", needsVehicleDeviceBind(null), true);
check("공백 bound → 최초 고정 필요", needsVehicleDeviceBind("  "), true);
check("값 있는 bound → 고정 불필요", needsVehicleDeviceBind(A), false);

// 4) 시나리오 상태 전이 (브라우저 없이 순수 판정 로직만으로)
//   차량 등록 직후(bound 없음) → 기기 A 로그인(최초 고정) → 기기 B 로그인 차단
//   → 소팀장 [기기 초기화](bound null) → 기기 B 로그인 성공(고정) → 기기 A 는 차단(강제 로그아웃)
let bound = null;
check("S1 최초: A 로그인 허용", isVehicleDeviceLocked(bound, A), false);
if (needsVehicleDeviceBind(bound)) bound = A;
check("S2 A 로그인 후: B 로그인 차단", isVehicleDeviceLocked(bound, B), true);
check("S3 A 재로그인(세션 복원) 허용", isVehicleDeviceLocked(bound, A), false);
bound = null; // [기기 초기화] boundDeviceId=null
check("S4 초기화 후: B 최초 고정 필요", needsVehicleDeviceBind(bound), true);
check("S5 초기화 후: B 로그인 허용", isVehicleDeviceLocked(bound, B), false);
if (needsVehicleDeviceBind(bound)) bound = B;
check("S6 B 고정 후: A 는 차단(즉시 로그아웃)", isVehicleDeviceLocked(bound, A), true);
check("S7 B 고정 후: B 는 유지", isVehicleDeviceLocked(bound, B), false);

// 5) deviceId 형식 제한(firestore.rules ^[A-Za-z0-9._-]{8,64}$) — 앱이 만드는 값이 규칙을 통과해야 함
const uuid = "11111111-aaaa-4bbb-8ccc-111111111111";
const pattern = /^[A-Za-z0-9._-]{8,64}$/;
check("UUID deviceId 가 규칙 패턴 통과", pattern.test(uuid), true);
check("fallback deviceId 형식 통과", pattern.test("dev-m1abc2-abc123xyz9"), true);

console.log(fail === 0 ? "ALL PASS (v1.2.20 device lock tests)" : `FAILED ${fail}`);
process.exit(fail === 0 ? 0 : 1);
