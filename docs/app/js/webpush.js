// 호남안전ON 웹 푸시(Web Push · VAPID) — 홈 화면에 추가된 웹앱(아이폰 16.4+ 사파리 / 안드로이드 크롬)에서
// 지사팀장이 정한 시각의 잠금화면 알림을 받을 수 있게 PushManager 구독을 만들고
// Firestore web_push_subscriptions/{uid} 에 저장합니다.
import { WEB_PUSH_VAPID_PUBLIC_KEY } from "./config.js";
import * as core from "./core.js";
import { el, clear, Pill, toast, routeError } from "./util.js";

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

export async function disableWebPush(session) {
  try {
    const sub = await getCurrentSubscription();
    if (sub) { try { await sub.unsubscribe(); } catch {} }
    await core.deactivateWebPushSubscription(session);
    return { ok: true, message: "이 기기의 알림을 껐습니다." };
  } catch (e) {
    return { ok: false, message: routeError(e) };
  }
}

/**
 * 차량·소팀장 화면에 넣는 '알림 받기 (웹 푸시)' 카드.
 * 세션(session)은 현재 로그인한 역할 정보({ uid, role, branchId, vehicleId, name }).
 */
export function buildWebPushCard(session) {
  const wrap = el("div", { class: "card" });
  let busy = false, note = null;

  const draw = () => {
    clear(wrap);
    wrap.appendChild(el("div", { class: "row row-between" }, [
      el("div", { class: "title", style: { margin: 0 }, text: "🔔 알림 받기 (웹 푸시)" }),
      Pill.blue("무료"),
    ]));
    wrap.appendChild(el("div", { class: "small muted mt6", text: "지사팀장이 정한 시각에 이 기기로 잠금화면 알림을 받습니다. 아이폰은 홈 화면에 추가 후 허용, 안드로이드는 크롬에서 허용하세요." }));
    wrap.appendChild(el("div", { class: "small mt6", text: pushStatusText() }));
    if (note) {
      wrap.appendChild(el("div", { class: "small mt6", style: { color: note.ok ? "var(--green)" : "var(--red)", fontWeight: "700" }, text: note.message }));
    }
    const btn = el("button", {
      type: "button", class: "btn btn-primary btn-block mt10", text: busy ? "설정 중…" : "알림 받기 (알림 허용)",
      on: { click: async () => {
        if (busy) return;
        busy = true; note = null; draw();
        const r = await enableWebPush(session);
        busy = false; note = r; toast(r.message, r.ok ? "ok" : "error"); draw();
      } },
    });
    btn.disabled = busy || !pushSupported() || (isIOS() && !isStandalone());
    wrap.appendChild(btn);
    wrap.appendChild(el("button", {
      type: "button", class: "btn btn-ghost btn-block", text: "알림 끄기 (이 기기)",
      on: { click: async () => {
        if (busy) return;
        busy = true; note = null; draw();
        const r = await disableWebPush(session);
        busy = false; note = r; toast(r.message, r.ok ? "ok" : "error"); draw();
      } },
    }));
  };

  draw();
  return wrap;
}
