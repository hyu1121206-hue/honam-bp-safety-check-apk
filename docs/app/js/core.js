// 호남안전ON 데이터 계층 — Firebase Web SDK(익명 인증 + Firestore) · Android 앱과 100% 같은 컬렉션·해시 규칙
import { initializeApp } from "https://www.gstatic.com/firebasejs/11.0.2/firebase-app.js";
import {
  getAuth, signInAnonymously, signOut, onAuthStateChanged, setPersistence, browserLocalPersistence,
} from "https://www.gstatic.com/firebasejs/11.0.2/firebase-auth.js";
import {
  getFirestore, collection, doc, getDoc, getDocs, setDoc, updateDoc, deleteDoc, addDoc,
  query, where, orderBy, limit as qLimit, onSnapshot, serverTimestamp, Timestamp, writeBatch, getCountFromServer,
} from "https://www.gstatic.com/firebasejs/11.0.2/firebase-firestore.js";
import {
  firebaseConfig, DEFAULT_SAFETY_MESSAGES, MAX_SAFETY_MESSAGES, CONFIRM_TEXT,
  PHOTO_REQUIRED_WEATHERS, MAX_PHOTO_BASE64_CHARS, DEFAULT_APK_DOWNLOAD_URL,
  BUILT_IN_SAFETY_TEMPLATES, DEFAULT_CHECKLIST,
  INSPECTION_TYPES, INSPECTION_BAD_VALUES, MAX_INSPECTION_PHOTOS, MAX_INSPECTION_PHOTO_BASE64_CHARS,
  APP_VERSION, URGENT_ACK_TEXT, URGENT_ACK_BUTTON_TEXT, DEFAULT_URGENT_TITLE, URGENT_MAX_SENDS, URGENT_INTERVAL_MS,
} from "./config.js";
// v1.2.32: 오늘안전다짐 — 결정적 문서 ID · 파싱 · 입력 검증(순수 함수) 공용
import {
  PLEDGE_COLLECTION, pledgeDocId, parsePledge, validatePledgeName, validatePledgeText,
} from "./pledge.js";
// v1.2.36: 메모리 조회 캐시(3분) — 날짜·탭 왕복 시 동일 조회 재사용(추가 Firestore 읽기 0)
import { cachedQuery, cacheClear, cacheInvalidate } from "./cache.js";
/** v1.2.36: 명시적 [↻ 새로고침]·쓰기 시 조회 캐시 즉시 무효화 */
export function clearQueryCache() { return cacheClear(); }
export function invalidateQueryCache(prefix = "") { return cacheInvalidate(prefix); }
import {
  safeLong, safeStr, safeBool, safeStrList, safeIntList, toTeamName, callSignsMatch,
  formatCallSign, normalizeSafetyMessages, normalizePhone, isValidPhone, isValidContactPhone, isValidDate,
  isValidTime, parseMinutes, formatMinutes, nowMinutes, today, plusDays, minusDay, monthKey,
  plusMonths, daysOfMonth, pinHash, phoneHash, passwordHash, routeError, monthDateFilter,
  VEHICLE_DEVICE_LOCKED_MESSAGE, isVehicleDeviceLocked, needsVehicleDeviceBind, kstDateStr,
} from "./util.js";
// v1.2.20: 다른 기기 잠금 안내 문구는 화면(vehicle.js 등)에서도 그대로 씁니다.
export { VEHICLE_DEVICE_LOCKED_MESSAGE };

const app = initializeApp(firebaseConfig);
export const auth = getAuth(app);
export const db = getFirestore(app);

/* ---------------- 로컬 저장소 키 ---------------- */
const SECURITY_PREFS = "honam_security_prefs";
const LOGIN_PREFS = "honam_login_prefs";
const AUTO_LOGIN_KEY = "honam_auto_login";
// v1.2.0: 이 탭(브라우저 탭) 세션 유지 플래그 — 자동 로그인 OFF 여도 새로고침·업데이트 적용 리로드에서는 로그아웃되지 않음
//   · [로그아웃] 버튼을 눌렀을 때만 삭제합니다. (평문 비밀번호·PIN은 저장하지 않음)
const TAB_SESSION_KEY = "honam_tab_session_active";
// v1.2.0 최종 정책: 한 번 로그인하면 자동 로그인 체크 여부와 무관하게 localStorage 에 세션 유지 —
//   [로그아웃] 버튼을 눌렀을 때만 지웁니다. (평문 비밀번호·PIN 은 저장하지 않음 — bindings/{uid} 로만 복원 확인)
const LOCAL_SESSION_KEY = "honam_session_active";
// v1.2.20: 1차량 = 1기기 잠금 — 이 기기/브라우저에 지속 저장되는 고유 deviceId 와 다른 기기 차단 안내 키
const DEVICE_ID_KEY = "honam_device_id";
const DEVICE_LOCKED_NOTICE_KEY = "honam_device_locked_notice";
let memoryDeviceId = "";
const MAX_FAILS = 5;
const AUTO_LOCK_MINUTES = 15;

function readJson(key) { try { return JSON.parse(localStorage.getItem(key) || "{}") || {}; } catch { return {}; } }
function writeJson(key, obj) { try { localStorage.setItem(key, JSON.stringify(obj)); } catch {} }
const secPrefs = () => readJson(SECURITY_PREFS);
const saveSecPrefs = (o) => writeJson(SECURITY_PREFS, o);
const loginPrefs = () => readJson(LOGIN_PREFS);
const saveLoginPrefs = (o) => writeJson(LOGIN_PREFS, o);

export function isAutoLoginEnabled() {
  try { const v = localStorage.getItem(AUTO_LOGIN_KEY); return v == null ? true : v === "true"; } catch { return true; }
}
export function setAutoLoginEnabled(enabled) { try { localStorage.setItem(AUTO_LOGIN_KEY, enabled ? "true" : "false"); } catch {} }
/** v1.2.0: 현재 탭 세션 활성 플래그 (sessionStorage — 탭을 닫으면 자동 삭제) */
export function markTabSessionActive() { try { sessionStorage.setItem(TAB_SESSION_KEY, "1"); } catch {} }
export function clearTabSession() { try { sessionStorage.removeItem(TAB_SESSION_KEY); } catch {} }
export function isTabSessionActive() { try { return sessionStorage.getItem(TAB_SESSION_KEY) === "1"; } catch { return false; } }
export function markLocalSessionActive() { try { localStorage.setItem(LOCAL_SESSION_KEY, "1"); localStorage.setItem(TAB_SESSION_KEY, "1"); } catch {} }
export function clearLocalSession() { try { localStorage.removeItem(LOCAL_SESSION_KEY); } catch {} }
export function isLocalSessionActive() { try { return localStorage.getItem(LOCAL_SESSION_KEY) === "1"; } catch { return false; } }

/* ---------------- v1.2.20: 1차량 = 1기기 잠금 ---------------- */
/** 이 기기(브라우저) 고유 deviceId — localStorage 에 UUID 로 지속 저장(처음 한 번만 생성) */
export function getDeviceId() {
  try {
    const saved = localStorage.getItem(DEVICE_ID_KEY);
    if (saved && /^[A-Za-z0-9._-]{8,64}$/.test(saved)) return saved;
    let id;
    try { id = (typeof crypto !== "undefined" && typeof crypto.randomUUID === "function") ? crypto.randomUUID() : ""; } catch { id = ""; }
    if (!id) id = "dev-" + Date.now().toString(36) + "-" + Math.random().toString(36).slice(2, 12) + Math.random().toString(36).slice(2, 12);
    localStorage.setItem(DEVICE_ID_KEY, id);
    return id;
  } catch {
    if (!memoryDeviceId) memoryDeviceId = "dev-" + Date.now().toString(36) + "-" + Math.random().toString(36).slice(2, 12) + Math.random().toString(36).slice(2, 12);
    return memoryDeviceId;
  }
}
/** 세션 복원 중 다른 기기 잠금으로 로그아웃한 경우 로그인 화면에 보여 줄 안내 보관 */
export function setDeviceLockedNotice(msg) { try { sessionStorage.setItem(DEVICE_LOCKED_NOTICE_KEY, String(msg || "")); } catch {} }
export function takeDeviceLockedNotice() {
  try {
    const v = sessionStorage.getItem(DEVICE_LOCKED_NOTICE_KEY);
    if (v) sessionStorage.removeItem(DEVICE_LOCKED_NOTICE_KEY);
    return v || null;
  } catch { return null; }
}

export function loadRememberedLogin() {
  const p = loginPrefs();
  return {
    lastTab: p.remember_last_tab || "admin",
    adminTeam: p.remember_admin_team || "", adminName: p.remember_admin_name || "", adminPhone: p.remember_admin_phone || "",
    vehicleTeam: p.remember_vehicle_team || "", vehicleCallSign: p.remember_vehicle_callsign || "", vehiclePhone: p.remember_vehicle_phone || "",
    masterName: p.remember_master_name || "", masterPhone: p.remember_master_phone || "",
  };
}
/** 비민감 식별 정보만 기억 (PIN·비밀번호 키 자체가 없음) */
export function rememberLogin(patch) {
  const map = {
    lastTab: "remember_last_tab", adminTeam: "remember_admin_team", adminName: "remember_admin_name",
    adminPhone: "remember_admin_phone", vehicleTeam: "remember_vehicle_team", vehicleCallSign: "remember_vehicle_callsign",
    vehiclePhone: "remember_vehicle_phone", masterName: "remember_master_name", masterPhone: "remember_master_phone",
  };
  const p = loginPrefs();
  for (const [k, v] of Object.entries(patch || {})) if (map[k] && v != null) p[map[k]] = String(v);
  saveLoginPrefs(p);
}

/* ---------------- 문서 파싱 (Android Models.kt 와 동일) ---------------- */
export function parseBranch(id, d) {
  if (!d || safeStr(d.name) == null) return null;
  const name = safeStr(d.name);
  const title = safeStr(d.managerTitle) || safeStr(d.managerName) || "";
  const managerPhone = safeStr(d.managerPhone);
  const approval = safeStr(d.approvalStatus) || (managerPhone ? "APPROVED" : "NONE");
  const managerActive = safeBool(d.managerActive) || false;
  const b = {
    id, name, managerTitle: title, managerName: safeStr(d.managerName) || title,
    managerPhone, managerActive, managerPinHash: safeStr(d.managerPinHash),
    active: safeBool(d.active) == null ? true : safeBool(d.active),
    approvalStatus: approval, requestedAt: safeLong(d.requestedAt), requestedPhone: safeStr(d.requestedPhone),
    phoneMatched: safeBool(d.phoneMatched) || false, approvedAt: safeLong(d.approvedAt),
  };
  b.managerDisplayTitle = b.managerTitle || b.managerName || "";
  b.displayTeamName = toTeamName((b.name || "").trim() || b.managerDisplayTitle);
  b.hasManager = b.managerActive && !!b.managerDisplayTitle && !!b.managerPhone;
  b.isApproved = b.approvalStatus === "APPROVED";
  b.isRejected = b.approvalStatus === "REJECTED";
  b.isApprovalWaiting = b.approvalStatus === "PENDING" && b.requestedAt != null;
  b.requestPhoneMatches = !!b.requestedPhone && b.requestedPhone === b.managerPhone;
  return b;
}

export function parseVehicle(id, d) {
  if (!d) return null;
  const callsign = safeStr(d.callsign), branchId = safeStr(d.branchId), phone = safeStr(d.phone);
  if (!callsign || !branchId || phone == null) return null;
  const v = {
    id, branchId, callsign, area: safeStr(d.area) || "", driverName: safeStr(d.driverName), phone,
    // v1.2.18: 통화 가능 번호(선택 · 📞 전화 연결 전용 · 로그인 인증과 무관)
    contactPhone: safeStr(d.contactPhone) || "",
    pinHash: safeStr(d.pinHash), active: safeBool(d.active) == null ? true : safeBool(d.active),
    registered: safeBool(d.registered) || false, registeredAt: safeLong(d.registeredAt),
    fcmToken: safeStr(d.fcmToken), workerName: safeStr(d.workerName) || "",
    // v1.2.2: 가입·로그인 상태 — 웹앱 로그인도 가입으로 인정 + 실시간 로그인 배지
    joinedAtMs: safeLong(d.joinedAtMs), linkedUid: safeStr(d.linkedUid),
    isLoggedIn: safeBool(d.isLoggedIn) === true,
    lastLoginAtMs: safeLong(d.lastLoginAtMs), lastLogoutAtMs: safeLong(d.lastLogoutAtMs),
    webPush: safeBool(d.webPush) === true,
    // v1.2.20: 1차량 = 1기기 잠금 — 최초 로그인한 기기의 deviceId (비어 있으면 아직 미연결)
    boundDeviceId: safeStr(d.boundDeviceId) || "",
    boundAt: safeLong(d.boundAt),
    // v1.2.21: 차량 권한 상태(알림·위치) — 차량 앱이 기록, 관리자 현황 카드에 경고 칩/권한 상태로 표시. 없으면 ""(미기록)
    notificationPermission: safeStr(d.notificationPermission) || "",
    locationPermission: safeStr(d.locationPermission) || "",
    permissionsUpdatedAt: safeLong(d.permissionsUpdatedAt),
    // v1.2.21: 재로그인 안내 푸시 요청 큐 — 로그아웃/[기기 초기화]/관리자 [재로그인 알림] 시 기록, 푸시 워커가 1회 발송 후 해제
    reloginNoticePending: safeBool(d.reloginNoticePending) === true,
    reloginNoticeReason: safeStr(d.reloginNoticeReason) || "",
    reloginNoticeAt: safeLong(d.reloginNoticeAt),
    reloginNoticeDeviceId: safeStr(d.reloginNoticeDeviceId) || "",
    // v1.2.22: 위치(GPS) 켜기 알림 요청 큐 — 소팀장 [📍 GPS 켜기 알림] 시 기록, 푸시 워커가 1회 발송 후 해제 · GPS 허용되면 자동 해제
    gpsNoticePending: safeBool(d.gpsNoticePending) === true,
    gpsNoticeAt: safeLong(d.gpsNoticeAt),
    // v1.2.23: 차량 웹앱·앱 버전(로그인/홈 진입 시 기록) · 업데이트 안내 발송 상태(워커가 기록)
    appVersion: safeStr(d.appVersion) || "",
    appVersionUpdatedAt: safeLong(d.appVersionUpdatedAt),
    updateNoticeVersion: safeStr(d.updateNoticeVersion) || "",
    updateNoticeCount: Math.max(0, safeLong(d.updateNoticeCount) ?? 0),
    updateNoticeLastSentAt: safeLong(d.updateNoticeLastSentAt),
    // v1.2.31: 웹 푸시 구독 활성 요약 플래그(웹앱 차량이 구독 성공/해제 시 기록 — 버튼·대기열 판단용, 추가 읽기 0)
    webPushActive: safeBool(d.webPushActive) === true,
    // v1.2.31: 관리자 수동 [🔄 업데이트 알림 보내기] 요청 큐 — 스케줄러가 다음 실행에서 1회 즉시 발송 후 해제
    manualUpdateNoticePending: safeBool(d.manualUpdateNoticePending) === true,
    manualUpdateNoticeRequestedAtMs: safeLong(d.manualUpdateNoticeRequestedAtMs),
    manualUpdateNoticeRequestedBy: safeStr(d.manualUpdateNoticeRequestedBy) || "",
    manualUpdateNoticeSentAtMs: safeLong(d.manualUpdateNoticeSentAtMs),
    manualUpdateNoticeTargetVersion: safeStr(d.manualUpdateNoticeTargetVersion) || "",
  };
  v.displayCallSign = v.area ? `${formatCallSign(v.callsign)} [${v.area}]` : formatCallSign(v.callsign);
  // v1.2.2: 호출부호와 대상자 이름이 같은 경우(예: 590호 [남원] · 590호) 중복 표기 제거 → 한 번만 표시
  const dn = String(v.driverName || "").trim();
  const dupName = dn && (dn === v.callsign || dn === formatCallSign(v.callsign) || dn === v.displayCallSign);
  v.displayTitle = dn && !dupName ? `${v.displayCallSign} · ${dn}` : v.displayCallSign;
  // v1.2.2: 가입 완료 판정 — registered / joinedAtMs / linkedUid / lastLoginAtMs / fcmToken / webPush 중 하나라도 있으면 가입 완료
  v.joinCompleted = v.registered || (v.joinedAtMs || 0) > 0 || !!v.linkedUid || (v.lastLoginAtMs || 0) > 0 || !!v.fcmToken || v.webPush;
  v.lastActiveAtMs = Math.max(v.lastLoginAtMs || 0, v.joinedAtMs || 0, v.registeredAt || 0);
  return v;
}

export function parseHqAdmin(id, d) {
  if (!d) return null;
  const name = safeStr(d.name); if (!name) return null;
  const a = {
    phone: id, name, pinHash: safeStr(d.pinHash), fcmToken: safeStr(d.fcmToken),
    approvalStatus: safeStr(d.approvalStatus) || "APPROVED",
    requestedAt: safeLong(d.requestedAt), requestedPhone: safeStr(d.requestedPhone),
    phoneMatched: safeBool(d.phoneMatched) || false, approvedAt: safeLong(d.approvedAt),
  };
  a.isApproved = a.approvalStatus === "APPROVED";
  a.isRejected = a.approvalStatus === "REJECTED";
  a.isApprovalWaiting = a.approvalStatus === "PENDING" && a.requestedAt != null;
  a.requestPhoneMatches = a.requestedPhone === a.phone;
  return a;
}

export function parseSchedule(id, d) {
  if (!d) return null;
  const branchId = safeStr(d.branchId), date = safeStr(d.date), time = safeStr(d.time);
  if (!branchId || !date || !time) return null;
  const rawList = Array.isArray(d.safetyMessages) ? d.safetyMessages.filter((x) => typeof x === "string").map((s) => s.trim()).filter(Boolean) : [];
  const legacy = safeStr(d.safetyMessage);
  const messages = rawList.length ? rawList.slice(0, MAX_SAFETY_MESSAGES) : (legacy ? [legacy] : [...DEFAULT_SAFETY_MESSAGES]);
  const s = {
    id, branchId, date, time, mode: safeStr(d.mode) || "manual", safetyMessages: messages,
    status: safeStr(d.status) || "scheduled", sentAt: safeLong(d.sentAt),
    // v1.2.18: 스케줄 문서 생성 시각(ms) — 삭제 후 같은 ID 로 다시 만든 회차에 예전 제출이 붙지 않도록 비교
    createdAt: safeLong(d.createdAt),
    repeatIntervalMinutes: Math.max(1, (safeLong(d.repeatIntervalMinutes) ?? 5)),
    maxRepeatCount: Math.max(0, (safeLong(d.maxRepeatCount) ?? 6)),
    repeatCount: Math.max(0, (safeLong(d.repeatCount) ?? 0)),
    // v1.2.7: 발송 대상 차량 ID 목록 — 비어 있으면 기존 스케줄 호환(전체 차량 대상)
    targetVehicleIds: safeStrList(d.targetVehicleIds).map((x) => x.trim()).filter(Boolean),
  };
  s.isSent = s.status === "sent"; s.isMissed = s.status === "missed";
  s.primarySafetyMessage = s.safetyMessages[0] || DEFAULT_SAFETY_MESSAGES[0];
  s.messageSummary = s.safetyMessages.length > 1 ? `${s.primarySafetyMessage} 외 ${s.safetyMessages.length - 1}건` : s.primarySafetyMessage;
  return s;
}

/* ---------------- v1.2.7: 스케줄 발송 대상 차량(targetVehicleIds) ---------------- */
/** targetVehicleIds 가 없거나 비어 있으면 기존 스케줄처럼 전체 차량 대상 */
export function scheduleTargetsAll(schedule) {
  return !schedule || !Array.isArray(schedule.targetVehicleIds) || schedule.targetVehicleIds.length === 0;
}
/** 이 스케줄이 해당 차량을 발송 대상으로 하는지 (대상 미지정 = 전체) */
export function scheduleTargetsVehicle(schedule, vehicleId) {
  return scheduleTargetsAll(schedule) || schedule.targetVehicleIds.includes(vehicleId);
}
/** 요청 리스트 표시용 대상 문구 — "전체" 또는 "선택 N대 (999호, 998호)" */
export function scheduleTargetLabel(schedule, vehicles) {
  if (scheduleTargetsAll(schedule)) return "전체";
  const ids = schedule.targetVehicleIds;
  const names = ids.map((id) => {
    const v = (vehicles || []).find((x) => x && x.id === id);
    return String((v && (v.callsign || v.displayCallSign)) || id).trim();
  });
  const shown = names.slice(0, 5).join(", ");
  const more = names.length > 5 ? ` 외 ${names.length - 5}대` : "";
  return `선택 ${ids.length}대 (${shown}${more})`;
}
/** 체크된 차량 ID 배열 정규화 — 중복·공백 제거. null(미지정)이면 null 그대로(전체 호환) */
function normalizeTargetVehicleIds(targetVehicleIds) {
  if (targetVehicleIds == null) return null;
  const ids = [...new Set((Array.isArray(targetVehicleIds) ? targetVehicleIds : []).map((x) => String(x).trim()).filter(Boolean))];
  if (!ids.length) throw new Error("발송할 차량을 1대 이상 선택하세요.");
  return ids;
}

export function parseChecklistItem(id, d) {
  if (!d) return null;
  const text = safeStr(d.text); if (!text) return null;
  return { id, text, order: safeLong(d.order) ?? 0, active: safeBool(d.active) == null ? true : safeBool(d.active) };
}

export function parseSubmission(id, d) {
  if (!d) return null;
  const branchId = safeStr(d.branchId), vehicleId = safeStr(d.vehicleId), date = safeStr(d.date);
  if (!branchId || !vehicleId || !date) return null;
  const rawMsgs = Array.isArray(d.safetyMessages) ? d.safetyMessages.filter((x) => typeof x === "string" && x.trim()) : [];
  const legacy = safeStr(d.safetyMessage);
  const safetyMessages = rawMsgs.length ? rawMsgs : (legacy && legacy.trim() ? [legacy] : []);
  const s = {
    id, branchId, vehicleId, callsign: safeStr(d.callsign) || "", driverName: safeStr(d.driverName), date,
    checkedItemIds: safeStrList(d.checkedItemIds), checkedItems: safeStrList(d.checkedItems),
    memo: safeStr(d.memo) || "", safetyMessages,
    checkedMessageIndices: safeIntList(d.checkedMessageIndices),
    safetyMessageChecked: safeBool(d.safetyMessageChecked) || false,
    confirmText: safeStr(d.confirmText) || "", scheduledTime: safeStr(d.scheduledTime),
    scheduleId: safeStr(d.scheduleId),
    submittedAt: safeLong(d.submittedAt) ?? 0, weather: safeStr(d.weather) || "",
    photoBase64: safeStr(d.photoBase64), workerName: safeStr(d.workerName) || "",
  };
  s.hasPhoto = !!(s.photoBase64 && s.photoBase64.trim());
  return s;
}

export function parsePushLog(id, d) {
  if (!d) return null;
  const cnt = Array.isArray(d.safetyMessages) ? d.safetyMessages.filter((x) => typeof x === "string" && x.trim()).length : 1;
  return {
    id, date: safeStr(d.date) || "", time: safeStr(d.time) || "", branchId: safeStr(d.branchId) || "",
    safetyMessage: safeStr(d.safetyMessage) || "", messageCount: Math.max(cnt, 1),
    sentAtMs: safeLong(d.sentAtMs) ?? 0, sentCount: safeLong(d.sentCount) ?? 0,
    failedCount: safeLong(d.failedCount) ?? 0, targetCount: safeLong(d.targetCount) ?? 0,
    webSentCount: safeLong(d.webSentCount) ?? 0, webFailedCount: safeLong(d.webFailedCount) ?? 0,
    webTargetCount: safeLong(d.webTargetCount) ?? 0,
    status: safeStr(d.status) || "", note: safeStr(d.note) || "",
  };
}

export function parseSafetyTemplate(id, d) {
  if (!d) return null;
  const title = safeStr(d.title); if (!title) return null;
  const raw = Array.isArray(d.messages) ? d.messages.filter((x) => typeof x === "string").map((s) => s.trim()).filter(Boolean) : [];
  if (!raw.length) return null;
  return { id, title, messages: raw.slice(0, MAX_SAFETY_MESSAGES), builtIn: false, order: safeLong(d.order) ?? 0 };
}

export function parsePushReceipt(id, d) {
  if (!d) return null;
  const date = safeStr(d.date), branchId = safeStr(d.branchId), vehicleId = safeStr(d.vehicleId);
  if (!date || !branchId || !vehicleId) return null;
  const r = {
    id, date, branchId, vehicleId, callsign: safeStr(d.callsign) || "", scheduledTime: safeStr(d.scheduledTime) || "",
    receivedAtMs: safeLong(d.receivedAtMs) ?? 0, openedAtMs: safeLong(d.openedAtMs), source: safeStr(d.source) || "",
  };
  const labels = { fcm: "푸시 수신", notification_tap: "알림 열람", app_open: "앱 열기(확인)", local_alarm: "예약 알림" };
  r.sourceLabel = labels[r.source] || r.source;
  return r;
}

export function parseSecurityBlock(id, d) {
  if (!d) return null;
  const b = {
    uid: id, blockedAt: safeLong(d.blockedAt) ?? 0, reason: safeStr(d.reason) || "",
    lockedUntil: safeLong(d.lockedUntil), permanent: safeBool(d.permanent) || false,
    active: safeBool(d.active) || false, targetRole: safeStr(d.targetRole) || "unknown",
    branchId: safeStr(d.branchId) || "", unlockedAt: safeLong(d.unlockedAt), unlockedByRole: safeStr(d.unlockedByRole),
    // v1.2.27: 로그인 실패·자동 잠금 시 입력/매칭된 호출부호 — 어느 차량인지 한눈에 표시
    callsign: safeStr(d.callsign) || "",
  };
  const now = Date.now();
  b.isCurrentlyBlocking = b.active && (b.permanent || (b.lockedUntil != null && b.lockedUntil > now));
  b.isExpired = b.active && !b.permanent && b.lockedUntil != null && b.lockedUntil <= now;
  const roleLabels = { master: "마스터", hq: "본부 관리자", branch_manager: "지사팀장", vehicle: "차량" };
  b.roleLabel = roleLabels[b.targetRole] || "미상(무단 의심)";
  return b;
}

export function parseAuditLog(id, d) {
  if (!d) return null;
  const labels = {
    login_failed: "로그인 실패", auto_lock: "자동 잠금", blocked_attempt: "차단 상태 접근 시도",
    unauthorized_access: "비인가 접근 의심", maintenance_blocked: "점검 모드 차단", unlocked_by_admin: "관리자 잠금 해제",
    maintenance_mode: "점검 모드 변경", economy_mode: "절약 모드 변경", db_cleanup: "DB 최적화·정리",
  };
  const eventType = safeStr(d.eventType) || "";
  const targetRole = safeStr(d.targetRole) || "";
  const roleLabels = { master: "마스터", hq: "본부 관리자", branch_manager: "지사팀장", vehicle: "차량" };
  return {
    id, createdAt: safeLong(d.createdAt) ?? 0, uid: safeStr(d.uid) || "", eventType,
    targetRole, detail: safeStr(d.detail) || "", masterRead: safeBool(d.masterRead) || false,
    eventLabel: labels[eventType] || eventType,
    roleLabel: roleLabels[targetRole] || "미상(무단 의심)",
    // v1.2.27: 로그인 시도 호출부호·지사(소팀) ID — 누구인지 한눈에 표시
    callsign: safeStr(d.callsign) || "", branchId: safeStr(d.branchId) || "",
  };
}

export function parseSecurityPolicy(d) {
  if (!d) return null;
  return {
    maintenanceMode: safeBool(d.maintenanceMode) || false,
    // v1.2.9: 실시간 조회 절약 모드 — 필드가 없으면 기본 ON(접힌 소팀 실시간 구독 안 함)
    economyMode: (d.economyMode === undefined || d.economyMode === null) ? true : (safeBool(d.economyMode) === true),
    lastReadAt: safeLong(d.lastReadAt) ?? 0, updatedAt: safeLong(d.updatedAt),
  };
}

export function parseAppRelease(d) {
  if (!d) return null;
  const code = safeLong(d.latestVersionCode) ?? 0;
  if (code <= 0) return null;
  return {
    latestVersionCode: code, latestVersionName: safeStr(d.latestVersionName) || "",
    minRequiredVersionCode: safeLong(d.minRequiredVersionCode) ?? 1,
    apkDownloadUrl: safeStr(d.apkDownloadUrl) || "", sha256: safeStr(d.sha256) || "",
    forceUpdate: safeBool(d.forceUpdate) || false, releaseNotes: safeStr(d.releaseNotes) || "",
    updatedAt: safeLong(d.updatedAt),
  };
}

/* ---------------- 오늘의 안전 뉴스 (system_config/safety_news) ---------------- */
export function parseSafetyNews(d) {
  if (!d) return null;
  const raw = Array.isArray(d.items) ? d.items : [];
  const items = raw.map((m) => {
    if (!m || typeof m !== "object") return null;
    const videoId = safeStr(m.videoId) || "";
    const youtubeUrl = safeStr(m.youtubeUrl) || (videoId ? `https://www.youtube.com/watch?v=${videoId}` : "");
    if (!videoId && !youtubeUrl) return null;
    return {
      title: safeStr(m.title) || "", source: safeStr(m.source) || "", youtubeUrl, videoId,
      summary: safeStr(m.summary) || "", region: safeStr(m.region) || "",
    };
  }).filter(Boolean).slice(0, 4); // v1.2.16: 공식 방송사 뉴스 영상 최대 4건
  return { date: safeStr(d.date) || "", updatedAt: safeLong(d.updatedAt), items };
}

/* ---------------- v1.1.1: 안전 뉴스 시청 횟수 (news_views/{date}_{branchId}_{vehicleId}) ---------------- */
export function parseNewsView(id, d) {
  if (!d) return null;
  const date = safeStr(d.date), branchId = safeStr(d.branchId), vehicleId = safeStr(d.vehicleId);
  if (!date || !branchId || !vehicleId) return null;
  return {
    id, date, branchId, vehicleId, callsign: safeStr(d.callsign) || "",
    viewCount: Math.max(0, safeLong(d.viewCount) ?? 0),
    videoIds: safeStrList(d.videoIds),
    lastViewedAtMs: safeLong(d.lastViewedAtMs) ?? 0,
    lastVideoTitle: safeStr(d.lastVideoTitle) || "",
  };
}

/* ---------------- v1.2.0: 정기점검 (monthly_inspections/{branchId}_{type}_{YYYY-MM}_{vehicleId}_{createdAtMs}) ---------------- */
export function parseInspection(id, d) {
  if (!d) return null;
  const type = safeStr(d.type), branchId = safeStr(d.branchId), vehicleId = safeStr(d.vehicleId);
  if (!type || !branchId || !vehicleId) return null;
  const items = {};
  const rawItems = d.items;
  if (rawItems && typeof rawItems === "object" && !Array.isArray(rawItems)) {
    for (const [k, v] of Object.entries(rawItems)) if (typeof v === "string") items[k] = v;
  }
  return {
    id, type, branchId, branchName: safeStr(d.branchName) || "", vehicleId,
    callsign: safeStr(d.callsign) || "", area: safeStr(d.area) || "",
    month: safeStr(d.month) || "", date: safeStr(d.date) || "",
    createdAtMs: safeLong(d.createdAtMs) ?? 0,
    blackboxType: safeStr(d.blackboxType) || "", items,
    versionDate: safeStr(d.versionDate) || "", notes: safeStr(d.notes) || "",
    hasIssue: safeBool(d.hasIssue) || false,
    quarter: safeStr(d.quarter) || "",
    photos: safeStrList(d.photos).slice(0, MAX_INSPECTION_PHOTOS),
    inspectorName: safeStr(d.inspectorName) || "",
    // v1.2.36: 관리자 답변(피드백) — 소팀장·본부·마스터만 수정 가능(차량은 규칙으로 차단)
    adminReply: safeStr(d.adminReply) || "",
    adminReplyBy: safeStr(d.adminReplyBy) || "",
    adminReplyAtMs: safeLong(d.adminReplyAtMs) ?? 0,
  };
}

export const inspectionDocId = (branchId, type, month, vehicleId, ts) => `${branchId}_${type}_${month}_${vehicleId}_${ts}`;

/** 내 차량의 정기점검 기록 (최신순) */
export async function listVehicleInspections(branchId, vehicleId, type = null) {
  return cachedQuery(`insp:vehicle:${branchId}:${vehicleId}:${type || "all"}`, async () => {
    try {
      const base = collection(db, "monthly_inspections");
      const qy = type
        ? query(base, where("branchId", "==", branchId), where("vehicleId", "==", vehicleId), where("type", "==", type))
        : query(base, where("branchId", "==", branchId), where("vehicleId", "==", vehicleId));
      const snap = await getDocs(qy);
      return snap.docs.map((d) => parseInspection(d.id, d.data())).filter(Boolean)
        .sort((a, b) => (b.createdAtMs || 0) - (a.createdAtMs || 0));
    } catch { return []; }
  });
}

/** v1.2.26: 내 차량의 정기점검 기록 실시간 구독 — 관리자 [삭제]·차량 제출/수정/삭제가 새로고침 없이 즉시 반영 */
export function observeVehicleInspections(branchId, vehicleId, cb, onError) {
  if (!branchId || !vehicleId) return () => {};
  return onSnapshot(
    query(collection(db, "monthly_inspections"), where("branchId", "==", branchId), where("vehicleId", "==", vehicleId)),
    (snap) => {
      const list = snap.docs.map((d) => parseInspection(d.id, d.data())).filter(Boolean)
        .filter((i) => i.type && i.branchId && i.vehicleId)
        .sort((a, b) => (b.createdAtMs || 0) - (a.createdAtMs || 0));
      cb(list);
    },
    (err) => { console.warn("observeVehicleInspections", err && err.code); if (onError) onError(err); }
  );
}

/** 해당 월·종류의 정기점검 기록 (소팀장은 자기 지사만 · 본부/마스터는 전체) */
export async function listInspectionsByMonth(month, type, onlyBranchId = null) {
  return cachedQuery(`insp:month:${month}:${type}:${onlyBranchId || "all"}`, async () => {
    try {
      const base = collection(db, "monthly_inspections");
      const qy = onlyBranchId
        ? query(base, where("month", "==", month), where("type", "==", type), where("branchId", "==", onlyBranchId))
        : query(base, where("month", "==", month), where("type", "==", type));
      const snap = await getDocs(qy);
      return snap.docs.map((d) => parseInspection(d.id, d.data())).filter(Boolean)
        .sort((a, b) => (a.createdAtMs || 0) - (b.createdAtMs || 0));
    } catch { return []; }
  });
}

/** 해당 분기·종류의 정기점검 기록 (소화기: 분기 1회 · 소팀장은 자기 지사만 · 본부/마스터는 전체) */
export async function listInspectionsByQuarter(quarter, type, onlyBranchId = null) {
  return cachedQuery(`insp:quarter:${quarter}:${type}:${onlyBranchId || "all"}`, async () => {
    try {
      const base = collection(db, "monthly_inspections");
      const qy = onlyBranchId
        ? query(base, where("quarter", "==", quarter), where("type", "==", type), where("branchId", "==", onlyBranchId))
        : query(base, where("quarter", "==", quarter), where("type", "==", type));
      const snap = await getDocs(qy);
      return snap.docs.map((d) => parseInspection(d.id, d.data())).filter(Boolean)
        .sort((a, b) => (a.createdAtMs || 0) - (b.createdAtMs || 0));
    } catch { return []; }
  });
}

/** v1.2.26: 해당 월·종류 정기점검 실시간 구독 — 관리자 삭제·차량 제출/삭제 즉시 목록·집계 반영 */
export function observeInspectionsByMonth(month, type, onlyBranchId, cb, onError) {
  if (!month || !type) return () => {};
  const base = collection(db, "monthly_inspections");
  const qy = onlyBranchId
    ? query(base, where("month", "==", month), where("type", "==", type), where("branchId", "==", onlyBranchId))
    : query(base, where("month", "==", month), where("type", "==", type));
  return onSnapshot(
    qy,
    (snap) => {
      const list = snap.docs.map((d) => parseInspection(d.id, d.data())).filter(Boolean)
        .sort((a, b) => (a.createdAtMs || 0) - (b.createdAtMs || 0));
      cb(list);
    },
    (err) => { console.warn("observeInspectionsByMonth", err && err.code); if (onError) onError(err); }
  );
}

/** v1.2.26: 해당 분기·종류 정기점검 실시간 구독 (소화기) */
export function observeInspectionsByQuarter(quarter, type, onlyBranchId, cb, onError) {
  if (!quarter || !type) return () => {};
  const base = collection(db, "monthly_inspections");
  const qy = onlyBranchId
    ? query(base, where("quarter", "==", quarter), where("type", "==", type), where("branchId", "==", onlyBranchId))
    : query(base, where("quarter", "==", quarter), where("type", "==", type));
  return onSnapshot(
    qy,
    (snap) => {
      const list = snap.docs.map((d) => parseInspection(d.id, d.data())).filter(Boolean)
        .sort((a, b) => (a.createdAtMs || 0) - (b.createdAtMs || 0));
      cb(list);
    },
    (err) => { console.warn("observeInspectionsByQuarter", err && err.code); if (onError) onError(err); }
  );
}

/** v1.2.0 현황 탭용: 이번 달(블랙박스·사다리) + 이번 분기(소화기) 정기점검 기록 통합 조회 */
export async function listInspectionsForOverview(onlyBranchId = null) {
  return cachedQuery(`insp:overview:${onlyBranchId || "all"}:${kstDateStr()}`, async () => {
    const now = new Date();
    const t = new Date(now.getTime() + 9 * 3600 * 1000);
    const y = t.getUTCFullYear(), m = t.getUTCMonth() + 1;
    const month = `${y}-${String(m).padStart(2, "0")}`;
    const quarter = `${y}-Q${Math.floor((m - 1) / 3) + 1}`;
    const [bb, ld, ext] = await Promise.all([
      listInspectionsByMonth(month, "blackbox", onlyBranchId),
      listInspectionsByMonth(month, "ladder", onlyBranchId),
      listInspectionsByQuarter(quarter, "extinguisher", onlyBranchId),
    ]);
    return [...ld, ...bb, ...ext];
  });
}

/** v1.2.26: 현황 탭용 정기점검 3종 실시간 구독 — 관리자·차량 삭제 즉시 상태 배지·집계 갱신 */
export function observeInspectionsForOverview(onlyBranchId, cb, onError) {
  const now = new Date();
  const t = new Date(now.getTime() + 9 * 3600 * 1000);
  const y = t.getUTCFullYear(), m = t.getUTCMonth() + 1;
  const month = `${y}-${String(m).padStart(2, "0")}`;
  const quarter = `${y}-Q${Math.floor((m - 1) / 3) + 1}`;
  const parts = { blackbox: [], ladder: [], extinguisher: [] };
  let fired = 0;
  const emit = () => { fired += 1; if (fired >= 1) cb([...parts.blackbox, ...parts.ladder, ...parts.extinguisher]); };
  const u1 = observeInspectionsByMonth(month, "blackbox", onlyBranchId, (l) => { parts.blackbox = l || []; emit(); }, onError);
  const u2 = observeInspectionsByMonth(month, "ladder", onlyBranchId, (l) => { parts.ladder = l || []; emit(); }, onError);
  const u3 = observeInspectionsByQuarter(quarter, "extinguisher", onlyBranchId, (l) => { parts.extinguisher = l || []; emit(); }, onError);
  return () => { try { u1(); } catch {} try { u2(); } catch {} try { u3(); } catch {} };
}

/**
 * 차량이 정기점검을 제출합니다. (블랙박스·사다리 월 1회 · 소화기 분기 1회)
 *  - 사진 필수: 최소 1장 · 최대 2장 · 장당 Base64 300,000자 이하 (Firestore 1MB 문서 한도 안전)
 *  - 항목은 점검표 원문 그대로 모두 응답해야 함 (직접 입력 항목 포함)
 */
export async function submitInspection(session, payload) {
  try {
    if (!session || session.role !== "vehicle" || !session.branchId || !session.vehicleId) {
      throw new Error("차량 계정만 정기점검을 제출할 수 있습니다.");
    }
    const type = String(payload.type || "").trim();
    const schema = INSPECTION_TYPES.find((t) => t.key === type);
    if (!schema) throw new Error("점검 종류가 올바르지 않습니다.");
    if (!isValidDate(payload.date)) throw new Error("날짜 형식이 올바르지 않습니다.");
    const month = String(payload.date).slice(0, 7);
    const itemsIn = payload.items || {};
    const items = {};
    for (const it of schema.items) {
      const v = String(itemsIn[it.key] == null ? "" : itemsIn[it.key]).trim().slice(0, 120);
      if (!v) throw new Error(`'${it.label}' 항목에 답해 주세요.`);
      if (it.kind === "choice" && !it.options.includes(v)) throw new Error(`'${it.label}' 항목 값이 올바르지 않습니다.`);
      items[it.key] = v;
    }
    const photos = (payload.photos || []).filter((p) => typeof p === "string" && p.trim());
    if (photos.length < 1) throw new Error("사진을 최소 1장 이상 첨부해 주세요");
    if (photos.length > MAX_INSPECTION_PHOTOS) throw new Error(`사진은 최대 ${MAX_INSPECTION_PHOTOS}장까지 첨부할 수 있습니다.`);
    for (const p of photos) {
      if (p.length > MAX_INSPECTION_PHOTO_BASE64_CHARS) throw new Error("사진 용량이 너무 큽니다. 다시 촬영하거나 더 작은 사진을 선택하세요.");
    }
    const notes = String(payload.notes || "").trim().slice(0, 1000);
    const now = Date.now();
    const docId = inspectionDocId(session.branchId, type, month, session.vehicleId, now);
    const hasIssue = schema.items.some((it) => INSPECTION_BAD_VALUES.includes(items[it.key]));
    const q = Math.floor((Number(String(payload.date).slice(5, 7)) - 1) / 3) + 1;
    const quarter = `${String(payload.date).slice(0, 4)}-Q${q}`;
    const data = {
      type, branchId: session.branchId, branchName: String(payload.branchName || "").trim().slice(0, 60),
      vehicleId: session.vehicleId, callsign: String(payload.callsign || session.name || "").trim().slice(0, 40),
      area: String(payload.area || "").trim().slice(0, 30),
      month, quarter, date: payload.date, createdAtMs: now, blackboxType: items.type || "",
      items, versionDate: items.version || "", notes, hasIssue, photos,
      inspectorName: String(payload.callsign || session.name || "").trim().slice(0, 40),
    };
    await setDoc(doc(db, "monthly_inspections", docId), data);
    cacheClear();
    return { ok: true, inspection: parseInspection(docId, data) };
  } catch (e) { return { ok: false, message: routeError(e, "정기점검을 제출하지 못했습니다.") }; }
}

/** v1.2.0: 제출기록 상세 → [내용 수정] — 차량 본인 정기점검 문서의 항목·기타·사진만 다시 저장 */
export async function updateInspection(session, existing, payload) {
  try {
    if (!session || session.role !== "vehicle" || !session.branchId || !session.vehicleId) {
      throw new Error("차량 계정만 정기점검을 수정할 수 있습니다.");
    }
    if (!existing || !existing.id) throw new Error("수정할 점검 정보가 없습니다.");
    const type = existing.type;
    const schema = INSPECTION_TYPES.find((t) => t.key === type);
    if (!schema) throw new Error("점검 종류가 올바르지 않습니다.");
    const itemsIn = payload.items || {};
    const items = {};
    for (const it of schema.items) {
      const v = String(itemsIn[it.key] == null ? "" : itemsIn[it.key]).trim().slice(0, 120);
      if (!v) throw new Error(`'${it.label}' 항목에 답해 주세요.`);
      if (it.kind === "choice" && !it.options.includes(v)) throw new Error(`'${it.label}' 항목 값이 올바르지 않습니다.`);
      items[it.key] = v;
    }
    const photos = (payload.photos || []).filter((p) => typeof p === "string" && p.trim());
    if (photos.length < 1) throw new Error("사진을 최소 1장 이상 첨부해 주세요");
    if (photos.length > MAX_INSPECTION_PHOTOS) throw new Error(`사진은 최대 ${MAX_INSPECTION_PHOTOS}장까지 첨부할 수 있습니다.`);
    for (const p of photos) {
      if (p.length > MAX_INSPECTION_PHOTO_BASE64_CHARS) throw new Error("사진 용량이 너무 큽니다. 다시 촬영하거나 더 작은 사진을 선택하세요.");
    }
    const notes = String(payload.notes || "").trim().slice(0, 1000);
    const hasIssue = schema.items.some((it) => INSPECTION_BAD_VALUES.includes(items[it.key]));
    const data = {
      type, branchId: existing.branchId, branchName: existing.branchName || "", vehicleId: existing.vehicleId,
      callsign: existing.callsign || session.name || "", area: existing.area || "",
      month: existing.month, quarter: existing.quarter, date: existing.date, createdAtMs: existing.createdAtMs,
      blackboxType: items.type || "", items, versionDate: items.version || "", notes, hasIssue, photos,
      inspectorName: existing.inspectorName || existing.callsign || session.name || "",
    };
    await setDoc(doc(db, "monthly_inspections", existing.id), data);
    cacheClear();
    return { ok: true, inspection: parseInspection(existing.id, data) };
  } catch (e) { return { ok: false, message: routeError(e, "정기점검을 수정하지 못했습니다.") }; }
}

/**
 * v1.2.26: 정기점검 기록 삭제 — 블랙박스·사다리·소화기 3종 공통
 *  · 권한은 Firestore 규칙이 강제: 차량=본인 차량 문서만 · 소팀장=본인 지사만 · 본부/마스터=전체
 *  · 사진은 문서 안 photos(base64) 필드로 함께 저장되어 있어 문서 삭제 시 같이 삭제됩니다.
 *  · 차량은 session 을 넘겨 본인 문서인지 한 번 더 확인합니다(다른 차량 문서 요청은 서버에서도 403).
 */
export async function deleteInspection(session, insp) {
  try {
    const id = typeof insp === "string" ? insp : (insp && insp.id);
    if (!id) throw new Error("삭제할 점검 기록이 없습니다.");
    if (session && session.role === "vehicle") {
      const branchId = insp && insp.branchId, vehicleId = insp && insp.vehicleId;
      if (!branchId || !vehicleId || branchId !== session.branchId || vehicleId !== session.vehicleId) {
        throw new Error("본인 차량의 점검 기록만 삭제할 수 있습니다.");
      }
    }
    await deleteDoc(doc(db, "monthly_inspections", id));
    cacheClear();
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e, "정기점검 기록을 삭제하지 못했습니다.") }; }
}

/**
 * v1.2.36: 정기점검 관리자 답변(피드백) 작성·수정 — 소팀장(본인 지사)·본부·마스터만 가능
 *  · Firestore 규칙: adminReply · adminReplyBy · adminReplyAtMs 3개 필드만 update 허용(차량은 변조 불가)
 *  · 차량은 이미 열려 있는 실시간 구독(observeVehicleInspections)으로 새로고침 없이 즉시 반영됩니다.
 */
export async function saveInspectionReply(session, insp, replyText, roleLabel = "") {
  try {
    if (!insp || !insp.id) throw new Error("답변을 저장할 점검 기록이 없습니다.");
    if (!session || !session.role || session.role === "vehicle") throw new Error("관리자만 점검 답변을 작성할 수 있습니다.");
    if (session.role === "branch_manager" && session.branchId && insp.branchId !== session.branchId) throw new Error("자기 지사 점검 기록에만 답변할 수 있습니다.");
    const text = String(replyText || "").trim();
    if (!text) throw new Error("답변 내용을 입력하세요.");
    if (text.length > 1000) throw new Error("답변은 1000자 이하로 입력하세요.");
    const by = [roleLabel || (session.role === "master" ? "마스터" : session.role === "hq" ? "본부 관리자" : "소팀장"), session.name || ""].filter(Boolean).join(" ").trim();
    const patch = { adminReply: text, adminReplyBy: by.slice(0, 60), adminReplyAtMs: Date.now() };
    await updateDoc(doc(db, "monthly_inspections", insp.id), patch);
    cacheClear();
    return { ok: true, patch };
  } catch (e) { return { ok: false, message: routeError(e, "점검 답변을 저장하지 못했습니다.") }; }
}
/** v1.2.36: 정기점검 관리자 답변 삭제 — 3개 필드를 빈 값으로 초기화 */
export async function deleteInspectionReply(session, insp) {
  try {
    if (!insp || !insp.id) throw new Error("삭제할 답변의 점검 기록이 없습니다.");
    if (!session || !session.role || session.role === "vehicle") throw new Error("관리자만 점검 답변을 삭제할 수 있습니다.");
    if (session.role === "branch_manager" && session.branchId && insp.branchId !== session.branchId) throw new Error("자기 지사 점검 기록의 답변만 삭제할 수 있습니다.");
    await updateDoc(doc(db, "monthly_inspections", insp.id), { adminReply: "", adminReplyBy: "", adminReplyAtMs: 0 });
    cacheClear();
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e, "점검 답변을 삭제하지 못했습니다.") }; }
}

/* ---------------- 인증 ---------------- */
/** Firebase Auth 복원(onAuthStateChanged 첫 발화)을 기다립니다 — 새로고침 직후 currentUser 가 null 이여서
 *  새 익명 uid 를 만들어 로그아웃되는 문제를 막습니다. (v1.2.0 웹앱 새로고침 로그아웃 수정) */
export function waitAuthReady() {
  return new Promise((resolve) => {
    let done = false;
    const finish = (u) => { if (done) return; done = true; try { unsub && unsub(); } catch {} resolve(u || null); };
    let unsub = onAuthStateChanged(auth, (u) => finish(u), () => finish(null));
    setTimeout(() => finish(auth.currentUser || null), 4000);
  });
}
export async function ensureSignedIn() {
  await waitAuthReady();
  if (auth.currentUser) return auth.currentUser.uid;
  // v1.2.0: Firebase Auth 영속성을 localStorage(브라우저 로컬)로 명시 — 브라우저를 닫았다 열어도 같은 uid 로 복원
  try { await setPersistence(auth, browserLocalPersistence); } catch {}
  const cred = await signInAnonymously(auth);
  if (!cred.user) throw new Error("익명 로그인 실패: Firebase 콘솔 > Authentication > 로그인 방법에서 '익명'을 사용 설정하세요.");
  return cred.user.uid;
}
export function onAuthChange(cb) { return onAuthStateChanged(auth, cb); }

const bindingRef = (uid) => doc(db, "bindings", uid);
/**
 * v1.1.1: 로그인/입장 재시도 전 기존 바인딩 정리.
 *  - 자동 로그인 OFF 등으로 로그인 화면에 왔는데 이전 차량 바인딩(role=vehicle)이 남아 있으면
 *    규칙상 차량 역할은 vehicles 목록 조회가 막혀(PERMISSION_DENIED) [가입/입장] 재시도가 실패합니다.
 *  - 자기 bindings/{uid} 삭제는 규칙상 항상 허용(request.auth.uid == uid)되므로 시도 전에 지워
 *    로그인/재입장이 에러 없이 즉시 성공하게 합니다. (성공하면 saveBinding 이 다시 작성)
 */
async function clearOwnBinding(uid) {
  if (!uid) return { ok: true };
  // v1.2.27: 실패를 조용히 무시하지 않고 1회 재시도 — 그래도 실패하면 원인 코드를 남깁니다.
  let lastCode = "";
  for (let attempt = 0; attempt < 2; attempt++) {
    try { await deleteDoc(bindingRef(uid)); return { ok: true }; } catch (e) {
      lastCode = (e && e.code) ? String(e.code) : "unknown";
      if (attempt === 0) await new Promise((r) => setTimeout(r, 250));
    }
  }
  console.warn("clearOwnBinding 실패", lastCode);
  return { ok: false, code: lastCode };
}

async function saveBinding(uid, role, name, phone, branchId, vehicleId, storedPinHash, enteredPin) {
  if (storedPinHash != null) {
    if (!enteredPin) return { ok: false, message: "이 계정은 PIN이 필요합니다. 4자리 PIN을 입력하세요.", pinRequired: true };
    const h = await pinHash(enteredPin);
    if (h !== storedPinHash) return { ok: false, message: "PIN이 일치하지 않습니다.", pinRequired: true };
  }
  await setDoc(bindingRef(uid), {
    role, name, phone, branchId: branchId ?? null, vehicleId: vehicleId ?? null,
    pinHash: storedPinHash ?? null, createdAt: serverTimestamp(),
  });
  markLocalSessionActive(); // v1.2.0: 한 번 로그인하면 새로고침·브라우저 재실행에도 유지 (로그아웃 버튼으로만 해제)
  return { ok: true, session: { uid, role, name, phone, branchId: branchId ?? null, vehicleId: vehicleId ?? null } };
}

/* ---------------- 로컬 자동 잠금 / 감사 로그 ---------------- */
function checkLocalBlock(kind) {
  const p = secPrefs();
  const perm = !!p[`block_perm_${kind}`], until = Number(p[`block_until_${kind}`] || 0);
  const now = Date.now();
  if (!perm && until <= now) return null;
  if (perm) return "보안 정책으로 이 기기의 로그인이 차단되었습니다.\n마스터 또는 관리자에게 잠금 해제를 요청하세요.";
  const leftSec = Math.max(1, Math.floor((until - now) / 1000) + 1);
  return `연속 ${MAX_FAILS}회 로그인 실패로 자동 잠금되었습니다.\n${Math.floor(leftSec / 60)}분 ${leftSec % 60}초 후에 다시 시도할 수 있습니다.`;
}
async function checkLocalBlockRemote(kind) {
  const msg = checkLocalBlock(kind);
  if (!msg) return null;
  const uid = auth.currentUser && auth.currentUser.uid;
  if (uid) {
    const snap = await getDoc(doc(db, "security_blocks", uid)).catch(() => null);
    const remote = snap && snap.exists() ? parseSecurityBlock(snap.id, snap.data()) : null;
    if (remote && !remote.isCurrentlyBlocking) {
      const p = secPrefs();
      delete p[`block_until_${kind}`]; delete p[`block_perm_${kind}`]; p[`fail_${kind}`] = 0; saveSecPrefs(p);
      return null;
    }
  }
  return msg;
}
function clearLocalFailures(kind) { const p = secPrefs(); p[`fail_${kind}`] = 0; saveSecPrefs(p); }

async function writeAuditLog(eventType, targetRole, detail, extra) {
  const uid = auth.currentUser && auth.currentUser.uid;
  if (!uid) return;
  try {
    const data = {
      createdAt: Date.now(), uid, eventType: String(eventType).slice(0, 40),
      targetRole: String(targetRole || "unknown").slice(0, 30), detail: String(detail).slice(0, 300), masterRead: false,
    };
    // v1.2.27: 로그인 실패·자동 잠금 기록에 호출부호·지사 ID 를 함께 저장(규칙상 허용된 필드만)
    const cs = String((extra && extra.callsign) || "").trim().slice(0, 40);
    const bid = String((extra && extra.branchId) || "").trim().slice(0, 60);
    if (cs) data.callsign = cs;
    if (bid) data.branchId = bid;
    await addDoc(collection(db, "security_audit_logs"), data);
  } catch {}
}

async function recordLoginFailure(kind, targetRole, branchId, callsign) {
  const uid = (auth.currentUser && auth.currentUser.uid) || "";
  const p = secPrefs();
  let count = 1, blockedNow = false, permanent = false, until = 0;
  count = Number(p[`fail_${kind}`] || 0) + 1;
  if (count >= MAX_FAILS) {
    const prevBlocks = Number(p[`block_count_${kind}`] || 0);
    permanent = prevBlocks >= 2;
    until = Date.now() + AUTO_LOCK_MINUTES * 60000;
    p[`fail_${kind}`] = 0; p[`block_count_${kind}`] = prevBlocks + 1;
    p[`block_until_${kind}`] = until; p[`block_perm_${kind}`] = permanent;
    blockedNow = true;
  } else p[`fail_${kind}`] = count;
  saveSecPrefs(p);
  const roleForLog = targetRole || "unknown";
  const cs = String(callsign || lastAttemptCallsign || "").trim().slice(0, 40);
  const bid = String(branchId || "").trim().slice(0, 60);
  await writeAuditLog(blockedNow ? "auto_lock" : "login_failed", roleForLog,
    blockedNow ? (permanent ? `반복 차단으로 영구 잠금 (${kind})` : `연속 ${MAX_FAILS}회 실패로 ${AUTO_LOCK_MINUTES}분 자동 잠금 (${kind})`) : `${kind} 로그인 실패 ${count}회`,
    { callsign: cs, branchId: bid });
  if (blockedNow && uid) {
    try {
      await setDoc(doc(db, "security_blocks", uid), {
        blockedAt: Date.now(), reason: `연속 로그인 실패 ${MAX_FAILS}회 (${kind})`,
        lockedUntil: Timestamp.fromMillis(until), permanent, active: true, targetRole: roleForLog, branchId: bid,
        callsign: cs,
      });
    } catch {}
  }
}

/* ---------------- 세션 복원 ---------------- */
export async function restoreSession() {
  try {
    const uid = auth.currentUser && auth.currentUser.uid;
    if (!uid) return null;
    let bsnap;
    try { bsnap = await getDoc(bindingRef(uid)); } catch { return null; }
    if (!bsnap.exists()) return null;
    const bd = bsnap.data();
    const role = safeStr(bd.role), name = safeStr(bd.name), phone = safeStr(bd.phone);
    if (!role || !name || !phone) return null;
    const blockSnap = await getDoc(doc(db, "security_blocks", uid)).catch(() => null);
    const block = blockSnap && blockSnap.exists() ? parseSecurityBlock(blockSnap.id, blockSnap.data()) : null;
    if (block && block.isCurrentlyBlocking) { await deleteDoc(bindingRef(uid)).catch(() => {}); return null; }
    const session = { uid, role, name, phone, branchId: safeStr(bd.branchId), vehicleId: safeStr(bd.vehicleId) };
    let valid = true;
    try { valid = await isSessionStillValid(session); } catch { valid = true; }
    if (valid) {
      // v1.2.20: 차량은 세션 복원 때도 1차량=1기기 잠금 확인 — 비어 있으면 이 기기로 묶고, 다른 기기면 즉시 로그아웃 + 안내
      if (session.role === "vehicle") {
        const dev = await ensureVehicleDevice(session.vehicleId);
        if (!dev.ok) {
          if (dev.notice) setDeviceLockedNotice(dev.notice);
          await deleteDoc(bindingRef(uid)).catch(() => {});
          await signOut(auth).catch(() => {});
          return null;
        }
      }
      return session;
    }
    await deleteDoc(bindingRef(uid)).catch(() => {});
    await signOut(auth).catch(() => {});
    return null;
  } catch { return null; }
}

/**
 * v1.2.20: 차량 세션의 1차량=1기기 잠금 확인.
 *  · boundDeviceId 가 비어 있으면 현재 기기 deviceId 로 최초 1회 고정(규칙도 최초 1회만 허용)
 *  · 이미 다른 기기에 고정되어 있으면 { ok:false, notice } → 즉시 로그아웃
 *  · 문서가 없으면 { ok:false }(차량 삭제 등) · 일시적 네트워크 오류는 세션 유지
 */
async function ensureVehicleDevice(vehicleId) {
  if (!vehicleId) return { ok: false, notice: "" };
  const deviceId = getDeviceId();
  let snap = null;
  try { snap = await getDoc(doc(db, "vehicles", vehicleId)); } catch { return { ok: true }; }
  if (!snap.exists()) return { ok: false, notice: "" };
  const v = parseVehicle(snap.id, snap.data());
  if (!v) return { ok: false, notice: "" };
  if (isVehicleDeviceLocked(v.boundDeviceId, deviceId)) return { ok: false, notice: VEHICLE_DEVICE_LOCKED_MESSAGE };
  if (needsVehicleDeviceBind(v.boundDeviceId)) {
    try {
      await updateDoc(doc(db, "vehicles", vehicleId), { boundDeviceId: deviceId, boundAt: Date.now(), updatedAt: serverTimestamp() });
    } catch {
      // 다른 기기가 먼저 묶었을 수 있음 → 다시 확인
      const re = await getDoc(doc(db, "vehicles", vehicleId)).catch(() => null);
      const rv = re && re.exists() ? parseVehicle(re.id, re.data()) : null;
      if (rv && isVehicleDeviceLocked(rv.boundDeviceId, deviceId)) return { ok: false, notice: VEHICLE_DEVICE_LOCKED_MESSAGE };
      // 그 밖의 오류(오프라인 등)는 세션 유지 — 다음 세션 복원 때 다시 시도
    }
  }
  return { ok: true };
}

async function isSessionStillValid(s) {
  if (s.role === "master") {
    try {
      const snap = await getDoc(doc(db, "system_config", "master_admin"));
      if (!snap.exists()) return false;
      const b = await getDoc(bindingRef(s.uid));
      return b.exists();
    } catch (e) {
      const code = (e && e.code) || "";
      if (/permission-denied/i.test(code)) return false;
      return true;
    }
  }
  if (s.role === "hq") {
    const snap = await getDoc(doc(db, "hq_admins", s.phone));
    return snap.exists();
  }
  if (s.role === "branch_manager") {
    if (!s.branchId) return false;
    const snap = await getDoc(doc(db, "branches", s.branchId));
    const b = snap.exists() ? parseBranch(snap.id, snap.data()) : null;
    if (!b) return false;
    return b.active && b.managerActive && b.managerDisplayTitle === s.name;
  }
  if (s.role === "vehicle") {
    if (!s.vehicleId) return false;
    const snap = await getDoc(doc(db, "vehicles", s.vehicleId));
    const v = snap.exists() ? parseVehicle(snap.id, snap.data()) : null;
    if (!v) return false;
    return v.active && v.phone === s.phone;
  }
  return false;
}

export async function logout() {
  setAutoLoginEnabled(false);
  clearTabSession();
  clearLocalSession();
  const uid = auth.currentUser && auth.currentUser.uid;
  if (uid) {
    // v1.2.2: 차량이 [로그아웃]을 누르면 바인딩을 지우기 전에 차량 문서 isLoggedIn=false + 로그인 기록(logout) 남김
    try {
      const bsnap = await getDoc(bindingRef(uid));
      if (bsnap.exists()) {
        const bd = bsnap.data();
        if (safeStr(bd.role) === "vehicle" && safeStr(bd.vehicleId)) {
          await recordVehicleLogout({ branchId: safeStr(bd.branchId) || "", vehicleId: safeStr(bd.vehicleId), callsign: safeStr(bd.name) || "", platform: "web" });
        }
      }
    } catch {}
    await deleteDoc(bindingRef(uid)).catch(() => {});
  }
  await signOut(auth).catch(() => {});
}

/* ---------------- v1.2.2: 차량 가입·로그인 상태 + 로그인 기록 ---------------- */
function addVehicleLoginLog({ branchId, vehicleId, callsign, action, platform, atMs }) {
  return addDoc(collection(db, "vehicle_login_logs"), {
    branchId: branchId || "", vehicleId: vehicleId || "", callsign: callsign || "",
    action: action === "logout" ? "logout" : "login", platform: platform === "android" ? "android" : "web",
    atMs: Number(atMs) || Date.now(),
  });
}

/**
 * v1.2.31: 푸시 수신 채널 판단 — fcmToken(Android 앱) 또는 웹 푸시 구독(webPushActive/webPush) 보유 여부.
 *  · 웹앱 PWA 전용 차량은 fcmToken 이 없어도 웹 푸시로 재로그인·GPS·업데이트 알림을 받을 수 있습니다.
 *  · webPushActive 요약 플래그가 아직 없는 기존 웹 푸시 차량은 알림 권한 granted(그리고 fcmToken 없음)를 웹 푸시로 간주합니다.
 *    (실제 구독 유무는 스케줄러가 발송 직전에 확인하고, 구독이 없으면 대기만 해제합니다.)
 */
export function hasVehicleWebPush(data) {
  const d = data || {};
  if (safeBool(d.webPushActive) === true || safeBool(d.webPush) === true) return true;
  // hotfix v1.2.31: safeStr(null) 은 null 을 돌려주므로 String(... || "") 로 감싸 null.trim() 크래시를 막습니다.
  const hasFcm = !!String(safeStr(d.fcmToken) || "").trim();
  return !hasFcm && safeStr(d.notificationPermission) === "granted";
}
/** v1.2.31: 이 차량이 푸시를 받을 수 있는 채널(fcmToken · 웹 푸시)을 하나라도 가지고 있는지 */
export function hasVehiclePushChannel(data) {
  const d = data || {};
  return !!String(safeStr(d.fcmToken) || "").trim() || hasVehicleWebPush(d);
}
/** v1.2.31: 위치(GPS) 켜기 알림 가능 — FCM(토큰+알림 허용) 또는 웹 푸시 */
export function hasGpsNoticeChannel(data) {
  const d = data || {};
  const fcmOk = !!String(safeStr(d.fcmToken) || "").trim() && safeStr(d.notificationPermission) === "granted";
  return fcmOk || hasVehicleWebPush(d);
}

/**
 * v1.2.21: 재로그인 안내 푸시 요청 필드 — 로그아웃/[기기 초기화]/관리자 [재로그인 알림] 때 기록.
 *  · fcmToken 이 있는 차량에만 기록합니다(토큰이 없으면 보낼 곳이 없음).
 *  · reloginNoticeDeviceId = 요청 당시 고정 기기(boundDeviceId) — 새 기기로 바뀐 뒤에는 잘못 쏘지 않도록 워커가 비교합니다.
 *  v1.2.31: fcmToken 이 없어도 웹 푸시 구독(webPushActive)이 있는 웹앱 PWA 차량이면 기록합니다.
 */
export function reloginNoticePatch(reason, vehicleData) {
  const d = vehicleData || {};
  if (!hasVehiclePushChannel(d)) return {};
  return {
    reloginNoticePending: true, reloginNoticeReason: reason === "reset" || reason === "logout" ? reason : "manual",
    reloginNoticeAt: Date.now(), reloginNoticeDeviceId: safeStr(d.boundDeviceId) || "",
  };
}
/** 차량 로그아웃 처리 — vehicles/{id}.isLoggedIn=false · lastLogoutAtMs + vehicle_login_logs(logout) */
async function recordVehicleLogout({ branchId, vehicleId, callsign, platform }) {
  const now = Date.now();
  try {
    const snap = await getDoc(doc(db, "vehicles", vehicleId)).catch(() => null);
    const pending = snap && snap.exists() ? reloginNoticePatch("logout", snap.data()) : {};
    await updateDoc(doc(db, "vehicles", vehicleId), {
      isLoggedIn: false, lastLogoutAtMs: now, updatedAt: serverTimestamp(), ...pending,
    });
  } catch {}
  try { await addVehicleLoginLog({ branchId, vehicleId, callsign, action: "logout", platform, atMs: now }); } catch {}
}

/**
 * v1.2.2: 차량 세션 복원(앱·웹을 다시 열었을 때) — isLoggedIn=true · lastLoginAtMs=now 갱신.
 *  · joinedAtMs / linkedUid / registered 가 없는 기존 문서에도 자동으로 채워 가입 완료로 전환
 *  · 자동 새로고침·세션 복원마다 기록이 도배되지 않도록 로그인 기록(vehicle_login_logs)은 남기지 않고,
 *    이미 로그인 상태이고 1분 이내면 쓰기를 건너뜁니다.
 */
export async function markVehicleLoggedIn(session) {
  try {
    if (!session || session.role !== "vehicle" || !session.vehicleId) return;
    const ref = doc(db, "vehicles", session.vehicleId);
    const snap = await getDoc(ref);
    if (!snap.exists()) return;
    const d = snap.data();
    const now = Date.now();
    const last = safeLong(d.lastLoginAtMs) || 0;
    // v1.2.21: 다시 로그인했으면 재로그인 안내 요청을 즉시 해제(대기 중이면 1분 이내라도 해제해야 푸시가 안 나감)
    const hadPending = safeBool(d.reloginNoticePending) === true;
    // v1.2.23: 접속한 앱 버전(appVersion)도 함께 기록 — 구버전이면 새 버전으로 바뀐 뒤 저장
    const appVersionOutdated = safeStr(d.appVersion) !== APP_VERSION;
    if (safeBool(d.isLoggedIn) === true && now - last < 60000 && !hadPending && !appVersionOutdated) return;
    const patch = { isLoggedIn: true, lastLoginAtMs: now, updatedAt: serverTimestamp(), reloginNoticePending: false, appVersion: APP_VERSION, appVersionUpdatedAt: now };
    if (!(safeLong(d.joinedAtMs) > 0)) patch.joinedAtMs = now;
    if (!safeStr(d.linkedUid)) patch.linkedUid = session.uid || (auth.currentUser && auth.currentUser.uid) || "";
    if (safeBool(d.registered) !== true) {
      patch.registered = true;
      if (!(safeLong(d.registeredAt) > 0)) patch.registeredAt = now;
    }
    await updateDoc(ref, patch);
  } catch {}
}

export function parseVehicleLoginLog(id, d) {
  if (!d) return null;
  const atMs = safeLong(d.atMs);
  const action = safeStr(d.action);
  if (!atMs || (action !== "login" && action !== "logout")) return null;
  return {
    id, branchId: safeStr(d.branchId) || "", vehicleId: safeStr(d.vehicleId) || "", callsign: safeStr(d.callsign) || "",
    action, platform: safeStr(d.platform) === "android" ? "android" : "web", atMs,
  };
}

/** 최근 로그인·로그아웃 기록 (최신순 최대 maxCount 건) — 소팀장은 branchId 로 자기 지사만 조회 */
export async function listVehicleLoginLogs(vehicleId, branchId = null, maxCount = 50) {
  const ref = collection(db, "vehicle_login_logs");
  const q = branchId
    ? query(ref, where("branchId", "==", branchId), where("vehicleId", "==", vehicleId))
    : query(ref, where("vehicleId", "==", vehicleId));
  const snap = await getDocs(q);
  return snap.docs.map((d) => parseVehicleLoginLog(d.id, d.data())).filter(Boolean)
    .sort((a, b) => b.atMs - a.atMs).slice(0, maxCount);
}

/* ---------------- 로그인: 관리자(본부/소팀장) ---------------- */
let lastAttemptRole = "unknown", lastAttemptBranchId = "", lastAttemptCallsign = "";

export async function loginAdmin(teamInput, nameInput, phoneInput, pinInput) {
  const blocked = await checkLocalBlockRemote("admin");
  if (blocked) return { ok: false, message: blocked, credentialFailure: false };
  const outcome = await loginAdminInternal(teamInput, nameInput, phoneInput, pinInput);
  if (outcome.ok) clearLocalFailures("admin");
  else if (outcome.credentialFailure !== false) await recordLoginFailure("admin", lastAttemptRole, lastAttemptBranchId);
  return outcome;
}

async function loginAdminInternal(teamInput, nameInput, phoneInput, pinInput) {
  lastAttemptRole = "hq"; lastAttemptBranchId = ""; lastAttemptCallsign = "";
  const name = String(nameInput || "").trim();
  const phone = normalizePhone(phoneInput);
  const pin = String(pinInput || "").trim();
  if (!name) return { ok: false, message: "소팀장 이름(또는 관리자 이름)을 입력하세요.", credentialFailure: false };
  if (!isValidPhone(phone)) return { ok: false, message: "핸드폰 번호를 정확히 입력하세요. (예: 010-1234-5678)", credentialFailure: false };
  if (pin && !/^\d{4}$/.test(pin)) return { ok: false, message: "PIN은 숫자 4자리입니다. (PIN 없는 계정은 비워두세요)", credentialFailure: false };
  let uid;
  try { uid = await ensureSignedIn(); } catch (e) { return { ok: false, message: "로그인 준비 실패: " + routeError(e) }; }
  await clearOwnBinding(uid);
  try {
    // 1) 본부 관리자
    const hqSnap = await getDoc(doc(db, "hq_admins", phone));
    if (hqSnap.exists() && safeStr(hqSnap.data().name) === name) {
      const admin = parseHqAdmin(hqSnap.id, hqSnap.data());
      if (admin.isRejected) return { ok: false, message: "본부 관리자 가입 신청이 거절되었습니다.\n마스터에게 문의하세요." };
      const outcome = await saveBinding(uid, "hq", name, phone, null, null, admin.pinHash, pin);
      if (outcome.ok && !admin.isApproved) {
        await setDoc(doc(db, "hq_admins", phone), {
          requestedAt: Date.now(), requestedPhone: phone, phoneMatched: true, updatedAt: serverTimestamp(),
        }, { merge: true }).catch(() => {});
      }
      return outcome;
    }
    // 2) 지사팀장 (소팀명 + 소팀장 이름 + 핸드폰번호)
    const allBranches = (await getDocs(collection(db, "branches"))).docs.map((d) => parseBranch(d.id, d.data())).filter(Boolean);
    const titled = allBranches.filter((b) => b.active && b.hasManager && b.managerDisplayTitle === name);
    if (titled.length) {
      if (!String(teamInput || "").trim()) return { ok: false, message: "소팀명을 입력하세요. (예: 남원BP소팀)", credentialFailure: false };
      const normalizedTeam = toTeamName(teamInput);
      const sameTeam = titled.filter((b) => b.displayTeamName === normalizedTeam);
      if (!sameTeam.length) return { ok: false, message: "소팀명이 일치하지 않습니다.\n등록된 소팀명을 확인하세요. (예: 남원BP소팀)" };
      const branch = sameTeam.find((b) => b.managerPhone === phone)
        || sameTeam.find((b) => b.approvalStatus === "PENDING" || b.approvalStatus === "REJECTED");
      if (!branch) return { ok: false, message: "소팀장으로 등록된 핸드폰 번호와 다릅니다.\n번호를 확인하거나 마스터에게 문의하세요." };
      lastAttemptRole = "branch_manager"; lastAttemptBranchId = branch.id;
      // v1.0.6: 거절(REJECTED) 상태도 로그인 후 "마스터 재승인이 필요합니다" 팝업에서 재승인 요청 가능
      const outcome = await saveBinding(uid, "branch_manager", name, phone, branch.id, null, branch.managerPinHash, pin);
      if (outcome.ok && branch.approvalStatus !== "APPROVED" && branch.approvalStatus !== "REJECTED") {
        await setDoc(doc(db, "branches", branch.id), {
          requestedAt: Date.now(), requestedPhone: phone, phoneMatched: branch.managerPhone === phone, updatedAt: serverTimestamp(),
        }, { merge: true }).catch(() => {});
      }
      return outcome;
    }
    // 3) 차량 계정 안내
    const vSnap = await getDocs(query(collection(db, "vehicles"), where("phone", "==", phone), where("active", "==", true)));
    const vehicles = vSnap.docs.map((d) => parseVehicle(d.id, d.data())).filter(Boolean);
    if (vehicles.some((v) => callSignsMatch(v.callsign, name) || v.driverName === name)) {
      return { ok: false, message: "차량 계정입니다. [차량 가입/입장] 탭에서 호출부호와 핸드폰번호로 입장해 주세요." };
    }
    // 권한 회수/재등록 필요 안내
    if (allBranches.some((b) => b.managerDisplayTitle === name && (!b.managerActive || !b.active))) {
      return { ok: false, message: "지사·소팀장 정보가 변경되었거나 마스터 승인이 해제되었습니다.\n마스터에게 재등록·재승인을 요청하세요." };
    }
    return { ok: false, message: "등록된 관리자 정보를 찾을 수 없습니다.\n이름과 핸드폰 번호를 확인하거나 본부 관리자에게 권한 등록을 요청하세요." };
  } catch (e) {
    return { ok: false, message: "로그인 확인 실패: " + routeError(e) };
  }
}

/* ---------------- 로그인: 차량 가입/입장 ---------------- */
export async function joinVehicle(callSignInput, phoneInput, pinInput, teamInput) {
  const blocked = await checkLocalBlockRemote("vehicle");
  if (blocked) return { ok: false, message: blocked, credentialFailure: false };
  const outcome = await joinVehicleInternal(callSignInput, phoneInput, pinInput, teamInput);
  if (outcome.ok) clearLocalFailures("vehicle");
  else if (outcome.credentialFailure !== false) await recordLoginFailure("vehicle", lastAttemptRole, lastAttemptBranchId, lastAttemptCallsign);
  return outcome;
}

async function joinVehicleInternal(callSignInput, phoneInput, pinInput, teamInput) {
  lastAttemptRole = "vehicle"; lastAttemptBranchId = ""; lastAttemptCallsign = "";
  const callsign = String(callSignInput || "").trim();
  lastAttemptCallsign = callsign;
  const phone = normalizePhone(phoneInput);
  const pin = String(pinInput || "").trim();
  if (!callsign) return { ok: false, message: "호출부호를 입력하세요. (예: 592호)", credentialFailure: false };
  if (!isValidPhone(phone)) return { ok: false, message: "핸드폰 번호를 정확히 입력하세요. (예: 010-1234-5678)", credentialFailure: false };
  if (pin && !/^\d{4}$/.test(pin)) return { ok: false, message: "PIN은 숫자 4자리입니다. (PIN 없는 차량은 비워두세요)", credentialFailure: false };
  let uid;
  try { uid = await ensureSignedIn(); } catch (e) { return { ok: false, message: "가입 준비 실패: " + routeError(e) }; }
  // v1.2.27: 어느 단계에서 권한 오류가 났는지 메시지에 작게 표시하기 위한 단계 추적(list → binding → update)
  let step = "list";
  const cleared = await clearOwnBinding(uid);
  try {
    step = "list";
    const snap = await getDocs(query(collection(db, "vehicles"), where("phone", "==", phone), where("active", "==", true)));
    const matched = snap.docs.map((d) => parseVehicle(d.id, d.data())).filter(Boolean).find((v) => callSignsMatch(v.callsign, callsign));
    if (!matched) {
      // v1.2.4: 삭제·비활성(사용 중 해제) 차량은 재로그인 차단 — 비활성 차량이면 그 사유를 안내
      const inactiveSnap = await getDocs(query(collection(db, "vehicles"), where("phone", "==", phone))).catch(() => null);
      const inactive = inactiveSnap ? inactiveSnap.docs.map((d) => parseVehicle(d.id, d.data())).filter(Boolean).find((v) => callSignsMatch(v.callsign, callsign) && !v.active) : null;
      if (inactive) return { ok: false, credentialFailure: false, message: "관리자에 의해 차량 등록이 해제(비활성)되어 로그인할 수 없습니다.\n다시 이용하려면 지사팀장에게 차량 재등록을 요청하세요." };
      return { ok: false, message: "지사팀장이 등록한 호출부호·핸드폰번호와 일치하지 않습니다.\n관리자에 의해 차량 등록이 해제(삭제)된 경우 로그인할 수 없습니다. 팀장님께 확인해 주세요." };
    }
    lastAttemptBranchId = matched.branchId;
    lastAttemptCallsign = matched.callsign || callsign;
    // v1.2.20: 1차량 = 1기기 잠금 — 이미 다른 기기에 연결된 차량이면 로그인 정보를 넣어도 즉시 차단
    const deviceId = getDeviceId();
    if (isVehicleDeviceLocked(matched.boundDeviceId, deviceId)) {
      return { ok: false, credentialFailure: false, message: VEHICLE_DEVICE_LOCKED_MESSAGE };
    }
    // 사전 등록된 차량 = 지사(소팀장)가 보낸 차량 → 별도 승인 없이 바로 통과.
    // (소팀명은 참고값이며 비어 있거나 표기가 달라도 막지 않습니다. 차량 문서의 branchId 가 기준입니다. active=false 차량은 위 쿼리에서 이미 제외)
    step = "binding";
    const outcome = await saveBinding(uid, "vehicle", matched.callsign, phone, matched.branchId, matched.id, matched.pinHash, pin);
    if (!outcome.ok) return outcome;
    // v1.2.2: 웹앱 로그인도 '가입 완료'로 인정 — joinedAtMs · linkedUid · isLoggedIn · lastLoginAtMs 갱신 + 로그인 기록
    // v1.2.20: 처음 로그인하는 기기 1대를 이 차량에 고정(boundDeviceId · boundAt) — 이후 다른 기기 로그인은 차단
    const now = Date.now();
    const bindNow = needsVehicleDeviceBind(matched.boundDeviceId);
    const patch = {
      registered: true, registeredAt: matched.registeredAt || now,
      joinedAtMs: matched.joinedAtMs || now, linkedUid: uid,
      isLoggedIn: true, lastLoginAtMs: now, updatedAt: serverTimestamp(),
      // v1.2.21: 로그인 성공 → 재로그인 안내 요청 해제
      reloginNoticePending: false,
    };
    if (bindNow) { patch.boundDeviceId = deviceId; patch.boundAt = now; }
    step = "update";
    try {
      await updateDoc(doc(db, "vehicles", matched.id), patch);
    } catch (ue) {
      if (bindNow) {
        // 다른 기기가 먼저 묶은 경우(경합) → 차단하고 바인딩 정리. 그 밖의 일시 오류는 로그인 유지(세션 복원 때 재시도)
        const re = await getDoc(doc(db, "vehicles", matched.id)).catch(() => null);
        const rv = re && re.exists() ? parseVehicle(re.id, re.data()) : null;
        if (rv && isVehicleDeviceLocked(rv.boundDeviceId, deviceId)) {
          await deleteDoc(bindingRef(uid)).catch(() => {});
          return { ok: false, credentialFailure: false, message: VEHICLE_DEVICE_LOCKED_MESSAGE };
        }
      }
      // v1.2.27: 권한 오류는 숨기지 않고 어느 단계에서 막혔는지 알려 줍니다(다른 일시 오류는 기존처럼 로그인 유지)
      if (/permission-denied/i.test(String((ue && ue.code) || ""))) throw ue;
    }
    await addVehicleLoginLog({ branchId: matched.branchId, vehicleId: matched.id, callsign: matched.callsign, action: "login", platform: "web", atMs: now }).catch(() => {});
    return { ok: true, session: { uid, role: "vehicle", name: matched.callsign, phone, branchId: matched.branchId, vehicleId: matched.id } };
  } catch (e) {
    const raw = `${(e && e.code) || ""} ${(e && e.message) || ""}`;
    if (/permission-denied/i.test(raw)) {
      // v1.1.1: 차량 로그인 화면에서 헷달리지 않도록 원인별 안내 (연속 실패 잠금 횟수에는 넣지 않음)
      // v1.2.27: 어느 단계(list · binding · update)에서 막혔는지 + 간단한 오류 코드를 작게 표시
      const code = String((e && e.code) || "permission-denied").replace(/^firestore\//, "");
      const clearNote = cleared && cleared.ok === false ? " · 이전 바인딩 정리 실패" : "";
      return { ok: false, credentialFailure: false, message: `가입 확인 중 일시적인 권한 오류가 발생했습니다. 잠시 후 [가입/입장]을 다시 눌러 주세요. 계속되면 지사팀장에게 문의하세요.\n(오류 위치: ${step} · ${code}${clearNote})` };
    }
    return { ok: false, message: "가입 실패: " + routeError(e) };
  }
}

/* ---------------- 로그인: 마스터 ---------------- */
export async function loginMaster(nameInput, phoneInput, passwordInput) {
  const blocked = await checkLocalBlockRemote("master");
  if (blocked) return { ok: false, message: blocked, credentialFailure: false };
  const outcome = await loginMasterInternal(nameInput, phoneInput, passwordInput);
  if (outcome.ok) clearLocalFailures("master");
  else if (outcome.credentialFailure !== false) await recordLoginFailure("master", "master", "");
  return outcome;
}

async function loginMasterInternal(nameInput, phoneInput, passwordInput) {
  lastAttemptRole = "master"; lastAttemptBranchId = ""; lastAttemptCallsign = "";
  const name = String(nameInput || "").trim();
  const phone = normalizePhone(phoneInput);
  const password = String(passwordInput || "").trim();
  if (!name) return { ok: false, message: "마스터 이름을 입력하세요.", credentialFailure: false };
  if (!isValidPhone(phone)) return { ok: false, message: "핸드폰 번호를 정확히 입력하세요.", credentialFailure: false };
  if (!password) return { ok: false, message: "비밀번호를 입력하세요.", credentialFailure: false };
  let uid;
  try { uid = await ensureSignedIn(); } catch (e) { return { ok: false, message: "로그인 준비 실패: " + routeError(e) }; }
  await clearOwnBinding(uid);
  try {
    await setDoc(bindingRef(uid), {
      role: "master", name, phone, phoneHash: await phoneHash(phone), passwordHash: await passwordHash(password),
      branchId: null, vehicleId: null, pinHash: null, createdAt: serverTimestamp(),
    });
    markLocalSessionActive();
    return { ok: true, session: { uid, role: "master", name, phone, branchId: null, vehicleId: null } };
  } catch {
    return { ok: false, message: "이름, 핸드폰 번호 또는 비밀번호가 일치하지 않습니다. 다시 확인해 주세요." };
  }
}

/* ---------------- 최초 본부 관리자 부트스트랩 ---------------- */
export async function hqCounterExists() { const s = await getDoc(doc(db, "meta", "hq_counter")); return s.exists(); }
export async function hqCount() { const s = await getDoc(doc(db, "meta", "hq_counter")); return s.exists() ? (safeLong(s.data().count) ?? 0) : 0; }

export async function bootstrapFirstHq(nameInput, phoneInput, pinInput) {
  const name = String(nameInput || "").trim(), phone = normalizePhone(phoneInput), pin = String(pinInput || "").trim();
  if (!name) return { ok: false, message: "이름을 입력하세요." };
  if (!isValidPhone(phone)) return { ok: false, message: "핸드폰 번호를 정확히 입력하세요." };
  if (!/^\d{4}$/.test(pin)) return { ok: false, message: "초기 본부 관리자는 4자리 PIN을 반드시 설정하세요." };
  let uid;
  try { uid = await ensureSignedIn(); } catch (e) { return { ok: false, message: "설정 준비 실패: " + routeError(e) }; }
  try {
    if (await hqCounterExists()) return { ok: false, message: "이미 본부 관리자가 등록되어 있습니다. [관리자 로그인] 탭을 이용하세요." };
    const ph = await pinHash(pin);
    const batch = writeBatch(db);
    batch.set(doc(db, "hq_admins", phone), {
      name, phone, pinHash: ph, approvalStatus: "APPROVED", approvedAt: Date.now(),
      requestedAt: null, requestedPhone: null, phoneMatched: true, createdAt: serverTimestamp(), updatedAt: serverTimestamp(),
    });
    batch.set(doc(db, "meta", "hq_counter"), { count: 1, updatedAt: serverTimestamp() });
    await batch.commit();
    return await saveBinding(uid, "hq", name, phone, null, null, ph, pin);
  } catch (e) {
    return { ok: false, message: "초기 설정 실패: " + routeError(e) };
  }
}

/* ---------------- 본부 관리자 ---------------- */
export async function listHqAdmins() {
  const snap = await getDocs(collection(db, "hq_admins"));
  return snap.docs.map((d) => parseHqAdmin(d.id, d.data())).filter(Boolean).sort((a, b) => a.name.localeCompare(b.name));
}
export function observeHqAdmins(cb) {
  return onSnapshot(collection(db, "hq_admins"), (snap) => {
    let list = [];
    try { list = snap.docs.map((d) => parseHqAdmin(d.id, d.data())).filter(Boolean).sort((a, b) => a.name.localeCompare(b.name)); } catch {}
    cb(list);
  }, (err) => { console.warn("observeHqAdmins", err && err.code); });
}

export async function addHqAdmin(nameInput, phoneInput, pinInput) {
  try {
    const name = String(nameInput || "").trim(), phone = normalizePhone(phoneInput), pin = String(pinInput || "").trim();
    if (!name) throw new Error("이름을 입력하세요.");
    if (name.length > 30) throw new Error("이름이 너무 깁니다.");
    if (!isValidPhone(phone)) throw new Error("핸드폰 번호를 정확히 입력하세요.");
    if (pin && !/^\d{4}$/.test(pin)) throw new Error("PIN은 숫자 4자리입니다. (선택)");
    const current = await hqCount();
    if (current >= 3) throw new Error("본부 관리자는 최대 3명까지 등록할 수 있습니다.");
    const exists = await getDoc(doc(db, "hq_admins", phone));
    if (exists.exists()) throw new Error("같은 번호의 본부 관리자가 이미 있습니다.");
    const batch = writeBatch(db);
    batch.set(doc(db, "hq_admins", phone), {
      name, phone, pinHash: pin ? await pinHash(pin) : null, approvalStatus: "PENDING",
      requestedAt: null, requestedPhone: null, phoneMatched: false, approvedAt: null,
      createdAt: serverTimestamp(), updatedAt: serverTimestamp(),
    });
    batch.update(doc(db, "meta", "hq_counter"), { count: current + 1, updatedAt: serverTimestamp() });
    await batch.commit();
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

export async function updateHqAdmin(phone, nameInput, newPinInput) {
  try {
    const name = String(nameInput || "").trim(), newPin = String(newPinInput || "").trim();
    if (!name) throw new Error("이름을 입력하세요.");
    if (newPin && !/^\d{4}$/.test(newPin)) throw new Error("PIN은 숫자 4자리입니다.");
    const updates = { name, updatedAt: serverTimestamp() };
    if (newPin) updates.pinHash = await pinHash(newPin);
    await updateDoc(doc(db, "hq_admins", phone), updates);
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

export async function approveHqAdmin(phone) {
  try {
    const ref = doc(db, "hq_admins", phone);
    const snap = await getDoc(ref);
    const admin = snap.exists() ? parseHqAdmin(snap.id, snap.data()) : null;
    if (!admin) throw new Error("본부 관리자 정보를 찾을 수 없습니다.");
    if (admin.requestedAt == null) throw new Error("아직 가입 신청이 없습니다. 초대 후 상대가 앱에서 로그인해야 신청이 올라옵니다.");
    if (admin.requestedPhone != null && admin.requestedPhone !== admin.phone) throw new Error("신청 번호가 사전 등록 번호와 달라 승인할 수 없습니다.");
    await setDoc(ref, { approvalStatus: "APPROVED", approvedAt: Date.now(), phoneMatched: true, updatedAt: serverTimestamp() }, { merge: true });
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}
export async function rejectHqAdmin(phone) {
  try { await setDoc(doc(db, "hq_admins", phone), { approvalStatus: "REJECTED", updatedAt: serverTimestamp() }, { merge: true }); return { ok: true }; }
  catch (e) { return { ok: false, message: routeError(e) }; }
}
export async function removeHqAdmin(phone, selfPhone) {
  try {
    if (selfPhone && phone === selfPhone) throw new Error("본인 계정은 삭제할 수 없습니다.");
    const current = await hqCount();
    if (current <= 1) throw new Error("마지막 본부 관리자는 삭제할 수 없습니다.");
    const batch = writeBatch(db);
    batch.delete(doc(db, "hq_admins", phone));
    batch.update(doc(db, "meta", "hq_counter"), { count: current - 1, updatedAt: serverTimestamp() });
    await batch.commit();
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

/* ---------------- 지사 / 소팀장 ---------------- */
export async function listBranches() {
  return cachedQuery("branches:all", async () => {
    const snap = await getDocs(collection(db, "branches"));
    return snap.docs.map((d) => parseBranch(d.id, d.data())).filter(Boolean).sort((a, b) => a.name.localeCompare(b.name));
  });
}
export async function getBranch(branchId) {
  const snap = await getDoc(doc(db, "branches", branchId));
  return snap.exists() ? parseBranch(snap.id, snap.data()) : null;
}
export function observeBranches(cb) {
  return onSnapshot(collection(db, "branches"), (snap) => {
    let list = [];
    try { list = snap.docs.map((d) => parseBranch(d.id, d.data())).filter(Boolean).sort((a, b) => a.name.localeCompare(b.name)); } catch {}
    cb(list);
  }, (err) => { console.warn("observeBranches", err && err.code); });
}
export function observeBranch(branchId, cb) {
  return onSnapshot(doc(db, "branches", branchId), (snap) => {
    let b = null;
    try { b = snap.exists() ? parseBranch(snap.id, snap.data()) : null; } catch {}
    cb(b);
  }, (err) => { console.warn("observeBranch", err && err.code); });
}

export async function saveBranch(branchId, nameInput, managerTitleInput, managerPhoneInput, managerPinInput, active) {
  try {
    const mPhone = normalizePhone(managerPhoneInput), mTitle = String(managerTitleInput || "").trim(), branchName = String(nameInput || "").trim();
    if (!branchName) throw new Error("소팀명을 입력하세요. (예: 남원BP소팀)");
    if (branchName.length > 40) throw new Error("소팀명이 너무 깁니다.");
    const isNew = !branchId;
    const ref = isNew ? doc(collection(db, "branches")) : doc(db, "branches", branchId);
    const existing = isNew ? null : await getDoc(ref);
    const prev = existing && existing.exists() ? parseBranch(existing.id, existing.data()) : null;

    const data = { name: branchName, active: !!active, updatedAt: serverTimestamp() };
    if (isNew) data.createdAt = serverTimestamp();
    let approvalStatus, requestedAt = prev ? prev.requestedAt : null, requestedPhone = prev ? prev.requestedPhone : null;
    let phoneMatched = prev ? prev.phoneMatched : false, approvedAt = prev ? prev.approvedAt : null;
    let ph = prev ? prev.managerPinHash : null;
    let savedTitle = "";

    if (!mPhone) {
      data.managerTitle = null; data.managerName = null; data.managerPhone = null;
      data.managerActive = false; data.managerPinHash = null;
      approvalStatus = "NONE"; requestedAt = null; requestedPhone = null; phoneMatched = false; approvedAt = null; ph = null;
    } else {
      if (!mTitle) throw new Error("소팀장 이름을 입력하세요. (예: 홍길동)");
      if (mTitle.length > 30) throw new Error("소팀장 이름이 너무 깁니다.");
      if (!isValidPhone(mPhone)) throw new Error("소팀장 핸드폰 번호를 정확히 입력하세요.");
      const mPin = String(managerPinInput || "").trim();
      if (mPin && !/^\d{4}$/.test(mPin)) throw new Error("PIN은 숫자 4자리입니다.");
      savedTitle = mTitle;
      const managerChanged = !prev || prev.managerPhone !== mPhone || prev.managerDisplayTitle !== mTitle;
      data.managerTitle = mTitle; data.managerName = mTitle; data.managerPhone = mPhone; data.managerActive = true;
      if (mPin) ph = await pinHash(mPin);
      else if (prev && prev.managerPhone === mPhone) ph = prev.managerPinHash;
      else ph = null;
      data.managerPinHash = ph;
      if (managerChanged) {
        approvalStatus = "PENDING"; requestedAt = null; requestedPhone = null; phoneMatched = false; approvedAt = null;
      } else approvalStatus = prev ? prev.approvalStatus : "PENDING";
    }
    data.approvalStatus = approvalStatus; data.requestedAt = requestedAt; data.requestedPhone = requestedPhone;
    data.phoneMatched = phoneMatched; data.approvedAt = approvedAt;
    await setDoc(ref, data, { merge: true });
    cacheClear();
    return { ok: true, branch: { id: ref.id, name: branchName, displayTeamName: toTeamName(branchName), managerTitle: savedTitle } };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

/** 소팀장 본인의 재승인 요청: approvalStatus = PENDING + 신청 기록 (firestore.rules v1.0.6 허용) */
export async function requestBranchApproval(branchId, phone) {
  try {
    const ref = doc(db, "branches", branchId);
    const snap = await getDoc(ref);
    const b = snap.exists() ? parseBranch(snap.id, snap.data()) : null;
    if (!b) throw new Error("지사 정보를 찾을 수 없습니다.");
    if (!b.managerActive) throw new Error("소팀장 권한이 해제된 상태입니다. 마스터에게 재등록을 요청하세요.");
    await updateDoc(ref, {
      approvalStatus: "PENDING", requestedAt: Date.now(), requestedPhone: phone,
      phoneMatched: b.managerPhone === phone, updatedAt: serverTimestamp(),
    });
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

/**
 * 승인된 소팀장 본인의 PIN 변경 (v1.0.6)
 * - 기존 PIN(managerPinHash)이 있으면 현재 PIN 해시를 먼저 비교합니다.
 * - branches/{branchId}.managerPinHash 에만 SHA-256 해시를 저장합니다(평문 저장 금지).
 */
export async function changeManagerPin(branchId, currentPin, newPin) {
  try {
    const pin = String(newPin || "").trim();
    if (!/^\d{4}$/.test(pin)) throw new Error("새 PIN은 숫자 4자리로 입력하세요.");
    const snap = await getDoc(doc(db, "branches", branchId));
    const b = snap.exists() ? parseBranch(snap.id, snap.data()) : null;
    if (!b) throw new Error("지사 정보를 찾을 수 없습니다.");
    if (b.managerPinHash) {
      const cur = String(currentPin || "").trim();
      if (!/^\d{4}$/.test(cur)) throw new Error("현재 PIN 4자리를 입력하세요.");
      if ((await pinHash(cur)) !== b.managerPinHash) throw new Error("현재 PIN이 일치하지 않습니다.");
    }
    await updateDoc(doc(db, "branches", branchId), { managerPinHash: await pinHash(pin), updatedAt: serverTimestamp() });
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

export async function approveManager(branchId) {
  try {
    const ref = doc(db, "branches", branchId);
    const snap = await getDoc(ref);
    const branch = snap.exists() ? parseBranch(snap.id, snap.data()) : null;
    if (!branch) throw new Error("지사 정보를 찾을 수 없습니다.");
    if (!branch.requestedPhone) throw new Error("아직 소팀장의 승인 요청이 없습니다.");
    if (branch.requestedPhone !== branch.managerPhone) {
      throw new Error(`신청 번호가 사전 등록 번호와 달라 승인할 수 없습니다. 번호를 수정하거나 거절하세요.`);
    }
    await setDoc(ref, { approvalStatus: "APPROVED", approvedAt: Date.now(), phoneMatched: true, updatedAt: serverTimestamp() }, { merge: true });
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}
export async function rejectManager(branchId) {
  try { await setDoc(doc(db, "branches", branchId), { approvalStatus: "REJECTED", updatedAt: serverTimestamp() }, { merge: true }); return { ok: true }; }
  catch (e) { return { ok: false, message: routeError(e) }; }
}
export async function deleteBranch(branchId) {
  try { await deleteDoc(doc(db, "branches", branchId)); cacheClear(); return { ok: true }; }
  catch (e) { return { ok: false, message: routeError(e) }; }
}

/* ---------------- 차량 ---------------- */
export async function listVehicles(branchId) {
  return cachedQuery(`vehicles:${branchId}`, async () => {
    const snap = await getDocs(query(collection(db, "vehicles"), where("branchId", "==", branchId)));
    return snap.docs.map((d) => parseVehicle(d.id, d.data())).filter(Boolean).sort((a, b) => String(a.callsign).localeCompare(String(b.callsign)));
  });
}
/** v1.2.2: 지사 차량 목록 실시간 구독 (로그인 상태 배지 자동 반영) */
export function observeVehicles(branchId, cb) {
  return onSnapshot(query(collection(db, "vehicles"), where("branchId", "==", branchId)), (snap) => {
    let list = [];
    try { list = snap.docs.map((d) => parseVehicle(d.id, d.data())).filter(Boolean).sort((a, b) => String(a.callsign).localeCompare(String(b.callsign))); } catch {}
    cb(list);
  }, (err) => { console.warn("observeVehicles", err && err.code); });
}
/** v1.2.2: 전체 차량 실시간 구독 (마스터·본부 현황) — branchId 별로 묶어서 사용 */
export function observeAllVehicles(cb) {
  return onSnapshot(collection(db, "vehicles"), (snap) => {
    let list = [];
    try { list = snap.docs.map((d) => parseVehicle(d.id, d.data())).filter(Boolean); } catch {}
    cb(list);
  }, (err) => { console.warn("observeAllVehicles", err && err.code); });
}
/** v1.2.4: 내 차량 문서 실시간 구독 — 삭제(null) 또는 비활성(active=false) 감지 시 강제 로그아웃에 사용 */
export function observeVehicle(vehicleId, cb) {
  if (!vehicleId) return () => {};
  return onSnapshot(doc(db, "vehicles", vehicleId), (snap) => {
    if (!snap.exists()) { cb(null); return; }
    cb(parseVehicle(snap.id, snap.data()));
  }, () => {
    // v1.2.4: 차량 문서가 삭제되면 규칙상 get 이 PERMISSION_DENIED 로 끊겨 스냅샷 대신 오류로 옵니다 → 삭제로 간주
    cb(null);
  });
}

/**
 * v1.2.4: 차량 강제 로그아웃 — 관리자가 차량을 삭제·비활성화했을 때
 *  로컬 세션 플래그 · 웹 푸시 구독 · bindings/{uid} · Firebase Auth 세션을 모두 정리합니다.
 */
export async function forceLogoutVehicle(reason = "") {
  clearTabSession();
  clearLocalSession();
  try { await deactivateWebPushSubscription(); } catch {}
  const uid = auth.currentUser && auth.currentUser.uid;
  if (uid) await deleteDoc(bindingRef(uid)).catch(() => {});
  await signOut(auth).catch(() => {});
  return { ok: true, reason };
}

export async function getVehicle(vehicleId) {
  const snap = await getDoc(doc(db, "vehicles", vehicleId));
  return snap.exists() ? parseVehicle(snap.id, snap.data()) : null;
}

export async function saveVehicle(branchId, vehicleId, callsignInput, areaInput, driverNameInput, phoneInput, contactPhoneInput, pin, active) {
  try {
    const callsign = String(callsignInput || "").trim(), area = String(areaInput || "").trim();
    const driverName = String(driverNameInput || "").trim() || null, phone = normalizePhone(phoneInput);
    // v1.2.18: 통화 가능 번호(선택) — 비어 있으면 null 저장 → 전화 버튼은 블루넷(로그인) 번호로 연결
    const contactPhoneRaw = String(contactPhoneInput || "").trim();
    const contactPhone = contactPhoneRaw ? normalizePhone(contactPhoneRaw) : "";
    if (!callsign) throw new Error("호출부호를 입력하세요. (예: 592호)");
    if (callsign.length > 20) throw new Error("호출부호가 너무 깁니다.");
    if (area.length > 20) throw new Error("담당지역이 너무 깁니다.");
    if (!isValidPhone(phone)) throw new Error("블루넷(로그인) 번호를 정확히 입력하세요. (예: 010-1234-5678)");
    if (contactPhone && !isValidContactPhone(contactPhone)) throw new Error("통화 가능 번호를 정확히 입력하세요. (예: 010-1234-5678 · 비우면 블루넷 번호로 연결)");
    if (pin != null && pin !== "" && !/^\d{4}$/.test(pin)) throw new Error("PIN은 숫자 4자리입니다.");
    const isNew = !vehicleId;
    const ref = isNew ? doc(collection(db, "vehicles")) : doc(db, "vehicles", vehicleId);
    const existing = isNew ? null : await getDoc(ref);
    const phoneChanged = existing && existing.exists() && safeStr(existing.data().phone) !== phone;
    const data = { branchId, callsign, area, driverName, phone, contactPhone: contactPhone || null, active: !!active, updatedAt: serverTimestamp() };
    if (isNew) { data.createdAt = serverTimestamp(); data.registered = false; data.registeredAt = null; data.fcmToken = null; data.pinHash = null; }
    if (pin != null) data.pinHash = pin === "" ? null : await pinHash(pin);
    if (phoneChanged) {
      data.registered = false; data.registeredAt = null; data.fcmToken = null;
      // v1.2.2: 번호가 바뀌면 새 번호로 다시 가입해야 하므로 로그인 상태·가입 정보 초기화
      data.joinedAtMs = null; data.linkedUid = null; data.isLoggedIn = false; data.lastLoginAtMs = null;
      // v1.2.20: 번호가 바뀌면 새 번호로 다시 로그인하므로 기기 고정도 해제
      data.boundDeviceId = null; data.boundAt = null;
    }
    await setDoc(ref, data, { merge: true });
    cacheClear();
    // v1.2.14: 방금 지정한 PIN 평문을 가입 안내 문자에만 쓸 수 있도록 새 문서 id를 돌려줍니다(저장은 pinHash만).
    return { ok: true, id: ref.id };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}
export async function deleteVehicle(vehicleId) {
  try { await deleteDoc(doc(db, "vehicles", vehicleId)); cacheClear(); return { ok: true }; }
  catch (e) { return { ok: false, message: routeError(e) }; }
}
/**
 * v1.2.20: [기기 초기화] — 소팀장/본부/마스터가 차량의 1기기 고정을 해제합니다.
 *  boundDeviceId=null · boundAt=null · isLoggedIn=false 로 초기화해 다음 로그인하는 기기 1대로 다시 고정됩니다.
 */
export async function resetVehicleDevice(vehicleId) {
  try {
    if (!vehicleId) throw new Error("차량 정보가 없습니다.");
    // v1.2.21: [기기 초기화]로 로그인이 해제되면 기존 fcmToken(기존 기기)으로 재로그인 안내 푸시를 1회 예약합니다.
    const snap = await getDoc(doc(db, "vehicles", vehicleId)).catch(() => null);
    const pending = snap && snap.exists() ? reloginNoticePatch("reset", snap.data()) : {};
    await updateDoc(doc(db, "vehicles", vehicleId), {
      boundDeviceId: null, boundAt: null, isLoggedIn: false, lastLogoutAtMs: Date.now(), updatedAt: serverTimestamp(), ...pending,
    });
    cacheClear();
    return { ok: true, reloginQueued: !!pending.reloginNoticePending };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

/**
 * v1.2.21: 관리자 [재로그인 알림] — 로그아웃된 차량에 재로그인 안내 푸시를 1회 예약합니다.
 *  · fcmToken 이 없으면 예약하지 않고 noToken=true 를 돌려줍니다(직접 전화/안내 문자 안내용).
 */
export async function requestReloginNotice(vehicleId) {
  try {
    if (!vehicleId) throw new Error("차량 정보가 없습니다.");
    const snap = await getDoc(doc(db, "vehicles", vehicleId));
    if (!snap.exists()) throw new Error("차량 정보를 찾을 수 없습니다.");
    const d = snap.data();
    // v1.2.31: fcmToken 이 없어도 웹 푸시 구독이 있는 웹앱 차량은 예약 가능
    if (!hasVehiclePushChannel(d)) return { ok: false, noToken: true, message: "푸시 수신 수단(앱 토큰·웹 푸시)이 없어 직접 전화(📞) 또는 안내 문자로 요청해 주세요." };
    if (safeBool(d.isLoggedIn) === true) return { ok: false, alreadyLoggedIn: true, message: "이 차량은 지금 로그인 상태입니다." };
    await updateDoc(doc(db, "vehicles", vehicleId), {
      ...reloginNoticePatch("manual", d), updatedAt: serverTimestamp(),
    });
    return { ok: true, queued: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

/**
 * v1.2.21: 차량 권한 상태(알림·위치) 기록 — 차량 앱(웹)이 로그인·홈 진입·권한 변경 시 호출합니다.
 *  notificationPermission: "granted" | "denied" | "default"  ·  locationPermission: "granted" | "denied" | "prompt"
 * v1.2.22: 위치(GPS)가 허용(granted)으로 바뀌면 대기 중인 [📍 GPS 켜기 알림] 요청을 자동 해제합니다.
 */
export async function updateVehiclePermissions(vehicleId, { notificationPermission, locationPermission } = {}) {
  try {
    if (!vehicleId) return { ok: false };
    const patch = { permissionsUpdatedAt: Date.now(), updatedAt: serverTimestamp() };
    if (notificationPermission) patch.notificationPermission = String(notificationPermission);
    if (locationPermission) patch.locationPermission = String(locationPermission);
    if (locationPermission === "granted") patch.gpsNoticePending = false;
    await updateDoc(doc(db, "vehicles", vehicleId), patch);
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

/**
 * v1.2.23: 차량 앱 버전 기록 — 로그인·홈 진입 시 호출. vehicles/{id}.appVersion · appVersionUpdatedAt.
 *  · 워커(dispatch_pushes.py)가 appVersion 이 최신 버전과 다른 차량에 업데이트 안내 푸시를 보냅니다.
 */
export async function reportVehicleAppVersion(vehicleId) {
  try {
    if (!vehicleId) return { ok: false };
    await updateDoc(doc(db, "vehicles", vehicleId), {
      appVersion: APP_VERSION, appVersionUpdatedAt: Date.now(), updatedAt: serverTimestamp(),
    });
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

/* ---------------- v1.2.23: 긴급 안전 메시지 (urgent_messages) ---------------- */
/** 타이핑 확인 문구 비교 — 모든 공백(띄어쓰기·줄바꿈·탭)을 제거하고 비교 */
export function normalizeUrgentAck(input) {
  return String(input == null ? "" : input).replace(/\s+/g, "");
}
/** ['확인했습니다 안전하게 근무하겠습니다'] 와 일치하는지 (공백 무관) */
export function isUrgentAckValid(input) {
  return normalizeUrgentAck(input) === normalizeUrgentAck(URGENT_ACK_TEXT);
}

export function parseUrgentMessage(id, d) {
  if (!d) return null;
  const rawTargets = (d.targets && typeof d.targets === "object") ? d.targets : {};
  const rawIds = safeStrList(d.targetVehicleIds).map((x) => x.trim()).filter(Boolean);
  const ids = rawIds.length ? rawIds : Object.keys(rawTargets);
  const targets = {};
  for (const vid of ids) {
    const t = (rawTargets[vid] && typeof rawTargets[vid] === "object") ? rawTargets[vid] : {};
    const status = safeStr(t.status) === "acked" ? "acked" : "pending";
    targets[vid] = {
      status, ackedAt: safeLong(t.ackedAt), ackText: safeStr(t.ackText) || "",
      sendCount: Math.max(0, safeLong(t.sendCount) ?? 0), lastSentAt: safeLong(t.lastSentAt) ?? 0,
    };
  }
  const m = {
    id, title: safeStr(d.title) || DEFAULT_URGENT_TITLE, body: safeStr(d.body) || "",
    branchId: safeStr(d.branchId) || "",
    branchIds: safeStrList(d.branchIds).map((x) => x.trim()).filter(Boolean),
    targetVehicleIds: ids, targets,
    createdByName: safeStr(d.createdByName) || "", createdByRole: safeStr(d.createdByRole) || "",
    createdByBranchId: safeStr(d.createdByBranchId) || "",
    createdAt: safeLong(d.createdAt) ?? 0,
    dateKey: safeStr(d.dateKey) || "",
    deleted: safeBool(d.deleted) === true,
    maxSends: Math.max(1, safeLong(d.maxSends) ?? 10),
    intervalMs: Math.max(1000, safeLong(d.intervalMs) ?? 180000),
    // v1.2.24: 확인 방식 — "button"(간편 확인) | "text"(문구 입력). 필드가 없는 기존 문서는 "text" 로 간주
    ackMode: safeStr(d.ackMode) === "button" ? "button" : "text",
  };
  m.totalCount = ids.length;
  m.ackedCount = ids.filter((vid) => targets[vid] && targets[vid].status === "acked").length;
  return m;
}

/**
 * v1.2.23: 긴급 메시지 즉시 발송 — urgent_messages/{msgId} 문서 생성.
 *  · 소팀장: 자기 지사 차량만(규칙이 강제) · 본부/마스터: 전체 차량 선택 가능
 *  · 워커(dispatch_pushes.py · cron-job.org 1분 주기)가 곧바로 1회차 푸시 발송 → 확인 전까지 3분 간격 최대 10회
 */
export async function createUrgentMessage(session, { title, body, targetVehicleIds, branchIds, vehicles, ackMode } = {}) {
  try {
    if (!session || !session.role) throw new Error("로그인 정보가 없습니다.");
    const text = String(body || "").trim();
    if (!text) throw new Error("안전 문구 본문을 입력하세요.");
    if (text.length > 500) throw new Error("안전 문구는 500자 이하로 입력하세요.");
    const ids = [...new Set((Array.isArray(targetVehicleIds) ? targetVehicleIds : []).map((x) => String(x).trim()).filter(Boolean))];
    if (!ids.length) throw new Error("보낼 차량을 1대 이상 선택하세요.");
    const titleText = String(title || "").trim() || DEFAULT_URGENT_TITLE;
    if (titleText.length > 80) throw new Error("제목은 80자 이하로 입력하세요.");
    // v1.2.23: 차량별 소팀(branchId)으로 묶어 소팀마다 문서 1개 생성 — 소팀장은 자기 지사 문서만 조회(규칙: resource.data.branchId == branchOf())
    const vmap = new Map();
    for (const v of (Array.isArray(vehicles) ? vehicles : [])) if (v && v.id) vmap.set(String(v.id), String(v.branchId || "").trim());
    const groups = new Map();
    for (const vid of ids) {
      const bid = vmap.get(vid) || (session.role === "branch_manager" ? (session.branchId || "") : "");
      if (!bid) throw new Error("발송 대상 차량의 소팀 정보를 찾을 수 없습니다.");
      if (session.role === "branch_manager" && session.branchId && bid !== session.branchId) throw new Error("자기 소팀 차량만 발송할 수 있습니다.");
      if (!groups.has(bid)) groups.set(bid, []);
      groups.get(bid).push(vid);
    }
    if (session.role === "branch_manager" && session.branchId && (groups.size !== 1 || !groups.has(session.branchId))) {
      throw new Error("자기 소팀 차량만 발송할 수 있습니다.");
    }
    const now = Date.now();
    const dateKey = kstDateStr(new Date());
    // v1.2.24: 확인 방식 — "button" | "text"(기본값 · 그 외 값은 text 로 안전 처리)
    const ackModeValue = ackMode === "button" ? "button" : "text";
    const createdIds = [];
    for (const [bid, vids] of groups) {
      const targets = {};
      for (const vid of vids) targets[vid] = { status: "pending", ackedAt: null, ackText: null, sendCount: 0, lastSentAt: 0 };
      const data = {
        branchId: bid, branchIds: [bid], targetVehicleIds: vids, targets, title: titleText, body: text,
        createdByName: session.name || "", createdByRole: session.role,
        createdByBranchId: session.branchId || "",
        createdAt: now, dateKey, deleted: false,
        maxSends: URGENT_MAX_SENDS, intervalMs: URGENT_INTERVAL_MS,
        ackMode: ackModeValue,
      };
      const ref = await addDoc(collection(db, "urgent_messages"), data);
      createdIds.push(ref.id);
    }
    return { ok: true, id: createdIds[0], ids: createdIds };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

/** 차량 화면 — 내 소팀(branchId) 문서 중 내 차량이 대상인 긴급 메시지 실시간 구독(미확인 pending 만 cb 로 전달) */
export function observeUrgentMessagesForVehicle(vehicleId, branchId, cb, onError) {
  if (!vehicleId || !branchId) return () => {};
  return onSnapshot(
    query(collection(db, "urgent_messages"), where("branchId", "==", branchId), where("targetVehicleIds", "array-contains", vehicleId)),
    (snap) => {
      let list = [];
      try {
        list = snap.docs.map((d) => parseUrgentMessage(d.id, d.data())).filter(Boolean)
          .filter((m) => !m.deleted && m.targets[vehicleId] && m.targets[vehicleId].status === "pending")
          .sort((a, b) => a.createdAt - b.createdAt);
      } catch {}
      cb(list);
    },
    (err) => { if (onError) onError(err); else console.warn("observeUrgentMessagesForVehicle", err && err.code); }
  );
}

/** 소팀장 — 자기 소팀(branchId == branchId) 긴급 메시지 실시간 구독 → dateKey 로 필터 */
export function observeUrgentMessagesForManager(dateKey, branchId, cb, onError) {
  if (!branchId) return () => {};
  return onSnapshot(
    query(collection(db, "urgent_messages"), where("branchId", "==", branchId)),
    (snap) => {
      let list = [];
      try {
        list = snap.docs.map((d) => parseUrgentMessage(d.id, d.data())).filter(Boolean)
          .filter((m) => !m.deleted && m.dateKey === dateKey)
          .sort((a, b) => b.createdAt - a.createdAt);
      } catch {}
      cb(list);
    },
    (err) => { if (onError) onError(err); else console.warn("observeUrgentMessagesForManager", err && err.code); }
  );
}
/** v1.2.36: 발송 내역 [긴급 발송] 탭 옆 미확인 건수 배지 — 그 날짜 긴급 메시지의 미확인 대상 수 (추가 비용 최소 · 조회 실패 시 0) */
export async function countPendingUrgentOnDate(dateKey, branchId = null) {
  try {
    const base = collection(db, "urgent_messages");
    const qy = branchId
      ? query(base, where("branchId", "==", branchId), where("dateKey", "==", dateKey))
      : query(base, where("dateKey", "==", dateKey));
    const snap = await getDocs(qy);
    let n = 0;
    for (const d of snap.docs) {
      const m = parseUrgentMessage(d.id, d.data());
      if (!m || m.deleted || m.dateKey !== dateKey) continue;
      for (const vid of m.targetVehicleIds) {
        const t = m.targets[vid];
        if (!t || t.status !== "acked") n += 1;
      }
    }
    return n;
  } catch { return 0; }
}

/** 차량 — 확인 완료: 내 차량 대상 상태를 acked · ackedAt · ackText 로 저장(규칙: 본인 것만 허용)
 *  v1.2.24: ackMode === "button" 이면 문구 검증 없이 ackText = "버튼 확인", "text"(기본)는 문구 일치 검증 후 입력 원문 저장 */
export async function ackUrgentMessage(msgId, vehicleId, ackRawInput, ackMode = "text") {
  try {
    if (!msgId || !vehicleId) throw new Error("긴급 메시지 정보가 없습니다.");
    const isButton = ackMode === "button";
    const raw = isButton ? URGENT_ACK_BUTTON_TEXT : String(ackRawInput || "").trim();
    if (!isButton && !isUrgentAckValid(raw)) throw new Error("안내 문구를 정확히 입력해야 [확인 완료]를 누를 수 있습니다.");
    await updateDoc(doc(db, "urgent_messages", msgId), {
      [`targets.${vehicleId}.status`]: "acked",
      [`targets.${vehicleId}.ackedAt`]: Date.now(),
      [`targets.${vehicleId}.ackText`]: raw,
    });
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

/** 관리자·소팀장 — 긴급 메시지 삭제(진행 중인 반복 푸시 즉시 중단) */
export async function deleteUrgentMessage(msgId) {
  try {
    if (!msgId) throw new Error("긴급 메시지 정보가 없습니다.");
    await deleteDoc(doc(db, "urgent_messages", msgId));
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

/**
 * v1.2.22: 관리자 [📍 GPS 켜기 알림] — 위치(GPS)가 꺼진 차량에 GPS 허용 요청 푸시를 1회 예약합니다.
 *  · 알림 허용(granted) + fcmToken 보유 차량만 발송 가능(알림이 꺼진 폰은 푸시 수신 불가).
 *  · gpsNoticePending=true · gpsNoticeAt=now → dispatch_pushes.py 워커가 1회 발송 후 gpsNoticePending=false.
 *  · GPS가 granted 로 바뀌면 차량 앱이 updateVehiclePermissions 에서 자동으로 해제합니다.
 */
export async function requestGpsNotice(vehicleId) {
  try {
    if (!vehicleId) throw new Error("차량 정보가 없습니다.");
    const snap = await getDoc(doc(db, "vehicles", vehicleId));
    if (!snap.exists()) throw new Error("차량 정보를 찾을 수 없습니다.");
    const d = snap.data();
    // v1.2.31: FCM 토큰이 없어도 웹 푸시 구독이 있는 웹앱 PWA 차량은 GPS 켜기 알림을 보낼 수 있습니다.
    const np = safeStr(d.notificationPermission) || "";
    const webReady = hasVehicleWebPush(d);
    const fcmReady = !!String(safeStr(d.fcmToken) || "").trim();
    if (!fcmReady && !webReady) {
      if (np === "denied" || np === "default") return { ok: false, notificationOff: true, message: "알림 권한이 꺼져 푸시를 보낼 수 없습니다. [권한 켜기 안내 복사] 또는 📞 전화로 요청하세요." };
      return { ok: false, noToken: true, message: "푸시 수신 수단(앱 토큰·웹 푸시)이 없어 GPS 켜기 알림을 보낼 수 없습니다. 📞 전화로 요청해 주세요." };
    }
    if (fcmReady && !webReady && np && np !== "granted") return { ok: false, notificationOff: true, message: "알림 권한이 꺼져 푸시를 보낼 수 없습니다. [권한 켜기 안내 복사] 또는 📞 전화로 요청하세요." };
    if (!webReady && np !== "granted") return { ok: false, notificationOff: true, message: "알림 권한이 꺼져 푸시를 보낼 수 없습니다. [권한 켜기 안내 복사] 또는 📞 전화로 요청하세요." };
    const lp = safeStr(d.locationPermission) || "";
    if (lp === "granted") return { ok: false, alreadyGranted: true, message: "이 차량은 이미 위치(GPS)가 허용되어 있습니다." };
    await updateDoc(doc(db, "vehicles", vehicleId), {
      gpsNoticePending: true, gpsNoticeAt: Date.now(), updatedAt: serverTimestamp(),
    });
    return { ok: true, queued: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

/**
 * v1.2.31: 관리자 수동 [🔄 업데이트 알림 보내기] — 구버전 차량에 즉시 업데이트 요청 1회를 예약합니다.
 *  · vehicles/{id}.manualUpdateNoticePending=true · manualUpdateNoticeRequestedAtMs · manualUpdateNoticeRequestedBy 기록
 *  · 스케줄러(dispatch_pushes.py)가 다음 실행(1분 이내)에서 최신 버전(v app_release.latestVersionName) 업데이트 요청을
 *    FCM + 웹 푸시로 1회 즉시 발송하고 manualUpdateNoticePending=false 로 해제합니다.
 *  · 소팀장은 자기 지사 차량만, 본부·마스터는 전체 차량에 요청할 수 있습니다(firestore.rules).
 */
export async function requestManualUpdateNotice(vehicleIds, requestedBy = "") {
  try {
    const ids = (Array.isArray(vehicleIds) ? vehicleIds : [vehicleIds]).map((x) => String(x || "").trim()).filter(Boolean);
    if (!ids.length) return { ok: false, message: "업데이트 알림을 보낼 차량이 없습니다." };
    const by = String(requestedBy || "").trim().slice(0, 40);
    const now = Date.now();
    const batch = writeBatch(db);
    for (const id of ids) {
      batch.update(doc(db, "vehicles", id), {
        manualUpdateNoticePending: true,
        manualUpdateNoticeRequestedAtMs: now,
        manualUpdateNoticeRequestedBy: by,
        updatedAt: serverTimestamp(),
      });
    }
    await batch.commit();
    return { ok: true, queued: ids.length, requestedAtMs: now };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

/* ---------------- 체크리스트 항목 ---------------- */
export async function listTemplates() {
  const snap = await getDocs(collection(db, "checklist_templates"));
  return snap.docs.map((d) => parseChecklistItem(d.id, d.data())).filter(Boolean).sort((a, b) => a.order - b.order);
}
export async function saveTemplate(itemId, textInput, order, active) {
  try {
    const text = String(textInput || "").trim();
    if (!text) throw new Error("항목 내용을 입력하세요.");
    const isNew = !itemId;
    const ref = isNew ? doc(collection(db, "checklist_templates")) : doc(db, "checklist_templates", itemId);
    const data = { text, order: Number(order) || 0, active: !!active, updatedAt: serverTimestamp() };
    if (isNew) data.createdAt = serverTimestamp();
    await setDoc(ref, data, { merge: true });
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}
export async function deleteTemplate(itemId) {
  try {
    if (!itemId) throw new Error("삭제할 항목이 없습니다.");
    await deleteDoc(doc(db, "checklist_templates", itemId));
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}
export async function seedDefaultTemplates() {
  try {
    const snap = await getDocs(collection(db, "checklist_templates"));
    if (!snap.empty) throw new Error("이미 체크리스트 항목이 있습니다.");
    const batch = writeBatch(db);
    DEFAULT_CHECKLIST.forEach((text, i) => {
      batch.set(doc(collection(db, "checklist_templates")), {
        text, order: i + 1, active: true, createdAt: serverTimestamp(), updatedAt: serverTimestamp(),
      });
    });
    await batch.commit();
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

/* ---------------- 날짜별 알림 일정 ---------------- */
const scheduleId = (branchId, date) => `${branchId}_${date}`;
export async function getSchedule(branchId, date) {
  const snap = await getDoc(doc(db, "daily_schedules", scheduleId(branchId, date)));
  return snap.exists() ? parseSchedule(snap.id, snap.data()) : null;
}

/* ---------------- v1.0.8: 스케줄 시작(요청 리스트) ---------------- */
// 같은 날 추가 예약(주간·야간 등) 문서 ID = {branchId}_{date}_{HH:mm} — 첫 예약은 기존 {branchId}_{date} 그대로
const scheduleSlotId = (branchId, date, time) => `${branchId}_${date}_${time}`;
/** 주간(07:00~18:59) / 야간(19:00~06:59) — 배지 표시용 (v1.2.2 기준 변경) */
export function isDaytime(time) { const m = parseMinutes(time); return m != null && m >= 420 && m < 1140; }
/** 하루에 예약이 여러 건일 때 지금 보여 줄 예약 하나 — 발송분 우선, 없으면 가장 가까운 예정, 없으면 첫 예약 */
export function pickScheduleOnDate(list) {
  if (!list || !list.length) return null;
  const sent = list.filter((s) => s.status === "sent").sort((a, b) => (b.sentAt || 0) - (a.sentAt || 0))[0];
  if (sent) return sent;
  const now = nowMinutes();
  const upcoming = list.filter((s) => s.status === "scheduled" && (parseMinutes(s.time) ?? 0) >= now).sort((a, b) => a.time.localeCompare(b.time))[0];
  return upcoming || [...list].sort((a, b) => a.time.localeCompare(b.time))[0];
}
export async function listSchedules(branchId) {
  return cachedQuery(`schedules:branch:${branchId}`, async () => {
    const snap = await getDocs(query(collection(db, "daily_schedules"), where("branchId", "==", branchId)));
    return snap.docs.map((d) => parseSchedule(d.id, d.data())).filter(Boolean);
  });
}
export async function listSchedulesOnDate(branchId, date) {
  return cachedQuery(`schedules:${branchId}:${date}`, async () => {
    const snap = await getDocs(query(collection(db, "daily_schedules"), where("branchId", "==", branchId), where("date", "==", date)));
    return snap.docs.map((d) => parseSchedule(d.id, d.data())).filter(Boolean).sort((a, b) => a.time.localeCompare(b.time));
  });
}
export async function getActiveScheduleOnDate(branchId, date) {
  return pickScheduleOnDate(await listSchedulesOnDate(branchId, date));
}
/** v1.2.5: 지사 알림 일정 실시간 구독 — 관리자가 발송 알림을 [삭제]·변경하면 차량 화면(홈·안전체크)에 새로고침 없이 즉시 반영 */
export function observeSchedules(branchId, cb, onError) {
  if (!branchId) return () => {};
  return onSnapshot(
    query(collection(db, "daily_schedules"), where("branchId", "==", branchId)),
    (snap) => {
      const list = snap.docs.map((d) => parseSchedule(d.id, d.data())).filter(Boolean)
        .sort((a, b) => String(a.date).localeCompare(String(b.date)) || String(a.time).localeCompare(String(b.time)));
      cb(list);
    },
    (err) => { console.warn("observeSchedules", err && err.code); if (onError) onError(err); }
  );
}
/** v1.2.9: 절약 모드 — 펼친 소팀 1곳의 그날 알림 일정만 실시간 구독 */
export function observeSchedulesOfBranchOnDate(branchId, date, cb, onError) {
  if (!branchId || !date) return () => {};
  return onSnapshot(
    query(collection(db, "daily_schedules"), where("branchId", "==", branchId), where("date", "==", date)),
    (snap) => {
      const list = snap.docs.map((d) => parseSchedule(d.id, d.data())).filter(Boolean)
        .sort((a, b) => String(a.time).localeCompare(String(b.time)));
      cb(list);
    },
    (err) => { console.warn("observeSchedulesOfBranchOnDate", err && err.code); if (onError) onError(err); }
  );
}
/** v1.2.6: 전체 지사 알림 일정 실시간 구독 (특정 날짜, 본부·마스터 현황) — 관리자 [삭제]·발송 즉시 반영 */
export function observeSchedulesOnDate(date, cb, onError) {
  if (!date) return () => {};
  return onSnapshot(
    query(collection(db, "daily_schedules"), where("date", "==", date)),
    (snap) => {
      const list = snap.docs.map((d) => parseSchedule(d.id, d.data())).filter(Boolean)
        .sort((a, b) => String(a.time).localeCompare(String(b.time)));
      cb(list);
    },
    (err) => { console.warn("observeSchedulesOnDate", err && err.code); if (onError) onError(err); }
  );
}
/** 스케줄 시작 — 선택한 날짜·시각·안전 문구로 status="scheduled" 예약 등록 (기존 dispatch_pushes.py 와 100% 호환) */
export async function requestSchedule(branchId, date, time, safetyMessages, repeatIntervalMinutes = 5, maxRepeatCount = 6, targetVehicleIds = null) {
  try {
    if (!isValidDate(date)) throw new Error("날짜 형식이 올바르지 않습니다.");
    if (!isValidTime(time)) throw new Error("시각 형식이 올바르지 않습니다. (예: 04:30)");
    const t0 = today();
    if (date < t0) throw new Error("과거 날짜는 선택할 수 없습니다.");
    if (date === t0 && (parseMinutes(time) ?? 0) <= nowMinutes()) throw new Error("오늘은 이미 지난 시각입니다. 더 늦은 시각을 선택하세요.");
    if (repeatIntervalMinutes < 5) throw new Error("재알림 간격은 최소 5분입니다.");
    if (maxRepeatCount < 0 || maxRepeatCount > 12) throw new Error("최대 재알림 횟수는 0~12회 사이로 정하세요.");
    const messages = normalizeSafetyMessages(safetyMessages);
    if (!messages.length) throw new Error("안전 문구를 최소 1개 입력하세요.");
    // v1.2.7: 관리자가 체크한 차량 ID 배열(1대 이상 필수). null 이면 기존 호환(전체) — 보통은 체크된 배열이 저장됩니다.
    const targetIds = normalizeTargetVehicleIds(targetVehicleIds) || [];
    const legacyId = scheduleId(branchId, date);
    const legacy = await getSchedule(branchId, date).catch(() => null);
    let targetId;
    if (!legacy) targetId = legacyId;
    else if (legacy.time === time) {
      if (legacy.status === "sent") throw new Error(`같은 날짜·시각(${date} ${time})에 이미 발송된 예약이 있습니다. 다른 시각을 선택하세요.`);
      targetId = legacyId;
    } else {
      const slotId = scheduleSlotId(branchId, date, time);
      const slotSnap = await getDoc(doc(db, "daily_schedules", slotId)).catch(() => null);
      if (slotSnap && slotSnap.exists()) {
        const slot = parseSchedule(slotSnap.id, slotSnap.data());
        throw new Error(slot && slot.status === "sent"
          ? `같은 날짜·시각(${date} ${time})에 이미 발송된 예약이 있습니다. 다른 시각을 선택하세요.`
          : `이미 같은 날짜·시각(${date} ${time})에 예약이 있습니다. 아래 요청 리스트에서 취소 후 다시 등록하세요.`);
      }
      targetId = slotId;
    }
    await setDoc(doc(db, "daily_schedules", targetId), {
      branchId, date, time, mode: "manual", rangeStart: null, rangeEnd: null, safetyMessages: messages,
      targetVehicleIds: targetIds,
      repeatIntervalMinutes, maxRepeatCount, repeatCount: 0, status: "scheduled", sentAt: null, sentCount: null,
      createdAt: serverTimestamp(), updatedAt: serverTimestamp(),
    });
    cacheClear();
    return { ok: true, id: targetId, targetVehicleIds: targetIds };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}
/** v1.2.4: 예약 취소·삭제 — 예정(status=scheduled)은 [취소], 발송 완료·놓침 포함 모든 상태는 [삭제]로 지울 수 있습니다. */
export async function deleteSchedule(schedule) {
  try {
    if (!schedule || !schedule.id) throw new Error("예약 정보가 없습니다.");
    await deleteDoc(doc(db, "daily_schedules", schedule.id));
    cacheClear();
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

export async function saveSchedule(branchId, date, time, mode, safetyMessages, repeatIntervalMinutes = 5, maxRepeatCount = 6) {
  try {
    if (!isValidDate(date)) throw new Error("날짜 형식이 올바르지 않습니다.");
    if (!isValidTime(time)) throw new Error("시각 형식이 올바르지 않습니다. (예: 04:30)");
    if (repeatIntervalMinutes < 5) throw new Error("재알림 간격은 최소 5분입니다. (GitHub Actions 무료 Cron 최소 주기)");
    if (maxRepeatCount < 0 || maxRepeatCount > 12) throw new Error("최대 재알림 횟수는 0~12회 사이로 정하세요.");
    const messages = normalizeSafetyMessages(safetyMessages);
    await setDoc(doc(db, "daily_schedules", scheduleId(branchId, date)), {
      branchId, date, time, mode, rangeStart: null, rangeEnd: null, safetyMessages: messages,
      repeatIntervalMinutes, maxRepeatCount, repeatCount: 0, status: "scheduled", sentAt: null, sentCount: null,
      createdAt: serverTimestamp(), updatedAt: serverTimestamp(),
    });
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

export async function saveScheduleBatch(branchIds, date, time, safetyMessages, repeatIntervalMinutes = 5, maxRepeatCount = 6) {
  try {
    const targets = [...new Set((branchIds || []).map((s) => String(s).trim()).filter(Boolean))];
    if (!targets.length) throw new Error("발송 대상 소팀을 1개 이상 선택하세요.");
    if (!isValidDate(date)) throw new Error("날짜 형식이 올바르지 않습니다.");
    if (!isValidTime(time)) throw new Error("시각 형식이 올바르지 않습니다. (예: 04:30)");
    if (date === today() && (parseMinutes(time) || 0) <= nowMinutes()) {
      throw new Error("오늘은 이미 지난 시각입니다. 더 늦은 시각을 선택하거나 내일 날짜를 선택하세요.");
    }
    if (repeatIntervalMinutes < 5) throw new Error("재알림 간격은 최소 5분입니다.");
    if (maxRepeatCount < 0 || maxRepeatCount > 12) throw new Error("최대 재알림 횟수는 0~12회 사이로 정하세요.");
    const messages = normalizeSafetyMessages(safetyMessages);
    const succeeded = [], failed = [];
    for (const branchId of targets) {
      try {
        const existing = await getSchedule(branchId, date).catch(() => null);
        if (existing && existing.status === "sent") { failed.push([branchId, "이미 발송 완료된 날짜입니다."]); continue; }
        await setDoc(doc(db, "daily_schedules", scheduleId(branchId, date)), {
          branchId, date, time, mode: "manual", rangeStart: null, rangeEnd: null, safetyMessages: messages,
          repeatIntervalMinutes, maxRepeatCount, repeatCount: 0, status: "scheduled", sentAt: null, sentCount: null,
          createdAt: serverTimestamp(), updatedAt: serverTimestamp(),
        });
        succeeded.push(branchId);
      } catch (e) { failed.push([branchId, routeError(e)]); }
    }
    return { ok: true, succeeded, failed };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

export async function generateRandomSchedules(branchId, startTime, endTime, fromDate, daysCount, safetyMessages, repeatIntervalMinutes = 5, maxRepeatCount = 6, targetVehicleIds = null) {
  try {
    const s = parseMinutes(startTime), e = parseMinutes(endTime);
    if (s == null || e == null) throw new Error("시간 형식이 올바르지 않습니다.");
    if (s > e) throw new Error("시작 시각이 종료 시각보다 늦습니다.");
    if (e - s < 1) throw new Error("랜덤 시각을 만들려면 시간 범위를 2분 이상으로 넓혀 주세요.");
    if (!isValidDate(fromDate)) throw new Error("날짜 형식이 올바르지 않습니다.");
    const messages = normalizeSafetyMessages(safetyMessages);
    // v1.2.7: 랜덤 자동 생성도 체크된 대상 차량(1대 이상)에게만 발송 — null 이면 기존 호환(전체)
    const targetIds = normalizeTargetVehicleIds(targetVehicleIds) || [];
    const t0 = today(), nowMin = nowMinutes();
    let prevTime = null;
    try { const prev = await getSchedule(branchId, minusDay(fromDate)); prevTime = prev ? prev.time : null; } catch {}
    const created = [];
    const batch = writeBatch(db);
    let writes = 0;
    for (let i = 0; i < daysCount; i++) {
      const date = plusDays(fromDate, i);
      let existing = null;
      try { existing = await getSchedule(branchId, date); } catch {}
      if (existing && existing.status === "sent") { prevTime = existing.time; continue; }
      const lo = date === t0 ? Math.max(s, nowMin + 5) : s;
      if (lo > e) { prevTime = existing ? existing.time : prevTime; continue; }
      const rnd = () => Math.floor(Math.random() * (e - lo + 1)) + lo;
      const taken = new Set([prevTime, existing ? existing.time : null].filter(Boolean));
      let candidate = rnd(), tries = 0;
      while (taken.has(formatMinutes(candidate)) && tries < 40) { candidate = rnd(); tries++; }
      if (taken.has(formatMinutes(candidate))) candidate = candidate >= e ? lo : candidate + 1;
      const t = formatMinutes(candidate); prevTime = t;
      // v1.0.8: 그날 예약이 이미 있으면 기존 문서를 덮지 않고 추가 슬롯 ID({branchId}_{date}_{HH:mm})에 저장
      const docId = !existing ? scheduleId(branchId, date) : scheduleSlotId(branchId, date, t);
      batch.set(doc(db, "daily_schedules", docId), {
        branchId, date, time: t, mode: "random", rangeStart: startTime, rangeEnd: endTime, safetyMessages: messages,
        targetVehicleIds: targetIds,
        repeatIntervalMinutes: Math.max(5, repeatIntervalMinutes), maxRepeatCount: Math.min(12, Math.max(0, maxRepeatCount)),
        repeatCount: 0, status: "scheduled", sentAt: null, sentCount: null, createdAt: serverTimestamp(), updatedAt: serverTimestamp(),
      });
      writes++;
      created.push({ date, time: t });
    }
    if (writes > 0) { await batch.commit(); cacheClear(); }
    if (!created.length) throw new Error("생성한 일정이 없습니다. 오늘은 남은 시간이 없거나 모든 날짜가 이미 발송되었습니다.");
    return { ok: true, created };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

/* ---------------- 제출 ---------------- */
const submissionId = (branchId, date, vehicleId) => `${branchId}_${date}_${vehicleId}`;
export async function getSubmission(branchId, date, vehicleId) {
  const snap = await getDoc(doc(db, "submissions", submissionId(branchId, date, vehicleId)));
  return snap.exists() ? parseSubmission(snap.id, snap.data()) : null;
}
export async function listVehicleSubmissions(branchId, vehicleId, maxCount = 14) {
  return cachedQuery(`subs:vehicle:${branchId}:${vehicleId}:${maxCount}`, async () => {
    const snap = await getDocs(query(collection(db, "submissions"), where("branchId", "==", branchId), where("vehicleId", "==", vehicleId)));
    return snap.docs.map((d) => parseSubmission(d.id, d.data())).filter(Boolean).sort((a, b) => b.date.localeCompare(a.date)).slice(0, maxCount);
  });
}
export async function listSubmissionsOfBranchOnDate(branchId, date) {
  return cachedQuery(`subs:branch:${branchId}:${date}`, async () => {
    const snap = await getDocs(query(collection(db, "submissions"), where("branchId", "==", branchId), where("date", "==", date)));
    return snap.docs.map((d) => parseSubmission(d.id, d.data())).filter(Boolean);
  });
}
/** v1.2.6: 지사 제출 실시간 구독 (특정 날짜) — 오늘 현황의 X / N회·회차 배지 즉시 갱신 */
export function observeSubmissionsOfBranchOnDate(branchId, date, cb, onError) {
  if (!branchId || !date) return () => {};
  return onSnapshot(
    query(collection(db, "submissions"), where("branchId", "==", branchId), where("date", "==", date)),
    (snap) => cb(snap.docs.map((d) => parseSubmission(d.id, d.data())).filter(Boolean)),
    (err) => { console.warn("observeSubmissionsOfBranchOnDate", err && err.code); if (onError) onError(err); }
  );
}
export async function listSubmissionsOnDate(date) {
  return cachedQuery(`subs:date:${date}`, async () => {
    const snap = await getDocs(query(collection(db, "submissions"), where("date", "==", date)));
    return snap.docs.map((d) => parseSubmission(d.id, d.data())).filter(Boolean);
  });
}
/** v1.2.6: 전체 제출 실시간 구독 (특정 날짜, 본부·마스터 현황) */
export function observeSubmissionsOnDate(date, cb, onError) {
  if (!date) return () => {};
  return onSnapshot(
    query(collection(db, "submissions"), where("date", "==", date)),
    (snap) => cb(snap.docs.map((d) => parseSubmission(d.id, d.data())).filter(Boolean)),
    (err) => { console.warn("observeSubmissionsOnDate", err && err.code); if (onError) onError(err); }
  );
}

/* ---------------- v1.1.0: 알림 회차별 제출 ---------------- */
/** 그날 첫 예약 문서 ID (기존 하루 1건 제출 문서와 호환) */
export const legacyScheduleIdOf = (branchId, date) => `${branchId}_${date}`;
/**
 * 회차(스케줄 문서)에 대한 제출 문서 ID
 *  - 그날 첫 예약({branchId}_{date}) → 기존 하루 1건 문서 {branchId}_{date}_{vehicleId}
 *  - 추가 예약({branchId}_{date}_{HH:mm}) → {branchId}_{date}_{HHmm}_{vehicleId}
 */
export function roundSubmissionDocId(branchId, date, vehicleId, schedule) {
  const legacyId = legacyScheduleIdOf(branchId, date);
  if (!schedule || !schedule.id || schedule.id === legacyId) return submissionId(branchId, date, vehicleId);
  return `${branchId}_${date}_${String(schedule.time || "").replace(":", "")}_${vehicleId}`;
}
export async function listVehicleSubmissionsOnDate(branchId, vehicleId, date) {
  const snap = await getDocs(query(collection(db, "submissions"),
    where("branchId", "==", branchId), where("vehicleId", "==", vehicleId), where("date", "==", date)));
  return snap.docs.map((d) => parseSubmission(d.id, d.data())).filter(Boolean);
}
/** v1.2.18: 제출이 ‘현재 살아 있는 이 스케줄’의 제출인지 엄격 판정 (Kotlin SafetyRepository.submissionMatchesSchedule 과 동일 규칙)
 *  - submission.scheduleId 가 스케줄 id 와 정확히 일치해야 함(없거나 다른 id = 구 제출·삭제된 회차 → 제외)
 *  - scheduledTime 이 있으면 스케줄 시각과 같아야 함
 *  - 스케줄이 다시 만들어진 시각(createdAt)보다 이전에 제출된 것이면 예전(삭제된) 회차의 제출로 보고 제외
 *    (하루 첫 예약 문서 ID {branchId}_{date} 는 삭제 후 같은 날 다시 만들면 재사용되기 때문) */
export function submissionMatchesSchedule(sub, sc) {
  if (!sub || !sc) return false;
  if (!sub.scheduleId || sub.scheduleId !== sc.id) return false;
  const st = sub.scheduledTime;
  if (st && sc.time && st !== sc.time) return false;
  const created = sc.createdAt;
  if (created && created > 0 && sub.submittedAt && sub.submittedAt > 0 && sub.submittedAt < created) return false;
  return true;
}
/** 오늘(그날) 스케줄과 내 제출을 짝지어 회차 목록으로 만든다 (Android buildVehicleRounds 와 동일 규칙) */
export function buildVehicleRounds(branchId, date, vehicleId, schedules, submissions) {
  const legacyId = legacyScheduleIdOf(branchId, date);
  const used = new Set();
  const out = [];
  const mk = (schedule, submission, docId, messages, isLegacySlot) => {
    const time = (schedule && schedule.time) || (submission && submission.scheduledTime) || "";
    const first = (messages && messages[0]) || "";
    const extra = (messages ? messages.length : 0) - 1;
    const isSent = !!(schedule && (schedule.isSent || submission))
      || !!submission;
    return {
      key: docId, docId, schedule, submission, messages, isLegacySlot, time,
      summary: extra > 0 ? `${first} 외 ${extra}건` : first,
      isSubmitted: !!submission,
      isSent: isSent || !!(schedule && (schedule.isSent || schedule.isMissed)),
      isMissed: !!(schedule && schedule.isMissed && !submission),
    };
  };
  for (const sc of [...(schedules || [])].sort((a, b) => String(a.time).localeCompare(String(b.time)))) {
    // v1.2.7: 발송 대상 차량이 지정된 스케줄은 체크된 차량에게만 회차로 잡힌다 (제외 차량 화면·X/N회 집계에서 빠짐)
    if (!scheduleTargetsVehicle(sc, vehicleId)) continue;
    const isLegacy = sc.id === legacyId;
    const docId = roundSubmissionDocId(branchId, date, vehicleId, sc);
    // v1.2.18: scheduleId 엄격 매칭만 인정 — 예전 ‘하루 1건 문서’ fallback 제거
    const sub = (submissions || []).find((s) => !used.has(s.id) && submissionMatchesSchedule(s, sc)) || null;
    if (sub) used.add(sub.id);
    const msgs = (sc.safetyMessages && sc.safetyMessages.length) ? sc.safetyMessages
      : ((sub && sub.safetyMessages && sub.safetyMessages.length) ? sub.safetyMessages : [...DEFAULT_SAFETY_MESSAGES]);
    out.push(mk(sc, sub || null, docId, msgs, isLegacy));
  }
  for (const sub of [...(submissions || [])].filter((s) => !used.has(s.id)).sort((a, b) => (a.submittedAt || 0) - (b.submittedAt || 0))) {
    const msgs = (sub.safetyMessages && sub.safetyMessages.length) ? sub.safetyMessages : [...DEFAULT_SAFETY_MESSAGES];
    out.push(mk(null, sub, sub.id, msgs, sub.id === legacyId));
  }
  return out;
}
/** 홈 화면 대표 회차: 미제출인 발송분(가장 최근) → 발송분 중 가장 최근 → 가까운 예정 → 첫 회차 */
export function pickCurrentRound(rounds) {
  if (!rounds || !rounds.length) return null;
  const sent = rounds.filter((r) => r.isSent || r.isSubmitted);
  const unsubmittedSent = sent.filter((r) => !r.isSubmitted)
    .sort((a, b) => ((b.schedule && b.schedule.sentAt) || 0) - ((a.schedule && a.schedule.sentAt) || 0))[0];
  if (unsubmittedSent) return unsubmittedSent;
  if (sent.length) {
    return [...sent].sort((a, b) => (((b.schedule && b.schedule.sentAt) || (b.submission && b.submission.submittedAt)) || 0) - (((a.schedule && a.schedule.sentAt) || (a.submission && a.submission.submittedAt)) || 0))[0];
  }
  const now = nowMinutes();
  const upcoming = rounds.filter((r) => r.schedule && r.schedule.status === "scheduled" && (parseMinutes(r.schedule.time) ?? 0) >= now)
    .sort((a, b) => (parseMinutes(a.schedule.time) ?? 0) - (parseMinutes(b.schedule.time) ?? 0))[0];
  return upcoming || [...rounds].sort((a, b) => String(a.time).localeCompare(String(b.time)))[0];
}

export async function submitChecklist(session, payload) {
  try {
    const branchId = session.branchId, vehicleId = session.vehicleId;
    if (!branchId || !vehicleId) throw new Error("소속 지사/차량 정보가 없습니다.");
    const worker = String(payload.workerName || "").trim();
    if (!worker) throw new Error("BP근무자 이름을 입력해야 제출할 수 있습니다.");
    if (worker.length > 30) throw new Error("BP근무자 이름이 너무 깁니다.");
    const msgs = payload.safetyMessages || [];
    if (!msgs.length) throw new Error("안전 문구가 없습니다.");
    if (msgs.length > MAX_SAFETY_MESSAGES) throw new Error(`안전 문구는 최대 ${MAX_SAFETY_MESSAGES}개까지입니다.`);
    const indices = [...new Set(payload.checkedMessageIndices || [])].filter((i) => Number.isInteger(i) && i >= 0 && i < msgs.length).sort((a, b) => a - b);
    if (indices.length !== msgs.length) throw new Error("모든 안전 문구를 체크해야 제출할 수 있습니다.");
    const normalizedConfirm = String(payload.confirmText || "").replace(/\s/g, "");
    if (normalizedConfirm !== CONFIRM_TEXT) throw new Error(`정확히 '${CONFIRM_TEXT}'를 입력해야 제출할 수 있습니다.`);
    const weather = String(payload.weather || "").trim();
    if (!weather) throw new Error("오늘의 날씨·환경을 선택하세요.");
    const photo = payload.photoBase64 && payload.photoBase64.trim() ? payload.photoBase64 : null;
    if (PHOTO_REQUIRED_WEATHERS.includes(weather) && !photo) throw new Error(`${weather} 선택 시 현장 사진을 촬영해 첨부해야 제출할 수 있습니다.`);
    if (photo && photo.length > MAX_PHOTO_BASE64_CHARS) throw new Error("사진 용량이 너무 큽니다. 다시 촬영하거나 더 작은 사진을 선택하세요.");
    const ref0 = payload.date, legacyId = legacyScheduleIdOf(branchId, ref0);
    const effectiveScheduleId = (payload.scheduleId && String(payload.scheduleId).trim()) || legacyId;
    const isSlotRound = effectiveScheduleId !== legacyId;
    if (isSlotRound && !/^\d{2}:\d{2}$/.test(String(payload.scheduledTime || ""))) {
      throw new Error("알림 시각 정보가 없어 제출할 수 없습니다. 화면을 새로고침 후 다시 시도하세요.");
    }
    const docId = isSlotRound
      ? `${branchId}_${ref0}_${String(payload.scheduledTime).replace(":", "")}_${vehicleId}`
      : submissionId(branchId, ref0, vehicleId);
    const ref = doc(db, "submissions", docId);
    await setDoc(ref, {
      branchId, vehicleId, callsign: payload.callsign, driverName: payload.driverName ?? null, date: payload.date,
      checkedItemIds: payload.checkedItemIds || [], checkedItems: payload.checkedItems || [], memo: String(payload.memo || "").trim(),
      safetyMessages: msgs, checkedMessageIndices: indices, safetyMessageChecked: true, confirmText: CONFIRM_TEXT,
      scheduledTime: payload.scheduledTime ?? null, scheduleId: effectiveScheduleId,
      submittedAt: Date.now(), weather, photoBase64: photo, workerName: worker,
    }, { merge: true });
    await updateDoc(doc(db, "vehicles", vehicleId), { workerName: worker, updatedAt: serverTimestamp() }).catch(() => {});
    cacheClear();
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

/* ---------------- 안전 문구 템플릿 ---------------- */
export async function listSafetyTemplates() {
  const snap = await getDocs(collection(db, "safety_templates"));
  const custom = snap.docs.map((d) => parseSafetyTemplate(d.id, d.data())).filter(Boolean).sort((a, b) => a.order - b.order);
  return [...BUILT_IN_SAFETY_TEMPLATES.map((t) => ({ ...t, builtIn: true })), ...custom];
}
export async function saveSafetyTemplate(titleInput, messagesInput) {
  try {
    const title = String(titleInput || "").trim();
    if (!title) throw new Error("템플릿 이름을 입력하세요. (예: 폭설, 한파)");
    if (title.length > 30) throw new Error("템플릿 이름이 너무 깁니다.");
    const messages = (messagesInput || []).map((s) => s.trim()).filter(Boolean).slice(0, MAX_SAFETY_MESSAGES);
    if (!messages.length) throw new Error("저장할 안전 문구가 없습니다.");
    const existing = (await getDocs(collection(db, "safety_templates"))).size;
    await addDoc(collection(db, "safety_templates"), { title, messages, order: existing + 1, createdAt: serverTimestamp(), updatedAt: serverTimestamp() });
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}
export async function deleteSafetyTemplate(templateId) {
  try {
    if (templateId.startsWith("builtin_")) throw new Error("기본 제공 템플릿은 삭제할 수 없습니다.");
    await deleteDoc(doc(db, "safety_templates", templateId));
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

/* ---------------- 배포 링크 / 발송 로그 ---------------- */
export async function getApkDownloadUrl() {
  try {
    const s = await getDoc(doc(db, "system_config", "app_distribution"));
    const url = s.exists() ? (safeStr(s.data().apkDownloadUrl) || "").trim() : "";
    if (/^https?:\/\//.test(url)) return url;
  } catch {}
  try {
    const s = await getDoc(doc(db, "system_config", "app_release"));
    const url = s.exists() ? (safeStr(s.data().apkDownloadUrl) || "").trim() : "";
    if (/^https?:\/\//.test(url)) return url;
  } catch {}
  return DEFAULT_APK_DOWNLOAD_URL;
}
export async function saveApkDownloadUrl(urlInput) {
  try {
    const url = String(urlInput || "").trim();
    if (url && !/^http/.test(url)) throw new Error("다운로드 링크는 http 또는 https 로 시작해야 합니다.");
    await setDoc(doc(db, "system_config", "app_distribution"), { apkDownloadUrl: url, updatedAt: serverTimestamp() }, { merge: true });
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}
export async function listPushLogs(maxCount = 30) {
  const snap = await getDocs(query(collection(db, "push_logs"), orderBy("sentAtMs", "desc"), qLimit(maxCount)));
  return snap.docs.map((d) => parsePushLog(d.id, d.data())).filter(Boolean);
}

/* ---------------- 푸시 수신 기록 ---------------- */
const receiptId = (date, branchId, vehicleId) => `${date}_${branchId}_${vehicleId}`;
export async function listPushReceiptsOnDate(date) {
  return cachedQuery(`receipts:date:${date}`, async () => {
    const snap = await getDocs(query(collection(db, "push_receipts"), where("date", "==", date)));
    return snap.docs.map((d) => parsePushReceipt(d.id, d.data())).filter(Boolean);
  });
}
/** v1.2.6: 푸시 수신 기록 실시간 구독 (특정 날짜, 본부·마스터 현황) */
export function observePushReceiptsOnDate(date, cb, onError) {
  if (!date) return () => {};
  return onSnapshot(
    query(collection(db, "push_receipts"), where("date", "==", date)),
    (snap) => cb(snap.docs.map((d) => parsePushReceipt(d.id, d.data())).filter(Boolean)),
    (err) => { console.warn("observePushReceiptsOnDate", err && err.code); if (onError) onError(err); }
  );
}
/** v1.2.8: 지사 범위 푸시 수신 기록 — 소팀장 오늘 현황(규칙상 같은 지사만 목록 조회 허용) */
export async function listPushReceiptsOfBranchOnDate(branchId, date) {
  return cachedQuery(`receipts:branch:${branchId}:${date}`, async () => {
    const snap = await getDocs(query(collection(db, "push_receipts"), where("branchId", "==", branchId), where("date", "==", date)));
    return snap.docs.map((d) => parsePushReceipt(d.id, d.data())).filter(Boolean);
  });
}
/** v1.2.8: 지사 범위 푸시 수신 기록 실시간 구독 — 소팀장 오늘 현황 */
export function observePushReceiptsOfBranchOnDate(branchId, date, cb, onError) {
  if (!branchId || !date) return () => {};
  return onSnapshot(
    query(collection(db, "push_receipts"), where("branchId", "==", branchId), where("date", "==", date)),
    (snap) => cb(snap.docs.map((d) => parsePushReceipt(d.id, d.data())).filter(Boolean)),
    (err) => { console.warn("observePushReceiptsOfBranchOnDate", err && err.code); if (onError) onError(err); }
  );
}
export async function getPushReceipt(date, branchId, vehicleId) {
  const snap = await getDoc(doc(db, "push_receipts", receiptId(date, branchId, vehicleId)));
  return snap.exists() ? parsePushReceipt(snap.id, snap.data()) : null;
}
export async function recordPushReceipt(session, date, scheduledTime, source, opened = false) {
  try {
    if (!session || session.role !== "vehicle" || !session.branchId || !session.vehicleId) return { ok: false };
    if (!isValidDate(date)) throw new Error("날짜 형식이 올바르지 않습니다.");
    const ref = doc(db, "push_receipts", receiptId(date, session.branchId, session.vehicleId));
    let snap = null;
    try { snap = await getDoc(ref); } catch { snap = null; }
    const now = Date.now();
    if (!snap || !snap.exists()) {
      const data = {
        date, branchId: session.branchId, vehicleId: session.vehicleId, callsign: session.name,
        scheduledTime: scheduledTime || "", receivedAtMs: now, receivedAt: serverTimestamp(), source, updatedAt: serverTimestamp(),
      };
      if (opened) data.openedAtMs = now;
      try { await setDoc(ref, data); }
      catch {
        // 이미 문서가 있는데 읽기가 막힌 경우 → update 로 보강
        const updates = { receivedAtMs: now, receivedAt: serverTimestamp(), source, updatedAt: serverTimestamp() };
        if (opened) updates.openedAtMs = now;
        await updateDoc(ref, updates);
      }
    } else {
      const d = snap.data();
      const updates = { updatedAt: serverTimestamp() };
      let changed = false;
      if (safeLong(d.receivedAtMs) == null) { updates.receivedAtMs = now; updates.receivedAt = serverTimestamp(); updates.source = source; changed = true; }
      if (opened && safeLong(d.openedAtMs) == null) { updates.openedAtMs = now; changed = true; }
      if (changed) await updateDoc(ref, updates);
    }
    cacheClear();
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

/* ---------------- v1.2.32: 오늘안전다짐 (safety_pledges) ----------------
 *  · 문서 ID = {branchId}_{vehicleId}_{shiftDate}_{shift} (결정적 ID → 차량 진입 시 getDoc 1 read)
 *  · 차량(BP)은 본인 문서 읽기/생성만 가능(수정·삭제·타 차량 차단 — firestore.rules)
 *  · 소팀장은 자기 branchId 읽기, 본부·마스터는 전체 읽기 */
export async function getSafetyPledge(branchId, vehicleId, shiftDate, shift) {
  const id = pledgeDocId(branchId, vehicleId, shiftDate, shift);
  const snap = await getDoc(doc(db, PLEDGE_COLLECTION, id));
  return snap.exists() ? parsePledge(snap.id, snap.data()) : null;
}
/** 차량(BP) 오늘안전다짐 제출 — 입력 검증 후 결정적 ID 문서 생성(1 write) */
export async function submitSafetyPledge({ branchId, vehicleId, callsign, round, workerName, text }) {
  const nameV = validatePledgeName(workerName);
  if (!nameV.ok) return { ok: false, message: nameV.message };
  const textV = validatePledgeText(text);
  if (!textV.ok) return { ok: false, message: textV.message };
  if (!round || !round.shiftDate || (round.shift !== "day" && round.shift !== "night")) return { ok: false, message: "교대 시간 정보를 확인하지 못했습니다. 잠시 후 다시 시도해 주세요." };
  const id = pledgeDocId(branchId, vehicleId, round.shiftDate, round.shift);
  const data = {
    branchId, vehicleId, callsign: String(callsign || ""), shiftDate: round.shiftDate, shift: round.shift,
    workerName: nameV.value, text: textV.value, status: round.status,
    createdAtMs: Date.now(), appVersion: APP_VERSION,
  };
  try {
    await setDoc(doc(db, PLEDGE_COLLECTION, id), data);
    cacheClear();
    return { ok: true, pledge: Object.assign({ id }, data) };
  } catch (e) {
    // 같은 회차 문서가 이미 있으면(다른 기기·재시도) 생성은 거부되지만 이미 제출된 것이므로 성공으로 안내
    try {
      const snap = await getDoc(doc(db, PLEDGE_COLLECTION, id));
      if (snap.exists()) return { ok: true, pledge: parsePledge(snap.id, snap.data()), already: true };
    } catch {}
    return { ok: false, message: routeError(e) };
  }
}
function parsePledgeDocs(snap) {
  return snap.docs.map((d) => parsePledge(d.id, d.data())).filter(Boolean);
}
export async function listPledgesOnDate(date) {
  if (!date) return [];
  return cachedQuery(`pledges:date:${date}`, async () => {
    const snap = await getDocs(query(collection(db, PLEDGE_COLLECTION), where("shiftDate", "==", date)));
    return parsePledgeDocs(snap);
  });
}
export async function listPledgesOfBranchOnDate(branchId, date) {
  if (!branchId || !date) return [];
  return cachedQuery(`pledges:branch:${branchId}:${date}`, async () => {
    const snap = await getDocs(query(collection(db, PLEDGE_COLLECTION), where("branchId", "==", branchId), where("shiftDate", "==", date)));
    return parsePledgeDocs(snap);
  });
}
/** v1.2.32: 오늘안전다짐 실시간 구독 (본부·마스터 — 그 날짜 전체) */
export function observePledgesOnDate(date, cb, onError) {
  if (!date) return () => {};
  return onSnapshot(
    query(collection(db, PLEDGE_COLLECTION), where("shiftDate", "==", date)),
    (snap) => cb(parsePledgeDocs(snap)),
    (err) => { console.warn("observePledgesOnDate", err && err.code); if (onError) onError(err); }
  );
}
/** v1.2.32: 오늘안전다짐 실시간 구독 (소팀장 — 자기 지사 · 본부/마스터 절약 모드의 펼친 소팀) */
export function observePledgesOfBranchOnDate(branchId, date, cb, onError) {
  if (!branchId || !date) return () => {};
  return onSnapshot(
    query(collection(db, PLEDGE_COLLECTION), where("branchId", "==", branchId), where("shiftDate", "==", date)),
    (snap) => cb(parsePledgeDocs(snap)),
    (err) => { console.warn("observePledgesOfBranchOnDate", err && err.code); if (onError) onError(err); }
  );
}

/* ---------------- CSV용 하루치 데이터 ---------------- */
export async function loadCsvDayData(date, branches, onlyBranchId = null) {
  const targetBranches = onlyBranchId ? branches.filter((b) => b.id === onlyBranchId) : branches;
  const scheduleMap = new Map();
  // v1.2.29: 하루에 여러 회차(주간·야간 등)가 있을 수 있어 그날 전체 회차 목록도 함께 — CSV 회차별 행에 사용
  const scheduleLists = new Map();
  for (const b of targetBranches) {
    try {
      const list = await listSchedulesOnDate(b.id, date);
      scheduleLists.set(b.id, list);
      scheduleMap.set(b.id, pickScheduleOnDate(list));
    } catch { scheduleLists.set(b.id, []); scheduleMap.set(b.id, null); }
  }
  let submissions = [];
  try { submissions = onlyBranchId ? await listSubmissionsOfBranchOnDate(onlyBranchId, date) : await listSubmissionsOnDate(date); } catch {}
  let receipts = [];
  try {
    const qy = onlyBranchId
      ? query(collection(db, "push_receipts"), where("branchId", "==", onlyBranchId), where("date", "==", date))
      : query(collection(db, "push_receipts"), where("date", "==", date));
    const snap = await getDocs(qy);
    receipts = snap.docs.map((d) => parsePushReceipt(d.id, d.data())).filter(Boolean);
  } catch {}
  // v1.1.1: 안전 뉴스 시청 기록(건/회) — CSV '안전뉴스 시청(건/회)' 열
  let newsViews = [];
  try {
    const qy = onlyBranchId
      ? query(collection(db, "news_views"), where("branchId", "==", onlyBranchId), where("date", "==", date))
      : query(collection(db, "news_views"), where("date", "==", date));
    const snap = await getDocs(qy);
    newsViews = snap.docs.map((d) => parseNewsView(d.id, d.data())).filter(Boolean);
  } catch {}
  return { date, schedules: scheduleMap, scheduleLists, submissions, receipts, newsViews };
}

/* ---------------- 오늘의 안전 뉴스 (system_config/safety_news — 공개 읽기) ---------------- */
export async function getSafetyNews() {
  try {
    const snap = await getDoc(doc(db, "system_config", "safety_news"));
    return snap.exists() ? parseSafetyNews(snap.data()) : null;
  } catch { return null; }
}

/* ---------------- v1.2.25: 중대재해 알림 조회 (로그인한 차량·관리자 모두 읽기 가능 · 쓰기는 서버만) ---------------- */
export async function getMajorDisasterAlerts() {
  const snap = await getDoc(doc(db, "system_config", "major_disaster_alerts"));
  return snap.exists() ? parseMajorDisasterAlerts(snap.data()) : { alerts: [], latestAlertId: "", updatedAt: 0 };
}

/* ---------------- v1.2.25: 중대재해 알림 (system_config/major_disaster_alerts) ---------------- */
export function parseMajorDisasterAlerts(d) {
  if (!d) return null;
  const raw = Array.isArray(d.alerts) ? d.alerts : [];
  const alerts = raw.map((m) => {
    if (!m || typeof m !== "object") return null;
    const title = safeStr(m.title) || "";
    if (!title) return null;
    return {
      id: safeStr(m.id) || "", title,
      date: safeStr(m.date) || "",
      region: safeStr(m.region) || "",
      industry: safeStr(m.industry) || "",
      accidentType: safeStr(m.accidentType) || "기타",
      summary: safeStr(m.summary) || "",
      prevention: safeStr(m.prevention) || "",
      source: safeStr(m.source) || "",
      url: safeStr(m.url) || "",
      fetchedAt: safeLong(m.fetchedAt),
    };
  }).filter(Boolean).slice(0, 15); // 최신 최대 15건
  return {
    alerts,
    latestAlertId: safeStr(d.latestAlertId) || "",
    updatedAt: safeLong(d.updatedAt),
  };
}

/* ---------------- v1.1.1: 안전 뉴스 시청 횟수 기록/조회 ---------------- */
export const newsViewDocId = (date, branchId, vehicleId) => `${date}_${branchId}_${vehicleId}`;
export async function getNewsView(date, branchId, vehicleId) {
  try {
    const snap = await getDoc(doc(db, "news_views", newsViewDocId(date, branchId, vehicleId)));
    return snap.exists() ? parseNewsView(snap.id, snap.data()) : null;
  } catch { return null; }
}
/** 해당 날짜의 안전 뉴스 시청 기록 (onlyBranchId 있으면 그 지사만 · 마스터/본부는 전체) */
export async function listNewsViewsOnDate(date, onlyBranchId = null) {
  return cachedQuery(`newsviews:${date}:${onlyBranchId || "all"}`, async () => {
    try {
      const base = collection(db, "news_views");
      const qy = onlyBranchId
        ? query(base, where("branchId", "==", onlyBranchId), where("date", "==", date))
        : query(base, where("date", "==", date));
      const snap = await getDocs(qy);
      return snap.docs.map((d) => parseNewsView(d.id, d.data())).filter(Boolean);
    } catch { return []; }
  });
}
/**
 * 차량이 '▶ 공식 영상 재생'을 눌러 실제 재생 모달을 열 때마다 시청 기록을 +1 합니다.
 *  - news_views/{date}_{branchId}_{vehicleId}: viewCount 누적, videoIds 중복 제거, lastViewedAtMs(숫자), lastVideoTitle
 */
export async function recordNewsView(session, { date, videoId, title, callsign }) {
  try {
    if (!session || session.role !== "vehicle" || !session.branchId || !session.vehicleId) {
      return { ok: false, message: "차량 계정만 시청 기록을 남길 수 있습니다." };
    }
    if (!isValidDate(date)) throw new Error("날짜 형식이 올바르지 않습니다.");
    const vid = String(videoId || "").trim().slice(0, 64);
    if (!vid) throw new Error("영상 정보가 없습니다.");
    const id = newsViewDocId(date, session.branchId, session.vehicleId);
    const ref = doc(db, "news_views", id);
    let prev = null;
    try { const snap = await getDoc(ref); prev = snap.exists() ? parseNewsView(snap.id, snap.data()) : null; } catch { prev = null; }
    const now = Date.now();
    const videoIds = Array.from(new Set([...(prev ? prev.videoIds : []), vid])).slice(0, 50);
    const data = {
      date, branchId: session.branchId, vehicleId: session.vehicleId,
      callsign: String((prev && prev.callsign) || callsign || session.name || "").slice(0, 40),
      viewCount: (prev ? prev.viewCount : 0) + 1,
      videoIds,
      lastViewedAtMs: now,
      lastVideoTitle: (String(title || "").trim() || (prev ? prev.lastVideoTitle : "")).slice(0, 200),
    };
    await setDoc(ref, data);
    cacheClear();
    return { ok: true, view: parseNewsView(id, data) };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

/* ---------------- 웹 푸시 구독 (web_push_subscriptions/{uid}) ---------------- */
export async function saveWebPushSubscription(session, sub) {
  try {
    const uid = await ensureSignedIn();
    if (!uid) throw new Error("로그인이 필요합니다.");
    await setDoc(doc(db, "web_push_subscriptions", uid), {
      uid, role: session.role || "", branchId: session.branchId || "", vehicleId: session.vehicleId || "",
      name: session.name || "", endpoint: sub.endpoint || "", p256dh: sub.p256dh || "", auth: sub.auth || "",
      userAgent: String(navigator.userAgent || "").slice(0, 300), platform: String(navigator.platform || "").slice(0, 40),
      active: true, createdAt: Date.now(), updatedAt: Date.now(),
    }, { merge: true });
    // v1.2.31: 차량 문서에 웹 푸시 활성 요약 플래그 기록(관리자 버튼·대기열 판단용 — 추가 읽기 없음)
    if (session.role === "vehicle" && session.vehicleId) {
      await updateDoc(doc(db, "vehicles", session.vehicleId), {
        webPushActive: true, updatedAt: serverTimestamp(),
      }).catch(() => {});
    }
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

export async function deactivateWebPushSubscription(vehicleId = "") {
  try {
    const uid = await ensureSignedIn();
    if (!uid) return { ok: false };
    await setDoc(doc(db, "web_push_subscriptions", uid), { active: false, updatedAt: Date.now() }, { merge: true });
    if (vehicleId) {
      // v1.2.31: 차량 문서의 웹 푸시 활성 플래그도 해제(실패해도 구독 해제는 유지)
      await updateDoc(doc(db, "vehicles", vehicleId), { webPushActive: false, updatedAt: serverTimestamp() }).catch(() => {});
    }
    return { ok: true };
  } catch { return { ok: false }; }
}

/**
 * v1.2.31: 차량 앱이 열릴 때 브라우저의 실제 웹 푸시 구독 상태를 vehicles/{id}.webPushActive 에 맞춥니다.
 *  · 이미 같은 값이면 아무것도 쓰지 않음(추가 읽기 0 · 상태가 다를 때만 1회 쓰기).
 */
export async function syncVehicleWebPushActive(vehicleId, active, prevActive = null) {
  try {
    if (!vehicleId) return { ok: false };
    if (prevActive !== null && prevActive === !!active) return { ok: true, changed: false };
    await updateDoc(doc(db, "vehicles", vehicleId), {
      webPushActive: !!active, updatedAt: serverTimestamp(),
    });
    return { ok: true, changed: true };
  } catch { return { ok: false }; }
}

/* ---------------- 배포 관리 (app_release) ---------------- */
export async function getAppRelease() {
  const snap = await getDoc(doc(db, "system_config", "app_release"));
  return snap.exists() ? parseAppRelease(snap.data()) : null;
}
export async function saveAppRelease({ latestVersionCode, latestVersionName, minRequiredVersionCode, apkDownloadUrl, sha256Hex, forceUpdate, releaseNotes }) {
  try {
    const code = Number(latestVersionCode);
    if (!Number.isInteger(code) || code < 1) throw new Error("새 버전 번호(versionCode)는 1 이상이어야 합니다.");
    const versionName = String(latestVersionName || "").trim();
    if (!versionName) throw new Error("새 버전 이름을 입력하세요. (예: 1.0.6)");
    if (versionName.length > 30) throw new Error("버전 이름이 너무 깁니다.");
    const minCode = Number(minRequiredVersionCode) || 1;
    if (minCode < 1) throw new Error("최소 요구 버전은 1 이상이어야 합니다.");
    if (minCode > code) throw new Error("최소 요구 버전은 새 버전 번호보다 클 수 없습니다.");
    const url = String(apkDownloadUrl || "").trim();
    if (!url.startsWith("https://") || url.length < 12) throw new Error("다운로드 링크는 https:// 로 시작해야 합니다.");
    const sha = String(sha256Hex || "").trim().toLowerCase();
    if (sha && !/^[0-9a-f]{64}$/.test(sha)) throw new Error("SHA-256 은 64자리 16진수 값이어야 합니다.");
    const notes = String(releaseNotes || "").trim();
    if (notes.length > 1000) throw new Error("변경 사항은 1000자 이내로 적어주세요.");
    await setDoc(doc(db, "system_config", "app_release"), {
      latestVersionCode: code, latestVersionName: versionName, minRequiredVersionCode: minCode,
      apkDownloadUrl: url, sha256: sha, forceUpdate: !!forceUpdate, releaseNotes: notes,
      // ⚠ updatedAt 은 반드시 숫자(epoch millis) — Timestamp 로 저장하면 구버전 앱이 시작 직후 종료됩니다(v1.0.4 사고).
      updatedAt: Date.now(),
    });
    await setDoc(doc(db, "system_config", "app_distribution"), { apkDownloadUrl: url, updatedAt: serverTimestamp() }, { merge: true }).catch(() => {});
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

/* ---------------- 보안 정책 / 차단 / 감사 로그 ---------------- */
export async function getSecurityPolicy() {
  const snap = await getDoc(doc(db, "system_config", "security_policy"));
  return snap.exists() ? parseSecurityPolicy(snap.data()) : null;
}
export function observeSecurityPolicy(cb) {
  return onSnapshot(doc(db, "system_config", "security_policy"), (snap) => {
    let p = null;
    try { p = snap.exists() ? parseSecurityPolicy(snap.data()) : null; } catch {}
    cb(p);
  }, (err) => { console.warn("observeSecurityPolicy", err && err.code); });
}
export async function setMaintenanceMode(enabled) {
  try {
    const prev = await getSecurityPolicy().catch(() => null);
    await setDoc(doc(db, "system_config", "security_policy"), {
      maintenanceMode: !!enabled, economyMode: prev ? prev.economyMode !== false : true,
      lastReadAt: prev ? prev.lastReadAt : 0, updatedAt: Date.now(),
    });
    await writeAuditLog("maintenance_mode", "master", enabled ? "마스터 전용 잠금 모드 켬" : "마스터 전용 잠금 모드 끔");
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}
/** v1.2.9: 실시간 조회 절약 모드 켜기/끄기 — 모든 마스터/본부 기기에 실시간 반영(onSnapshot) */
export async function setEconomyMode(enabled) {
  try {
    const prev = await getSecurityPolicy().catch(() => null);
    await setDoc(doc(db, "system_config", "security_policy"), {
      maintenanceMode: prev ? prev.maintenanceMode : false,
      economyMode: !!enabled,
      lastReadAt: prev ? prev.lastReadAt : 0, updatedAt: Date.now(),
    });
    await writeAuditLog("economy_mode", "master", enabled
      ? "실시간 조회 절약 모드 켬 — 접힌 소팀 실시간 구독 안 함(펼칠 때만 구독)"
      : "실시간 조회 절약 모드 끔 — 전체 소팀 실시간 구독");
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}
export async function markSecurityLogsRead() {
  try {
    const prev = await getSecurityPolicy().catch(() => null);
    await setDoc(doc(db, "system_config", "security_policy"), {
      maintenanceMode: prev ? prev.maintenanceMode : false,
      economyMode: prev ? prev.economyMode !== false : true,
      lastReadAt: Date.now(), updatedAt: Date.now(),
    });
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}
export async function listSecurityAuditLogs(maxCount = 50) {
  const snap = await getDocs(query(collection(db, "security_audit_logs"), orderBy("createdAt", "desc"), qLimit(maxCount)));
  const logs = snap.docs.map((d) => parseAuditLog(d.id, d.data())).filter(Boolean);
  // v1.2.27: 감사 로그에도 소팀명 · 호출부호 [지역] 표시 (기존 기록은 vehicles.linkedUid 로 보조 매칭)
  const lookup = await loadVehicleLookupForSecurity({ role: "master" });
  for (const l of logs) decorateSecurityTarget(l, lookup);
  return logs;
}

/* ---------------- v1.2.27: 보안 기록 대상(차량) 표시 보강 ----------------
 *  · 새 기록: 로그인 시 입력/매칭된 callsign · branchId 저장값 사용
 *  · 기존 기록(callsign 없음): vehicles.linkedUid == uid(또는 같은 호출부호)로 보조 매칭
 *  · 예: "남원BP소팀 · 595호 [남원]" / 없으면 "차량 (번호 미확인)" */
async function loadVehicleLookupForSecurity(session) {
  let vehicles = [], branches = [];
  try {
    if (session && (session.role === "master" || session.role === "hq")) {
      const [vs, bs] = await Promise.all([
        getDocs(collection(db, "vehicles")).catch(() => null),
        getDocs(collection(db, "branches")).catch(() => null),
      ]);
      vehicles = vs ? vs.docs.map((d) => parseVehicle(d.id, d.data())).filter(Boolean) : [];
      branches = bs ? bs.docs.map((d) => parseBranch(d.id, d.data())).filter(Boolean) : [];
    } else if (session && session.role === "branch_manager" && session.branchId) {
      vehicles = await listVehicles(session.branchId).catch(() => []);
      const bsnap = await getDoc(doc(db, "branches", session.branchId)).catch(() => null);
      const b = bsnap && bsnap.exists() ? parseBranch(bsnap.id, bsnap.data()) : null;
      if (b) branches = [b];
    }
  } catch {}
  const branchName = (id) => {
    const b = branches.find((x) => x.id === id);
    return (b && (b.displayTeamName || b.name)) || "";
  };
  return { vehicles, branchName };
}
function decorateSecurityTarget(item, lookup) {
  const role = item.targetRole || "unknown";
  if (role !== "vehicle") { item.targetLabel = item.roleLabel || role; return item; }
  const uid = item.uid || "";
  const storedCs = String(item.callsign || "").trim();
  let v = uid ? lookup.vehicles.find((x) => x.linkedUid && x.linkedUid === uid) || null : null;
  if (!v && storedCs) {
    v = lookup.vehicles.find((x) => callSignsMatch(x.callsign, storedCs) && (!item.branchId || x.branchId === item.branchId)) || null;
  }
  const cs = storedCs || (v ? v.callsign : "");
  const area = v && v.area ? v.area : "";
  const branchId = item.branchId || (v ? v.branchId : "");
  const bName = lookup.branchName(branchId);
  const vehLabel = cs ? `${formatCallSign(cs)}${area ? ` [${area}]` : ""}` : "차량 (번호 미확인)";
  item.callsign = cs; item.area = area; item.branchId = branchId; item.branchName = bName; item.vehicleLabel = vehLabel;
  item.targetLabel = bName ? `${bName} · ${vehLabel}` : vehLabel;
  return item;
}
export function observeSecurityAuditLogs(cb, maxCount = 20) {
  return onSnapshot(query(collection(db, "security_audit_logs"), orderBy("createdAt", "desc"), qLimit(maxCount)), (snap) => {
    let list = [];
    try { list = snap.docs.map((d) => parseAuditLog(d.id, d.data())).filter(Boolean); } catch {}
    cb(list);
  }, (err) => { console.warn("observeSecurityAuditLogs", err && err.code); });
}
export async function listSecurityBlocks(session) {
  try {
    let qy;
    if (session.role === "master" || session.role === "hq") qy = collection(db, "security_blocks");
    else if (session.role === "branch_manager") qy = query(collection(db, "security_blocks"), where("branchId", "==", session.branchId || ""));
    else return [];
    const snap = await getDocs(qy);
    const blocks = snap.docs.map((d) => parseSecurityBlock(d.id, d.data())).filter(Boolean).sort((a, b) => b.blockedAt - a.blockedAt);
    // v1.2.27: 차량 차단은 '남원BP소팀 · 595호 [남원]'처럼 누구인지 보이게 표시
    const lookup = await loadVehicleLookupForSecurity(session);
    for (const b of blocks) decorateSecurityTarget(b, lookup);
    return blocks;
  } catch (e) { console.warn("listSecurityBlocks", e && e.code); return []; }
}
export function canUnlockBlock(block, session) {
  if (!session) return false;
  if (session.role === "master") return true;
  if (session.role === "hq") return ["hq", "branch_manager", "vehicle"].includes(block.targetRole);
  if (session.role === "branch_manager") return block.targetRole === "vehicle" && !!block.branchId && block.branchId === session.branchId;
  return false;
}
export async function unlockSecurityBlock(block, session) {
  try {
    if (!canUnlockBlock(block, session)) throw new Error("이 차단은 해제할 권한이 없습니다. 마스터에게 요청하세요.");
    await updateDoc(doc(db, "security_blocks", block.uid), { active: false, unlockedAt: Date.now(), unlockedByRole: session.role });
    await writeAuditLog("unlocked_by_admin", block.targetRole,
      `${session.name}(${session.role})가 자동 잠금 해제 · 대상 UID ${block.uid.slice(0, 8)}… · 사유 ${block.reason}`);
    return { ok: true };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

/* ---------------- v1.2.9: 마스터 원터치 DB 최적화·정리 · 절약 진단 리포트 ---------------- */
//  절대 삭제 금지: vehicles · branches · submissions · monthly_inspections · daily_schedules · system_config 등
//  운영/점검 원본은 건드리지 않습니다. 오직 30일 지난 vehicle_login_logs · push_receipts 만 정리합니다.
const CLEANUP_BATCH = 400;
const CLEANUP_MAX_BATCHES = 25; // 한 번에 최대 10,000건까지
const CLEANUP_RETENTION_DAYS = 30;
const SPARK_READS_PER_DAY = 50000;
const SPARK_WRITES_PER_DAY = 20000;

const kstDateOfMs = (ms) => new Date(ms + 9 * 3600 * 1000).toISOString().slice(0, 10);
const kstDayStartMs = (dateStr) => new Date(`${dateStr}T00:00:00+09:00`).getTime();

/** 집계 쿼리(count) — 문서를 읽지 않고 개수만 1회 집계 */
export async function countAgg(name, filters = []) {
  let qy = collection(db, name);
  for (const [f, op, val] of filters) qy = query(qy, where(f, op, val));
  const snap = await getCountFromServer(qy);
  return (snap.data() && snap.data().count) || 0;
}

async function cleanupCollectionOlderThan(name, field, cutoffValue) {
  let deleted = 0;
  for (let i = 0; i < CLEANUP_MAX_BATCHES; i++) {
    const snap = await getDocs(query(collection(db, name), where(field, "<", cutoffValue), qLimit(CLEANUP_BATCH)));
    if (snap.empty) break;
    const batch = writeBatch(db);
    for (const d of snap.docs) batch.delete(d.ref);
    await batch.commit();
    deleted += snap.size;
    if (snap.size < CLEANUP_BATCH) break;
  }
  return deleted;
}

/** 상태 점검 리포트 — 등록 차량·소팀·총 로그·오늘 추정 쓰기/읽기 비중(무료 Spark 한도 기준) */
export async function getDbHealthReport() {
  const date = today();
  const dayStart = kstDayStartMs(date);
  const [branchRes, vehicleRes, hqTotal, loginLogsTotal, receiptsTotal] = await Promise.all([
    listBranches().catch(() => []),
    getDocs(collection(db, "vehicles")).then((s) => s.docs.map((d) => ({ id: d.id, ...d.data() }))).catch(() => []),
    countAgg("hq_admins").catch(() => 0),
    countAgg("vehicle_login_logs").catch(() => 0),
    countAgg("push_receipts").catch(() => 0),
  ]);
  const branches = branchRes || [];
  const activeBranchIds = new Set(branches.filter((b) => b.active).map((b) => b.id));
  const vehicles = vehicleRes || [];
  const activeVehicles = vehicles.filter((v) => v.active !== false);
  const activeVehicleIds = new Set(activeVehicles.map((v) => v.id));
  const orphanVehicles = activeVehicles.filter((v) => !activeBranchIds.has(v.branchId)).length;

  const [todayReceipts, todaySubs, todaySchedules, todayNews, todayLogins, todayInspections] = await Promise.all([
    countAgg("push_receipts", [["date", "==", date]]).catch(() => 0),
    countAgg("submissions", [["date", "==", date]]).catch(() => 0),
    countAgg("daily_schedules", [["date", "==", date]]).catch(() => 0),
    countAgg("news_views", [["date", "==", date]]).catch(() => 0),
    countAgg("vehicle_login_logs", [["atMs", ">=", dayStart]]).catch(() => 0),
    countAgg("monthly_inspections", [["createdAtMs", ">=", dayStart]]).catch(() => 0),
  ]);

  // 오늘 고아 수신 기록·중복 문서 점검(오늘 문서만 소량 조회)
  const [todayReceiptDocs, todaySubDocs] = await Promise.all([
    getDocs(query(collection(db, "push_receipts"), where("date", "==", date))).then((s) => s.docs.map((d) => d.data())).catch(() => []),
    getDocs(query(collection(db, "submissions"), where("date", "==", date))).then((s) => s.docs.map((d) => d.data())).catch(() => []),
  ]);
  const orphanTodayReceipts = todayReceiptDocs.filter((r) => !activeVehicleIds.has(r.vehicleId)).length;
  const subKeyCount = new Map();
  for (const s of todaySubDocs) {
    const k = `${s.branchId || ""}|${s.vehicleId || ""}|${s.scheduledTime || ""}`;
    subKeyCount.set(k, (subKeyCount.get(k) || 0) + 1);
  }
  const duplicateTodaySubs = [...subKeyCount.values()].filter((n) => n > 1).length;

  // 만료된 자동 잠금 상태(기록은 보존, 정리 대상 아님)
  let expiredBlocks = 0;
  try {
    const blocks = await listSecurityBlocks({ role: "master" });
    expiredBlocks = blocks.filter((b) => b.active && !b.isCurrentlyBlocking).length;
  } catch { expiredBlocks = 0; }

  // 오늘 추정 쓰기 = 오늘 생성된 문서 수(푸시 수신·제출·일정·뉴스 시청·로그인 기록·정기점검)
  const todayWrites = todayReceipts + todaySubs + todaySchedules + todayNews + todayLogins + todayInspections;
  // 오늘 추정 읽기 = 현황 1회 로드 문서 수(차량+지사+오늘 문서) × 하루 3회 열람 + 오늘 쓰기 × 관리자 기기 수(마스터 1 + 본부)
  const perOpenReads = activeVehicles.length + branches.length + todayReceipts + todaySubs + todaySchedules + todayNews;
  const adminDevices = 1 + hqTotal;
  const estReads = perOpenReads * 3 + todayWrites * adminDevices;
  const readsPct = Math.min(100, Math.round((estReads / SPARK_READS_PER_DAY) * 1000) / 10);
  const writesPct = Math.min(100, Math.round((todayWrites / SPARK_WRITES_PER_DAY) * 1000) / 10);
  const worst = Math.max(readsPct, writesPct);
  const status = worst < 30
    ? { level: "green", label: "무료 한도 여유 🟢" }
    : worst < 60 ? { level: "amber", label: "무료 한도 주의 🟡" } : { level: "red", label: "무료 한도 임박 🔴" };

  return {
    date, branchesTotal: branches.length, branchesActive: activeBranchIds.size,
    vehiclesTotal: vehicles.length, vehiclesActive: activeVehicles.length, orphanVehicles,
    loginLogsTotal, receiptsTotal, logsTotal: loginLogsTotal + receiptsTotal,
    expiredBlocks, orphanTodayReceipts, duplicateTodaySubs,
    todayWrites, estReads, readsPct, writesPct, perOpenReads, adminDevices, status,
    retentionDays: CLEANUP_RETENTION_DAYS, readsLimit: SPARK_READS_PER_DAY, writesLimit: SPARK_WRITES_PER_DAY,
  };
}

/** 원터치 ⚡ 지금 DB 최적화·정리 — 30일 지난 로그인 기록·푸시 수신 기록만 안전 삭제 */
export async function optimizeDatabase() {
  try {
    const now = Date.now();
    const cutoffMs = now - CLEANUP_RETENTION_DAYS * 24 * 3600 * 1000;
    const cutoffDate = kstDateOfMs(cutoffMs);
    const deletedLoginLogs = await cleanupCollectionOlderThan("vehicle_login_logs", "atMs", cutoffMs);
    const deletedPushReceipts = await cleanupCollectionOlderThan("push_receipts", "date", cutoffDate);
    const report = await getDbHealthReport();
    await writeAuditLog("db_cleanup", "master",
      `DB 최적화 정리 · 로그인 기록 ${deletedLoginLogs}건 · 푸시 수신 기록 ${deletedPushReceipts}건 삭제 (${cutoffDate} 이전 · 30일 초과분만)`);
    return { ok: true, deletedLoginLogs, deletedPushReceipts, cutoffDate, report };
  } catch (e) { return { ok: false, message: routeError(e) }; }
}

export { signOut };
