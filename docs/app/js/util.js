// 공용 유틸 — DOM 생성(항상 textContent 사용), 시간·전화번호·해시·CSV·사진 압축
import {
  SALT, MAX_SAFETY_MESSAGES, CONFIRM_TEXT, DEFAULT_SAFETY_MESSAGES, NEWS_VIEW_TARGET,
  INSPECTION_TYPES, INSPECTION_BAD_VALUES, MAX_INSPECTION_PHOTO_BASE64_CHARS, INSPECTION_PHOTO_MAX_SIDE_PX,
  EXTINGUISHER_MONTHS,
} from "./config.js";

/* ---------------- DOM (사용자 데이터는 textContent 로만 렌더) ---------------- */
export function el(tag, props, ...children) {
  const node = document.createElement(tag);
  if (props) {
    for (const [k, v] of Object.entries(props)) {
      if (v == null || v === false) continue;
      if (k === "class") node.className = v;
      else if (k === "text") node.textContent = v;
      else if (k === "on") { for (const [ev, fn] of Object.entries(v)) node.addEventListener(ev, fn); }
      else if (k === "style" && typeof v === "object") Object.assign(node.style, v);
      else if (k === "dataset") Object.assign(node.dataset, v);
      else if (k === "value") node.value = v;
      else if (k === "checked" || k === "disabled" || k === "selected" || k === "hidden" || k === "readOnly" || k === "required") node[k] = !!v;
      else if (k === "cols" || k === "rows") node[k] = v;
      else node.setAttribute(k, v === true ? "" : String(v));
    }
  }
  append(node, children);
  return node;
}

function append(node, children) {
  for (const c of children) {
    if (c == null || c === false) continue;
    if (Array.isArray(c)) append(node, c);
    else if (c instanceof Node) node.appendChild(c);
    else node.appendChild(document.createTextNode(String(c)));
  }
}

export function clear(node) { while (node && node.firstChild) node.removeChild(node.firstChild); }

export function pill(text, color = "gray") {
  return el("span", { class: `pill pill-${color}`, text });
}
export const Pill = {
  green: (t) => pill(t, "green"), red: (t) => pill(t, "red"), blue: (t) => pill(t, "blue"),
  amber: (t) => pill(t, "amber"), gray: (t) => pill(t, "gray"),
  // v1.2.2: 차량 로그인 상태 배지 — 초록 #16A34A / 빨강 #DC2626 (호잇님 지정 색상)
  loginOn: (t) => el("span", { class: "pill pill-online", text: t }),
  loginOff: (t) => el("span", { class: "pill pill-offline", text: t }),
};

/** v1.2.14: 'A · B' 형태로 이름·직함·부제 등을 합칠 때, 같은 값(앞뒤 공백 무시)이나 빈 값이 두 번 찍히지 않도록 중복 제거 후 합칩니다.
 *  예) joinDistinct("전휴성", "전휴성") → "전휴성" · joinDistinct("남원BP소팀", "") → "남원BP소팀" */
export function joinDistinct(...parts) {
  const out = [];
  for (const p of parts) {
    const t = String(p == null ? "" : p).trim();
    if (!t) continue;
    if (!out.includes(t)) out.push(t);
  }
  return out.join(" · ");
}

/** v1.2.2: 차량 카드 제목 — 호출부호 [지역] · 대상자이름 (이름이 호출부호와 같으면 한 번만 표시) */
export function vehicleTitle(v) {
  if (!v) return "";
  return v.displayTitle || v.displayCallSign || v.callsign || "";
}

export function card(...children) { return el("section", { class: "card" }, ...children); }
export function field(label, input, hint) {
  return el("label", { class: "field" }, el("span", { class: "field-label", text: label }), input,
    hint ? el("span", { class: "field-hint", text: hint }) : null);
}
export function textInput(props = {}) { return el("input", { type: "text", class: "input", ...props }); }
export function textArea(props = {}) { return el("textarea", { class: "input textarea", ...props }); }
export function button(label, onClick, kind = "primary", extra = {}) {
  return el("button", { type: "button", class: `btn btn-${kind}`, on: { click: onClick }, text: label, ...extra });
}
export function banner(text, kind = "error") {
  if (!text) return null;
  return el("div", { class: `banner banner-${kind}`, text });
}

/* ---------------- 토스트 / 모달 ---------------- */
let toastTimer = null;
export function toast(text, kind = "info") {
  const host = document.getElementById("toastHost");
  if (!host) return;
  clear(host);
  host.appendChild(el("div", { class: `toast toast-${kind}`, text }));
  host.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { host.hidden = true; clear(host); }, 3200);
}

export function showModal({ title, body, actions = [], dismissable = true, onClose }) {
  const root = document.getElementById("modalRoot");
  const overlay = el("div", { class: "modal-overlay" });
  const close = (result) => {
    if (overlay.parentNode) overlay.parentNode.removeChild(overlay);
    if (onClose) onClose(result);
  };
  const dialog = el("div", { class: "modal", role: "dialog", "aria-modal": "true" });
  dialog.appendChild(el("h3", { class: "modal-title", text: title || "" }));
  const bodyEl = el("div", { class: "modal-body" });
  if (typeof body === "string") bodyEl.appendChild(el("p", { class: "pre", text: body }));
  else if (body) append(bodyEl, [body]);
  dialog.appendChild(bodyEl);
  if (actions.length) {
    const actionsEl = el("div", { class: "modal-actions" });
    for (const a of actions) {
      const b = el("button", {
        type: "button",
        class: `btn btn-${a.kind || (a.primary ? "primary" : a.danger ? "danger" : "outline")}`,
        text: a.label,
        disabled: !!a.disabled,
        on: {
          click: async () => {
            if (a.onClick) {
              b.disabled = true;
              try { const keep = await a.onClick({ close }); if (keep !== true) close(a.value); }
              finally { b.disabled = false; }
            } else close(a.value);
          },
        },
      });
      actionsEl.appendChild(b);
    }
    dialog.appendChild(actionsEl);
  }
  overlay.appendChild(dialog);
  if (dismissable) overlay.addEventListener("click", (e) => { if (e.target === overlay) close(null); });
  root.appendChild(overlay);
  return { close, overlay, dialog };
}

export function confirmDialog(title, message, { okLabel = "확인", cancelLabel = "취소", danger = false } = {}) {
  return new Promise((resolve) => {
    showModal({
      title, body: message,
      actions: [
        { label: cancelLabel, kind: "outline", onClick: () => resolve(false) },
        { label: okLabel, kind: danger ? "danger" : "primary", onClick: () => resolve(true) },
      ],
      onClose: (v) => { if (v == null || v === undefined) resolve(false); },
    });
  });
}

/* ---------------- 시간 유틸 (Android TimeUtils 와 동일 규칙) ---------------- */
const pad2 = (n) => String(n).padStart(2, "0");
export function today() {
  const d = new Date();
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`;
}
function parseDate(s) {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(s || "");
  if (!m) return null;
  const d = new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
  if (d.getFullYear() !== Number(m[1]) || d.getMonth() !== Number(m[2]) - 1 || d.getDate() !== Number(m[3])) return null;
  return d;
}
function fmtDate(d) { return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`; }
export function isValidDate(s) { return !!parseDate(s); }
export function plusDays(date, days) { const d = parseDate(date); if (!d) return date; d.setDate(d.getDate() + days); return fmtDate(d); }
export function minusDay(date) { return plusDays(date, -1); }
export function parseMinutes(t) {
  const p = String(t || "").trim().split(":");
  if (p.length !== 2) return null;
  const h = Number(p[0]), m = Number(p[1]);
  if (!Number.isInteger(h) || !Number.isInteger(m) || h < 0 || h > 23 || m < 0 || m > 59) return null;
  return h * 60 + m;
}
export function isValidTime(t) { return typeof t === "string" && t.length === 5 && parseMinutes(t) != null; }
export function formatMinutes(total) {
  const t = ((total % 1440) + 1440) % 1440;
  return `${pad2(Math.floor(t / 60))}:${pad2(t % 60)}`;
}
export function monthKey(date) { return String(date).slice(0, 7); }
export function monthLabel(date) {
  const d = parseDate(date);
  return d ? `${d.getFullYear()}년 ${d.getMonth() + 1}월` : date;
}
export function monthStart(date) { return monthKey(date) + "-01"; }
export function plusMonths(date, months) {
  const d = parseDate(monthStart(date)); if (!d) return date;
  d.setMonth(d.getMonth() + months); d.setDate(1); return fmtDate(d);
}
export function daysOfMonth(date) {
  const first = parseDate(monthStart(date)); if (!first) return [];
  const y = first.getFullYear(), m = first.getMonth();
  const last = new Date(y, m + 1, 0).getDate();
  const out = [];
  for (let i = 1; i <= last; i++) out.push(`${y}-${pad2(m + 1)}-${pad2(i)}`);
  return out;
}
export function nowMinutes() { const d = new Date(); return d.getHours() * 60 + d.getMinutes(); }
export function formatStamp(ms) {
  const v = safeLong(ms); if (!v || v <= 0) return "";
  const d = new Date(v);
  return `${pad2(d.getMonth() + 1)}-${pad2(d.getDate())} ${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
}
export function formatClock(ms) {
  const v = safeLong(ms); if (!v || v < 0) return "";
  const d = new Date(v);
  return `${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
}
/** v1.2.8: 제출 시각 표시용 — "MM-DD HH:mm:ss" (예: 12-31 18:33:14) */
export function formatStampSec(ms) {
  const v = safeLong(ms); if (!v || v <= 0) return "";
  const d = new Date(v);
  return `${pad2(d.getMonth() + 1)}-${pad2(d.getDate())} ${pad2(d.getHours())}:${pad2(d.getMinutes())}:${pad2(d.getSeconds())}`;
}
export function fullDateTime(ms) {
  const v = safeLong(ms); if (!v || v <= 0) return "";
  const d = new Date(v);
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())} ${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
}
/** v1.2.2: 로그인 기록용 — "YYYY-MM-DD HH:mm:ss" */
export function fullDateTimeSec(ms) {
  const v = safeLong(ms); if (!v || v <= 0) return "";
  const d = new Date(v);
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())} ${pad2(d.getHours())}:${pad2(d.getMinutes())}:${pad2(d.getSeconds())}`;
}
const WD = ["일", "월", "화", "수", "목", "금", "토"];
export function dayLabel(date) {
  const d = parseDate(date); if (!d) return date;
  const t = parseDate(today());
  const diff = Math.round((d - t) / 86400000);
  const prefix = diff === 0 ? "오늘 · " : diff === 1 ? "내일 · " : diff === -1 ? "어제 · " : "";
  return `${prefix}${d.getMonth() + 1}월 ${d.getDate()}일 (${WD[d.getDay()]})`;
}

/* ---------------- 타입 관대 파싱 (Android safeLong/safeString/safeBool 동등) ---------------- */
export function safeLong(v) {
  try {
    if (v == null) return null;
    if (typeof v === "number" && Number.isFinite(v)) return Math.trunc(v);
    if (typeof v === "bigint") return Number(v);
    if (typeof v === "string") { const n = Number(v.trim()); return Number.isFinite(n) ? Math.trunc(n) : null; }
    if (typeof v === "object") {
      if (typeof v.toMillis === "function") return v.toMillis();
      if (typeof v.seconds === "number") return v.seconds * 1000 + Math.floor((v.nanoseconds || 0) / 1e6);
      if (v instanceof Date) return v.getTime();
    }
    return null;
  } catch { return null; }
}
export function safeStr(v) {
  if (v == null) return null;
  if (typeof v === "string") return v;
  if (typeof v === "number" || typeof v === "boolean") return String(v);
  return null;
}
export function safeBool(v) { return typeof v === "boolean" ? v : null; }
export function safeStrList(v) { return Array.isArray(v) ? v.filter((x) => typeof x === "string") : []; }
export function safeIntList(v) { return Array.isArray(v) ? v.map((x) => (typeof x === "number" ? Math.trunc(x) : null)).filter((x) => x != null) : []; }

/* ---------------- 전화번호 / 소팀명 / 호출부호 ---------------- */
export function normalizePhone(raw) {
  let d = String(raw || "").replace(/\D/g, "");
  if (d.startsWith("82") && !d.startsWith("820")) d = "0" + d.slice(2);
  return d;
}
export function isValidPhone(d) { return /^0\d{8,10}$/.test(d || ""); }
export function prettyPhone(d) {
  const s = String(d || "");
  if (s.length === 11) return `${s.slice(0, 3)}-${s.slice(3, 7)}-${s.slice(7)}`;
  if (s.length === 10) return `${s.slice(0, 3)}-${s.slice(3, 6)}-${s.slice(6)}`;
  return s;
}
/** v1.2.18: 통화 가능 번호(contactPhone) — 유선·대표번호 포함이라 휴대폰(01x)보다 관대하게 검사(0으로 시작, 8~11자리) */
export function isValidContactPhone(d) { return /^0\d{7,10}$/.test(d || ""); }
/** v1.2.18: 📞 전화 연결에 쓸 번호 — 통화 가능 번호(contactPhone)가 있으면 그 번호, 없으면 블루넷(로그인) 번호(phone) */
export function callPhoneOf(vehicle) {
  const c = normalizePhone(vehicle && vehicle.contactPhone);
  return c || normalizePhone(vehicle && vehicle.phone);
}
export function toTeamName(rawInput) {
  let s = String(rawInput || "").trim();
  if (!s) return "BP소팀";
  if (s.endsWith("BP소팀")) return s;
  for (const suffix of ["BP소팀장", "소팀장", "지사장", "지사", "소팀", "팀"]) {
    if (s.endsWith(suffix)) { s = s.slice(0, -suffix.length).trim(); break; }
  }
  if (s.endsWith("BP")) s = s.slice(0, -2).trim();
  if (!s) return "BP소팀";
  if (s.endsWith("BP소팀")) return s;
  return s + "BP소팀";
}
/* ---------------- 소속 팀명 기반 소팀장 호칭 ---------------- */
// 예: 남원BP소팀 → 남원BP소팀장 / 남원BP팀 → 남원BP팀장 / 남원 → 남원 소팀장 / 빈 값 → 소팀장
export function managerRoleLabel(branchName) {
  const s = String(branchName || "").trim();
  if (!s) return "소팀장";
  if (/(?:소팀|팀)장$/.test(s)) return s;
  if (s.endsWith("소팀") || s.endsWith("팀")) return s + "장";
  return s + " 소팀장";
}
// 받침 유무에 따라 조사 '이'/'가'를 고릅니다. (예: 소팀장 → 이)
export function josaIga(word) {
  const s = String(word || "").trim();
  if (!s) return "이";
  const code = s.charCodeAt(s.length - 1);
  if (code >= 0xAC00 && code <= 0xD7A3) return ((code - 0xAC00) % 28 !== 0) ? "이" : "가";
  return "이";
}
export function callSignsMatch(a, b) {
  const x = String(a || "").trim().replace(/\s/g, ""), y = String(b || "").trim().replace(/\s/g, "");
  if (!x || !y) return false;
  return x === y || x + "호" === y || y + "호" === x;
}
export function formatCallSign(c) {
  const s = String(c || "").trim();
  if (!s) return "";
  return s.endsWith("호") ? s : s + "호";
}
export function displayTarget(callsign, area) {
  const base = formatCallSign(callsign);
  return area ? `${base} [${area}]` : base;
}
/* ---------------- v1.2.20: 1차량 = 1기기 잠금 판정 (Android Models.kt 와 동일 규칙) ---------------- */
export const VEHICLE_DEVICE_LOCKED_MESSAGE = "이미 다른 기기에 연결된 차량입니다. 기기를 바꾸셨다면 소팀장에게 [기기 초기화]를 요청해 주세요.";
/** 이미 다른 기기에 고정된 차량인지 — boundDeviceId 가 있고 현재 기기와 다르면 로그인·세션 차단 */
export function isVehicleDeviceLocked(boundDeviceId, deviceId) {
  const bound = String(boundDeviceId || "").trim();
  const mine = String(deviceId || "").trim();
  return !!bound && bound !== mine;
}
/** 최초 1회 기기 고정이 필요한지 — boundDeviceId 가 비어 있으면 지금 기기로 묶는다 */
export function needsVehicleDeviceBind(boundDeviceId) {
  return !String(boundDeviceId || "").trim();
}
export function isConfirmValid(input) { return String(input || "").replace(/\s/g, "") === CONFIRM_TEXT; }
export function isConfirmTextValid(input) { return String(input || "").replace(/\s/g, "") === CONFIRM_TEXT; }
export function normalizeSafetyMessages(list) {
  const cleaned = (list || []).map((s) => String(s || "").trim()).filter(Boolean).slice(0, MAX_SAFETY_MESSAGES);
  return cleaned.length ? cleaned : [...DEFAULT_SAFETY_MESSAGES];
}
export function packSafetyMessages(candidates) {
  const cleaned = (candidates || []).map((s) => String(s || "").trim()).filter(Boolean);
  if (cleaned.length <= MAX_SAFETY_MESSAGES) return cleaned;
  const head = cleaned.slice(0, MAX_SAFETY_MESSAGES - 1);
  const rest = cleaned.slice(MAX_SAFETY_MESSAGES - 1).join(" / ");
  return [...head, rest];
}
export function monthDateFilter(dates) { return dates.filter((d) => d <= today()); }

/* ---------------- SHA-256 (WebCrypto) ---------------- */
export async function sha256Hex(text) {
  const data = new TextEncoder().encode(text);
  const buf = await crypto.subtle.digest("SHA-256", data);
  return Array.from(new Uint8Array(buf)).map((b) => b.toString(16).padStart(2, "0")).join("");
}
export const pinHash = (pin) => sha256Hex(`pin:${SALT}:${pin}`);
export const phoneHash = (phone) => sha256Hex(`phone:${SALT}:${phone}`);
export const passwordHash = (pw) => sha256Hex(`pw:${SALT}:${pw}`);

/* ---------------- 사진 압축 (긴 변 800px · JPEG Base64) ---------------- */
export function photoSrc(b64) {
  if (!b64) return "";
  return b64.startsWith("data:") ? b64 : `data:image/jpeg;base64,${b64}`;
}

export function compressImageToLimit(file, { maxSide = 800, maxChars = 600000, startQuality = 0.82 } = {}) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onerror = () => reject(new Error("사진을 읽지 못했습니다."));
    reader.onload = () => {
      const img = new Image();
      img.onerror = () => reject(new Error("사진 형식을 읽지 못했습니다."));
      img.onload = () => {
        try {
          let side = maxSide, quality = startQuality, b64 = "";
          for (let attempt = 0; attempt < 12; attempt++) {
            const scale = Math.min(1, side / Math.max(img.naturalWidth, img.naturalHeight));
            const w = Math.max(1, Math.round(img.naturalWidth * scale)), h = Math.max(1, Math.round(img.naturalHeight * scale));
            const canvas = document.createElement("canvas");
            canvas.width = w; canvas.height = h;
            canvas.getContext("2d").drawImage(img, 0, 0, w, h);
            b64 = (canvas.toDataURL("image/jpeg", quality).split(",")[1] || "");
            if (b64.length <= maxChars) break;
            quality -= 0.12;
            if (quality < 0.34) { quality = 0.5; side = Math.max(320, Math.round(side * 0.8)); }
          }
          if (!b64) throw new Error("empty");
          if (b64.length > maxChars) throw new Error("too large");
          resolve(b64);
        } catch (e) { reject(new Error("사진을 압축하지 못했습니다.")); }
      };
      img.src = reader.result;
    };
    reader.readAsDataURL(file);
  });
}

/** 현장 사진(안전체크) — 긴 변 800px · Base64 600,000자 이하 */
export function compressImage(file, maxSide = 800) {
  return compressImageToLimit(file, { maxSide, maxChars: 600000, startQuality: 0.82 });
}

/** v1.2.0 정기점검 사진 — 긴 변 800px · 장당 Base64 300,000자(≈225KB) 이하 (최대 2장 → 1MB 문서 한도 안전) */
export function compressInspectionImage(file) {
  return compressImageToLimit(file, { maxSide: INSPECTION_PHOTO_MAX_SIDE_PX, maxChars: MAX_INSPECTION_PHOTO_BASE64_CHARS, startQuality: 0.72 });
}

/* ---------------- CSV (Android CsvExporter 와 동일 열 구성 · UTF-8 BOM) ---------------- */
const CSV_HEADERS = [
  "날짜", "BP소팀", "호출부호 [담당지역]", "전화번호",
  "예정 발송 시각", "근무구분", "수신 시각", "수신 확인 방법", "제출 상태",
  "제출시각", "BP근무자", "안전문구 체크 수", "확인완료 입력", "날씨", "특이사항", "사진첨부",
  "안전뉴스 시청(건/회)",
];
/**
 * v1.2.35: 근무구분(주간/야간) — 스케줄 문서의 shift 값이 있으면 사용(day→주간 · night→야간 · "주간"/"야간" 그대로),
 * 없으면 발송 시각(스케줄 time) 기준 KST 07:00~18:59 = 주간, 19:00~06:59 = 야간. 시각이 없으면 제출 시각(submittedAt ms) 기준.
 */
export function dutyShiftLabel({ shift, time, submittedAt } = {}) {
  const raw = String(shift == null ? "" : shift).trim().toLowerCase();
  if (raw === "day" || raw === "주간" || raw === "daytime") return "주간";
  if (raw === "night" || raw === "야간" || raw === "nighttime") return "야간";
  let mins = null;
  const m = /^(\d{1,2}):(\d{2})$/.exec(String(time == null ? "" : time).trim());
  if (m) mins = Number(m[1]) * 60 + Number(m[2]);
  if (mins == null && submittedAt) {
    const k = new Date(Number(submittedAt) + 9 * 3600 * 1000);
    if (!Number.isNaN(k.getTime())) mins = k.getUTCHours() * 60 + k.getUTCMinutes();
  }
  if (mins == null) return "";
  return mins >= 7 * 60 && mins < 19 * 60 ? "주간" : "야간";
}
function csvRow(cols) { return cols.map((c) => `"${String(c == null ? "" : c).replace(/"/g, '""')}"`).join(",") + "\r\n"; }
export function sanitizeFileName(raw) { return String(raw).replace(/[\\/:*?"<>|\s]/g, "_").replace(/^_+|_+$/g, ""); }
export function periodFileName(branch, periodKey) {
  const scope = branch ? sanitizeFileName(branch.displayTeamName) + "_" : "";
  return `호남안전ON_안전점검_${scope}${periodKey}.csv`;
}
/** v1.2.29: CSV 회차 매칭 — core.submissionMatchesSchedule 과 동일 규칙(엄격 scheduleId 매칭) */
function csvSubmissionMatchesSchedule(sub, sc) {
  if (!sub || !sc) return false;
  if (!sub.scheduleId || sub.scheduleId !== sc.id) return false;
  const st = sub.scheduledTime;
  if (st && sc.time && st !== sc.time) return false;
  const created = sc.createdAt;
  if (created && created > 0 && sub.submittedAt && sub.submittedAt > 0 && sub.submittedAt < created) return false;
  return true;
}
/** v1.2.29: 스케줄 발송 대상 여부 — targetVehicleIds 가 비어 있으면 전체 대상 */
function csvScheduleTargetsVehicle(sc, vehicleId) {
  const ids = Array.isArray(sc && sc.targetVehicleIds) ? sc.targetVehicleIds : [];
  return !ids.length || ids.includes(vehicleId);
}

export function buildPeriodCsv(dates, branches, vehicles, dataByDate) {
  const branchName = new Map(branches.map((b) => [b.id, b.displayTeamName]));
  const scopeLabel = branches.length === 1 ? branches[0].displayTeamName : "전체BP소팀";
  const first = dates[0] || "", last = dates[dates.length - 1] || "";
  const periodText = dates.length <= 1 ? first : `${first} ~ ${last} (${dates.length}일)`;
  let sb = "";
  sb += csvRow(["호남안전ON 안전점검 결과", `BP소팀: ${scopeLabel}`, `기간: ${periodText}`]);
  sb += csvRow(CSV_HEADERS);
  const activeVehicles = vehicles.filter((v) => v.active)
    .sort((a, b) => (branchName.get(a.branchId) || a.branchId).localeCompare(branchName.get(b.branchId) || b.branchId) || String(a.callsign).localeCompare(String(b.callsign)));
  for (const date of dates) {
    const day = dataByDate[date] || { schedules: new Map(), submissions: [], receipts: [] };
    // v1.1.0: 하루에 여러 회차(주간·야간 등) 제출이 있으면 회차별로 한 줄씩 내보낸다(제출 1건이면 기존과 동일)
    const byVehicle = new Map();
    for (const s of day.submissions) {
      const k = s.branchId + "_" + s.vehicleId;
      if (!byVehicle.has(k)) byVehicle.set(k, []);
      byVehicle.get(k).push(s);
    }
    const recMap = new Map(day.receipts.map((r) => [r.branchId + "_" + r.vehicleId, r]));
    const newsMap = new Map((day.newsViews || []).map((n) => [n.branchId + "_" + n.vehicleId, n]));
    for (const v of activeVehicles) {
      const key = v.branchId + "_" + v.id;
      const rec = recMap.get(key);
      let newsCell = newsViewSummary(newsMap.get(key));
      const legacySched = day.schedules instanceof Map ? day.schedules.get(v.branchId) : (day.schedules || {})[v.branchId];
      const allScheds = day.scheduleLists instanceof Map ? day.scheduleLists.get(v.branchId) : (day.scheduleLists || {})[v.branchId];
      // v1.2.29: 그날 이 차량 대상 회차 전체(여러 회차면 회차별 1줄) — 회차마다 제출 여부·제출 시각·근무자·날씨를 그 회차 제출로 채움
      const roundScheds = Array.isArray(allScheds) && allScheds.length
        ? allScheds.filter((sc) => csvScheduleTargetsVehicle(sc, v.id)).slice().sort((a, b) => String(a.time || "").localeCompare(String(b.time || "")))
        : (legacySched && csvScheduleTargetsVehicle(legacySched, v.id) ? [legacySched] : []);
      const vehicleSubs = (byVehicle.get(key) || []).slice().sort((a, b) => String(a.scheduledTime || "").localeCompare(String(b.scheduledTime || "")) || (a.submittedAt || 0) - (b.submittedAt || 0));
      const usedSubIds = new Set();
      const unmatchedSubs = vehicleSubs.filter((sub) => !roundScheds.some((sc) => csvSubmissionMatchesSchedule(sub, sc)));
      let recUsed = false;
      const takeNews = () => { const c = newsCell; newsCell = ""; return c; };
      if (roundScheds.length) {
        roundScheds.forEach((sc) => {
          const sub = vehicleSubs.find((s) => !usedSubIds.has(s.id) && csvSubmissionMatchesSchedule(s, sc)) || null;
          if (sub) usedSubIds.add(sub.id);
          const receivedAt = !recUsed && rec && rec.receivedAtMs > 0 ? fullDateTime(rec.receivedAtMs) : "";
          const sourceCell = !recUsed && rec ? rec.sourceLabel : "";
          if (!recUsed && rec) recUsed = true;
          const sent = !!(sc.isSent || sc.status === "sent");
          const missed = !!(sc.isMissed || sc.status === "missed");
          const status = sub ? "제출 완료" : sent ? (rec ? "수신 대기" : "미수신") : missed ? "발송 놓침" : "미발송";
          const duty = dutyShiftLabel({ shift: sc.shift, time: sc.time || (sub && sub.scheduledTime) || "", submittedAt: sub && sub.submittedAt });
          if (!sub) {
            sb += csvRow([
              date, branchName.get(v.branchId) || v.branchId, v.displayCallSign, prettyPhone(v.phone),
              sc.time || "", duty, receivedAt, sourceCell, status,
              "", "", "", "", "", "", "없음", takeNews(),
            ]);
          } else {
            sb += csvRow([
              date, branchName.get(v.branchId) || v.branchId, v.displayCallSign, prettyPhone(v.phone),
              sc.time || sub.scheduledTime || "", duty, receivedAt, sourceCell, status,
              fullDateTime(sub.submittedAt), sub.workerName,
              `${sub.checkedMessageIndices.length}/${sub.safetyMessages.length}`,
              sub.confirmText, sub.weather, sub.memo,
              sub.hasPhoto ? "있음" : "없음", takeNews(),
            ]);
          }
        });
      } else if (!unmatchedSubs.length) {
        sb += csvRow([
          date, branchName.get(v.branchId) || v.branchId, v.displayCallSign, prettyPhone(v.phone),
          "", dutyShiftLabel({ shift: legacySched && legacySched.shift, submittedAt: rec && rec.receivedAtMs }),
          rec && rec.receivedAtMs > 0 ? fullDateTime(rec.receivedAtMs) : "", rec ? rec.sourceLabel : "", "미발송",
          "", "", "", "", "", "", "없음", takeNews(),
        ]);
      }
      // 어떤 현재 회차와도 짝지어지지 않은 제출(예: 이미 삭제된 회차의 예전 제출) — 기록 보존용으로 그대로 한 줄씩 내보냄
      unmatchedSubs.forEach((sub) => {
        const receivedAt = !recUsed && rec && rec.receivedAtMs > 0 ? fullDateTime(rec.receivedAtMs) : "";
        const sourceCell = !recUsed && rec ? rec.sourceLabel : "";
        if (!recUsed && rec) recUsed = true;
        sb += csvRow([
          date, branchName.get(v.branchId) || v.branchId, v.displayCallSign, prettyPhone(v.phone),
          (sub.scheduledTime || "").trim() || (legacySched && legacySched.time) || "",
          dutyShiftLabel({ shift: legacySched && legacySched.shift, time: (sub.scheduledTime || "").trim() || (legacySched && legacySched.time) || "", submittedAt: sub.submittedAt }),
          receivedAt, sourceCell, "제출 완료",
          fullDateTime(sub.submittedAt), sub.workerName,
          `${sub.checkedMessageIndices.length}/${sub.safetyMessages.length}`,
          sub.confirmText, sub.weather, sub.memo,
          sub.hasPhoto ? "있음" : "없음", takeNews(),
        ]);
      });
    }
  }
  return sb;
}

/* ---------------- v1.1.1: 안전 뉴스 시청 표시 (관리자 배지 · CSV) ---------------- */
/** 시청한 건수(중복 제거 · 최대 NEWS_VIEW_TARGET건 — v1.2.16: 4건) */
export function newsViewDistinct(nv) {
  if (!nv) return 0;
  const ids = Array.isArray(nv.videoIds) ? nv.videoIds.filter(Boolean) : [];
  const n = new Set(ids).size;
  return Math.min(NEWS_VIEW_TARGET, Math.max(n, nv.viewCount > 0 && n === 0 ? 1 : 0));
}
/** CSV 열 값 예: "2건 (3회)" — 기록이 없으면 "0건 (0회)" */
export function newsViewSummary(nv) {
  const cnt = nv ? Math.max(0, nv.viewCount || 0) : 0;
  const distinct = cnt > 0 ? newsViewDistinct(nv) : 0;
  return `${distinct}건 (${cnt}회)`;
}
/** 관리자 차량 카드 배지 — 0회면 회색 '안전뉴스 미시청', 1건 이상이면 파란/초록 배지 */
export function newsViewBadge(nv) {
  const cnt = nv ? Math.max(0, nv.viewCount || 0) : 0;
  if (!cnt) return Pill.gray("안전뉴스 미시청");
  const distinct = newsViewDistinct(nv);
  const label = `안전뉴스 ${distinct}/${NEWS_VIEW_TARGET}건 (${cnt}회)`;
  return distinct >= NEWS_VIEW_TARGET ? Pill.green(label) : Pill.blue(label);
}
/** 최근 시청 한 줄 (예: "최근 시청 16:20 · 영상 제목") */
export function newsViewRecentLine(nv) {
  if (!nv || !nv.viewCount) return null;
  const t = formatClock(nv.lastViewedAtMs);
  const title = String(nv.lastVideoTitle || "").trim();
  return `최근 시청 ${t || "-"}${title ? " · " + (title.length > 28 ? title.slice(0, 28) + "…" : title) : ""}`;
}

/** v1.1.0: 하루 여러 회차 제출이 있어도 현황 요약은 차량별 '가장 최근 제출' 기준 */
export function latestSubmissionByVehicle(list) {
  const m = new Map();
  for (const s of list || []) {
    const prev = m.get(s.vehicleId);
    if (!prev || (s.submittedAt || 0) >= (prev.submittedAt || 0)) m.set(s.vehicleId, s);
  }
  return m;
}
/** 차량별 제출 목록(회차 순) */
export function groupSubmissionsByVehicle(list) {
  const m = new Map();
  for (const s of list || []) {
    if (!m.has(s.vehicleId)) m.set(s.vehicleId, []);
    m.get(s.vehicleId).push(s);
  }
  for (const arr of m.values()) arr.sort((a, b) => String(a.scheduledTime || "").localeCompare(String(b.scheduledTime || "")) || (a.submittedAt || 0) - (b.submittedAt || 0));
  return m;
}
export function downloadBlob(filename, content, mime = "text/csv;charset=utf-8") {
  const blob = new Blob(["\uFEFF" + content], { type: mime });
  const url = URL.createObjectURL(blob);
  const a = el("a", { href: url, download: filename, style: { display: "none" } });
  document.body.appendChild(a); a.click();
  setTimeout(() => { URL.revokeObjectURL(url); a.remove(); }, 1500);
}

/* ---------------- v1.2.0: 정기점검(블랙박스·사다리) 공용 도우미 ---------------- */
export function base64ToBlob(b64, mime = "image/jpeg") {
  const binary = atob(b64 || "");
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return new Blob([bytes], { type: mime });
}
/** 사진을 내 기기에 저장 (웹 a[download]) */
export function downloadPhotoBase64(b64, filename) {
  try {
    const url = URL.createObjectURL(base64ToBlob(b64));
    const a = el("a", { href: url, download: filename, style: { display: "none" } });
    document.body.appendChild(a); a.click();
    setTimeout(() => { URL.revokeObjectURL(url); a.remove(); }, 1500);
    return true;
  } catch { toast("사진을 저장하지 못했습니다.", "error"); return false; }
}
/** 사진 공유 (navigator.share 파일 공유 → 안 되면 다운로드로 대체) */
export async function sharePhotoBase64(b64, filename, title = "정기점검 사진") {
  try {
    const file = new File([base64ToBlob(b64)], filename, { type: "image/jpeg" });
    if (navigator.canShare && navigator.canShare({ files: [file] })) {
      await navigator.share({ files: [file], title });
      return true;
    }
  } catch (e) { if (e && e.name === "AbortError") return true; }
  downloadPhotoBase64(b64, filename);
  toast("공유 기능을 쓸 수 없어 사진으로 저장했습니다.", "info");
  return false;
}

export function inspectionType(key) {
  return INSPECTION_TYPES.find((t) => t.key === key) || INSPECTION_TYPES[0];
}
export function inspectionLabel(key) {
  const t = inspectionType(key);
  return `${t.icon} ${t.label}`;
}
/** 불량·미완료 항목 목록 [{key,label,value}] */
export function inspectionIssues(insp) {
  if (!insp) return [];
  const schema = inspectionType(insp.type);
  const items = insp.items || {};
  const out = [];
  for (const it of schema.items) {
    const v = String(items[it.key] == null ? "" : items[it.key]).trim();
    if (INSPECTION_BAD_VALUES.includes(v)) out.push({ key: it.key, label: it.label, value: v });
  }
  return out;
}
/** 항목별 결과 한 줄 (관리자 상세 표시용) */
export function inspectionItemLines(insp) {
  const schema = inspectionType(insp.type);
  const items = (insp && insp.items) || {};
  return schema.items.map((it) => ({ key: it.key, label: it.label, value: String(items[it.key] == null ? "" : items[it.key]) }));
}
export function inspectionBadge(insp) {
  const issues = inspectionIssues(insp);
  if (issues.length) return Pill.red(`이상 ${issues.length}건`);
  return Pill.green("양호");
}
/** 사진 파일명: 정기점검_{type}_{호출부}_{YYYYMMDD}_{n}.jpg */
export function inspectionPhotoFileName(insp, index) {
  const key = sanitizeFileName(`${insp && insp.callsign ? insp.callsign : "차량"}_${String((insp && insp.date) || "").replace(/-/g, "")}_${insp ? insp.type : ""}_${index + 1}`);
  return `정기점검_${key}.jpg`;
}
/* ---------------- v1.2.0 / v1.2.10 / v1.2.36: 소화기 분기 점검 기간 (KST 1·4·7·10월) ----------------
   v1.2.36: ① 작성·업로드 가능 기간 = 1·4·7·10월 해당 월 전체(1일~말일) · ② 미제출 자동 팝업 기간 = 1~10일(업로드할 때까지) */
/** KST(UTC+9) 기준 연·월·일 — 기기 시간대와 무관하게 한국 시간으로 판단 */
export function kstParts(d = new Date()) {
  const t = new Date(d.getTime() + 9 * 3600 * 1000);
  return { y: t.getUTCFullYear(), m: t.getUTCMonth() + 1, d: t.getUTCDate() };
}
export function kstDateStr(d = new Date()) { const p = kstParts(d); return `${p.y}-${pad2(p.m)}-${pad2(p.d)}`; }
/** v1.2.10: 소화기 분기 점검 작성·업로드 가능 기간 — 1·4·7·10월 해당 월 전체(KST · 1일~말일) */
export function isExtinguisherOpen(d = new Date()) {
  const p = kstParts(d);
  return EXTINGUISHER_MONTHS.includes(p.m);
}
/** v1.2.36: 소화기 분기 점검 미제출 자동 팝업 기간 — 1·4·7·10월의 1일~10일(KST · 업로드할 때까지) */
export function isExtinguisherPopupDay(d = new Date()) {
  const p = kstParts(d);
  return EXTINGUISHER_MONTHS.includes(p.m) && p.d >= 1 && p.d <= 10;
}
/** (이전 이름 호환) isExtinguisherActive = 미제출 자동 팝업 기간 (1·4·7·10월 1~10일) */
export function isExtinguisherActive(d = new Date()) { return isExtinguisherPopupDay(d); }
/** v1.2.19: 블랙박스 정기점검 미제출 자동 팝업 기간 — 매월 15일~말일(KST) · 작성·업로드는 매월 1일~말일 언제든 가능 */
export function isBlackboxPopupDay(d = new Date()) {
  return kstParts(d).d >= 15;
}
/** v1.2.13 / v1.2.19 / v1.2.36: 정기점검 통합 미제출 알림 팝업 기간 — 매월 1~2일(사다리) + 1·4·7·10월 1~10일(소화기) + 매월 15일~말일(블랙박스) (KST) */
export function isMonthlyInspectionPopupDay(d = new Date()) {
  const p = kstParts(d);
  return p.d === 1 || p.d === 2 || p.d >= 15 || (EXTINGUISHER_MONTHS.includes(p.m) && p.d >= 1 && p.d <= 10);
}
/** v1.2.19: 팝업 내 블랙박스 항목 안내 문구(웹·Android 공통) — 해당 월로 업데이트 후 업로드 */
export const BLACKBOX_POPUP_NOTICE = "해당 월로 업데이트 후 업로드해 주세요 (펌웨어 업데이트 확인 후 등록 · 이상 시 언제든 미리 등록 가능)";
/** v1.2.13 / v1.2.19 / v1.2.36: 이번 달 통합 팝업 대상(미제출 항목) — 탭 순서 사다리 → 블랙박스 → 소화기
 *  - 매월 1~2일: 사다리(해당 월 미제출 · 월 1회)
 *  - 매월 15일~말일: 블랙박스(해당 월 미제출 · 월 1회 · 해당 월로 업데이트 후 업로드)
 *  - 1·4·7·10월 1~10일: 소화기(해당 분기 미제출 · 분기 점검 · 내용연한 + 게이지 녹색 확인)
 *  - 그 외 날짜: 팝업 없음 */
export function pendingMonthlyInspectionTypes(inspections, d = new Date()) {
  const list = Array.isArray(inspections) ? inspections : [];
  const p = kstParts(d);
  const month = kstDateStr(d).slice(0, 7);
  const q = currentQuarter(d);
  const has = (type) => list.some((i) => i && i.type === type && (type === "extinguisher" ? i.quarter === q : i.month === month));
  const out = [];
  const earlyPopupDay = p.d === 1 || p.d === 2;
  if (earlyPopupDay && !has("ladder")) out.push("ladder");
  if (isBlackboxPopupDay(d) && !has("blackbox")) out.push("blackbox");
  if (isExtinguisherPopupDay(d) && EXTINGUISHER_MONTHS.includes(p.m) && !has("extinguisher")) out.push("extinguisher");
  return out;
}
/** 날짜 문자열("YYYY-MM-DD") → 분기 키 "YYYY-Q1" */
export function quarterOfDateStr(dateStr) {
  const m = /^(\d{4})-(\d{2})/.exec(String(dateStr || ""));
  if (!m) return "";
  const q = Math.floor((Number(m[2]) - 1) / 3) + 1;
  return `${m[1]}-Q${q}`;
}
export function currentQuarter(d = new Date()) { const p = kstParts(d); return `${p.y}-Q${Math.floor((p.m - 1) / 3) + 1}`; }
export function quarterLabel(q) {
  const m = /^(\d{4})-Q([1-4])$/.exec(String(q || ""));
  return m ? `${m[1]}년 ${m[2]}분기` : String(q || "");
}
export function plusQuarters(q, n) {
  const m = /^(\d{4})-Q([1-4])$/.exec(String(q || ""));
  if (!m) return q;
  const idx = Number(m[1]) * 4 + (Number(m[2]) - 1) + n;
  return `${Math.floor(idx / 4)}-Q${(idx % 4) + 1}`;
}
/** 다음 분기 점검 기간 안내 (예: "4월(1~30일)" / "2027년 4월(1~30일)") — 해당 월 내내 작성 가능 */
export function nextExtinguisherPeriodLabel(d = new Date()) {
  const p = kstParts(d);
  if (isExtinguisherOpen(d)) return `${p.m}월 (진행 중)`;
  for (let i = 1; i <= 12; i++) {
    const t = new Date(Date.UTC(p.y, p.m - 1 + i, 1));
    const mm = t.getUTCMonth() + 1, yy = t.getUTCFullYear();
    if (EXTINGUISHER_MONTHS.includes(mm)) {
      const last = new Date(Date.UTC(yy, mm, 0)).getUTCDate();
      return `${yy === p.y ? "" : yy + "년 "}${mm}월(1~${last}일)`;
    }
  }
  return "";
}

/** 월별(분기별) 정기점검 CSV (UTF-8 BOM · BP소팀 열 · 항목별 결과 · 사진 장수 · 이상 유무) */
export function buildInspectionCsv(inspections, { type, month, branchNames = {} }) {
  const schema = inspectionType(type);
  const headers = ["점검일", "BP소팀", "호출부호 [담당지역]", "점검 종류", ...schema.items.map((it) => it.label), "기타(특이사항)", "사진 첨부(장수)", "이상 유무"];
  let sb = "";
  sb += csvRow(["호남안전ON 정기점검 결과", `점검 종류: ${schema.label}`, `기간: ${month}`]);
  sb += csvRow(headers);
  const rows = [...(inspections || [])].sort((a, b) => String(a.date).localeCompare(String(b.date)) || (a.createdAtMs || 0) - (b.createdAtMs || 0));
  for (const insp of rows) {
    const items = insp.items || {};
    const issues = inspectionIssues(insp);
    sb += csvRow([
      insp.date || "", branchNames[insp.branchId] || insp.branchName || insp.branchId || "",
      insp.area ? `${formatCallSign(insp.callsign)} [${insp.area}]` : formatCallSign(insp.callsign),
      schema.label,
      ...schema.items.map((it) => String(items[it.key] == null ? "" : items[it.key])),
      insp.notes || "",
      `${Array.isArray(insp.photos) ? insp.photos.length : 0}장`,
      issues.length ? `이상 ${issues.length}건 (${issues.map((x) => `${x.label}=${x.value}`).join(", ")})` : "양호",
    ]);
  }
  return sb;
}
export function inspectionCsvFileName(branch, month, type) {
  const schema = inspectionType(type);
  const scope = branch ? sanitizeFileName(branch.displayTeamName) + "_" : "";
  return `호남안전ON_정기점검_${schema.label}_${scope}${month}.csv`;
}

export async function shareText(title, body) {
  try {
    if (navigator.share) { await navigator.share({ title, text: body }); return true; }
  } catch (e) { if (e && e.name === "AbortError") return true; }
  try {
    await navigator.clipboard.writeText(body);
    toast("문구를 복사했습니다. 카카오톡 등에 붙여넣어 보내세요.", "ok");
  } catch { toast("복사하지 못했습니다. 문구를 길게 눌러 복사하세요.", "error"); }
  return true;
}
export async function copyText(label, body) {
  try { await navigator.clipboard.writeText(body); toast(`${label} 문구를 복사했습니다.`, "ok"); }
  catch { toast("복사하지 못했습니다.", "error"); }
}
export function smsHref(phone, body) {
  return `sms:${normalizePhone(phone)}?body=${encodeURIComponent(body)}`;
}
export function routeError(e, fallback = "오류가 발생했습니다.") {
  const raw = (e && (e.message || e.code)) ? `${e.code || ""} ${e.message || ""}`.trim() : "";
  if (/permission-denied/i.test(raw)) return "권한이 없어 실행할 수 없습니다. (관리자 권한·승인 상태를 확인하세요)";
  if (/unavailable|network|offline/i.test(raw)) return "네트워크에 연결되지 않아 처리하지 못했습니다.";
  if (/missing or insufficient permissions/i.test(raw)) return "권한이 없어 실행할 수 없습니다.";
  return raw || fallback;
}
