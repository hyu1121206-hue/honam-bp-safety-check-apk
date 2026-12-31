#!/usr/bin/env python3
"""v1.1.1 news_views 규칙 · 차량 재입장(바인딩 정리) 실측 프로브 (Cloud Shell · gcloud 로그인 필요).

임시 지사(zz_probe_branch) · 차량 2대(zz_probe_vehicle / zz_probe_vehicle2) · 소팀장 바인딩을 만들고
실제 Firebase 클라이언트(익명 인증 idToken) 자격으로 Firestore REST 를 호출해 허용/거부를 측정한 뒤,
만든 임시 문서를 모두 삭제합니다.

    python3 tools/probe_news_view_rules.py

측정 항목 (news_views/{date}_{branchId}_{vehicleId}):
  1) 차량 본인 문서 생성(viewCount=1)                                  → ALLOW
  2) 차량 본인 문서 수정(viewCount 1→2)                                → ALLOW
  3) viewCount 를 +1 하지 않은 수정(2→2)                               → DENY
  4) 문서 ID 와 date/branch/vehicle 불일치 생성                        → DENY
  5) 다른 지사 branchId 로 생성                                        → DENY
  6) 다른 차량 문서 읽기                                               → DENY
  7) 차량이 news_views 목록 조회                                       → DENY
  8) 소팀장(자기 지사) news_views 목록 조회                            → ALLOW
  9) 소팀장 다른 지사 문서 읽기                                        → DENY
 10) 재입장 버그 재현: 차량 바인딩이 남은 채 vehicles 목록 조회        → DENY (기존 버그)
 11) 자기 바인딩 삭제 후 vehicles 목록 조회(clearOwnBindingBeforeLogin)→ ALLOW (수정 후)
 12) 같은 조건에서 바인딩 재생성                                      → ALLOW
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
MGR_PHONE = "01000000002"
MGR_NAME = "프로브소팀장"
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


def news_fields(branch, vehicle, call, count, video_ids, title="프로브 뉴스"):
    return {
        "date": s(DATE), "branchId": s(branch), "vehicleId": s(vehicle), "callsign": s(call),
        "viewCount": i(count), "videoIds": arr([s(v) for v in video_ids]),
        "lastViewedAtMs": i(int(time.time() * 1000) + count),
        "lastVideoTitle": s(title),
    }


def main() -> int:
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    results = []

    def record(name, status, expect_allow):
        ok = (status == 200) if expect_allow else (status == 403)
        results.append((name, status, ok))
        print(f"[{'PASS' if ok else 'FAIL'}] {name} → HTTP {status} (기대 {'ALLOW' if expect_allow else 'DENY'})")

    uid1 = uid_mgr = None
    try:
        # ---------- 관리자 준비 ----------
        print("setup branch:", admin_put(token, "branches", BRANCH, {
            "name": s("프로브BP소팀"), "managerTitle": s(MGR_NAME), "managerName": s(MGR_NAME),
            "managerPhone": s(MGR_PHONE), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": ts(),
        }))
        print("setup other branch:", admin_put(token, "branches", OTHER_BRANCH, {
            "name": s("다른프로브BP소팀"), "managerTitle": s("다른프로브소팀장"), "managerName": s("다른프로브소팀장"),
            "managerPhone": s("01000000005"), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": ts(),
        }))
        for vid, phone, call in ((VEH1, VEH1_PHONE, VEH1_CALL), (VEH2, VEH2_PHONE, VEH2_CALL)):
            print(f"setup vehicle {vid}:", admin_put(token, "vehicles", vid, {
                "branchId": s(BRANCH), "callsign": s(call), "area": s("프로브"), "phone": s(phone),
                "active": b(True), "registered": b(False), "createdAt": ts(),
            }))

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

        # ---------- 소팀장 익명 로그인 + 바인딩 ----------
        uid_mgr, tok_mgr = anon_signup()
        st, res = http("PATCH", f"{BASE}/bindings/{uid_mgr}", tok_mgr, {"fields": {
            "role": s("branch_manager"), "name": s(MGR_NAME), "phone": s(MGR_PHONE),
            "branchId": s(BRANCH), "vehicleId": nullv(), "pinHash": nullv(), "createdAt": ts(),
        }})
        print("bind manager:", st)
        if st != 200:
            print(res)
            return 1

        own_doc = f"{DATE}_{BRANCH}_{VEH1}"
        other_doc = f"{DATE}_{BRANCH}_{VEH2}"

        # 1) 본인 문서 생성 viewCount=1
        st, _ = http("PATCH", f"{BASE}/news_views/{urllib.parse.quote(own_doc, safe='')}", tok1,
                     {"fields": news_fields(BRANCH, VEH1, VEH1_CALL, 1, ["vidA"])})
        record("1) 차량 본인 news_views 생성(viewCount=1)", st, True)

        # 2) 본인 문서 수정 viewCount 1→2 + videoIds 추가
        st, _ = http("PATCH", f"{BASE}/news_views/{urllib.parse.quote(own_doc, safe='')}", tok1,
                     {"fields": news_fields(BRANCH, VEH1, VEH1_CALL, 2, ["vidA", "vidB"])})
        record("2) 차량 본인 news_views 수정(1→2회)", st, True)

        # 3) viewCount +1 아님(2→2) → DENY
        st, _ = http("PATCH", f"{BASE}/news_views/{urllib.parse.quote(own_doc, safe='')}", tok1,
                     {"fields": news_fields(BRANCH, VEH1, VEH1_CALL, 2, ["vidA", "vidB"])})
        record("3) viewCount +1 아님(2→2) 수정(거부 기대)", st, False)

        # 4) 문서 ID 불일치 → DENY
        bad_doc = f"{DATE}_{BRANCH}_zz_wrong_vehicle"
        st, _ = http("PATCH", f"{BASE}/news_views/{urllib.parse.quote(bad_doc, safe='')}", tok1,
                     {"fields": news_fields(BRANCH, VEH1, VEH1_CALL, 1, ["vidA"])})
        record("4) 문서 ID 와 vehicleId 불일치 생성(거부 기대)", st, False)

        # 5) 다른 지사 branchId 로 생성 → DENY
        st, _ = http("PATCH", f"{BASE}/news_views/{urllib.parse.quote(f'{DATE}_{OTHER_BRANCH}_{VEH1}', safe='')}", tok1,
                     {"fields": news_fields(OTHER_BRANCH, VEH1, VEH1_CALL, 1, ["vidA"])})
        record("5) 다른 지사 branchId 로 생성(거부 기대)", st, False)

        # 다른 차량 문서(관리자 작성) — 읽기 거부 확인용
        admin_put(token, "news_views", other_doc, news_fields(BRANCH, VEH2, VEH2_CALL, 1, ["vidX"]))

        # 6) 다른 차량 문서 읽기 → DENY
        st, _ = http("GET", f"{BASE}/news_views/{urllib.parse.quote(other_doc, safe='')}", tok1)
        record("6) 다른 차량 news_views 읽기(거부 기대)", st, False)

        # 7) 차량이 news_views 목록 조회 → DENY
        q_news = {"structuredQuery": {
            "from": [{"collectionId": "news_views"}],
            "where": {"compositeFilter": {"op": "AND", "filters": [
                {"fieldFilter": {"field": {"fieldPath": "branchId"}, "op": "EQUAL", "value": s(BRANCH)}},
                {"fieldFilter": {"field": {"fieldPath": "date"}, "op": "EQUAL", "value": s(DATE)}},
            ]}},
        }}
        st, _ = http("POST", f"{BASE}:runQuery", tok1, q_news)
        record("7) 차량이 news_views 목록 조회(거부 기대)", st, False)

        # 8) 소팀장 자기 지사 news_views 목록 조회 → ALLOW
        st, res = http("POST", f"{BASE}:runQuery", tok_mgr, q_news)
        ids = [((r or {}).get("document") or {}).get("name", "").rsplit("/", 1)[-1] for r in res] if isinstance(res, list) else []
        ok8 = st == 200 and own_doc in ids and other_doc in ids
        results.append(("8) 소팀장 자기 지사 news_views 목록 조회", st, ok8))
        print(f"[{'PASS' if ok8 else 'FAIL'}] 8) 소팀장 자기 지사 news_views 목록 조회 → HTTP {st} ids={ids}")

        # 9) 소팀장 다른 지사 문서 읽기 → DENY
        other_branch_doc = f"{DATE}_{OTHER_BRANCH}_{VEH1}"
        admin_put(token, "news_views", other_branch_doc, news_fields(OTHER_BRANCH, VEH1, VEH1_CALL, 1, ["vidY"]))
        st, _ = http("GET", f"{BASE}/news_views/{urllib.parse.quote(other_branch_doc, safe='')}", tok_mgr)
        record("9) 소팀장 다른 지사 news_views 읽기(거부 기대)", st, False)

        # 10) 재입장 버그 재현: 차량 바인딩이 남은 채 vehicles 목록 조회 → DENY
        q_veh = {"structuredQuery": {
            "from": [{"collectionId": "vehicles"}],
            "where": {"compositeFilter": {"op": "AND", "filters": [
                {"fieldFilter": {"field": {"fieldPath": "phone"}, "op": "EQUAL", "value": s(VEH1_PHONE)}},
                {"fieldFilter": {"field": {"fieldPath": "active"}, "op": "EQUAL", "value": b(True)}},
            ]}},
        }}
        st, _ = http("POST", f"{BASE}:runQuery", tok1, q_veh)
        record("10) [재현] 차량 바인딩 남은 채 vehicles 목록 조회(거부 기대=기존 버그)", st, False)

        # 11) 자기 바인딩 삭제(clearOwnBindingBeforeLogin) 후 vehicles 목록 조회 → ALLOW
        st_del, _ = http("DELETE", f"{BASE}/bindings/{uid1}", tok1)
        results.append(("11-0) 자기 bindings/{uid} 삭제(규칙 허용)", st_del, st_del == 200))
        print(f"[{'PASS' if st_del == 200 else 'FAIL'}] 11-0) 자기 bindings/{{uid}} 삭제 → HTTP {st_del}")
        st, res = http("POST", f"{BASE}:runQuery", tok1, q_veh)
        hits = [((r or {}).get("document") or {}).get("name", "") for r in res] if isinstance(res, list) else []
        ok11 = st == 200 and any(h.endswith("/" + VEH1) for h in hits)
        results.append(("11) 자기 바인딩 삭제 후 vehicles 목록 조회", st, ok11))
        print(f"[{'PASS' if ok11 else 'FAIL'}] 11) 자기 바인딩 삭제 후 vehicles 목록 조회 → HTTP {st} hits={[h.rsplit('/',1)[-1] for h in hits]}")

        # 12) 같은 조건에서 바인딩 재생성 → ALLOW
        st, _ = http("PATCH", f"{BASE}/bindings/{uid1}", tok1, {"fields": {
            "role": s("vehicle"), "name": s(VEH1_CALL), "phone": s(VEH1_PHONE),
            "branchId": s(BRANCH), "vehicleId": s(VEH1), "pinHash": nullv(), "createdAt": ts(),
        }})
        record("12) 바인딩 재생성(재입장 성공)", st, True)
    finally:
        # ---------- 정리 ----------
        for coll, field, val in (("news_views", "branchId", BRANCH), ("news_views", "branchId", OTHER_BRANCH)):
            for did in admin_query(token, coll, field, val):
                admin_delete(token, coll, did)
        for did in admin_query(token, "bindings", "branchId", BRANCH):
            admin_delete(token, "bindings", did)
        for vid in (VEH1, VEH2):
            admin_delete(token, "vehicles", vid)
        admin_delete(token, "branches", BRANCH)
        admin_delete(token, "branches", OTHER_BRANCH)
        for uid in (uid1, uid_mgr):
            if uid:
                admin_delete(token, "bindings", uid)
        if uid1:
            anon_delete(tok1)
        if uid_mgr:
            anon_delete(tok_mgr)
        print("cleanup done")

    failed = [r for r in results if not r[2]]
    print(f"RESULT: {len(results) - len(failed)}/{len(results)} PASS")
    return 0 if not failed else 1


if __name__ == "__main__":
    sys.exit(main())
