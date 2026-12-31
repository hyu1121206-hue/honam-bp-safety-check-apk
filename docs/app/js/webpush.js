// 호남안전ON 웹 푸시(Web Push · VAPID) — 홈 화면에 추가된 웹앱(아이폰 16.4+ 사파리 / 안드로이드 크롬)에서
// 지사팀장이 정한 시각의 잠금화면 알림을 받을 수 있게 PushManager 구독을 만들고
// Firestore web_push_subscriptions/{uid} 에 저장합니다.
import { WEB_PUSH_VAPID_PUBLIC_KEY } from "./config.js";
import * as core from "./core.js";
import { el, clear, Pill, toast, routeError, showModal, managerRoleLabel, josaIga } from "./util.js";

// 차량 로그인 직후 "알림 켜기" 유도 팝업 — '나중에'를 누르면 이번 세션(탭) 동안만 다시 안 띄웁니다.
const PUSH_PROMPT_SNOOZE_KEY = "honam_push_prompt_snoozed";
export const PUSH_PROMPT_TITLE = "🔔 안전 알림 켜기 (딱 1번만 설정)";
export const PUSH_PROMPT_TEXT = "출동 전 예약 시각에 잠금화면으로 안전 확인 알림을 받으려면 아래 [알림 켜기]를 누르고 허용해 주세요. 한 번만 켜면 다음부터는 자동으로 알림이 옵니다.";
export const PUSH_PROMPT_IOS_TEXT = "아이폰은 Safari 공유(□↑) → [홈 화면에 추가] 후 켜 주세요.";

export function isPushPromptSnoozed() {
  try { return sessionStorage.getItem(PUSH_PROMPT_SNOOZE_KEY) === "1"; } catch { return false; }
}
export function snoozePushPrompt() {
  try { sessionStorage.setItem(PUSH_PROMPT_SNOOZE_KEY, "1"); } catch {}
}

export function isIOS() {
  const ua = navigator.userAgent || "";
  return /iPhone|iPad|iPod/i.test(ua) || (navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1);
}

export function isStandalone() {
  return window.navigator.standalone === true
    || (typeof window.matchMedia === "function" && window.matchMedia("(display-mode: standalone)").matches);
}

export function pushSupported() {
  return typeof window !== "undefined"
    && "serviceWorker" in navigator
    && "PushManager" in window
    && "Notification" in window
    && window.isSecureContext === true;
}

function urlBase64ToUint8Array(base64String) {
  const padding = "=".repeat((4 - (base64String.length % 4)) % 4);
  const base64 = (base64String + padding).replace(/-/g, "+").replace(/_/g, "/");
  const raw = atob(base64);
  const out = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; i++) out[i] = raw.charCodeAt(i);
  return out;
}

export function pushStatusText() {
  if (isIOS() && !isStandalone()) return "아이폰은 Safari 공유 → [홈 화면에 추가]로 연 앱에서만 알림을 받을 수 있습니다.";
  if (!pushSupported()) return "이 브라우저는 웹 푸시를 지원하지 않습니다. (HTTPS · 크롬/사파리 최신 버전 필요)";
  if (Notification.permission === "granted") return "이 기기 알림이 허용되어 있습니다. 예약 시각에 잠금화면 알림이 옵니다.";
  if (Notification.permission === "denied") return "알림이 차단되어 있습니다. 브라우저/기기 설정에서 이 사이트의 알림을 허용해 주세요.";
  return "아직 알림을 허용하지 않았습니다. 아래 [알림 받기] 버튼을 눌러 주세요.";
}

/** v1.2.4: 차량 강제 로그아웃 시 브라우저 웹 푸시 구독 해제 */
export async function disableWebPush() {
  try {
    const sub = await getCurrentSubscription();
    if (sub && typeof sub.unsubscribe === "function") await sub.unsubscribe();
  } catch {}
}

export async function getCurrentSubscription() {
  if (!pushSupported()) return null;
  try {
    const reg = await navigator.serviceWorker.ready;
    return await reg.pushManager.getSubscription();
  } catch { return null; }
}

export async function enableWebPush(session) {
  if (!pushSupported()) return { ok: false, message: pushStatusText() };
  if (isIOS() && !isStandalone()) return { ok: false, message: "아이폰은 Safari 공유 → [홈 화면에 추가]로 연 앱에서만 알림을 받을 수 있습니다." };
  try {
    if (Notification.permission === "denied") {
      return { ok: false, message: "알림이 차단되어 있습니다. 브라우저/기기 설정에서 알림을 허용한 뒤 다시 눌러 주세요." };
    }
    const perm = Notification.permission === "granted" ? "granted" : await Notification.requestPermission();
    if (perm !== "granted") return { ok: false, message: "알림 권한을 허용해야 예약 시각 알림을 받을 수 있습니다." };
    const reg = await navigator.serviceWorker.ready;
    let sub = await reg.pushManager.getSubscription();
    if (!sub) {
      sub = await reg.pushManager.subscribe({
        userVisibleOnly: true,
        applicationServerKey: urlBase64ToUint8Array(WEB_PUSH_VAPID_PUBLIC_KEY),
      });
    }
    const json = sub.toJSON ? sub.toJSON() : {};
    const keys = json.keys || {};
    const res = await core.saveWebPushSubscription(session, {
      endpoint: json.endpoint || sub.endpoint || "",
      p256dh: keys.p256dh || "",
      auth: keys.auth || "",
    });
    if (!res.ok) return { ok: false, message: res.message || "구독 정보를 저장하지 못했습니다." };
    return { ok: true, message: "알림을 받을 수 있도록 설정했습니다. 예약 시각에 잠금화면 알림이 옵니다." };
  } catch (e) {
    return { ok: false, message: "알림 설정 실패: " + routeError(e) };
  }
}

/**
 * 차량(호출부) 로그인 직후 알림 유도 팝업을 띄워야 하는지 판단합니다.
 * - 이미 구독이 완료돼 있고 권한이 granted 이면 절대 안 띄움.
 * - 권한이 denied(차단)면 다시 요청할 수 없으므로 안 띄움.
 * - 이번 세션에서 '나중에'를 눌렀으면 안 띄움.
 * - 아이폰 비-standalone(사파리 탭)은 홈 화면 추가 안내가 필요하므로 띄움.
 * - 그 외(구독 전 / 권한 default)는 띄움.
 */
export async function needsPushOnboarding(session) {
  if (!session || session.role !== "vehicle") return false;
  if (isPushPromptSnoozed()) return false;
  if (isIOS() && !isStandalone()) return true;
  if (!pushSupported()) return false;
  if (Notification.permission === "denied") return false;
  if (Notification.permission === "granted") {
    const sub = await getCurrentSubscription();
    if (sub) return false;
  }
  return true;
}

/**
 * 차량 로그인 직후 자동으로 띄우는 알림 켜기 유도 팝업.
 * [알림 켜기] → enableWebPush(기존 구독 로직) → 성공 시 팝업 닫고 완료 토스트.
 * [나중에] → 이번 세션 동안 닫음(위쪽 '🔔 알림 받기' 카드로 언제든 다시 켤 수 있음).
 */
export async function showPushOnboardingPrompt(session, { onEnabled } = {}) {
  if (!(await needsPushOnboarding(session))) return false;
  if (document.querySelector(".modal-overlay[data-push-prompt]")) return false;

  const body = el("div", {});
  body.appendChild(el("p", {
    style: { margin: "0", fontWeight: "700", lineHeight: "1.55", color: "var(--navy)" },
    text: PUSH_PROMPT_TEXT,
  }));
  if (isIOS() && !isStandalone()) {
    body.appendChild(el("div", { class: "banner banner-info mt10", style: { fontWeight: "700" }, text: PUSH_PROMPT_IOS_TEXT }));
  }
  const noteEl = el("div", { class: "small mt10", style: { color: "var(--red)", fontWeight: "700", display: "none" } });
  body.appendChild(noteEl);

  const modal = showModal({
    title: PUSH_PROMPT_TITLE,
    body,
    dismissable: false,
    actions: [
      {
        label: "알림 켜기",
        kind: "primary",
        onClick: async () => {
          noteEl.style.display = "none"; noteEl.textContent = "";
          const r = await enableWebPush(session);
          if (r.ok) {
            toast(r.message || "알림을 켰습니다. 예약 시각에 잠금화면 알림이 옵니다.", "ok");
            if (onEnabled) { try { onEnabled(); } catch {} }
            return undefined; // 팝업 닫기
          }
          toast(r.message, "error");
          noteEl.textContent = r.message;
          noteEl.style.display = "block";
          return true; // 실패 시 팝업 유지(다시 시도 또는 나중에)
        },
      },
      {
        label: "나중에",
        kind: "outline",
        onClick: () => { snoozePushPrompt(); },
      },
    ],
  });
  if (modal && modal.overlay) modal.overlay.dataset.pushPrompt = "1";
  return true;
}

/**
 * 차량·소팀장 화면에 넣는 '알림 받기 (웹 푸시)' 카드.
 * 세션(session)은 현재 로그인한 역할 정보({ uid, role, branchId, vehicleId, name }).
 * branchName(소속 팀명)을 넘기면 '남원BP소팀장이 정한 시각에…'처럼 소팀장 호칭이 자동으로 바뀝니다.
 * v1.0.9: 안전 확인 알림은 앱 안에서 끌 수 없습니다 — '알림 끄기' 버튼을 없애고,
 *         이미 구독된 기기에는 '✅ 알림 수신 중 (필수 안전 알림)' 배지와 안내만 표시합니다.
 */
export function buildWebPushCard(session, { branchName = "" } = {}) {
  const wrap = el("div", { class: "card" });
  const roleLabel = managerRoleLabel(branchName);
  const roleIga = josaIga(roleLabel);
  let busy = false, note = null, subscribed = false;

  const draw = () => {
    clear(wrap);
    wrap.appendChild(el("div", { class: "row row-between" }, [
      el("div", { class: "title", style: { margin: 0 }, text: "🔔 알림 받기 (웹 푸시)" }),
      subscribed ? Pill.green("필수 알림") : Pill.blue("무료"),
    ]));
    wrap.appendChild(el("div", { class: "small muted mt6", text: `${roleLabel}${roleIga} 정한 시각에 이 기기로 잠금화면 알림을 받습니다. 아이폰은 홈 화면에 추가 후 허용, 안드로이드는 크롬에서 허용하세요.` }));
    wrap.appendChild(el("div", { class: "small mt6", text: pushStatusText() }));
    if (note) {
      wrap.appendChild(el("div", { class: "small mt6", style: { color: note.ok ? "var(--green)" : "var(--red)", fontWeight: "700" }, text: note.message }));
    }
    if (subscribed) {
      // 알림 고정: 끄기/구독 해제 버튼 없음 — 수신 중 배지와 안내만 표시
      wrap.appendChild(el("div", { class: "mt10" }, [Pill.green("✅ 알림 수신 중 (필수 안전 알림)")]));
      wrap.appendChild(el("div", { class: "small mt6", style: { color: "var(--green)", fontWeight: "700" }, text: "안전 확인 알림은 앱 안에서 끌 수 없습니다." }));
      return;
    }
    const btn = el("button", {
      type: "button", class: "btn btn-primary btn-block mt10", text: busy ? "설정 중…" : "알림 받기 (알림 허용)",
      on: { click: async () => {
        if (busy) return;
        busy = true; note = null; draw();
        const r = await enableWebPush(session);
        busy = false; note = r; toast(r.message, r.ok ? "ok" : "error");
        await refreshState();
      } },
    });
    btn.disabled = busy || !pushSupported() || (isIOS() && !isStandalone());
    wrap.appendChild(btn);
  };

  const refreshState = async () => {
    try {
      if (!pushSupported() || (isIOS() && !isStandalone())) {
        subscribed = false;
      } else {
        const sub = await getCurrentSubscription();
        subscribed = !!sub && (typeof Notification === "undefined" || Notification.permission === "granted");
      }
    } catch { subscribed = false; }
    draw();
  };

  draw();
  refreshState().catch(() => {});
  return wrap;
}
