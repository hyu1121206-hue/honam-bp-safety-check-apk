// 호남안전ON PWA 진입점 — 로그인 / 세션 복원 / 점검 모드 / 역할별 화면 라우팅
import { APP_NAME, APP_VERSION, PWA_URL, SELECT_PAGE_URL } from "./config.js";
import {
  el, clear, card, banner, button, field, textInput, toast, showModal, routeError,
} from "./util.js";
import * as core from "./core.js";
import { renderVehicle } from "./vehicle.js";
import { renderManager } from "./manager.js";
import { renderAdmin } from "./admin.js";

const root = document.getElementById("app");
const bannerHost = document.getElementById("iosBannerHost");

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

/* ---------------- 서비스 워커 ---------------- */
function registerSW() {
  if ("serviceWorker" in navigator) {
    navigator.serviceWorker.register("./sw.js").catch((e) => console.warn("SW 등록 실패", e));
  }
}

/* ---------------- 라우팅 ---------------- */
async function route(force = false) {
  const key = `${session ? `${session.uid}:${session.role}:${session.branchId || ""}:${session.vehicleId || ""}` : "anon"}|${maintenanceOn}`;
  if (!force && key === lastRouteKey) return;
  lastRouteKey = key;
  if (currentCleanup) { try { currentCleanup(); } catch {} currentCleanup = null; }
  if (maintenanceOn && (!session || session.role !== "master")) { renderMaintenance(); return; }
  if (!session) { renderLogin(); return; }
  try {
    if (session.role === "vehicle") currentCleanup = await renderVehicle(root, { session, onLogout: doLogout });
    else if (session.role === "branch_manager") currentCleanup = await renderManager(root, { session, onLogout: doLogout });
    else currentCleanup = await renderAdmin(root, { session, onLogout: doLogout });
  } catch (e) {
    clear(root);
    root.appendChild(el("div", { class: "page" }, [banner("화면을 표시하지 못했습니다: " + routeError(e), "error"), button("다시 시도", () => route(true), "primary")]));
  }
}

async function doLogout() {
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
  const remembered = core.loadRememberedLogin();
  let tab = "admin";
  try {
    const p = new URLSearchParams(location.search);
    const qTab = p.get("tab");
    if (qTab === "vehicle" || qTab === "admin" || qTab === "master") tab = qTab;
    else if (remembered.lastTab === "vehicle" || remembered.lastTab === "master") tab = remembered.lastTab;
  } catch { tab = "admin"; }

  let adminTeam = remembered.adminTeam, adminName = remembered.adminName, adminPhone = remembered.adminPhone, adminPin = "";
  let vehicleTeam = remembered.vehicleTeam, vehicleCallSign = remembered.vehicleCallSign, vehiclePhone = remembered.vehiclePhone, vehiclePin = "";
  let masterName = remembered.masterName, masterPhone = remembered.masterPhone, masterPass = "";
  let autoLogin = core.isAutoLoginEnabled();
  let busy = false, message = null, pinRequired = false;
  let failStreak = 0, cooldownLeft = 0;
  let hqInit = null; // null=확인중 | true | false

  const hero = el("div", { class: "login-hero" }, [
    el("img", { src: "../assets/adt-logo-white.png", alt: "ADT캡스" }),
    el("h1", { text: APP_NAME }),
    el("p", { text: "매일 다른 시간 · 안전 문구 확인 · 체크리스트 제출" }),
  ]);
  const wrap = el("div", { class: "login-wrap" });
  root.appendChild(hero); root.appendChild(wrap);

  const draw = () => {
    clear(wrap);
    const theCard = el("div", { class: "card" });
    const tabsEl = el("div", { class: "tabs", style: { position: "static", borderRadius: "12px", marginBottom: "8px", padding: "4px" } });
    [["admin", "관리자 로그인"], ["vehicle", "차량 가입/입장"], ["master", "마스터"]].forEach(([k, lb]) => {
      tabsEl.appendChild(el("button", { type: "button", class: `tab${tab === k ? " active" : ""}`, text: lb, on: { click: () => {
        tab = k; message = null; pinRequired = false; failStreak = 0; core.rememberLogin({ lastTab: tabKeyOf(k) }); draw(); updateHqInit();
      } } }));
    });
    theCard.appendChild(tabsEl);
    theCard.appendChild(el("div", { class: "small muted mb6", text: "지난번 입력한 이름·소팀명·호출부호·핸드폰번호는 자동으로 채워집니다. PIN·비밀번호는 저장하지 않아 항상 빈칸입니다." }));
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
      const bootHost = el("div", {});
      theCard.appendChild(bootHost);
      if (hqInit === false) {
        bootHost.appendChild(el("div", { class: "card card-info mt10" }, [
          el("strong", { text: "아직 본부 관리자가 없습니다." }),
          el("div", { class: "small", text: "처음 한 번만: 첫 본부 관리자(최대 3명 중 1번째)를 등록하세요." }),
          el("div", { class: "mt6" }, [button("최초 본부 관리자 등록", openBootstrap, "primary", { class: "btn btn-primary btn-block" })]),
        ]));
      }
      submitBtn.addEventListener("click", async () => {
        busy = true; message = null; pinRequired = false; refreshBtn();
        const r = await core.loginAdmin(adminTeam, adminName, adminPhone, adminPin);
        busy = false;
        if (r.ok) {
          core.rememberLogin({ lastTab: "admin", adminTeam: adminTeam.trim(), adminName: adminName.trim(), adminPhone: adminPhone.trim() });
          core.setAutoLoginEnabled(autoLogin);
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
      theCard.appendChild(field("소팀명", teamIn));
      theCard.appendChild(field("호출부호", csIn));
      theCard.appendChild(field("핸드폰번호 (지사팀장이 등록한 번호)", phoneIn));
      theCard.appendChild(field("PIN 4자리 (선택)", pinIn));
      theCard.appendChild(makeAutoLoginRow());
      theCard.appendChild(submitBtn);
      theCard.appendChild(el("div", { class: "small muted mt10 pre", text: "입력한 [소팀명 + 호출부호 + 핸드폰번호]가 지사팀장이 미리 등록한 정보와 일치할 때만 가입됩니다.\n일치하지 않으면 가입이 차단됩니다." }));
      submitBtn.addEventListener("click", async () => {
        busy = true; message = null; pinRequired = false; refreshBtn();
        const r = await core.joinVehicle(vehicleCallSign, vehiclePhone, vehiclePin, vehicleTeam);
        busy = false;
        if (r.ok) {
          core.rememberLogin({ lastTab: "vehicle", vehicleTeam: vehicleTeam.trim(), vehicleCallSign: vehicleCallSign.trim(), vehiclePhone: vehiclePhone.trim() });
          core.setAutoLoginEnabled(autoLogin);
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
          session = r.session; lastRouteKey = ""; route(true); return;
        }
        message = r.message || "로그인 실패";
        onLoginFailure();
        draw();
      });
    }
    wrap.appendChild(theCard);
    wrap.appendChild(el("div", { class: "small muted mt10", style: { textAlign: "center" }, text: "ADT캡스 남원지사 안전관리 · 호남안전ON (" + APP_VERSION + ")" }));
    wrap.appendChild(el("div", { class: "small muted mt6", style: { textAlign: "center" } }, [
      el("a", { href: SELECT_PAGE_URL, text: "설치·접속 페이지 (안드로이드 앱 · 아이폰/업무폰 웹앱)" }),
      " · 웹앱은 알림(홈 화면 추가 후 기기 설정에서 허용)과 실시간 체크리스트 제출·관리를 지원합니다.",
    ]));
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

  function openBootstrap() {
    let name = adminName, phone = adminPhone, pin = "";
    const nameIn = textInput({ placeholder: "예: 홍길동", maxlength: "30" }); nameIn.value = name; nameIn.addEventListener("input", () => { name = nameIn.value; });
    const phoneIn = el("input", { type: "tel", class: "input", placeholder: "010-1234-5678", inputmode: "tel" }); phoneIn.value = phone; phoneIn.addEventListener("input", () => { phone = phoneIn.value; });
    const pinIn = el("input", { type: "password", class: "input", inputmode: "numeric", maxlength: "4", placeholder: "4자리 필수" });
    pinIn.addEventListener("input", () => { pinIn.value = pinIn.value.replace(/\D/g, "").slice(0, 4); pin = pinIn.value; });
    const errEl = el("div", { class: "banner banner-error", hidden: true });
    showModal({
      title: "최초 본부 관리자 등록",
      body: el("div", {}, [field("이름", nameIn), field("핸드폰 번호", phoneIn), field("PIN 4자리 (필수)", pinIn), errEl]),
      actions: [
        { label: "취소", kind: "outline" },
        { label: "등록하고 시작", kind: "primary", onClick: async () => {
          const r = await core.bootstrapFirstHq(name, phone, pin);
          if (!r.ok) { errEl.textContent = r.message || "등록 실패"; errEl.hidden = false; return true; }
          core.rememberLogin({ lastTab: "admin", adminName: name.trim(), adminPhone: phone.trim() });
          core.setAutoLoginEnabled(autoLogin);
          session = r.session; lastRouteKey = ""; route(true);
        } },
      ],
    });
  }

  async function updateHqInit() {
    try { hqInit = await core.hqCounterExists(); } catch { hqInit = null; }
    if (tab === "admin") draw();
  }

  draw();
  updateHqInit();
}

/* ---------------- 부트 ---------------- */
async function boot() {
  registerSW();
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
  if (core.isAutoLoginEnabled()) {
    session = await core.restoreSession();
  }
  booted = true;
  route(true);
}

boot();
