#!/usr/bin/env python3
"""웹앱 v1.2.22 검증용 임시 지사·차량·오늘 데이터 (Cloud Shell · gcloud 로그인 필요).

    python3 tools/webcheck_v1222.py create    # 임시 지사 zz_p1222_branch + 차량 3대 + 오늘 발송 스케줄·제출·뉴스·정기점검
    python3 tools/webcheck_v1222.py dump      # 차량 문서(권한 상태·재로그인 대기) 확인
    python3 tools/webcheck_v1222.py cleanup   # 임시 지사·차량·바인딩·기록·임시 점검항목·발송로그 삭제 후 잔여 0 확인(CHECK_LEFT 0 CLEAN)

검증 시나리오(390px 컴팩트 아코디언 · 권한 칩 · [재로그인 알림] · 점검항목 추가/삭제):
  · zz_p1222_v1 993호 [검증1] : 로그인됨 · fcmToken 있음 · 알림 granted · GPS granted · 제출 완료 · 정기점검 3/3 · 뉴스 4/4
  · zz_p1222_v2 994호 [검증2] : 로그아웃됨 · fcmToken 없음 · 알림 denied · GPS granted → '로그아웃됨' + '⚠ 알림 꺼짐' (GPS 푸시 버튼 없음)
  · zz_p1222_v3 995호 [검증3] : 로그인됨 · fcmToken 있음(가짜 토큰) · 알림 granted · GPS denied → '● 로그인됨' + '⚠ GPS 꺼짐' + [📍 GPS 켜기 알림]
  · zz_p1222_v4 996호 [검증4] : 로그아웃됨 · fcmToken 없음 · 권한 필드 없음(구버전 미갱신)
  · zz_p1222_v5 997호 [검증5] : 로그인됨 · 권한 모두 허용 · 뉴스 2/4(2회) → 접힘에 '뉴스 2/4' 표시
  · zz_p1222_v6 998호 [검증6] : 차량 웹 로그인 → 필수 권한 게이트 검증용(미고정 · 알림 default · GPS prompt)
  · 오늘 스케줄 1건(09:00 · status=sent · maxRepeatCount=0 → 재알림 없음) → v1 제출 완료 / v2·v3 미제출 1회
  · fcmToken 은 모두 가짜(tok-v1221-*) — 실제 운영 차량에 푸시가 가지 않습니다.

로그인 정보(임시·실제 데이터와 겹치지 않음 · 모두 정리):
  · 소팀장(관리자 로그인): 소팀명 "검증BP소팀" · 이름 "검증소팀장" · 핸드폰 010-0000-0061 · PIN 없음
"""
from __future__ import annotations

import json
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime
from zoneinfo import ZoneInfo

PROJECT = "honam-safety-on"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
BRANCH_ID = "zz_p1222_branch"
V1, V2, V3, V4, V5, V6 = "zz_p1222_v1", "zz_p1222_v2", "zz_p1222_v3", "zz_p1222_v4", "zz_p1222_v5", "zz_p1222_v6"
MGR_PHONE = "01000000061"
PHONES = {V1: "01000000062", V2: "01000000063", V3: "01000000064", V4: "01000000065", V5: "01000000066", V6: "01000000067"}
KST = ZoneInfo("Asia/Seoul")
NOW = datetime.now(KST)
TODAY = NOW.strftime("%Y-%m-%d")
MONTH = NOW.strftime("%Y-%m")
QUARTER = f"{NOW.year}-Q{(NOW.month - 1) // 3 + 1}"
CLEAN_COLLS = ["vehicles", "bindings", "vehicle_login_logs", "daily_schedules", "submissions",
               "push_receipts", "news_views", "monthly_inspections", "push_logs"]
TEMP_CHECKLIST_TEXTS = ["ZZ검증 임시 점검 항목"]

TINY_JPEG_B64 = (
    "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAA0JCgsKCA0LCgsODg0PEyAVExISEyccHhcgLikxMC4pLSwzOko+MzZGNywtQFdBRkxOUlNSMj5aYVpQYEpRUk//2wBDAQ4ODhMREyYVFSZPNS01T09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT0//wAARCAA8AFADASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwD/2Q=="
)

def s(v): return {"stringValue": v}
def b(v): return {"booleanValue": bool(v)}
def i(v): return {"integerValue": str(int(v))}
def nullv(): return {"nullValue": None}
def arr(vals): return {"arrayValue": {"values": vals}}
def ts(): return {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}


def ms_today(hh, mm):
    dt = NOW.replace(hour=hh, minute=mm, second=0, microsecond=0)
    return int(dt.timestamp() * 1000)


def call(method, url, token, body=None):
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(url, data=data, method=method,
                                 headers={"Authorization": "Bearer " + token, "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=40) as r:
            return r.status, json.loads(r.read().decode("utf-8") or "{}")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "ignore")


def run_query(token, collection, field, value):
    body = {"structuredQuery": {
        "from": [{"collectionId": collection}],
        "where": {"fieldFilter": {"field": {"fieldPath": field}, "op": "EQUAL", "value": s(value)}},
    }}
    st, res = call("POST", f"{BASE}:runQuery", token, body)
    if st != 200 or not isinstance(res, list):
        return []
    out = []
    for row in res:
        name = ((row or {}).get("document") or {}).get("name")
        if name:
            out.append(name.rsplit("/", 1)[-1])
    return out


def vehicle_fields(callsign, area, phone, **extra):
    f = {
        "branchId": s(BRANCH_ID), "callsign": s(callsign), "area": s(area), "phone": s(phone),
        "active": b(True), "contactPhone": nullv(), "registered": b(True), "registeredAt": i(NOW.timestamp() * 1000),
        "joinedAtMs": i(NOW.timestamp() * 1000), "linkedUid": s("zz-uid-" + callsign), "pinHash": nullv(),
        "createdAt": ts(), "updatedAt": ts(),
    }
    f.update(extra)
    return f


def seed_inspection(token, vid, callsign, itype, items):
    ms = int(time.time() * 1000)
    doc_id = f"{BRANCH_ID}_{itype}_{QUARTER if itype == 'extinguisher' else MONTH}_{vid}_{ms}"
    fields = {
        "type": s(itype), "branchId": s(BRANCH_ID), "branchName": s("검증BP소팀"), "vehicleId": s(vid),
        "callsign": s(callsign), "area": s("검증"), "month": s(MONTH), "quarter": s(QUARTER), "date": s(TODAY),
        "createdAtMs": i(ms), "blackboxType": s("스마트카로졸음"), "versionDate": s("1월 1일"),
        "notes": s("검증용 임시 정기점검"), "hasIssue": b(False),
        "items": {"mapValue": {"fields": {k: s(v) for k, v in items.items()}}},
        "photos": arr([s(TINY_JPEG_B64)]),
        "inspectorName": s("검증"),
    }
    st, _ = call("PATCH", f"{BASE}/monthly_inspections/{urllib.parse.quote(doc_id, safe='')}", token, {"fields": fields})
    print("seed inspection:", vid, itype, st)
    return st


INSP_ITEMS = {
    "blackbox": {"type": "스마트카로졸음", "power": "양호", "exterior": "양호", "install": "양호", "attach": "양호",
                 "innercam": "양호", "cushion": "양호", "uds": "양호", "sd": "양호", "update": "완료", "version": "1월 1일"},
    "ladder": {"bolts": "양호", "frame": "양호", "slip": "양호", "bent": "양호", "hinge": "양호", "loose": "양호",
               "hingejoint": "양호", "boardwear": "양호"},
    "extinguisher": {"lost": "양호", "pin": "양호", "gauge": "양호", "age": "양호", "use": "양호", "spares": "2"},
}


def main() -> int:
    mode = sys.argv[1] if len(sys.argv) > 1 else ""
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    now_ms = int(time.time() * 1000)

    if mode == "create":
        st, _ = call("PATCH", f"{BASE}/branches/{BRANCH_ID}", token, {"fields": {
            "name": s("검증BP소팀"), "managerTitle": s("검증소팀장"), "managerName": s("검증소팀장"),
            "managerPhone": s(MGR_PHONE), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "approvedAt": i(now_ms), "createdAt": ts(),
        }})
        print("create temp branch:", st)

        # v1: 로그인됨 · 권한 모두 허용 · 제출 완료 · 뉴스 4/4
        st1, _ = call("PATCH", f"{BASE}/vehicles/{V1}", token, {"fields": vehicle_fields(
            "993호", "검증1", PHONES[V1],
            fcmToken=s("tok-v1222-1"), isLoggedIn=b(True), lastLoginAtMs=i(now_ms),
            boundDeviceId=s("11111111-aaaa-4bbb-8ccc-111111111111"), boundAt=i(now_ms),
            notificationPermission=s("granted"), locationPermission=s("granted"), permissionsUpdatedAt=i(now_ms),
        )})
        # v2: 로그아웃됨 · 토큰 없음 · 알림 denied → '로그아웃됨' + '⚠ 알림 꺼짐' · GPS 푸시 불가 안내
        st2, _ = call("PATCH", f"{BASE}/vehicles/{V2}", token, {"fields": vehicle_fields(
            "994호", "검증2", PHONES[V2],
            fcmToken=nullv(), isLoggedIn=b(False), lastLoginAtMs=nullv(), lastLogoutAtMs=i(now_ms - 3600_000),
            boundDeviceId=nullv(), boundAt=nullv(),
            notificationPermission=s("denied"), locationPermission=s("granted"), permissionsUpdatedAt=i(now_ms),
        )})
        # v3: 로그인됨 · 가짜 토큰 있음 · 알림 granted · GPS denied → '● 로그인됨' + '⚠ GPS 꺼짐' + [📍 GPS 켜기 알림]
        st3, _ = call("PATCH", f"{BASE}/vehicles/{V3}", token, {"fields": vehicle_fields(
            "995호", "검증3", PHONES[V3],
            fcmToken=s("tok-v1222-3"), isLoggedIn=b(True), lastLoginAtMs=i(now_ms - 120_000),
            boundDeviceId=s("33333333-cccc-4ddd-8eee-333333333333"), boundAt=i(now_ms),
            notificationPermission=s("granted"), locationPermission=s("denied"), permissionsUpdatedAt=i(now_ms),
        )})
        # v4: 로그아웃됨 · 토큰 없음 · 권한 필드 없음(구버전 미갱신)
        st3b, _ = call("PATCH", f"{BASE}/vehicles/{V4}", token, {"fields": vehicle_fields(
            "996호", "검증4", PHONES[V4],
            fcmToken=nullv(), isLoggedIn=b(False), lastLoginAtMs=nullv(), lastLogoutAtMs=i(now_ms - 7200_000),
            boundDeviceId=nullv(), boundAt=nullv(),
        )})
        # v5: 로그인됨 · 토큰 있음 · 권한 모두 허용 · 뉴스 2/4(2회) → 접힘에 '뉴스 2/4' 표시
        st3c, _ = call("PATCH", f"{BASE}/vehicles/{V5}", token, {"fields": vehicle_fields(
            "997호", "검증5", PHONES[V5],
            fcmToken=s("tok-v1222-5"), isLoggedIn=b(True), lastLoginAtMs=i(now_ms - 60_000),
            boundDeviceId=s("55555555-eeee-4fff-8aaa-555555555555"), boundAt=i(now_ms),
            notificationPermission=s("granted"), locationPermission=s("granted"), permissionsUpdatedAt=i(now_ms),
        )})
        # v6: 차량 웹 로그인 → 필수 권한 게이트 검증용(기기 미고정 · 권한 미허용)
        st3d, _ = call("PATCH", f"{BASE}/vehicles/{V6}", token, {"fields": vehicle_fields(
            "998호", "검증6", PHONES[V6],
            fcmToken=nullv(), isLoggedIn=b(False), lastLoginAtMs=nullv(),
            boundDeviceId=nullv(), boundAt=nullv(),
            notificationPermission=s("default"), locationPermission=s("prompt"), permissionsUpdatedAt=i(now_ms),
        )})
        print("create temp vehicles:", st1, st2, st3, st3b, st3c, st3d)

        # 오늘 스케줄 1건 (09:00 발송 완료 · 재알림 없음)
        st4, _ = call("PATCH", f"{BASE}/daily_schedules/{BRANCH_ID}_{TODAY}", token, {"fields": {
            "branchId": s(BRANCH_ID), "date": s(TODAY), "time": s("09:00"), "status": s("sent"),
            "safetyMessages": arr([s("심야 지연출발 금지 · 출발 전 차량 점검 후 안전운행 하세요."), s("교차로 진입 전 반드시 감속·좌우 확인")]),
            "sentAt": ts(), "sentAtMs": i(ms_today(9, 0)), "sentCount": i(1), "failedCount": i(0),
            "targetCount": i(1), "webSentCount": i(0), "webFailedCount": i(0), "webTargetCount": i(0),
            "repeatIntervalMinutes": i(5), "maxRepeatCount": i(0), "repeatCount": i(0),
            "createdAt": i(now_ms), "updatedAt": ts(),
        }})
        print("seed schedule:", st4)

        # v1 제출 (09:05)
        sub_id = f"{BRANCH_ID}_{TODAY}_{V1}"
        st5, _ = call("PATCH", f"{BASE}/submissions/{sub_id}", token, {"fields": {
            "branchId": s(BRANCH_ID), "date": s(TODAY), "vehicleId": s(V1), "callsign": s("993호"), "area": s("검증1"),
            "scheduledTime": s("09:00"), "submittedAt": i(ms_today(9, 5)),
            "safetyMessages": arr([s("심야 지연출발 금지 · 출발 전 차량 점검 후 안전운행 하세요."), s("교차로 진입 전 반드시 감속·좌우 확인")]),
            "checkedMessageIndices": arr([i(0), i(1)]),
            "checkedItems": arr([s("음주·숙취 없음 확인"), s("차량 외관·타이어 점검")]),
            "checkedItemIds": arr([s("zz-item-1"), s("zz-item-2")]),
            "safetyMessageChecked": b(True), "confirmText": s("확인완료"), "workerName": s("검증근무자"),
            "weather": s("맑음 2°C"), "hasPhoto": b(False), "memo": s(""), "createdAt": ts(),
        }})
        print("seed submission:", st5)

        # v1 안전뉴스 4/4 (5회)
        nv_id = f"{TODAY}_{BRANCH_ID}_{V1}"
        st6, _ = call("PATCH", f"{BASE}/news_views/{nv_id}", token, {"fields": {
            "date": s(TODAY), "branchId": s(BRANCH_ID), "vehicleId": s(V1), "callsign": s("993호"),
            "viewCount": i(5), "videoIds": arr([s("v1"), s("v2"), s("v3"), s("v4")]),
            "lastViewedAtMs": i(now_ms - 600_000), "lastVideoTitle": s("새해 첫날 한파 속 온수관 파열…눈길 교통사고도 / YTN"),
        }})
        print("seed news_view:", st6)

        # v5 안전뉴스 2/4 (2회)
        nv_id5 = f"{TODAY}_{BRANCH_ID}_{V5}"
        st6b, _ = call("PATCH", f"{BASE}/news_views/{nv_id5}", token, {"fields": {
            "date": s(TODAY), "branchId": s(BRANCH_ID), "vehicleId": s(V5), "callsign": s("997호"),
            "viewCount": i(2), "videoIds": arr([s("v1"), s("v2")]),
            "lastViewedAtMs": i(now_ms - 300_000), "lastVideoTitle": s("새해 첫날 한파 속 온수관 파열…눈길 교통사고도 / YTN"),
        }})
        print("seed news_view v5:", st6b)

        # 정기점검: v1 3종 완료 · v3 블랙박스만 완료(1/3) · v2·v4·v5 0/3
        for t in ("blackbox", "ladder", "extinguisher"):
            seed_inspection(token, V1, "993호", t, INSP_ITEMS[t])
        seed_inspection(token, V3, "995호", "blackbox", INSP_ITEMS["blackbox"])
        return 0

    if mode == "dump":
        for vid in (V1, V2, V3, V4, V5, V6):
            st, j = call("GET", f"{BASE}/vehicles/{vid}", token)
            f = j.get("fields", {}) if st == 200 else {}
            keep = {k: f.get(k) for k in ("isLoggedIn", "fcmToken", "boundDeviceId", "notificationPermission",
                                          "locationPermission", "permissionsUpdatedAt", "reloginNoticePending",
                                          "reloginNoticeReason", "reloginNoticeAt", "reloginNoticeDeviceId",
                                          "gpsNoticePending", "gpsNoticeAt") if k in f}
            print(vid, st, json.dumps(keep, ensure_ascii=False))
        print("push_logs:", run_query(token, "push_logs", "branchId", BRANCH_ID))
        return 0

    if mode == "cleanup":
        deleted = 0
        for coll in CLEAN_COLLS:
            for did in run_query(token, coll, "branchId", BRANCH_ID):
                st, _ = call("DELETE", f"{BASE}/{coll}/{urllib.parse.quote(did, safe='')}", token)
                print(f"delete {coll}/{did}: {st}")
                if st == 200:
                    deleted += 1
        for vid in (V1, V2, V3, V4, V5, V6):
            for did in run_query(token, "bindings", "vehicleId", vid):
                st, _ = call("DELETE", f"{BASE}/bindings/{did}", token)
                print(f"delete bindings/{did}: {st}")
                if st == 200:
                    deleted += 1
            # 재로그인 발송 로그(문서 ID 규칙: {date}_relogin_{vehicleId})
            for d in (TODAY,):
                for lid in (f"{d}_relogin_{vid}", f"{d}_gps_{vid}"):
                    st, _ = call("DELETE", f"{BASE}/push_logs/{urllib.parse.quote(lid, safe='')}", token)
                    if st == 200:
                        print(f"delete push_logs/{lid}: {st}")
                        deleted += 1
        st, _ = call("DELETE", f"{BASE}/branches/{BRANCH_ID}", token)
        print("delete branch:", st)
        # E2E 에서 추가했다가 지운 임시 점검 항목이 남아 있으면 삭제
        for text in TEMP_CHECKLIST_TEXTS:
            for did in run_query(token, "checklist_templates", "text", text):
                st, _ = call("DELETE", f"{BASE}/checklist_templates/{urllib.parse.quote(did, safe='')}", token)
                print(f"delete checklist_templates/{did}: {st}")
                if st == 200:
                    deleted += 1
        # 잔여 확인
        left = 0
        for coll in CLEAN_COLLS:
            ids = run_query(token, coll, "branchId", BRANCH_ID)
            if ids:
                print(f"LEFT {coll}: {ids}")
                left += len(ids)
        for vid in (V1, V2, V3, V4, V5, V6):
            ids = run_query(token, "bindings", "vehicleId", vid)
            if ids:
                print(f"LEFT bindings({vid}): {ids}")
                left += len(ids)
        for text in TEMP_CHECKLIST_TEXTS:
            ids = run_query(token, "checklist_templates", "text", text)
            if ids:
                print(f"LEFT checklist_templates: {ids}")
                left += len(ids)
        print(f"deleted={deleted} CHECK_LEFT {left} {'CLEAN' if left == 0 else 'NOT_CLEAN'}")
        return 0 if left == 0 else 1

    print("usage: create | dump | cleanup")
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
