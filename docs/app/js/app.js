// 호남안전ON PWA 진입점 — 로그인 / 세션 복원 / 점검 모드 / 역할별 화면 라우팅
import { APP_NAME, APP_VERSION, PWA_URL, SELECT_PAGE_URL } from "./config.js";
import {
  el, clear, card, banner, button, field, textInput, toast, showModal, routeError,
} from "./util.js";
import * as core from "./core.js";
import { renderVehicle } from "./vehicle.js";
import { renderManager } from "./manager.js";
import { renderAdmin } from "./admin.js";
// v1.2.34: 홈 화면 아이콘 미확인 알림 배지 (Badging API · 앱 복귀 시 재동기화 · 로그아웃 시 해제)
import { bindBadgeLifecycle, clearAppBadgeNow } from "./badge.js";

const root = document.getElementById("app");
const bannerHost = document.getElementById("iosBannerHost");

/* ---------------- v1.2.1: 차량 배포 전용 로그인 모드 ----------------
   · ?mode=vehicle 또는 기존 차량 초대 링크 파라미터(tab=vehicle / role / branchId / callsign)로 접속하면
     localStorage(honam_vehicle_only = "1")에 저장 → 새로고침·홈 화면 추가·로그아웃 뒤에도 계속 차량 전용 화면.
   · ?mode=admin 으로 접속하면 해제 → 관리자 로그인 · 차량 가입/입장 · 마스터 3개 탭 표시.
   · 기본 주소(/app/)는 저장된 값이 없으면 기존처럼 3개 탭 표시. */
const VEHICLE_ONLY_KEY = "honam_vehicle_only";
function isVehicleOnlyMode() {
  try {
    const p = new URLSearchParams(location.search);
    const mode = String(p.get("mode") || "").toLowerCase();
    if (mode === "admin") { localStorage.removeItem(VEHICLE_ONLY_KEY); return false; }
    const hasVehicleParam = p.get("tab") === "vehicle" || p.has("role") || p.has("branchId") || p.has("callsign");
    if (mode === "vehicle" || hasVehicleParam) { localStorage.setItem(VEHICLE_ONLY_KEY, "1"); return true; }
    return localStorage.getItem(VEHICLE_ONLY_KEY) === "1";
  } catch { return false; }
}

let session = null;
let maintenanceOn = false;
let currentCleanup = null;
let booted = false;
let lastRouteKey = "";
let cooldownTimer = null;
let policyUnsub = null;

function subscribePolicy() {
  if (policyUnsub) { try { policyUnsub(); } catch {} }
  policyUnsub = core.observeSecurityPolicy((p) => {
    const next = !!(p && p.maintenanceMode);
    if (next !== maintenanceOn) { maintenanceOn = next; if (booted) route(true); }
  });
}

/* ---------------- iOS 홈 화면 추가 안내 (iOS 비-standalone 에서만) ---------------- */
function setupIosBanner() {
  if (!bannerHost) return;
  const ua = navigator.userAgent || "";
  const isIOS = /iPhone|iPad|iPod/i.test(ua) || (navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1);
  const standalone = window.navigator.standalone === true || window.matchMedia("(display-mode: standalone)").matches;
  if (!isIOS || standalone) return;
  let dismissed = false;
  try { dismissed = localStorage.getItem("honam_ios_banner_dismissed") === "1"; } catch {}
  if (dismissed) return;
  clear(bannerHost);
  bannerHost.appendChild(el("div", { class: "ios-banner" }, [
    el("span", { class: "grow", text: "아이폰: 하단 공유 버튼(□↑) → [홈 화면에 추가]를 누르면 앱처럼 열려요. 알림은 홈 화면에 추가한 뒤 아이폰 설정에서 허용해야 합니다." }),
    el("button", { type: "button", text: "닫기", on: { click: () => { try { localStorage.setItem("honam_ios_banner_dismissed", "1"); } catch {} clear(bannerHost); } } }),
  ]));
}

/* ---------------- 서비스 워커 + 새 버전 자동 업데이트 팝업 ---------------- */
let swRegistration = null;
let swUpdateModal = null;
let swUpdatePrompted = false;   // 이번 화면에서 업데이트 팝업을 이미 띄웠는지
let applyingUpdate = false;      // 사용자가 [업데이트 적용]을 눌렀을 때만 새로고침
let reloading = false;           // controllerchange → 새로고침 1회만(무한 리로드 방지)
let lastUpdateCheckAt = 0;
let waitingVersion = "";         // v1.2.28: 대기 중인 새 버전 번호(예: "1.2.28")

function reloadForUpdate() {
  if (reloading) return;
  reloading = true;
  hideUpdateBanner();
  window.location.reload();
}

/* v1.2.28: 대기 중인 새 서비스워커의 버전 번호 — 새 껍데기의 js/config.js 를 캐시 없이 읽어 APP_VERSION 추출 */
async function resolveWaitingVersion() {
  if (waitingVersion) return waitingVersion;
  try {
    const res = await fetch("./js/config.js?ts=" + Date.now(), { cache: "no-store" });
    const text = await res.text();
    const m = text.match(/APP_VERSION\s*=\s*["']([^"']+)["']/);
    if (m && m[1]) waitingVersion = m[1];
  } catch {}
  return waitingVersion;
}

/* 원터치 업데이트 적용 — 대기 중인 새 서비스워커를 활성화(SKIP_WAITING) → controllerchange 가 새로고침 */
function applyUpdate(waitingWorker) {
  if (applyingUpdate) return;
  applyingUpdate = true;
  hideUpdateBanner();
  const worker = (swRegistration && swRegistration.waiting) || waitingWorker;
  if (worker) {
    try { worker.postMessage({ type: "SKIP_WAITING" }); } catch {}
    // 서비스워커가 바로 활성화되지 않을 때를 대비한 안전장치(한 번만 새로고침)
    setTimeout(() => { if (!reloading) reloadForUpdate(); }, 4000);
  } else {
    reloadForUpdate();
  }
}

/* v1.2.28: 상단 새 버전 배너 — 팝업에서 [나중에]를 눌러도 언제든 원터치로 적용할 수 있게 */
function showUpdateBanner(waitingWorker) {
  const host = document.getElementById("updateBannerHost");
  if (!host || applyingUpdate) return;
  resolveWaitingVersion().then((ver) => {
    if (applyingUpdate) return;
    const label = ver ? `v${ver}` : "새 버전";
    clear(host);
    host.appendChild(el("div", { class: "update-banner" }, [
      el("span", { class: "grow", text: `🔄 새 버전(${label}) 업데이트가 준비되었습니다.` }),
      el("button", { type: "button", class: "btn btn-primary btn-sm", text: "지금 적용", on: { click: () => applyUpdate(waitingWorker) } }),
    ]));
  });
}

function hideUpdateBanner() {
  const host = document.getElementById("updateBannerHost");
  if (host) clear(host);
}

function showUpdatePrompt(waitingWorker) {
  if (swUpdatePrompted || swUpdateModal) return;
  swUpdatePrompted = true;
  resolveWaitingVersion().then((ver) => {
    swUpdateModal = showModal({
      title: ver ? `🔄 새 버전(v${ver}) 업데이트` : "🔄 새 버전이 업데이트되었습니다",
      body: "아래 [업데이트 적용] 버튼을 누르면 다시 로그인하지 않고 최신 화면으로 바뀝니다.",
      dismissable: false,
      onClose: () => { swUpdateModal = null; },
      actions: [
        {
          label: "업데이트 적용",
          kind: "primary",
          onClick: () => {
            if (applyingUpdate) return true;
            const dialog = swUpdateModal && swUpdateModal.dialog;
            if (dialog) dialog.querySelectorAll("button").forEach((b) => { if (b.textContent === "업데이트 적용") b.textContent = "적용 중…"; });
            applyUpdate(waitingWorker);
            return true; // 새 버전으로 새로고침될 때까지 팝업 유지
          },
        },
        { label: "나중에", kind: "outline", onClick: () => { showUpdateBanner(waitingWorker); } },
      ],
    });
  });
}

function trackInstallingWorker(installing) {
  if (!installing) return;
  installing.addEventListener("statechange", () => {
    // 첫 설치(기존 컨트롤러 없음)는 팝업 없음 · 새 버전이 설치 완료되어 대기 상태가 되면 팝업
    if (installing.state === "installed" && navigator.serviceWorker.controller) {
      showUpdatePrompt(installing);
    }
  });
}

function checkSWUpdate() {
  const reg = swRegistration;
  if (!reg || !navigator.onLine) return;
  const now = Date.now();
  if (now - lastUpdateCheckAt < 10000) return; // 탭 전환이 연속될 때 과도한 체크 방지
  lastUpdateCheckAt = now;
  reg.update().then(() => {
    if (reg.waiting && navigator.serviceWorker.controller) showUpdatePrompt(reg.waiting);
  }).catch(() => {});
}

/* ---------------- v1.2.3: 알림 클릭 → 차량 '안전체크' 탭 직행 ----------------
   · 서비스워커(sw.js notificationclick)가 열려 있는 창에 postMessage({type:'OPEN_SAFETY_CHECK'}) 를 보내면
     차량 화면이 바로 '안전체크' 탭으로 이동합니다(미제출 회차 1건이면 작성 모달).
   · 창이 로그인 화면 등에 있으면 pendingOpenCheck 에 저장해 두었다가 차량 화면이 뜰 때 전달합니다.
   · ?go=check 주소로 새 창이 열릴 때도 vehicle.js 가 같은 동작을 합니다. */
let pendingOpenCheck = false;

function queryRequestsCheck() {
  try {
    const p = new URLSearchParams(location.search);
    return p.get("go") === "check" || p.get("push") === "1";
  } catch { return false; }
}

function onServiceWorkerMessage(event) {
  const d = event.data || {};
  if (!d || d.type !== "OPEN_SAFETY_CHECK") return;
  // v1.2.23: 긴급 안전 메시지 알림 클릭은 안전체크 탭이 아니라 긴급 팝업이 자동으로 뜨므로 탭 이동을 하지 않는다
  if (d.go === "urgent" || String(d.url || "").includes("go=urgent")) {
    const port = event.ports && event.ports[0];
    if (port) { try { port.postMessage({ type: "OPEN_SAFETY_CHECK_ACK", opened: true }); } catch {} }
    return;
  }
  // v1.2.25: 중대재해 알림 클릭 — 열려 있는 차량 화면이면 '중대재해' 탭으로 바로 이동(ACK). 아니면 go=disaster 주소로 이동
  if (d.go === "disaster" || String(d.url || "").includes("go=disaster")) {
    let openedDisaster = false;
    if (typeof window.__honamOpenDisaster === "function") {
      try { openedDisaster = window.__honamOpenDisaster(d) !== false; } catch { openedDisaster = false; }
    }
    const dport = event.ports && event.ports[0];
    if (dport) { try { dport.postMessage({ type: "OPEN_SAFETY_CHECK_ACK", opened: openedDisaster }); } catch {} }
    return;
  }
  let opened = false;
  if (typeof window.__honamOpenCheck === "function") {
    try { opened = window.__honamOpenCheck(d) !== false; } catch { opened = false; }
  }
  if (!opened) pendingOpenCheck = true;
  const port = event.ports && event.ports[0];
  if (port) { try { port.postMessage({ type: "OPEN_SAFETY_CHECK_ACK", opened }); } catch {} }
}

function registerSW() {
  if (!("serviceWorker" in navigator)) return;
  try { navigator.serviceWorker.addEventListener("message", onServiceWorkerMessage); } catch {}
  // 새 서비스워커가 페이지를 넘겨받으면(controllerchange) → 사용자가 [업데이트 적용]을 누른 경우에만 1회 새로고침
  navigator.serviceWorker.addEventListener("controllerchange", () => {
    if (!applyingUpdate || reloading) return;
    reloadForUpdate();
  });
  navigator.serviceWorker.register("./sw.js").then((reg) => {
    swRegistration = reg;
    // 이미 대기 중인 새 버전이 있으면 바로 팝업
    if (reg.waiting && navigator.serviceWorker.controller) showUpdatePrompt(reg.waiting);
    if (reg.installing) trackInstallingWorker(reg.installing);
    reg.addEventListener("updatefound", () => trackInstallingWorker(reg.installing));
    checkSWUpdate(); // 페이지 진입 시 1회
  }).catch((e) => console.warn("SW 등록 실패", e));
  // 앱을 다시 열 때(백그라운드 → 화면 복귀) 새 버전 확인 1회
  document.addEventListener("visibilitychange", () => {
    if (document.visibilityState === "visible") checkSWUpdate();
  });
}

/* ---------------- 라우팅 ---------------- */
async function route(force = false) {
  const key = `${session ? `${session.uid}:${session.role}:${session.branchId || ""}:${session.vehicleId || ""}` : "anon"}|${maintenanceOn}`;
  if (!force && key === lastRouteKey) return;
  lastRouteKey = key;
  if (currentCleanup) { try { currentCleanup(); } catch {} currentCleanup = null; }
  window.__honamOpenCheck = null;
  window.__honamOpenDisaster = null;
  if (maintenanceOn && (!session || session.role !== "master")) { renderMaintenance(); return; }
  // v1.2.34: 로그인 전(로그아웃 상태)에는 아이콘 배지를 항상 해제
  if (!session) { try { clearAppBadgeNow(); } catch {} renderLogin(); return; }
  try {
    if (session.role === "vehicle") {
      const wantCheck = pendingOpenCheck || queryRequestsCheck();
      pendingOpenCheck = false;
      currentCleanup = await renderVehicle(root, { session, onLogout: doLogout, openCheckOnStart: wantCheck });
    } else {
      pendingOpenCheck = false;
      if (session.role === "branch_manager") currentCleanup = await renderManager(root, { session, onLogout: doLogout });
      else currentCleanup = await renderAdmin(root, { session, onLogout: doLogout });
    }
  } catch (e) {
    clear(root);
    root.appendChild(el("div", { class: "page" }, [banner("화면을 표시하지 못했습니다: " + routeError(e), "error"), button("다시 시도", () => route(true), "primary")]));
  }
}

async function doLogout() {
  // v1.2.34: 로그아웃 시 홈 화면 아이콘 배지 즉시 해제(clearAppBadge · 저장 카운트 0)
  try { await clearAppBadgeNow(); } catch {}
  try { await core.logout(); } catch {}
  session = null;
  lastRouteKey = "";
  try { await core.ensureSignedIn(); } catch {}
  try { const p = await core.getSecurityPolicy(); maintenanceOn = !!(p && p.maintenanceMode); } catch {}
  subscribePolicy();
  route(true);
}

/* ---------------- 점검(마스터 잠금) 화면 ---------------- */
function renderMaintenance() {
  clear(root);
  root.appendChild(el("header", { class: "app-bar light" }, [
    el("div", { class: "bar-text" }, [el("div", { class: "bar-title", text: APP_NAME }), el("div", { class: "bar-sub", text: "점검 중" })]),
    session ? el("button", { type: "button", class: "bar-btn", text: "로그아웃", on: { click: doLogout } }) : null,
  ]));
  root.appendChild(el("div", { class: "page" }, [
    card(
      el("div", { class: "title", text: "현재 마스터 관리자 점검 중이라 접근이 제한됩니다." }),
      el("div", { class: "small muted", text: "마스터가 잠금 모드를 끄면 다시 사용할 수 있습니다." }),
      el("div", { class: "mt10" }, [button("다시 확인", async () => {
        try { const p = await core.getSecurityPolicy(); maintenanceOn = !!(p && p.maintenanceMode); } catch {}
        lastRouteKey = ""; route(true);
      }, "primary", { class: "btn btn-primary btn-block" })]),
    ),
  ]));
}

/* ---------------- 로그인 화면 ---------------- */
function tabKeyOf(tab) { return tab === "vehicle" ? "vehicle" : tab === "master" ? "master" : "admin"; }

function renderLogin() {
  clear(root);
  const vehicleOnly = isVehicleOnlyMode();
  const remembered = core.loadRememberedLogin();
  let tab = "admin";
  try {
    const p = new URLSearchParams(location.search);
    const qTab = p.get("tab");
    if (vehicleOnly) tab = "vehicle";
    // v1.2.16: 소팀장 아이폰 초대 링크(?mode=admin)는 [관리자·소팀장 로그인] 화면이 바로 열립니다.
    else if (String(p.get("mode") || "").toLowerCase() === "admin") tab = "admin";
    else if (qTab === "vehicle" || qTab === "admin" || qTab === "master") tab = qTab;
    else if (remembered.lastTab === "vehicle" || remembered.lastTab === "master") tab = remembered.lastTab;
  } catch { tab = vehicleOnly ? "vehicle" : "admin"; }

  let adminTeam = remembered.adminTeam, adminName = remembered.adminName, adminPhone = remembered.adminPhone, adminPin = "";
  let vehicleTeam = remembered.vehicleTeam, vehicleCallSign = remembered.vehicleCallSign, vehiclePhone = remembered.vehiclePhone, vehiclePin = "";
  let masterName = remembered.masterName, masterPhone = remembered.masterPhone, masterPass = "";
  let autoLogin = core.isAutoLoginEnabled();
  let busy = false, message = null, pinRequired = false;
  // v1.2.20: 세션 복원 중 다른 기기로 잠겨 로그아웃된 경우 로그인 화면에 안내 표시
  try { const notice = core.takeDeviceLockedNotice(); if (notice) message = notice; } catch {}
  let failStreak = 0, cooldownLeft = 0;

  const hero = el("div", { class: "login-hero" }, [
    el("img", { src: "../assets/adt-logo-white.png", alt: "ADT캡스" }),
    el("h1", { text: APP_NAME }),
    // v1.2.17: 고정 브랜드 표기 통일 — ADT캡스 남원지사 안전관리 → ADT캡스 호남BP팀
    el("p", { class: "login-brand", text: "ADT캡스 호남BP팀" }),
    el("p", { text: "매일 다른 시간 · 안전 문구 확인 · 체크리스트 제출" }),
  ]);
  const wrap = el("div", { class: "login-wrap" });
  root.appendChild(hero); root.appendChild(wrap);

  const draw = () => {
    clear(wrap);
    const theCard = el("div", { class: "card" });
    if (vehicleOnly) {
      // v1.2.1: 차량 전용 모드 — 관리자 로그인·마스터 탭은 만들지도 않고, 차량 가입/입장 폼만 표시
      theCard.appendChild(el("div", { class: "vehicle-only-guide", text: "🚚 차량 전용 안전체크 · 정기점검" }));
    } else {
      const tabsEl = el("div", { class: "tabs", style: { position: "static", borderRadius: "12px", marginBottom: "8px", padding: "4px" } });
      [["admin", "관리자 로그인"], ["vehicle", "차량 가입/입장"], ["master", "마스터"]].forEach(([k, lb]) => {
        tabsEl.appendChild(el("button", { type: "button", class: `tab${tab === k ? " active" : ""}`, text: lb, on: { click: () => {
          tab = k; message = null; pinRequired = false; failStreak = 0; core.rememberLogin({ lastTab: tabKeyOf(k) }); draw();
        } } }));
      });
      theCard.appendChild(tabsEl);
      theCard.appendChild(el("div", { class: "small muted mb6", text: "지난번 입력한 이름·소팀명·호출부호·핸드폰번호는 자동으로 채워집니다. PIN·비밀번호는 저장하지 않아 항상 빈칸입니다." }));
    }
    if (maintenanceOn) theCard.appendChild(banner("현재 마스터 관리자 점검 중이라 접근이 제한됩니다.\n마스터만 로그인할 수 있습니다.", "error"));
    if (message) theCard.appendChild(banner(message, "error"));
    if (cooldownLeft > 0) theCard.appendChild(banner(`로그인 시도가 많아 ${cooldownLeft}초 후 다시 시도할 수 있습니다.`, "error"));

    const submitBtn = el("button", { type: "button", class: "btn btn-primary btn-big btn-block mt10" });
    const refreshBtn = () => {
      submitBtn.disabled = busy || cooldownLeft > 0;
      submitBtn.textContent = busy ? "확인 중…" : cooldownLeft > 0 ? `잠시 후 다시 시도 (${cooldownLeft}초)` : tab === "admin" ? "관리자 로그인" : tab === "vehicle" ? "가입 / 입장" : "마스터 로그인";
    };
    refreshBtn();

    const mkInput = (value, onInput, props = {}) => {
      const inp = el("input", { type: "text", class: "input", ...props });
      inp.value = value;
      inp.addEventListener("input", () => onInput(inp.value));
      return inp;
    };

    if (tab === "admin") {
      const teamIn = mkInput(adminTeam, (v) => { adminTeam = v; }, { placeholder: "예: 광주BP소팀, 남원BP소팀" });
      const nameIn = mkInput(adminName, (v) => { adminName = v; }, { placeholder: "예: 홍길동" });
      const phoneIn = mkInput(adminPhone, (v) => { adminPhone = v; }, { type: "tel", inputmode: "tel", placeholder: "010-1234-5678" });
      const pinIn = mkInput(adminPin, (v) => { adminPin = v.replace(/\D/g, "").slice(0, 4); pinIn.value = adminPin; }, { type: "password", inputmode: "numeric", maxlength: "4", placeholder: "PIN 없는 계정은 비워두세요" });
      if (pinRequired) theCard.appendChild(banner("PIN이 필요합니다.", "info"));
      theCard.appendChild(field("소팀명 (소팀장만 입력 · 본부 관리자는 비워두세요)", teamIn));
      theCard.appendChild(field("소팀장 이름 (본부 관리자는 본인 이름)", nameIn));
      theCard.appendChild(field("핸드폰번호", phoneIn));
      theCard.appendChild(field("PIN 4자리 (선택)", pinIn));
      theCard.appendChild(makeAutoLoginRow());
      theCard.appendChild(submitBtn);
      theCard.appendChild(el("div", { class: "small muted mt10 pre", text: "· 본부 관리자(HQ): 마스터가 등록한 이름+핸드폰번호로 자동 판별됩니다.\n· 소팀장: 마스터가 등록한 소팀명+소팀장 이름+핸드폰번호로 입장합니다. 마스터 승인 전에는 [마스터 재승인이 필요합니다] 안내가 뜹니다." }));
      submitBtn.addEventListener("click", async () => {
        busy = true; message = null; pinRequired = false; refreshBtn();
        const r = await core.loginAdmin(adminTeam, adminName, adminPhone, adminPin);
        busy = false;
        if (r.ok) {
          core.rememberLogin({ lastTab: "admin", adminTeam: adminTeam.trim(), adminName: adminName.trim(), adminPhone: adminPhone.trim() });
          core.setAutoLoginEnabled(autoLogin);
          core.markTabSessionActive(); // v1.2.0: 새로고침·업데이트 리로드에도 로그아웃되지 않도록 탭 세션 유지
          session = r.session; lastRouteKey = ""; route(true); return;
        }
        message = r.message || "로그인 실패";
        if (r.pinRequired) pinRequired = true;
        onLoginFailure();
        draw();
      });
    } else if (tab === "vehicle") {
      const teamIn = mkInput(vehicleTeam, (v) => { vehicleTeam = v; }, { placeholder: "예: 남원BP소팀" });
      const csIn = mkInput(vehicleCallSign, (v) => { vehicleCallSign = v; }, { placeholder: "예: 592호" });
      const phoneIn = mkInput(vehiclePhone, (v) => { vehiclePhone = v; }, { type: "tel", inputmode: "tel", placeholder: "010-1234-5678" });
      const pinIn = mkInput(vehiclePin, (v) => { vehiclePin = v.replace(/\D/g, "").slice(0, 4); pinIn.value = vehiclePin; }, { type: "password", inputmode: "numeric", maxlength: "4", placeholder: "PIN 없는 차량은 비워두세요" });
      if (pinRequired) theCard.appendChild(banner("PIN이 필요합니다.", "info"));
      theCard.appendChild(field("소팀명 (선택)", teamIn));
      theCard.appendChild(field("호출부호", csIn));
      theCard.appendChild(field("핸드폰번호 (지사팀장이 등록한 번호)", phoneIn));
      theCard.appendChild(field("PIN 4자리 (선택)", pinIn));
      theCard.appendChild(makeAutoLoginRow());
      theCard.appendChild(submitBtn);
      theCard.appendChild(el("div", { class: "small muted mt10 pre", text: "지사팀장이 등록한 [호출부호 + 핸드폰번호]와 일치하는 차량은 별도 승인 없이 바로 입장·사용됩니다.\n일치하지 않거나 비활성화된 차량은 가입이 차단됩니다.\n한 차량은 처음 로그인한 기기 1대에만 연결됩니다. 기기를 바꿨다면 소팀장에게 [기기 초기화]를 요청하세요." }));
      submitBtn.addEventListener("click", async () => {
        busy = true; message = null; pinRequired = false; refreshBtn();
        const r = await core.joinVehicle(vehicleCallSign, vehiclePhone, vehiclePin, vehicleTeam);
        busy = false;
        if (r.ok) {
          core.rememberLogin({ lastTab: "vehicle", vehicleTeam: vehicleTeam.trim(), vehicleCallSign: vehicleCallSign.trim(), vehiclePhone: vehiclePhone.trim() });
          core.setAutoLoginEnabled(autoLogin);
          core.markTabSessionActive(); // v1.2.0: 새로고침·업데이트 리로드에도 로그아웃되지 않도록 탭 세션 유지
          session = r.session; lastRouteKey = ""; route(true); return;
        }
        message = r.message || "가입 실패";
        if (r.pinRequired) pinRequired = true;
        onLoginFailure();
        draw();
      });
    } else {
      const nameIn = mkInput(masterName, (v) => { masterName = v; }, { placeholder: "콘솔에 등록한 이름" });
      const phoneIn = mkInput(masterPhone, (v) => { masterPhone = v; }, { type: "tel", inputmode: "tel", placeholder: "010-1234-5678" });
      const passIn = mkInput(masterPass, (v) => { masterPass = v; }, { type: "password", placeholder: "콘솔에 등록한 비밀번호" });
      theCard.appendChild(field("마스터 이름", nameIn));
      theCard.appendChild(field("핸드폰번호", phoneIn));
      theCard.appendChild(field("비밀번호 (영문+숫자)", passIn));
      theCard.appendChild(makeAutoLoginRow());
      theCard.appendChild(submitBtn);
      theCard.appendChild(el("div", { class: "small muted mt10 pre", text: "개발자 마스터 1명 전용입니다. Firebase 콘솔의 system_config/master_admin 에\n이름 · 전화해시 · 비밀번호해시(SHA-256)를 등록해야 로그인됩니다." }));
      submitBtn.addEventListener("click", async () => {
        busy = true; message = null; refreshBtn();
        const r = await core.loginMaster(masterName, masterPhone, masterPass);
        busy = false;
        if (r.ok) {
          core.rememberLogin({ lastTab: "master", masterName: masterName.trim(), masterPhone: masterPhone.trim() });
          core.setAutoLoginEnabled(autoLogin);
          core.markTabSessionActive(); // v1.2.0: 새로고침·업데이트 리로드에도 로그아웃되지 않도록 탭 세션 유지
          session = r.session; lastRouteKey = ""; route(true); return;
        }
        message = r.message || "로그인 실패";
        onLoginFailure();
        draw();
      });
    }
    wrap.appendChild(theCard);
    // v1.2.17: 로그인 화면 하단 고정 브랜드 표기 (Android LoginScreen 하단과 동일)
    wrap.appendChild(el("div", { class: "small muted mt10", style: { textAlign: "center" }, text: "ADT캡스 호남BP팀 · 호남안전ON" }));
    wrap.appendChild(el("div", { class: "small muted mt6", style: { textAlign: "center" }, text: "호남안전ON 웹앱 v" + APP_VERSION }));
    if (!vehicleOnly) {
      wrap.appendChild(el("div", { class: "small muted mt6", style: { textAlign: "center" } }, [
        el("a", { href: SELECT_PAGE_URL, text: "설치·접속 페이지 (안드로이드 앱 · 아이폰/업무폰 웹앱)" }),
        " · 웹앱은 [알림 받기] 버튼으로 웹 푸시(잠금화면 알림)를 받을 수 있습니다(아이폰은 홈 화면 추가 후 허용).",
      ]));
    }
  };

  function makeAutoLoginRow() {
    const chk = el("input", { type: "checkbox", checked: autoLogin });
    chk.addEventListener("change", () => { autoLogin = chk.checked; });
    return el("label", { class: "check-row" }, [chk, el("span", { text: "자동 로그인 (다음에 열 때 로그인 화면 건너뛰기)" })]);
  }

  function onLoginFailure() {
    failStreak++;
    if (failStreak >= 3 && cooldownLeft <= 0) {
      cooldownLeft = 30;
      clearInterval(cooldownTimer);
      cooldownTimer = setInterval(() => {
        cooldownLeft--;
        const btn = wrap.querySelector(".btn-big");
        if (cooldownLeft <= 0) { clearInterval(cooldownTimer); cooldownLeft = 0; if (btn) { btn.disabled = busy; btn.textContent = tab === "admin" ? "관리자 로그인" : tab === "vehicle" ? "가입 / 입장" : "마스터 로그인"; } }
        else if (btn) { btn.disabled = true; btn.textContent = `잠시 후 다시 시도 (${cooldownLeft}초)`; }
      }, 1000);
      failStreak = 0;
    }
  }

  draw();
}

/* ---------------- 부트 ---------------- */
async function boot() {
  registerSW();
  // v1.2.34: 화면 복귀(visibilitychange · pageshow · focus) 시 현재 메모리 기준으로 아이콘 배지 재동기화
  try { bindBadgeLifecycle(); } catch {}
  setupIosBanner();
  try {
    await core.ensureSignedIn();
  } catch (e) {
    clear(root);
    root.appendChild(el("div", { class: "page" }, [banner("서버 연결에 실패했습니다: " + routeError(e), "error"), button("다시 시도", () => location.reload(), "primary")]));
    return;
  }
  try { const p = await core.getSecurityPolicy(); maintenanceOn = !!(p && p.maintenanceMode); } catch {}
  subscribePolicy();
  // v1.2.0 최종 정책: 한 번 로그인하면 자동 로그인 체크 여부와 무관하게 유지(localStorage 세션 플래그 + Firebase Auth 로컬 영속성)
  //   · 새로고침 · 업데이트 리로드 · 브라우저를 닫았다 열어도 [로그아웃] 버튼을 누르기 전까지 그대로 복원됩니다.
  if (core.isAutoLoginEnabled() || core.isLocalSessionActive() || core.isTabSessionActive()) {
    session = await core.restoreSession();
    if (!session) { core.clearTabSession(); core.clearLocalSession(); }
    // v1.2.2: 차량 세션이 복원(앱·웹을 다시 열기만 해도)되면 isLoggedIn=true · lastLoginAtMs 갱신 → 소팀장 화면에 초록 '로그인됨'
    else if (session.role === "vehicle") core.markVehicleLoggedIn(session).catch(() => {});
  }
  booted = true;
  route(true);
}

boot();
