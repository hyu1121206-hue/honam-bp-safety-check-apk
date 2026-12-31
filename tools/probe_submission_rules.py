#!/usr/bin/env python3
"""v1.1.0 submissions 회차 문서 규칙 실측 프로브 (Cloud Shell · gcloud 로그인 필요).

임시 지사(zz_probe_branch) · 차량 2대(zz_probe_vehicle / zz_probe_vehicle2) · 차량 바인딩을 만들고
실제 Firebase 클라이언트(익명 인증 idToken) 자격으로 Firestore REST 를 호출해 제출 규칙의 허용/거부를 측정한 뒤,
만든 임시 문서를 모두 삭제합니다.

    python3 tools/probe_submission_rules.py

측정 항목:
  1) 기존 하루 1건 문서 {branch}_{date}_{vehicle} 생성(구 앱과 동일, scheduleId 없음)          → ALLOW
  2) 같은 문서 수정                                                                          → ALLOW
  3) 추가 회차 문서 {branch}_{date}_{HHmm}_{vehicle} 생성(scheduleId·scheduledTime 포함)      → ALLOW
  4) 추가 회차 문서 수정                                                                      → ALLOW
  5) 문서 ID 시각(HHmm)과 scheduledTime 이 다른 회차 문서 생성                                → DENY
  6) 다른 차량 ID 로 회차 문서 생성                                                           → DENY
  7) 다른 차량의 제출 문서 읽기                                                               → DENY
  8) 본인 회차 문서 읽기                                                                      → ALLOW
  9) 다른 지사 branchId 로 회차 문서 생성                                                     → DENY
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
API_KEY = "AIzaSyBwt6PnQTWMQ3F5Ra5Qc1vid7yyCV89Dws"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
DOC_ROOT = f"projects/{PROJECT}/databases/(default)/documents"
BRANCH = "zz_probe_branch"
OTHER_BRANCH = "zz_probe_other"
VEH1, VEH1_PHONE, VEH1_CALL = "zz_probe_vehicle", "01000000003", "998호"
VEH2, VEH2_PHONE, VEH2_CALL = "zz_probe_vehicle2", "01000000004", "997호"
DATE = datetime.now(ZoneInfo("Asia/Seoul")).strftime("%Y-%m-%d")


def http(method, url, token=None, body=None):
    data = json.dumps(body).encode("utf-8") if body is not None else None
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(url, data=data, method=method, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=40) as r:
            raw = r.read().decode("utf-8") or "{}"
            return r.status, json.loads(raw)
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", "ignore")
        try:
            return e.code, json.loads(raw)
        except Exception:
            return e.code, {"raw": raw[:300]}


def s(v): return {"stringValue": v}
def b(v): return {"booleanValue": v}
def i(v): return {"integerValue": str(int(v))}
def nullv(): return {"nullValue": None}
def arr(vals): return {"arrayValue": {"values": vals}}
def ts(): return {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}


def doc_name(coll, doc_id):
    return f"{DOC_ROOT}/{coll}/{doc_id}"


def admin_put(token, coll, doc_id, fields):
    st, res = http("PATCH", f"{BASE}/{coll}/{urllib.parse.quote(doc_id, safe='')}", token, {"fields": fields})
    return st


def admin_delete(token, coll, doc_id):
    st, _ = http("DELETE", f"{BASE}/{coll}/{urllib.parse.quote(doc_id, safe='')}", token)
    return st


def admin_query(token, coll, field, value):
    body = {"structuredQuery": {
        "from": [{"collectionId": coll}],
        "where": {"fieldFilter": {"field": {"fieldPath": field}, "op": "EQUAL", "value": s(value)}},
    }}
    st, res = http("POST", f"{BASE}:runQuery", token, body)
    if st != 200 or not isinstance(res, list):
        return []
    out = []
    for row in res:
        name = ((row or {}).get("document") or {}).get("name")
        if name:
            out.append(name.rsplit("/", 1)[-1])
    return out


def anon_signup():
    st, j = http("POST", f"https://identitytoolkit.googleapis.com/v1/accounts:signUp?key={API_KEY}", None, {"returnSecureToken": True})
    if st != 200:
        raise SystemExit(f"익명 가입 실패: {st} {j}")
    return j["localId"], j["idToken"]


def anon_delete(id_tok):
    try:
        http("POST", f"https://identitytoolkit.googleapis.com/v1/accounts:delete?key={API_KEY}", None, {"idToken": id_tok})
    except Exception:  # noqa: BLE001
        pass


def client_commit(id_tok, write):
    st, res = http("POST", f"{BASE}:commit", id_tok, {"writes": [write]})
    return st, res


def sub_fields(branch, vehicle, schedule_id, scheduled_time, include_schedule_id=True):
    f = {
        "branchId": s(branch), "vehicleId": s(vehicle), "callsign": s(VEH1_CALL), "driverName": nullv(),
        "date": s(DATE),
        "checkedItemIds": arr([s("item_probe")]), "checkedItems": arr([s("프로브 항목")]),
        "memo": s(""), "safetyMessages": arr([s("프로브 안전 문구")]),
        "checkedMessageIndices": arr([i(0)]), "safetyMessageChecked": b(True), "confirmText": s("확인완료"),
        "scheduledTime": s(scheduled_time),
        "submittedAt": i(int(time.time() * 1000)), "weather": s("맑음"),
        "photoBase64": nullv(), "workerName": s("프로브"),
    }
    if include_schedule_id:
        f["scheduleId"] = s(schedule_id)
    return f


def main() -> int:
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    results = []
    created_client_docs = []
    uid1 = uid2 = None

    def record(name, status, expect_allow):
        ok = (status == 200) if expect_allow else (status == 403)
        results.append((name, status, "ALLOW" if status == 200 else "DENY", "ALLOW" if expect_allow else "DENY", ok))
        print(f"[{'PASS' if ok else 'FAIL'}] {name} → HTTP {status} ({'ALLOW' if status == 200 else 'DENY'}, 기대 {'ALLOW' if expect_allow else 'DENY'})")

    try:
        # ---------- 관리자 준비 ----------
        print("setup branch/vehicles:", admin_put(token, "branches", BRANCH, {
            "name": s("프로브BP소팀"), "managerTitle": s("프로브소팀장"), "managerName": s("프로브소팀장"),
            "managerPhone": s("01000000001"), "managerActive": b(False), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": ts(),
        }))
        for vid, phone, call in ((VEH1, VEH1_PHONE, VEH1_CALL), (VEH2, VEH2_PHONE, VEH2_CALL)):
            admin_put(token, "vehicles", vid, {
                "branchId": s(BRANCH), "callsign": s(call), "area": s("프로브"), "phone": s(phone),
                "active": b(True), "registered": b(False), "createdAt": ts(),
            })
        # 다른 차량 소유 문서(읽기 거부 확인용)
        v2_doc = f"{BRANCH}_{DATE}_1535_{VEH2}"
        admin_put(token, "submissions", v2_doc, sub_fields(BRANCH, VEH2, f"{BRANCH}_{DATE}_15:35", "15:35"))

        # ---------- 차량 1 익명 로그인 + 바인딩 ----------
        uid1, tok1 = anon_signup()
        st, res = http("PATCH", f"{BASE}/bindings/{uid1}", tok1, {"fields": {
            "role": s("vehicle"), "name": s(VEH1_CALL), "phone": s(VEH1_PHONE),
            "branchId": s(BRANCH), "vehicleId": s(VEH1), "pinHash": nullv(), "createdAt": ts(),
        }})
        print("bind vehicle1:", st)
        if st != 200:
            print(res)
            return 1

        legacy_id = f"{BRANCH}_{DATE}_{VEH1}"
        slot_id = f"{BRANCH}_{DATE}_1535_{VEH1}"

        # 1) 기존 하루 1건 문서 생성 (scheduleId 없음 = 구 앱과 동일)
        f_legacy = sub_fields(BRANCH, VEH1, f"{BRANCH}_{DATE}", "04:30", include_schedule_id=False)
        st, res = client_commit(tok1, {"update": {"name": doc_name("submissions", legacy_id), "fields": f_legacy},
                                       "currentDocument": {"exists": False}})
        record("1) 기존 하루 1건 문서 생성(구 앱: scheduleId 없음)", st, True)
        if st == 200: created_client_docs.append(legacy_id)

        # 2) 기존 문서 수정 (scheduleId·scheduledTime 포함)
        f_legacy2 = sub_fields(BRANCH, VEH1, f"{BRANCH}_{DATE}", "04:30")
        st, _ = client_commit(tok1, {"update": {"name": doc_name("submissions", legacy_id), "fields": f_legacy2},
                                     "currentDocument": {"exists": True}})
        record("2) 기존 하루 1건 문서 수정", st, True)

        # 3) 추가 회차 문서 생성
        f_slot = sub_fields(BRANCH, VEH1, f"{BRANCH}_{DATE}_15:35", "15:35")
        st, _ = client_commit(tok1, {"update": {"name": doc_name("submissions", slot_id), "fields": f_slot},
                                     "currentDocument": {"exists": False}})
        record("3) 추가 회차 문서 생성", st, True)
        if st == 200: created_client_docs.append(slot_id)

        # 4) 추가 회차 문서 수정
        f_slot2 = dict(f_slot); f_slot2["workerName"] = s("프로브수정")
        st, _ = client_commit(tok1, {"update": {"name": doc_name("submissions", slot_id), "fields": f_slot2},
                                     "currentDocument": {"exists": True}})
        record("4) 추가 회차 문서 수정", st, True)

        # 5) 문서 ID 시각과 scheduledTime 불일치
        bad_id = f"{BRANCH}_{DATE}_1600_{VEH1}"
        st, _ = client_commit(tok1, {"update": {"name": doc_name("submissions", bad_id), "fields": f_slot},
                                     "currentDocument": {"exists": False}})
        record("5) HHmm ≠ scheduledTime 회차 문서 생성(거부 기대)", st, False)
        if st == 200: created_client_docs.append(bad_id)

        # 6) 다른 차량 문서 수정 시도 (규칙: vehicleId == 차량 본인)
        st, _ = client_commit(tok1, {"update": {"name": doc_name("submissions", v2_doc),
                                                "fields": sub_fields(BRANCH, VEH2, f"{BRANCH}_{DATE}_15:35", "15:35")},
                                     "currentDocument": {"exists": True}})
        record("6) 다른 차량 회차 문서 수정(거부 기대)", st, False)

        # 7) 다른 차량 문서 읽기
        st, _ = http("GET", f"{BASE}/submissions/{urllib.parse.quote(v2_doc, safe='')}", tok1)
        record("7) 다른 차량 제출 문서 읽기(거부 기대)", st, False)

        # 8) 본인 회차 문서 읽기
        st, _ = http("GET", f"{BASE}/submissions/{urllib.parse.quote(slot_id, safe='')}", tok1)
        record("8) 본인 추가 회차 문서 읽기", st, True)

        # 9) 다른 지사 branchId 로 회차 문서 생성
        st, _ = client_commit(tok1, {"update": {"name": doc_name("submissions", f"{OTHER_BRANCH}_{DATE}_1535_{VEH1}"),
                                                "fields": sub_fields(OTHER_BRANCH, VEH1, f"{OTHER_BRANCH}_{DATE}_15:35", "15:35")},
                                     "currentDocument": {"exists": False}})
        record("9) 다른 지사 branchId 회차 문서 생성(거부 기대)", st, False)
        if st == 200: created_client_docs.append(f"{OTHER_BRANCH}_{DATE}_1535_{VEH1}")

        # 10) 본인 목록 조회
        body = {"structuredQuery": {
            "from": [{"collectionId": "submissions"}],
            "where": {"compositeFilter": {"op": "AND", "filters": [
                {"fieldFilter": {"field": {"fieldPath": "branchId"}, "op": "EQUAL", "value": s(BRANCH)}},
                {"fieldFilter": {"field": {"fieldPath": "vehicleId"}, "op": "EQUAL", "value": s(VEH1)}},
            ]}},
        }}
        st, res = http("POST", f"{BASE}:runQuery", tok1, body)
        ids = [((r or {}).get("document") or {}).get("name", "").rsplit("/", 1)[-1] for r in res] if isinstance(res, list) else []
        ok_list = st == 200 and legacy_id in ids and slot_id in ids
        results.append(("10) 본인 제출 목록 조회", st, "ALLOW" if st == 200 else "DENY", "ALLOW", ok_list))
        print(f"[{'PASS' if ok_list else 'FAIL'}] 10) 본인 제출 목록 조회 → HTTP {st} ids={ids}")
    finally:
        # ---------- 정리 ----------
        for did in set(created_client_docs + admin_query(token, "submissions", "branchId", BRANCH) + [v2_doc]):
            admin_delete(token, "submissions", did)
        for did in admin_query(token, "submissions", "branchId", OTHER_BRANCH):
            admin_delete(token, "submissions", did)
        for did in admin_query(token, "bindings", "branchId", BRANCH):
            admin_delete(token, "bindings", did)
        admin_delete(token, "vehicles", VEH1)
        admin_delete(token, "vehicles", VEH2)
        admin_delete(token, "branches", BRANCH)
        print("cleanup done")

    failed = [r for r in results if not r[4]]
    print(f"RESULT: {len(results) - len(failed)}/{len(results)} PASS")
    return 0 if not failed else 1


if __name__ == "__main__":
    sys.exit(main())
