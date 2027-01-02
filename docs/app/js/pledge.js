// v1.2.32: 오늘안전다짐 — 교대(주간/야간) 시간 계산 · 입력 검증 · CSV (순수 함수 모음, DOM/Firebase 없음 → 단위 테스트 가능)
//
//  교대 기준 (KST · UTC+9 고정):
//   · 주간(day)  07:00 ~ 18:59  → shiftDate = 당일 YYYY-MM-DD / 정시 07:00~10:00 · 10:01~18:59 는 지각(late)
//   · 야간(night) 19:00 ~ 익일 06:59
//        · 19:00~23:59 → shiftDate = 당일
//        · 00:00~06:59 → shiftDate = 전날  (같은 야간 회차가 자정을 넘어 이어짐)
//        · 정시 19:00~21:00 · 21:01~익일 06:59 는 지각(late)
//  문서 ID: {branchId}_{vehicleId}_{shiftDate}_{shift}  (결정적 ID → 차량 진입 시 getDoc 1 read)
import { safeStr, safeLong } from "./util.js";

export const PLEDGE_COLLECTION = "safety_pledges";
export const PLEDGE_STATUS_ON_TIME = "on_time";
export const PLEDGE_STATUS_LATE = "late";
export const PLEDGE_SHIFT_DAY = "day";
export const PLEDGE_SHIFT_NIGHT = "night";

export const PLEDGE_MIN_NAME_CHARS = 2;
export const PLEDGE_MAX_NAME_CHARS = 20;
export const PLEDGE_MIN_TEXT_CHARS = 12;
export const PLEDGE_MAX_TEXT_CHARS = 200;

// 상단 취지 안내 (호잇님 확정 문구)
export const PLEDGE_INTRO = "규칙적인 안전다짐은 사고 예방의 첫걸음입니다. 근무 시작 전 직접 작성해 주세요.";

// 보기용 예시 5개 — 터치해도 자동 입력되지 않습니다(보기 전용 텍스트).
export const PLEDGE_EXAMPLES = [
  "오늘도 서두르지 않고 안전하게 출동하겠습니다.",
  "결빙·빗길 구간 감속 운전, 안전 우선으로 근무하겠습니다.",
  "규정 속도 지키고 안전벨트 착용 후 출발하겠습니다.",
  "야간 졸음·시야 주의하며 무사고 복귀하겠습니다.",
  "현장 작업 전 주변 위험요소부터 먼저 확인하겠습니다.",
];

// 관리자 오늘 현황 상단 간략 안내 박스 문구
export const PLEDGE_ADMIN_NOTICE = "📋 오늘안전다짐: 주간 07~10시 · 야간 19~21시 (근무자 이름 + 12자 이상 직접 작성 / 시간 경과 시 지각 제출)";

export const PLEDGE_SHIFT_LABEL = { day: "주간", night: "야간" };
export const PLEDGE_SHIFT_RANGE = { day: "07:00~18:59", night: "19:00~익일 06:59" };
export const PLEDGE_ON_TIME_RANGE = { day: "07:00~10:00", night: "19:00~21:00" };
export const PLEDGE_STATUS_LABEL = { on_time: "정상", late: "지각", missing: "미작성" };

const pad2 = (n) => String(n).padStart(2, "0");

/* ---------------- KST(UTC+9) 기준 날짜·시각 ---------------- */
/** KST 기준 분 단위 시각(0~1439) — 기기 시간대와 무관하게 한국 시간으로 판단 */
export function pledgeKstMinutes(now = new Date()) {
  const t = new Date(now.getTime() + 9 * 3600 * 1000);
  return t.getUTCHours() * 60 + t.getUTCMinutes();
}
/** KST 기준 날짜 문자열 YYYY-MM-DD */
export function pledgeKstDateStr(now = new Date()) {
  const t = new Date(now.getTime() + 9 * 3600 * 1000);
  return `${t.getUTCFullYear()}-${pad2(t.getUTCMonth() + 1)}-${pad2(t.getUTCDate())}`;
}
/** KST 기준 시각 HH:MM (작성 시각 표시용 — epoch ms) */
export function pledgeKstClock(ms) {
  const v = safeLong(ms);
  if (v == null || v <= 0) return "";
  const t = new Date(v + 9 * 3600 * 1000);
  return `${pad2(t.getUTCHours())}:${pad2(t.getUTCMinutes())}`;
}
/** "YYYY-MM-DD"의 전날 날짜 문자열 (순수 날짜 계산) */
export function pledgePrevDateStr(dateStr) {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(String(dateStr || ""));
  if (!m) return "";
  const d = new Date(Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3])));
  d.setUTCDate(d.getUTCDate() - 1);
  return `${d.getUTCFullYear()}-${pad2(d.getUTCMonth() + 1)}-${pad2(d.getUTCDate())}`;
}

/* ---------------- 교대 회차 계산 ----------------
 * 06:59 → 전날 야간(late) · 07:00 → 당일 주간(on_time) · 10:00 → on_time · 10:01 → late
 * 18:59 → 주간(late) · 19:00 → 야간(on_time) · 21:00 → on_time · 21:01 → late · 00:00 → 전날 야간(late)
 */
export function pledgeRoundAt(now = new Date()) {
  const todayK = pledgeKstDateStr(now);
  const min = pledgeKstMinutes(now);
  const mk = (shiftDate, shift, status) => ({
    shiftDate, shift, status,
    shiftLabel: PLEDGE_SHIFT_LABEL[shift],
    shiftRange: PLEDGE_SHIFT_RANGE[shift],
    onTimeRange: PLEDGE_ON_TIME_RANGE[shift],
    late: status === PLEDGE_STATUS_LATE,
    minutes: min,
    roundKey: `${shiftDate}_${shift}`,
  });
  if (min >= 7 * 60 && min <= 18 * 60 + 59) {
    // 주간 07:00 ~ 18:59 (정시 07:00 ~ 10:00)
    return mk(todayK, PLEDGE_SHIFT_DAY, min <= 10 * 60 ? PLEDGE_STATUS_ON_TIME : PLEDGE_STATUS_LATE);
  }
  if (min >= 19 * 60) {
    // 야간 19:00 ~ 23:59 (당일 귀속 · 정시 19:00 ~ 21:00)
    return mk(todayK, PLEDGE_SHIFT_NIGHT, min <= 21 * 60 ? PLEDGE_STATUS_ON_TIME : PLEDGE_STATUS_LATE);
  }
  // 00:00 ~ 06:59 → 전날 야간 회차(지각)
  return mk(pledgePrevDateStr(todayK), PLEDGE_SHIFT_NIGHT, PLEDGE_STATUS_LATE);
}

/** 결정적 문서 ID — {branchId}_{vehicleId}_{shiftDate}_{shift} (getDoc 1 read) */
export function pledgeDocId(branchId, vehicleId, shiftDate, shift) {
  return `${branchId}_${vehicleId}_${shiftDate}_${shift}`;
}
/** 회차 키(문서 ID) */
export function pledgeRoundDocId(branchId, vehicleId, round) {
  return pledgeDocId(branchId, vehicleId, round && round.shiftDate, round && round.shift);
}

/* ---------------- 입력 검증 ---------------- */
/** 근무자 이름 정리 — 앞뒤 공백 제거 + 연속 공백 1칸 */
export function normalizePledgeName(raw) {
  return String(raw == null ? "" : raw).trim().replace(/\s+/g, " ");
}
/** 오늘 근무자 이름(1명) — 앞뒤 공백 제거 후 2자 이상 */
export function validatePledgeName(raw) {
  const value = normalizePledgeName(raw);
  if (!value) return { ok: false, value, message: "오늘 근무자 이름을 입력해 주세요." };
  if (value.length < PLEDGE_MIN_NAME_CHARS) return { ok: false, value, message: `근무자 이름을 ${PLEDGE_MIN_NAME_CHARS}자 이상 입력해 주세요.` };
  if (value.length > PLEDGE_MAX_NAME_CHARS) return { ok: false, value, message: `근무자 이름은 ${PLEDGE_MAX_NAME_CHARS}자 이하로 입력해 주세요.` };
  if (!/[가-힣A-Za-z]/.test(value)) return { ok: false, value, message: "근무자 이름을 한글 또는 영문으로 입력해 주세요." };
  return { ok: true, value, message: "" };
}

/** 공백을 뺀 글자 수(코드 포인트 기준) */
export function pledgeCompactText(raw) {
  return String(raw == null ? "" : raw).replace(/\s+/g, "");
}
/** 안전운전 다짐 문구 — 직접 타이핑 · 공백 제외 12자 이상 (공백·특수문자·동일문자 반복만은 차단) */
export function validatePledgeText(raw) {
  const value = String(raw == null ? "" : raw).trim();
  const compact = pledgeCompactText(raw);
  const length = [...compact].length;
  if (length < PLEDGE_MIN_TEXT_CHARS) {
    return { ok: false, value, length, message: `안전운전 다짐을 공백 제외 ${PLEDGE_MIN_TEXT_CHARS}자 이상 직접 입력해 주세요. (현재 ${length}자)` };
  }
  if (length > PLEDGE_MAX_TEXT_CHARS) {
    return { ok: false, value, length, message: `다짐 문구는 ${PLEDGE_MAX_TEXT_CHARS}자 이하로 입력해 주세요.` };
  }
  if (!/[가-힣A-Za-z0-9]/.test(compact)) {
    return { ok: false, value, length, message: "특수문자만으로는 제출할 수 없습니다. 한글·영문·숫자를 포함해 직접 작성해 주세요." };
  }
  if (new Set(compact).size < 3) {
    return { ok: false, value, length, message: "같은 문자만 반복해서는 제출할 수 없습니다. 직접 작성해 주세요." };
  }
  return { ok: true, value, length, message: "" };
}

/* ---------------- Firestore 문서 파싱 (Android Models 와 동일 규칙) ---------------- */
export function parsePledge(id, d) {
  if (!d) return null;
  const branchId = safeStr(d.branchId) || "";
  const vehicleId = safeStr(d.vehicleId) || "";
  const shiftDate = safeStr(d.shiftDate) || "";
  const shift = safeStr(d.shift) || "";
  if (!branchId || !vehicleId || !shiftDate || (shift !== "day" && shift !== "night")) return null;
  const status = safeStr(d.status) === PLEDGE_STATUS_LATE ? PLEDGE_STATUS_LATE : PLEDGE_STATUS_ON_TIME;
  const createdAtMs = safeLong(d.createdAtMs) ?? 0;
  return {
    id,
    branchId, vehicleId,
    callsign: safeStr(d.callsign) || "",
    shiftDate, shift,
    workerName: safeStr(d.workerName) || "",
    text: safeStr(d.text) || "",
    status, createdAtMs,
    appVersion: safeStr(d.appVersion) || "",
  };
}

/** 목록 → 문서 ID(또는 branch_vehicle_shiftDate_shift 키) 맵 */
export function pledgeKeyOf(p) {
  if (!p) return "";
  return `${p.branchId}_${p.vehicleId}_${p.shiftDate}_${p.shift}`;
}
export function mapPledges(list) {
  const map = new Map();
  for (const p of list || []) {
    if (!p) continue;
    map.set(pledgeKeyOf(p), p);
  }
  return map;
}
/** 차량 카드용 — 그 차량의 그 날짜 주간/야간 다짐 */
export function pledgesForVehicleDay(map, branchId, vehicleId, date) {
  const empty = { day: null, night: null };
  if (!map) return empty;
  return {
    day: map.get(`${branchId}_${vehicleId}_${date}_day`) || null,
    night: map.get(`${branchId}_${vehicleId}_${date}_night`) || null,
  };
}

/** 상태별 요약 숫자 — 정시 / 지각 / 미작성 (활성 차량 × 주간·야간 = 2회차) */
export function summarizePledges(vehicles, pledgeMap, date) {
  let onTime = 0, late = 0, missing = 0;
  for (const v of vehicles || []) {
    for (const shift of ["day", "night"]) {
      const p = pledgeMap && pledgeMap.get(`${v.branchId}_${v.id}_${date}_${shift}`);
      if (!p) missing++;
      else if (p.status === PLEDGE_STATUS_LATE) late++;
      else onTime++;
    }
  }
  return { onTime, late, missing, total: (vehicles || []).length * 2 };
}

/* ---------------- CSV (UTF-8 BOM 은 downloadBlob 이 추가) ----------------
 * 컬럼: 날짜, 교대, 지사, 차량, 상태, 근무자명, 작성시각, 다짐문구  — 미작성 차량도 포함 */
export const PLEDGE_CSV_HEADERS = ["날짜", "교대", "지사", "차량", "상태", "근무자명", "작성시각", "다짐문구"];
function csvCell(v) { return `"${String(v == null ? "" : v).replace(/"/g, '""')}"`; }
function csvRow(cols) { return cols.map(csvCell).join(",") + "\r\n"; }

export function buildPledgeCsv(dates, branches, vehicles, pledges) {
  const branchName = new Map((branches || []).map((b) => [b.id, b.displayTeamName || b.name || b.id]));
  const map = mapPledges(pledges || []);
  const active = (vehicles || []).filter((v) => v.active !== false)
    .sort((a, b) => String(branchName.get(a.branchId) || a.branchId).localeCompare(String(branchName.get(b.branchId) || b.branchId))
      || String(a.callsign || "").localeCompare(String(b.callsign || "")));
  let sb = "";
  sb += csvRow(PLEDGE_CSV_HEADERS);
  for (const date of dates || []) {
    for (const v of active) {
      for (const shift of ["day", "night"]) {
        const p = map.get(`${v.branchId}_${v.id}_${date}_${shift}`);
        const statusText = !p ? PLEDGE_STATUS_LABEL.missing : (p.status === PLEDGE_STATUS_LATE ? PLEDGE_STATUS_LABEL.late : PLEDGE_STATUS_LABEL.on_time);
        sb += csvRow([
          date,
          PLEDGE_SHIFT_LABEL[shift],
          branchName.get(v.branchId) || v.branchId,
          v.displayCallSign || v.displayTitle || v.callsign || v.id,
          statusText,
          p ? p.workerName : "",
          p ? pledgeKstClock(p.createdAtMs) : "",
          p ? p.text : "",
        ]);
      }
    }
  }
  return sb;
}

export function pledgeCsvFileName(branch, periodKey) {
  const scope = branch ? String(branch.displayTeamName || branch.name || "").replace(/[\\/:*?"<>|\s]/g, "_").replace(/^_+|_+$/g, "") + "_" : "";
  return `호남안전ON_오늘안전다짐_${scope}${periodKey}.csv`;
}
