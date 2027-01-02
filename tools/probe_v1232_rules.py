#!/usr/bin/env python3
"""호남안전ON v1.2.32 safety_pledges(오늘안전다짐) Firestore 규칙 실측 프로브 (Cloud Shell · gcloud 로그인 필요).

  python3 tools/publish_rules.py && python3 tools/probe_v1232_rules.py

임시 지사(zz_p1232_probe) · 차량 2대 · 바인딩을 만들고 실제 클라이언트(익명 idToken) 자격으로 허용/거부를 측정한 뒤 모두 삭제합니다.
  1)  차량1 본인 문서 생성(결정적 ID) → ALLOW
  2)  차량1 본인 문서 읽기 → ALLOW
  3)  차량1 본인 문서 수정 → DENY
  4)  차량1 본인 문서 삭제 → DENY
  5)  문서 ID 불일치(결정적 ID 아님) 생성 → DENY
  6)  다짐 문구 12자 미만 생성 → DENY
  7)  근무자 이름 1자 생성 → DENY
  8)  status 값 오류 생성 → DENY
  9)  알 수 없는 필드 포함 생성 → DENY
  10) 다른 차량(vehicle2) ID 로 생성 → DENY
  11) 다른 차량 문서 읽기 → DENY
  12) 다른 지사(branchId) 문서 생성 → DENY
  13) 차량1 본인 목록 조회(branchId+shiftDate) → ALLOW
  14) 소팀장 자기 지사 읽기(get) → ALLOW
  15) 소팀장 자기 지사 목록 조회 → ALLOW
  16) 소팀장 다른 지사 읽기 → DENY
  17) 소팀장 문서 생성 → DENY
  18) 본부(HQ) 읽기(get) → ALLOW
  19) 본부(HQ) 목록 조회(shiftDate) → ALLOW
  20) 마스터 읽기(get) → ALLOW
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
BRANCH = "zz_p1232_probe"
OTHER_BRANCH = "zz_p1232_other"
VEH1, VEH1_PHONE, VEH1_CALL = "zz_p1232_probe_v1", "01000000031", "981호"
VEH2, VEH2_PHONE, VEH2_CALL = "zz_p1232_probe_v2", "01000000032", "982호"
MGR_PHONE = "01000000033"
HQ_PHONE = "01000000034"
DATE = datetime.now(ZoneInfo("Asia/Seoul")).strftime("%Y-%m-%d")
TEXT_OK = "오늘도 안전하게 근무하겠습니다"
TEXT_11 = "가나다라마바사아자차카"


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
def b(v): return {"booleanValue": bool(v)}
def i(v): return {"integerValue": str(int(v))}
def ts(): return {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}


def doc_name(coll, doc_id):
    return f"{DOC_ROOT}/{coll}/{doc_id}"


def admin_put(token, coll, doc_id, fields):
    st, _ = http("PATCH", f"{BASE}/{coll}/{urllib.parse.quote(doc_id, safe='')}", token, {"fields": fields})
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


def client_commit(id_tok, write):
    return http("POST", f"{BASE}:commit", id_tok, {"writes": [write]})


def pledge_fields(branch=BRANCH, vehicle=VEH1, shift_date=DATE, shift="day", callsign=VEH1_CALL,
                  worker="김검증", text=TEXT_OK, status="on_time", extra=None, override=None):
    f = {
        "branchId": s(branch), "vehicleId": s(vehicle), "callsign": s(callsign),
        "shiftDate": s(shift_date), "shift": s(shift), "workerName": s(worker), "text": s(text),
        "status": s(status), "createdAtMs": i(int(time.time() * 1000)), "appVersion": s("1.2.32"),
    }
    if extra:
        f.update(extra)
    if override:
        f.update(override)
    return f


def main() -> int:
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    results = []
    created = []
    uids = []

    def record(name, status, expect_allow, ok_override=None):
        allowed = status == 200
        ok = ok_override if ok_override is not None else (allowed == expect_allow)
        results.append((name, status, ok))
        print(f"[{'PASS' if ok else 'FAIL'}] {name} → HTTP {status} (기대 {'ALLOW' if expect_allow else 'DENY'})", flush=True)

    def get_client(id_tok, coll, doc_id):
        st, _ = http("GET", f"{BASE}/{coll}/{urllib.parse.quote(doc_id, safe='')}", id_tok)
        return st

    def run_query(id_tok, coll, filters):
        body = {"structuredQuery": {
            "from": [{"collectionId": coll}],
            "where": {"compositeFilter": {"op": "AND", "filters": [
                {"fieldFilter": {"field": {"fieldPath": f}, "op": "EQUAL", "value": s(v)}} for f, v in filters
            ]}},
        }}
        st, res = http("POST", f"{BASE}:runQuery", id_tok, body)
        ids = []
        if st == 200 and isinstance(res, list):
            for row in res:
                nm = ((row or {}).get("document") or {}).get("name", "")
                if nm:
                    ids.append(nm.rsplit("/", 1)[-1])
        return st, ids

    try:
        two_days_ago = datetime.now(ZoneInfo("Asia/Seoul")).strftime("%Y-%m-%d")
        # ---------- 관리자 준비 ----------
        print("setup branch:", admin_put(token, "branches", BRANCH, {
            "name": s("프로브BP소팀"), "managerTitle": s("프로브소팀장"), "managerName": s("프로브소팀장"),
            "managerPhone": s(MGR_PHONE), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": ts(),
        }))
        print("setup other branch:", admin_put(token, "branches", OTHER_BRANCH, {
            "name": s("프로브타지사"), "managerTitle": s("타소팀장"), "managerName": s("타소팀장"),
            "managerPhone": s("01000000035"), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": ts(),
        }))
        for vid, phone, call in ((VEH1, VEH1_PHONE, VEH1_CALL), (VEH2, VEH2_PHONE, VEH2_CALL)):
            admin_put(token, "vehicles", vid, {
                "branchId": s(BRANCH), "callsign": s(call), "area": s("프로브"), "phone": s(phone),
                "active": b(True), "registered": b(False), "createdAt": ts(),
            })
        admin_put(token, "hq_admins", HQ_PHONE, {
            "name": s("프로브본부"), "phone": s(HQ_PHONE), "approvalStatus": s("APPROVED"),
            "createdAt": ts(), "approvedAt": ts(), "fcmToken": s(""),
        })
        doc1 = f"{BRANCH}_{VEH1}_{DATE}_day"
        doc2 = f"{BRANCH}_{VEH2}_{DATE}_day"
        doc_other = f"{OTHER_BRANCH}_{VEH1}_{DATE}_day"
        # 다른 차량 문서(읽기 거부 확인용) — 관리자 토큰으로 생성
        admin_put(token, "safety_pledges", doc2, pledge_fields(vehicle=VEH2, callsign=VEH2_CALL, worker="박차량"))
        # 다른 지사 문서
        admin_put(token, "safety_pledges", doc_other, pledge_fields(branch=OTHER_BRANCH, worker="이타지"))

        # ---------- 차량1 ----------
        uid1, tok1 = anon_signup(); uids.append(uid1)
        st, res = http("PATCH", f"{BASE}/bindings/{uid1}", tok1, {"fields": {
            "role": s("vehicle"), "name": s(VEH1_CALL), "phone": s(VEH1_PHONE),
            "branchId": s(BRANCH), "vehicleId": s(VEH1), "createdAt": ts(),
        }})
        print("bind vehicle1:", st)
        if st != 200:
            print(res); return 1

        f_ok = pledge_fields()
        st, _ = client_commit(tok1, {"update": {"name": doc_name("safety_pledges", doc1), "fields": f_ok}, "currentDocument": {"exists": False}})
        record("1) 차량1 본인 문서 생성(결정적 ID)", st, True)
        if st == 200: created.append(doc1)

        record("2) 차량1 본인 문서 읽기", get_client(tok1, "safety_pledges", doc1), True)

        f_upd = dict(f_ok); f_upd["text"] = s("오늘도 안전운전 최우선으로 근무하겠습니다")
        st, _ = client_commit(tok1, {"update": {"name": doc_name("safety_pledges", doc1), "fields": f_upd}, "currentDocument": {"exists": True}})
        record("3) 차량1 본인 문서 수정(차단 기대)", st, False)

        st, _ = client_commit(tok1, {"delete": doc_name("safety_pledges", doc1)})
        record("4) 차량1 본인 문서 삭제(차단 기대)", st, False)

        night_id = f"{BRANCH}_{VEH1}_{DATE}_night"
        bad_id = f"{BRANCH}_{VEH1}_2027-01-01_day"  # shiftDate 필드는 DATE 인데 ID 날짜가 다름 → 불일치
        f_mismatch = pledge_fields(shift="day")
        st, _ = client_commit(tok1, {"update": {"name": doc_name("safety_pledges", bad_id), "fields": f_mismatch}, "currentDocument": {"exists": False}})
        record("5) 문서 ID 불일치 생성(차단 기대)", st, False)
        if st == 200: created.append(bad_id)

        st, _ = client_commit(tok1, {"update": {"name": doc_name("safety_pledges", night_id), "fields": pledge_fields(shift="night", text=TEXT_11)}, "currentDocument": {"exists": False}})
        record("6) 다짐 12자 미만 생성(차단 기대)", st, False)

        f_badname = pledge_fields(shift="night", worker="김")
        st, _ = client_commit(tok1, {"update": {"name": doc_name("safety_pledges", night_id), "fields": f_badname}, "currentDocument": {"exists": False}})
        record("7) 근무자 이름 1자 생성(차단 기대)", st, False)

        f_badst = pledge_fields(shift="night", status="maybe")
        st, _ = client_commit(tok1, {"update": {"name": doc_name("safety_pledges", night_id), "fields": f_badst}, "currentDocument": {"exists": False}})
        record("8) status 값 오류 생성(차단 기대)", st, False)

        f_extra = pledge_fields(shift="night", extra={"extra": s("x")})
        st, _ = client_commit(tok1, {"update": {"name": doc_name("safety_pledges", night_id), "fields": f_extra}, "currentDocument": {"exists": False}})
        record("9) 알 수 없는 필드 포함 생성(차단 기대)", st, False)

        # 10) 다른 차량 ID 로 생성
        f_v2 = pledge_fields(vehicle=VEH2, callsign=VEH2_CALL, shift="night")
        doc_v2_by_v1 = f"{BRANCH}_{VEH2}_{DATE}_night"
        st, _ = client_commit(tok1, {"update": {"name": doc_name("safety_pledges", doc_v2_by_v1), "fields": f_v2}, "currentDocument": {"exists": False}})
        record("10) 다른 차량 ID 로 생성(차단 기대)", st, False)
        if st == 200: created.append(doc_v2_by_v1)

        record("11) 다른 차량 문서 읽기(차단 기대)", get_client(tok1, "safety_pledges", doc2), False)

        st, _ = client_commit(tok1, {"update": {"name": doc_name("safety_pledges", f"{OTHER_BRANCH}_{VEH1}_{DATE}_night"), "fields": pledge_fields(branch=OTHER_BRANCH, shift="night")}, "currentDocument": {"exists": False}})
        record("12) 다른 지사 branchId 로 생성(차단 기대)", st, False)

        st, ids = run_query(tok1, "safety_pledges", [("branchId", BRANCH), ("vehicleId", VEH1), ("shiftDate", DATE)])
        record("13) 차량1 본인 목록 조회(branchId+vehicleId+shiftDate)", st, True, ok_override=(st == 200 and doc1 in ids and doc2 not in ids))

        # ---------- 소팀장 ----------
        uidM, tokM = anon_signup(); uids.append(uidM)
        st, res = http("PATCH", f"{BASE}/bindings/{uidM}", tokM, {"fields": {
            "role": s("branch_manager"), "name": s("프로브소팀장"), "phone": s(MGR_PHONE),
            "branchId": s(BRANCH), "createdAt": ts(),
        }})
        print("bind manager:", st)
        record("14) 소팀장 자기 지사 읽기(get)", get_client(tokM, "safety_pledges", doc1), True)
        st, ids = run_query(tokM, "safety_pledges", [("branchId", BRANCH), ("shiftDate", DATE)])
        record("15) 소팀장 자기 지사 목록 조회", st, True, ok_override=(st == 200 and doc1 in ids and doc_other not in ids))
        record("16) 소팀장 다른 지사 읽기(차단 기대)", get_client(tokM, "safety_pledges", doc_other), False)
        f_mgr = pledge_fields(shift="night")
        st, _ = client_commit(tokM, {"update": {"name": doc_name("safety_pledges", f"{BRANCH}_{VEH1}_{DATE}_night"), "fields": f_mgr}, "currentDocument": {"exists": False}})
        record("17) 소팀장 문서 생성(차단 기대)", st, False)

        # ---------- 본부(HQ) ----------
        uidH, tokH = anon_signup(); uids.append(uidH)
        st, res = http("PATCH", f"{BASE}/bindings/{uidH}", tokH, {"fields": {
            "role": s("hq"), "name": s("프로브본부"), "phone": s(HQ_PHONE), "createdAt": ts(),
        }})
        print("bind hq:", st)
        record("18) 본부(HQ) 읽기(get)", get_client(tokH, "safety_pledges", doc1), True)
        st, ids = run_query(tokH, "safety_pledges", [("shiftDate", DATE)])
        record("19) 본부(HQ) 전체 목록 조회(shiftDate)", st, True, ok_override=(st == 200 and doc1 in ids and doc2 in ids and doc_other in ids))

        # ---------- 마스터 ----------
        uidX, tokX = anon_signup(); uids.append(uidX)
        st, ma = http("GET", f"{BASE}/system_config/master_admin", token)
        if st == 200:
            mf = ma.get("fields", {})
            name = (mf.get("name") or {}).get("stringValue", "")
            ph = (mf.get("phoneHash") or {}).get("stringValue", "")
            pw = (mf.get("passwordHash") or {}).get("stringValue", "")
            st2, res = http("PATCH", f"{BASE}/bindings/{uidX}", tokX, {"fields": {
                "role": s("master"), "name": s(name), "phone": s("01099998888"),
                "phoneHash": s(ph), "passwordHash": s(pw), "createdAt": ts(),
            }})
            print("bind master:", st2)
            if st2 == 200:
                record("20) 마스터 읽기(get)", get_client(tokX, "safety_pledges", doc1), True)
            else:
                record("20) 마스터 읽기(get) — 마스터 바인딩 생성 실패", st2, True)
        else:
            print("master_admin 읽기 실패:", st)

        # ---------- 정리 ----------
        for did in set(created + admin_query(token, "safety_pledges", "branchId", BRANCH) + admin_query(token, "safety_pledges", "branchId", OTHER_BRANCH)):
            admin_delete(token, "safety_pledges", did)
        for uid in uids:
            admin_delete(token, "bindings", uid)
        admin_delete(token, "hq_admins", HQ_PHONE)
        admin_delete(token, "vehicles", VEH1)
        admin_delete(token, "vehicles", VEH2)
        admin_delete(token, "branches", BRANCH)
        admin_delete(token, "branches", OTHER_BRANCH)
        left = (len(admin_query(token, "safety_pledges", "branchId", BRANCH)) + len(admin_query(token, "safety_pledges", "branchId", OTHER_BRANCH))
                + sum(1 for uid in uids if http("GET", f"{BASE}/bindings/{uid}", token)[0] == 200))
        print(f"cleanup done — left={left}")
    except Exception as e:  # noqa: BLE001
        print("ERROR:", e)
        return 1

    failed = [r for r in results if not r[2]]
    print(f"RESULT: {len(results) - len(failed)}/{len(results)} PASS")
    return 0 if not failed else 1


if __name__ == "__main__":
    sys.exit(main())
