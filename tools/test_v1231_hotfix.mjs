// v1.2.31 핫픽스 회귀 테스트 — 실제 docs/app/js/util.js 의 safeStr(원문)와
// docs/app/js/core.js 의 푸시 채널 헬퍼(원문)를 그대로 잘라내 실행합니다.
//   실행: node tools/test_v1231_hotfix.mjs   (저장소 루트 기준)
//  · 이전 테스트(test_core_helpers.mjs)는 safeStr 을 (v==null?"":String(v)) 로 가짜 구현해
//    null.trim() 크래시를 가리고 있었습니다. 여기서는 util.js 원문 safeStr 을 그대로 씁니다.
import fs from "node:fs";
import path from "node:path";

const root = path.resolve(path.dirname(new URL(import.meta.url).pathname), "..");
const coreSrc = fs.readFileSync(path.join(root, "docs/app/js/core.js"), "utf8");
const utilSrc = fs.readFileSync(path.join(root, "docs/app/js/util.js"), "utf8");

// util.js 원문에서 safeStr·safeBool·safeLong 만 추출 (원문 그대로)
function extract(src, startMarker, endMarker, label) {
  const a = src.indexOf(startMarker);
  const b = src.indexOf(endMarker, a);
  if (a < 0 || b < 0) throw new Error(`extract 실패: ${label}`);
  return src.slice(a, b);
}
const safeStrSrc = extract(utilSrc, "export function safeStr(v)", "export function safeStrList(v)", "safeStr");
const safeBoolSrc = utilSrc.slice(utilSrc.indexOf("export function safeBool(v)"), utilSrc.indexOf("export function safeStrList(v)"));
const safeLongSrc = extract(utilSrc, "export function safeLong(v)", "export function safeStr(v)", "safeLong");

// core.js 원문에서 헬퍼 블록 (hasVehicleWebPush ~ requestGpsNotice 내 fcmReady 계산부까지)
const helperBlock = extract(coreSrc, "export function hasVehicleWebPush(data)", "/** 차량 로그아웃 처리", "push helpers");
// requestGpsNotice 안의 fcmReady 줄 원문 확인용 — 별도 추출해 같은 safeStr 로 평가
const gpsStart = coreSrc.indexOf("export async function requestGpsNotice(vehicleId)");
if (gpsStart < 0) throw new Error("requestGpsNotice 없음");
const gpsBody = coreSrc.slice(gpsStart, coreSrc.indexOf("\n}", gpsStart));
const fcmReadyLine = gpsBody.split("\n").map((l) => l.trim()).find((l) => l.startsWith("const fcmReady ="));
if (!fcmReadyLine) throw new Error("requestGpsNotice 의 fcmReady 줄 없음");

const code = `
${safeStrSrc}
${safeBoolSrc}
const safeStrList = (v) => (Array.isArray(v) ? v.filter((x) => typeof x === "string") : []);
${helperBlock}
function gpsFcmReady(d) { ${fcmReadyLine} return fcmReady; }
return { safeStr, hasVehicleWebPush, hasVehiclePushChannel, hasGpsNoticeChannel, reloginNoticePatch, gpsFcmReady };
`.replace(/export function /g, "function ");
const m = new Function(code)();

let pass = 0, total = 0;
function t(label, ok, extra = "") {
  total++; if (ok) pass++;
  console.log(`${ok ? "PASS" : "FAIL"} ${label}${extra ? " — " + extra : ""}`);
}

// 0) 실제 util.js safeStr 동작 재확인 (null → null)
t("실제 safeStr(null) === null (핫픽스 전제)", m.safeStr(null) === null);
t("실제 safeStr(undefined) === null", m.safeStr(undefined) === null);
t("실제 safeStr('abc') === 'abc'", m.safeStr("abc") === "abc");
t("실제 safeStr(123) === '123'", m.safeStr(123) === "123");
t("실제 safeStr({}) === null", m.safeStr({}) === null);

// 1) fcmToken 변형 4종 × (undefined/누락 포함) — 크래시 0건 + 기대값
const tokens = [
  ["null", null],
  ["undefined", undefined],
  ["빈 문자열", ""],
  ["공백", "   "],
  ["토큰 'abc'", "abc"],
];
for (const [label, tok] of tokens) {
  const d = { fcmToken: tok, notificationPermission: "granted", locationPermission: "prompt" };
  let err = null, push, gps, web, gpsRdy, patch;
  try {
    web = m.hasVehicleWebPush(d);
    push = m.hasVehiclePushChannel(d);
    gps = m.hasGpsNoticeChannel(d);
    gpsRdy = m.gpsFcmReady(d);
    patch = m.reloginNoticePatch("manual", d);
  } catch (e) { err = e; }
  const hasTok = typeof tok === "string" && tok.trim().length > 0;
  t(`fcmToken ${label}: 크래시 없음`, err === null, err ? `${err.name}: ${err.message}` : "");
  if (err) continue;
  // 토큰 없음 + granted → 레거시 웹 푸시로 간주 · 토큰 있음 + granted → FCM 채널 (둘 다 push/gps 채널 있음)
  t(`fcmToken ${label}: hasVehicleWebPush=${!hasTok}`, web === !hasTok);
  t(`fcmToken ${label}: hasVehiclePushChannel=true (토큰 또는 웹 푸시)`, push === true);
  t(`fcmToken ${label}: hasGpsNoticeChannel=true`, gps === true);
  t(`fcmToken ${label}: requestGpsNotice fcmReady=${hasTok}`, gpsRdy === hasTok);
  t(`fcmToken ${label}: reloginNoticePatch 생성=true`, patch.reloginNoticePending === true);
}

// 2) fcmToken 키가 아예 없는 문서 (실제 운영 웹앱 차량 형태)
const missing = { webPushActive: true, notificationPermission: "granted", locationPermission: "prompt" };
let merr = null, mpush, mgps;
try {
  mpush = m.hasVehiclePushChannel(missing);
  mgps = m.hasGpsNoticeChannel(missing);
} catch (e) { merr = e; }
t("fcmToken 키 누락 + webPushActive: 크래시 없음·push/gps true", merr === null && mpush === true && mgps === true, merr ? String(merr) : "");

// 3) fcmToken null + 알림 권한 denied/default(채널 없음) — false 이되 크래시 없음
for (const np of ["denied", "default", null, undefined, "granted"]) {
  let err = null, p, g;
  try {
    const d = { fcmToken: null, notificationPermission: np };
    p = m.hasVehiclePushChannel(d);
    g = m.hasGpsNoticeChannel(d);
  } catch (e) { err = e; }
  const expect = np === "granted";
  t(`fcmToken null + notificationPermission=${String(np)}: 크래시 없음 · push=${expect}·gps=${expect}`,
    err === null && p === expect && g === expect, err ? `${err.name}: ${err.message}` : "");
}

// 4) 빈 차량 문서 {} · null/undefined 인자 자체 — 크래시 0건
for (const [label, arg] of [["{}", {}], ["null", null], ["undefined", undefined]]) {
  let err = null;
  try { m.hasVehicleWebPush(arg); m.hasVehiclePushChannel(arg); m.hasGpsNoticeChannel(arg); m.reloginNoticePatch("logout", arg); } catch (e) { err = e; }
  t(`인자 ${label}: 크래시 없음`, err === null, err ? String(err) : "");
}

// 5) 토큰 'abc' + denied → push 채널 true(FCM 재로그인용) · gps false · web false
const tokDenied = { fcmToken: "abc", notificationPermission: "denied" };
t("fcmToken 'abc' + denied → web false · push true · gps false",
  m.hasVehicleWebPush(tokDenied) === false && m.hasVehiclePushChannel(tokDenied) === true && m.hasGpsNoticeChannel(tokDenied) === false);
t("fcmToken 'abc' + granted → web false · push true · gps true",
  m.hasVehicleWebPush({ fcmToken: "abc", notificationPermission: "granted" }) === false
  && m.hasVehiclePushChannel({ fcmToken: "abc", notificationPermission: "granted" }) === true
  && m.hasGpsNoticeChannel({ fcmToken: "abc", notificationPermission: "granted" }) === true);

// 6) 소스 불변식 — docs/app/js 전체에 safeStr(...).trim() 직접 호출이 남아 있지 않을 것
const jsDir = path.join(root, "docs/app/js");
let unsafe = [];
for (const f of fs.readdirSync(jsDir)) {
  if (!f.endsWith(".js")) continue;
  const lines = fs.readFileSync(path.join(jsDir, f), "utf8").split("\n");
  lines.forEach((ln, i) => {
    if (/safeStr\([^)]*\)\.trim\(/.test(ln)) unsafe.push(`${f}:${i + 1}`);
  });
}
t("docs/app/js 전체에 safeStr(...).trim() 직접 호출 0건", unsafe.length === 0, unsafe.join(", "));

console.log(`\nRESULT ${pass}/${total} PASS`);
process.exit(pass === total ? 0 : 1);
