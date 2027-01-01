#!/usr/bin/env python3
"""호남안전ON 라이브 Firestore 읽기 전용 점검 (비밀값 출력 금지: 토큰/구독 키 값은 안 찍음)."""
import json
import subprocess
import time
import urllib.request
from datetime import datetime, timezone, timedelta

KST = timezone(timedelta(hours=9))
PROJECT = "honam-safety-on"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()


def get(url):
    req = urllib.request.Request(url, headers={"Authorization": "Bearer " + token})
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.loads(r.read().decode("utf-8") or "{}")


def list_collection(name, page_size=300):
    out = []
    page = None
    while True:
        url = f"{BASE}/{name}?pageSize={page_size}"
        if page:
            url += "&pageToken=" + page
        data = get(url)
        out.extend(data.get("documents", []))
        page = data.get("nextPageToken")
        if not page:
            break
    return out


def val(v):
    if "stringValue" in v:
        return v["stringValue"]
    if "booleanValue" in v:
        return v["booleanValue"]
    if "integerValue" in v:
        return int(v["integerValue"])
    if "doubleValue" in v:
        return float(v["doubleValue"])
    if "nullValue" in v:
        return None
    if "timestampValue" in v:
        return v["timestampValue"]
    if "mapValue" in v:
        return {k: val(x) for k, x in (v["mapValue"].get("fields") or {}).items()}
    if "arrayValue" in v:
        return [val(x) for x in (v["arrayValue"].get("values") or [])]
    return "?"


def fields(doc):
    return {k: val(v) for k, v in (doc.get("fields") or {}).items()}


def short(uid):
    return (uid or "")[:8]


print("== NOW KST:", datetime.now(KST).strftime("%Y-%m-%d %H:%M:%S"))

release = fields(get(f"{BASE}/system_config/app_release"))
print("== app_release:", {k: release.get(k) for k in ("latestVersionCode", "latestVersionName", "minRequiredVersionCode", "forceUpdate", "sha256", "updatedAt")})

vehicles = list_collection("vehicles")
subs = list_collection("web_push_subscriptions")
by_vid = {}
for s in subs:
    f = fields(s)
    by_vid.setdefault(f.get("vehicleId") or "", []).append((s["name"].split("/")[-1], f))

print(f"== vehicles total={len(vehicles)} · web_push_subscriptions total={len(subs)}")
for vdoc in vehicles:
    f = fields(vdoc)
    vid = vdoc["name"].split("/")[-1]
    sl = by_vid.get(vid, [])
    act = [x for x in sl if x[1].get("active") is True]
    print(json.dumps({
        "vid": vid,
        "callsign": f.get("callsign"), "branchId": f.get("branchId"), "active": f.get("active"),
        "hasFcmToken": bool(str(f.get("fcmToken") or "").strip()),
        "appVersion": f.get("appVersion"),
        "notiPerm": f.get("notificationPermission"), "locPerm": f.get("locationPermission"),
        "isLoggedIn": f.get("isLoggedIn"), "webPush": f.get("webPush"),
        "hasLinkedUid": bool(f.get("linkedUid")), "hasBoundDevice": bool(f.get("boundDeviceId")),
        "reloginPending": f.get("reloginNoticePending"), "gpsPending": f.get("gpsNoticePending"),
        "updVer": f.get("updateNoticeVersion"), "updCnt": f.get("updateNoticeCount"),
        "updAt": f.get("updateNoticeLastSentAt"),
        "webSubs": len(sl), "webSubsActive": len(act),
    }, ensure_ascii=False))

print("== web_push_subscriptions detail (uid masked)")
for s in subs:
    f = fields(s)
    uid = s["name"].split("/")[-1]
    print(json.dumps({
        "uid": short(uid), "role": f.get("role"), "branchId": f.get("branchId"), "vehicleId": f.get("vehicleId"),
        "name": f.get("name"), "active": f.get("active"),
        "hasEndpoint": bool(f.get("endpoint")), "hasKeys": bool(f.get("p256dh") and f.get("auth")),
        "platform": f.get("platform"), "userAgent": str(f.get("userAgent") or "")[:60],
        "createdAt": f.get("createdAt"), "updatedAt": f.get("updatedAt"),
    }, ensure_ascii=False))

print("== urgent_messages (today/active)")
msgs = list_collection("urgent_messages")
for m in msgs:
    f = fields(m)
    mid = m["name"].split("/")[-1]
    targets = f.get("targets") or {}
    print(json.dumps({
        "id": mid, "deleted": f.get("deleted"), "title": f.get("title"), "dateKey": f.get("dateKey"),
        "createdAt": f.get("createdAt"), "ackMode": f.get("ackMode"), "maxSends": f.get("maxSends"), "intervalMs": f.get("intervalMs"),
        "targetVehicleIds": f.get("targetVehicleIds"),
        "targets": {k: {kk: vv for kk, vv in (t or {}).items() if kk in ("status", "sendCount", "lastSentAt")} for k, t in targets.items()},
    }, ensure_ascii=False))
