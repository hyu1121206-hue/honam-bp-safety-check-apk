#!/usr/bin/env python3
"""호남안전ON v1.2.18 웹앱 E2E 검증용 임시 지사·차량 (Cloud Shell · gcloud 로그인 필요).

    python3 tools/webcheck_v1218_seed.py create
        임시 지사 zz_web_branch("남원BP소팀" · 소팀장 "검증소팀장" 010-0000-0007)
        + 차량 zz_web_vehicle(999호 [검증] · 블루넷(로그인) 010-0000-0008 · 통화 가능 번호 063-000-0009 · 가입 완료)
    python3 tools/webcheck_v1218_seed.py show
        임시 차량 문서의 phone · contactPhone 확인
    python3 tools/webcheck_v1218_seed.py cleanup
        임시 지사의 모든 문서 + 바인딩 + 지사 문서 삭제

로그인 정보(임시 · 자리표시 번호):
 - 소팀장: 소팀명 "남원BP소팀" · 이름 "검증소팀장" · 핸드폰 010-0000-0007
 - 차량: 소팀명 "남원BP소팀" · 호출부호 "999호" · 핸드폰 010-0000-0008
"""
from __future__ import annotations

import json
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

PROJECT = "honam-safety-on"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
BRANCH_ID = "zz_web_branch"
VEHICLE_ID = "zz_web_vehicle"
VEHICLE_PHONE = "01000000008"
VEHICLE_CONTACT_PHONE = "0630000009"
MANAGER_PHONE = "01000000007"
BRANCH_NAME = "남원BP소팀"


def s(v): return {"stringValue": v}
def b(v): return {"booleanValue": bool(v)}
def i(v): return {"integerValue": str(int(v))}
def nullv(): return {"nullValue": None}
def ts(): return {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}
def ts_ms(ms): return {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(ms / 1000))}

def s_arr(values): return {"arrayValue": {"values": [s(v) for v in values]}}
def i_arr(values): return {"arrayValue": {"values": [i(v) for v in values]}}

MESSAGES = [
    "출동 지령 시 즉시 이동·출동 우선 원칙 준수 — 불필요한 업무로 출동이 지연되지 않도록",
    "교차로 진입 전 반드시 감속·좌우 확인 — 신호등 없는 교차로는 일시정지 후 안전 확인",
    "운행 전 차량 상태·타이어 상태 점검 — 이상 있으면 조치 후 운행",
    "사다리 설치 시 아웃트리거 반드시 설치 — 지반 상태·수평·고정 상태 확인",
    "현장 도착 후 주변 위험요소 먼저 확인 — 작업 전 안전장비 착용 상태 확인",
    "블랙아이스·도로 결빙 구간 주의 — 제설되지 않은 도로는 무리하게 진입 금지",
    "출동시간보다 안전한 도착이 우선입니다 — 오늘도 무사고로 복귀합시다.",
]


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
    docs = []
    for row in res:
        name = ((row or {}).get("document") or {}).get("name")
        if name:
            docs.append(name.rsplit("/", 1)[-1])
    return docs


def main() -> int:
    mode = sys.argv[1] if len(sys.argv) > 1 else ""
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()

    if mode == "create":
        now_ms = int(time.time() * 1000)
        st, _ = call("PATCH", f"{BASE}/branches/{BRANCH_ID}", token, {"fields": {
            "name": s(BRANCH_NAME), "managerTitle": s("검증소팀장"), "managerName": s("검증소팀장"),
            "managerPhone": s(MANAGER_PHONE), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": ts(),
        }})
        print("create temp branch:", st)
        st, _ = call("PATCH", f"{BASE}/vehicles/{VEHICLE_ID}", token, {"fields": {
            "branchId": s(BRANCH_ID), "callsign": s("999호"), "area": s("검증"),
            "phone": s(VEHICLE_PHONE), "contactPhone": s(VEHICLE_CONTACT_PHONE),
            "active": b(True), "registered": b(True),
            "joinedAtMs": i(now_ms), "lastLoginAtMs": i(now_ms), "isLoggedIn": b(True),
            "createdAt": ts(),
        }})
        print("create temp vehicle:", st, "phone =", VEHICLE_PHONE, "contactPhone =", VEHICLE_CONTACT_PHONE)
        return 0

    if mode == "legacy_round":
        # v1.2.18 버그 재현 시드: 그날 첫 예약 문서 ID({branchId}_{date})로 아침 회차 + 제출을 만들고, 이어서 recreate 로
        #   같은 ID 의 새 회차(18:00 예정)를 다시 만듭니다 — 새 회차에 아침 제출이 붙지 않는지 확인
        date = sys.argv[2]
        sched_id = f"{BRANCH_ID}_{date}"
        sub_id = f"{BRANCH_ID}_{date}_{VEHICLE_ID}"
        now_ms = int(time.time() * 1000)
        created_ms = now_ms - 3 * 3600 * 1000  # 3시간 전에 만든 아침 스케줄
        sub_ms = now_ms - 2 * 3600 * 1000      # 2시간 전 아침 제출 (08:07:41)
        st, res = call("PATCH", f"{BASE}/daily_schedules/{urllib.parse.quote(sched_id, safe='')}", token, {"fields": {
            "branchId": s(BRANCH_ID), "date": s(date), "time": s("08:00"), "mode": s("manual"),
            "status": s("sent"), "repeatIntervalMinutes": i(5), "maxRepeatCount": i(6), "repeatCount": i(0),
            "targetVehicleIds": s_arr([VEHICLE_ID]), "safetyMessages": s_arr(MESSAGES),
            "createdAt": ts_ms(created_ms), "sentAt": ts_ms(sub_ms - 60000), "sentAtMs": i(sub_ms - 60000),
            "updatedAt": ts_ms(sub_ms),
        }})
        print("seed legacy morning schedule:", sched_id, st, "" if st == 200 else res)
        st, res = call("PATCH", f"{BASE}/submissions/{urllib.parse.quote(sub_id, safe='')}", token, {"fields": {
            "branchId": s(BRANCH_ID), "vehicleId": s(VEHICLE_ID), "callsign": s("999호"), "driverName": s("홍길동"),
            "date": s(date), "safetyMessages": s_arr(MESSAGES), "checkedMessageIndices": i_arr(list(range(len(MESSAGES)))),
            "checkedItemIds": s_arr(["item1"]), "checkedItems": s_arr(["음주·숙취 없음 확인", "차량 외관·타이어·등화·브레이크 점검"]),
            "safetyMessageChecked": b(True), "confirmText": s("확인완료"), "scheduledTime": s("08:00"),
            "scheduleId": s(sched_id), "submittedAt": i(sub_ms), "weather": s("폭설"), "workerName": s("홍길동"), "memo": s("아침 제출"),
        }})
        print("seed legacy morning submission:", sub_id, st, "" if st == 200 else res)
        return 0

    if mode == "recreate":
        # 아침 스케줄 삭제 후 같은 날 첫 예약 ID 재사용 — 새 시각(예: 18:00) 예정 회차 생성
        date, new_time = sys.argv[2], sys.argv[3]
        sched_id = f"{BRANCH_ID}_{date}"
        st, _ = call("DELETE", f"{BASE}/daily_schedules/{urllib.parse.quote(sched_id, safe='')}", token)
        print("delete morning schedule:", sched_id, st)
        now_ms = int(time.time() * 1000)
        st, res = call("PATCH", f"{BASE}/daily_schedules/{urllib.parse.quote(sched_id, safe='')}", token, {"fields": {
            "branchId": s(BRANCH_ID), "date": s(date), "time": s(new_time), "mode": s("manual"),
            "status": s("scheduled"), "repeatIntervalMinutes": i(5), "maxRepeatCount": i(6), "repeatCount": i(0),
            "targetVehicleIds": s_arr([VEHICLE_ID]), "safetyMessages": s_arr(MESSAGES),
            "createdAt": ts_ms(now_ms), "updatedAt": ts_ms(now_ms),
        }})
        print("recreate schedule (same id, new time):", sched_id, new_time, st, "" if st == 200 else res)
        return 0

    if mode == "submit_current":
        # v1.2.18 양성 테스트: recreate 로 만든 현재 회차(같은 legacy ID)에 submittedAt=지금 제출 1건 → 정상으로 ✅ 완료 붙어야 함
        date, time_str = sys.argv[2], sys.argv[3]
        sched_id = f"{BRANCH_ID}_{date}"
        sub_id = f"{BRANCH_ID}_{date}_{VEHICLE_ID}"
        now_ms = int(time.time() * 1000)
        st, res = call("PATCH", f"{BASE}/submissions/{urllib.parse.quote(sub_id, safe='')}", token, {"fields": {
            "branchId": s(BRANCH_ID), "vehicleId": s(VEHICLE_ID), "callsign": s("999호"), "driverName": s("홍길동"),
            "date": s(date), "safetyMessages": s_arr(MESSAGES), "checkedMessageIndices": i_arr(list(range(len(MESSAGES)))),
            "checkedItemIds": s_arr(["item1"]), "checkedItems": s_arr(["음주·숙취 없음 확인", "차량 외관·타이어·등화·브레이크 점검"]),
            "safetyMessageChecked": b(True), "confirmText": s("확인완료"), "scheduledTime": s(time_str),
            "scheduleId": s(sched_id), "submittedAt": i(now_ms), "weather": s("흐림"), "workerName": s("김철수"), "memo": s("새 회차 제출"),
        }})
        print("seed current-round submission:", sub_id, time_str, st, "" if st == 200 else res)
        return 0

    if mode == "show":
        st, doc = call("GET", f"{BASE}/vehicles/{VEHICLE_ID}", token)
        f = doc.get("fields", {}) if isinstance(doc, dict) else {}
        print("vehicle doc:", st, "phone =", f.get("phone", {}).get("stringValue"), "contactPhone =", f.get("contactPhone"))
        return 0

    if mode == "cleanup":
        for coll, field in (("submissions", "branchId"), ("daily_schedules", "branchId"),
                            ("push_receipts", "branchId"), ("news_views", "branchId"),
                            ("monthly_inspections", "branchId"), ("vehicle_login_logs", "branchId"),
                            ("vehicles", "branchId")):
            for did in run_query(token, coll, field, BRANCH_ID):
                st, _ = call("DELETE", f"{BASE}/{coll}/{urllib.parse.quote(did, safe='')}", token)
                print(f"delete {coll}/{did}:", st)
        for uid in run_query(token, "bindings", "vehicleId", VEHICLE_ID):
            st, _ = call("DELETE", f"{BASE}/bindings/{uid}", token)
            print(f"delete bindings/{uid}:", st)
        for uid in run_query(token, "bindings", "branchId", BRANCH_ID):
            st, _ = call("DELETE", f"{BASE}/bindings/{uid}", token)
            print(f"delete bindings/{uid}:", st)
        st, _ = call("DELETE", f"{BASE}/branches/{BRANCH_ID}", token)
        print("delete branch:", st)
        # 남은 문서 확인
        left = 0
        for coll, field in (("submissions", "branchId"), ("daily_schedules", "branchId"),
                            ("push_receipts", "branchId"), ("news_views", "branchId"),
                            ("monthly_inspections", "branchId"), ("vehicle_login_logs", "branchId"),
                            ("vehicles", "branchId")):
            left += len(run_query(token, coll, field, BRANCH_ID))
        left += len(run_query(token, "bindings", "branchId", BRANCH_ID))
        st, _ = call("GET", f"{BASE}/branches/{BRANCH_ID}", token)
        if st == 200:
            left += 1
        print(f"CHECK_LEFT {left} " + ("CLEAN" if left == 0 else "NOT_CLEAN"))
        return 0

    print("usage: create | show | cleanup")
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
