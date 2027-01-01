// v1.2.2: 차량 로그인 상태 배지 + [로그인 기록] 팝업 (소팀장 차량 관리/오늘 현황 · 마스터/본부 현황 공용)
import { el, clear, banner, Pill, showModal, formatStamp, fullDateTimeSec, routeError } from "./util.js";
import * as core from "./core.js";

/** 가입 완료 판정(차량 관리 탭과 동일) — 미가입이면 노란 배지 */
export function vehicleJoinPill(v) {
  if (!v.joinCompleted) return Pill.amber("미가입 · 설치 대기");
  return v.fcmToken ? Pill.green("가입 완료 · 앱 연결됨") : Pill.green("가입 완료 · 웹앱 사용");
}

/** 로그인 상태 배지 — 초록 ● 로그인됨(#16A34A) / 빨강 ● 미로그인(#DC2626) */
export function vehicleLoginPill(v) {
  return v.isLoggedIn ? Pill.loginOn("● 로그인됨") : Pill.loginOff("● 미로그인");
}
/** v1.2.20: 1차량 = 1기기 잠금 배지 — 기기 고정됨(초록) / 기기 미연결(회색) */
export function vehicleDevicePill(v) {
  const bound = !!(v && String(v.boundDeviceId || "").trim());
  return bound ? Pill.green("기기 고정됨") : Pill.gray("기기 미연결");
}

/** 로그인 배지 옆 시각 — 로그인 중이면 최근 접속 시각, 아니면 최근 로그아웃/마지막 로그인 시각 */
export function vehicleLoginMeta(v) {
  if (v.isLoggedIn) return v.lastLoginAtMs ? "최근 접속 " + formatStamp(v.lastLoginAtMs) : "";
  if (v.lastLogoutAtMs) return "최근 로그아웃 " + formatStamp(v.lastLogoutAtMs);
  if (v.lastLoginAtMs) return "마지막 로그인 " + formatStamp(v.lastLoginAtMs);
  return "";
}

/** [로그인 기록] 버튼 — 누르면 해당 차량의 최근 로그인·로그아웃 기록(최신순 50건) 팝업 */
export function loginLogButton(v, branchId, extra = {}) {
  return el("button", {
    type: "button", class: "btn btn-outline btn-sm", text: "로그인 기록", ...extra,
    on: { click: () => openLoginLogModal(v, branchId) },
  });
}

export function openLoginLogModal(v, branchId) {
  const body = el("div", {}, [el("div", { class: "loading-wrap" }, [el("div", { class: "spinner" }), "불러오는 중…"])]);
  showModal({
    title: `${v.displayCallSign} 로그인 기록`,
    body,
    actions: [{ label: "닫기", kind: "outline" }],
  });
  core.listVehicleLoginLogs(v.id, branchId || v.branchId || null).then((logs) => {
    clear(body);
    if (!logs.length) {
      body.appendChild(el("div", { class: "empty", text: "로그인·로그아웃 기록이 없습니다." }));
      return;
    }
    body.appendChild(el("div", { class: "small muted mb6", text: `최근 ${logs.length}건 · 최신순 (기록은 로그인·로그아웃 때만 남습니다)` }));
    const list = el("div", { class: "login-log-list" });
    logs.forEach((l) => {
      const isLogin = l.action === "login";
      list.appendChild(el("div", { class: "login-log-row" }, [
        el("span", { class: "login-log-time", text: fullDateTimeSec(l.atMs) }),
        el("span", { class: `login-log-action ${isLogin ? "on" : "off"}`, text: isLogin ? "🟢 로그인" : "🔴 로그아웃" }),
        el("span", { class: "login-log-platform", text: l.platform === "android" ? "안드로이드 앱" : "웹앱" }),
      ]));
    });
    body.appendChild(list);
  }).catch((e) => {
    clear(body);
    body.appendChild(banner("로그인 기록을 불러오지 못했습니다: " + routeError(e), "error"));
  });
}
