#!/usr/bin/env python3
"""호남안전ON v1.2.26 Firestore 규칙 실측 프로브 (Cloud Shell · gcloud 로그인 필요).

  python3 tools/publish_rules.py && python3 tools/probe_v1226_rules.py

검증 항목 — monthly_inspections 정기점검 3종(블랙박스·사다리·소화기) [삭제] 규칙
  A) 차량(VEHICLE)
     - 본인 차량 문서 삭제 ALLOW (blackbox / ladder / extinguisher 3종)
     - 같은 지사의 다른 차량 문서 삭제 DENY
     - 다른 지사 차량 문서 삭제 DENY
  B) 소팀장(BRANCH_MANAGER)
     - 본인 지사 문서 삭제 ALLOW
     - 다른 지사 문서 삭제 DENY
  C) 본부 관리자(HQ) · 비로그인
     - HQ: 전체 문서 삭제 ALLOW
     - 비로그인 삭제 DENY
  D) 회귀 — 차량은 다른 컬렉션(submissions) 삭제 DENY, 차량은 정기점검 생성/수정 기존 권한 유지(본인 문서 update ALLOW)
  E) 실제 문서 잔존 확인 — DENY 된 문서는 그대로 남아 있고 ALLOW 된 문서는 삭제됐는지 관리자 토큰으로 GET 확인

임시 지사·차량·본부·문서는 finally 에서 모두 삭제합니다.
"""
from __future__ import annotations

import json
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request

PROJECT = "honam-safety-on"
API_KEY = "AIzaSyBwt6PnQTWMQ3F5Ra5Qc1vid7yyCV89Dws"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
BRANCH = "zz_p1226_branch"
OTHER_BRANCH = "zz_p1226_other"
MGR_PHONE, MGR_NAME = "01000000201", "프로브26소팀장"
MGR2_PHONE, MGR2_NAME = "01000000205", "프로브26다른팀장"
V1_PHONE, V2_PHONE, V3_PHONE = "01000000202", "01000000203", "01000000204"
V1_ID, V2_ID, V3_ID = "zz_p1226_v1", "zz_p1226_v2", "zz_p1226_v3"
HQ_PHONE, HQ_NAME = "01000000206", "프로브26본부"
MONTH = "2027-01"
QUARTER = "2027-Q1"
DATE = "2027-01-01"
TS = 1767268000000  # 2027-01-01 KST 무렵(고정값 — 충돌 없음)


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
def nullv(): return {"nullValue": None}
def ts(): return {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}
def lst(vals): return {"arrayValue": {"values": vals}}
def mp(fields): return {"mapValue": {"fields": fields}}


def admin_put(token, coll, doc_id, fields):
    st, _ = http("PATCH", f"{BASE}/{coll}/{urllib.parse.quote(doc_id, safe='')}", token, {"fields": fields})
    return st


def admin_delete(token, coll, doc_id):
    st, _ = http("DELETE", f"{BASE}/{coll}/{urllib.parse.quote(doc_id, safe='')}", token)
    return st


def admin_get(token, coll, doc_id):
    st, j = http("GET", f"{BASE}/{coll}/{urllib.parse.quote(doc_id, safe='')}", token)
    return st == 200


def anon_signup():
    st, j = http("POST", f"https://identitytoolkit.googleapis.com/v1/accounts:signUp?key={API_KEY}", None, {"returnSecureToken": True})
    if st != 200:
        raise SystemExit(f"익명 가입 실패: {st} {j}")
    return j["localId"], j["idToken"]


def run_query_ids(token, coll, field, value):
    body = {"structuredQuery": {"from": [{"collectionId": coll}], "where": {
        "fieldFilter": {"field": {"fieldPath": field}, "op": "EQUAL", "value": s(value)}}}}
    st, rows = http("POST", f"{BASE}:runQuery", token, body)
    if st != 200 or not isinstance(rows, list):
        return []
    out = []
    for r in rows:
        name = ((r or {}).get("document") or {}).get("name", "")
        if name:
            out.append(name.rsplit("/", 1)[-1])
    return out


def inspection_fields(insp_type, branch_id, vehicle_id, callsign, ts_value):
    month = MONTH if insp_type != "extinguisher" else MONTH
    quarter = QUARTER if insp_type == "extinguisher" else f"{QUARTER}"
    if insp_type == "blackbox":
        items = {"type": "스마트카로졸음", "power": "양호", "exterior": "양호", "install": "양호", "attach": "양호",
                 "innercam": "양호", "cushion": "양호", "uds": "양호", "sd": "양호", "update": "완료", "version": "2026-12"}
    elif insp_type == "ladder":
        items = {"bolts": "양호", "frame": "양호", "slip": "양호", "bent": "양호", "hinge": "양호", "loose": "양호", "hingejoint": "양호", "boardwear": "양호"}
    else:
        items = {"lost": "양호", "pin": "양호", "gauge": "양호", "age": "양호", "use": "양호", "spares": "2"}
    return {
        "type": s(insp_type), "branchId": s(branch_id), "branchName": s("프로브26BP소팀"),
        "vehicleId": s(vehicle_id), "callsign": s(callsign), "area": s("검증"),
        "month": s(month), "quarter": s(quarter), "date": s(DATE), "createdAtMs": i(ts_value),
        "blackboxType": s("아이트로닉스" if insp_type == "blackbox" else ""),
        "items": mp({k: s(v) for k, v in items.items()}),
        "versionDate": s("2026-12" if insp_type == "blackbox" else ""),
        "notes": s("프로브 테스트"), "hasIssue": b(False),
        "photos": lst([s("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=")]),
        "inspectorName": s(callsign),
    }


def main() -> int:
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    results = []
    uids = []

    def record(name, status, expect_allow):
        ok = (status in (200, 201, 204)) if expect_allow else (status in (400, 401, 403))
        results.append((name, status, ok))
        print(f"[{'PASS' if ok else 'FAIL'}] {name} → HTTP {status} (기대 {'ALLOW' if expect_allow else 'DENY'})")

    try:
        # ---------- 임시 지사 2곳 · 차량 3대 · 본부 1명 ----------
        admin_put(token, "branches", BRANCH, {
            "name": s("프로브26BP소팀"), "managerTitle": s(MGR_NAME), "managerName": s(MGR_NAME),
            "managerPhone": s(MGR_PHONE), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": ts(),
        })
        admin_put(token, "branches", OTHER_BRANCH, {
            "name": s("프로브26다른BP소팀"), "managerTitle": s(MGR2_NAME), "managerName": s(MGR2_NAME),
            "managerPhone": s(MGR2_PHONE), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": ts(),
        })
        admin_put(token, "vehicles", V1_ID, {
            "branchId": s(BRANCH), "callsign": s("996호"), "area": s("검증1"), "phone": s(V1_PHONE),
            "active": b(True), "contactPhone": nullv(), "createdAt": ts(), "updatedAt": ts(),
        })
        admin_put(token, "vehicles", V2_ID, {
            "branchId": s(BRANCH), "callsign": s("997호"), "area": s("검증2"), "phone": s(V2_PHONE),
            "active": b(True), "contactPhone": nullv(), "createdAt": ts(), "updatedAt": ts(),
        })
        admin_put(token, "vehicles", V3_ID, {
            "branchId": s(OTHER_BRANCH), "callsign": s("998호"), "area": s("검증3"), "phone": s(V3_PHONE),
            "active": b(True), "contactPhone": nullv(), "createdAt": ts(), "updatedAt": ts(),
        })
        admin_put(token, "hq_admins", HQ_PHONE, {
            "name": s(HQ_NAME), "phone": s(HQ_PHONE), "approvalStatus": s("APPROVED"),
            "createdAt": ts(), "updatedAt": ts(),
        })
        # 회귀용 제출 문서 1건(차량이 삭제 시도 → DENY 기대)
        sub_id = f"{BRANCH}_{DATE}_{V1_ID}"
        admin_put(token, "submissions", sub_id, {
            "branchId": s(BRANCH), "date": s(DATE), "vehicleId": s(V1_ID), "callsign": s("996호"),
            "workerName": s("프로브"), "safetyMessages": lst([s("안전운행")]), "checkedMessageIndices": lst([i(0)]),
            "checkedItemIds": lst([]), "confirmText": s("확인완료"), "memo": s(""), "weather": s(""),
            "hasPhoto": b(False), "photoBase64": nullv(), "submittedAt": i(TS), "scheduledTime": s("06:00"),
            "scheduleId": s(f"{BRANCH}_{DATE}"),
        })

        uid_mgr, tok_mgr = anon_signup()
        uid_mgr2, tok_mgr2 = anon_signup()
        uid_v1, tok_v1 = anon_signup()
        uid_v2, tok_v2 = anon_signup()
        uid_v3, tok_v3 = anon_signup()
        uid_hq, tok_hq = anon_signup()
        uids = [uid_mgr, uid_mgr2, uid_v1, uid_v2, uid_v3, uid_hq]
        for uid, role, name, phone, bid, vid in (
            (uid_mgr, "branch_manager", MGR_NAME, MGR_PHONE, BRANCH, None),
            (uid_mgr2, "branch_manager", MGR2_NAME, MGR2_PHONE, OTHER_BRANCH, None),
            (uid_v1, "vehicle", "996호", V1_PHONE, BRANCH, V1_ID),
            (uid_v2, "vehicle", "997호", V2_PHONE, BRANCH, V2_ID),
            (uid_v3, "vehicle", "998호", V3_PHONE, OTHER_BRANCH, V3_ID),
            (uid_hq, "hq", HQ_NAME, HQ_PHONE, "", None),
        ):
            st, res = http("PATCH", f"{BASE}/bindings/{uid}", token, {"fields": {
                "role": s(role), "name": s(name), "phone": s(phone), "branchId": s(bid),
                "vehicleId": s(vid) if vid else nullv(), "pinHash": nullv(), "createdAt": ts(),
            }})
            if st != 200:
                print("bind 실패:", role, st, res)
                return 1

        # ---------- monthly_inspections 테스트 문서 9건 ----------
        # V1(본인 지사 BRANCH): blackbox, ladder, extinguisher × 2세트(삭제 테스트용)
        # V2(같은 지사 다른 차량): ladder
        # V3(다른 지사): blackbox, ladder, extinguisher
        def doc_id(bid, typ, vid, offset):
            return f"{bid}_{typ}_{MONTH}_{vid}_{TS + offset}"

        d_v1_bb = doc_id(BRANCH, "blackbox", V1_ID, 1)
        d_v1_ld = doc_id(BRANCH, "ladder", V1_ID, 2)
        d_v1_ex = doc_id(BRANCH, "extinguisher", V1_ID, 3)
        d_v1_bb2 = doc_id(BRANCH, "blackbox", V1_ID, 4)
        d_v2_ld = doc_id(BRANCH, "ladder", V2_ID, 5)
        d_v3_bb = doc_id(OTHER_BRANCH, "blackbox", V3_ID, 6)
        d_v3_ld = doc_id(OTHER_BRANCH, "ladder", V3_ID, 7)
        d_v3_ex = doc_id(OTHER_BRANCH, "extinguisher", V3_ID, 8)
        docs = [
            (d_v1_bb, inspection_fields("blackbox", BRANCH, V1_ID, "996호", TS + 1)),
            (d_v1_ld, inspection_fields("ladder", BRANCH, V1_ID, "996호", TS + 2)),
            (d_v1_ex, inspection_fields("extinguisher", BRANCH, V1_ID, "996호", TS + 3)),
            (d_v1_bb2, inspection_fields("blackbox", BRANCH, V1_ID, "996호", TS + 4)),
            (d_v2_ld, inspection_fields("ladder", BRANCH, V2_ID, "997호", TS + 5)),
            (d_v3_bb, inspection_fields("blackbox", OTHER_BRANCH, V3_ID, "998호", TS + 6)),
            (d_v3_ld, inspection_fields("ladder", OTHER_BRANCH, V3_ID, "998호", TS + 7)),
            (d_v3_ex, inspection_fields("extinguisher", OTHER_BRANCH, V3_ID, "998호", TS + 8)),
        ]
        for did, fields in docs:
            st = admin_put(token, "monthly_inspections", did, fields)
            if st != 200:
                print("시드 실패:", did, st)
                return 1
        print(f"monthly_inspections 테스트 문서 {len(docs)}건 준비")

        def delete_doc(tok, did):
            return http("DELETE", f"{BASE}/monthly_inspections/{urllib.parse.quote(did, safe='')}", tok)[0]

        # ================= A) 차량(VEHICLE) =================
        record("A-1) 차량 V1 · 본인 blackbox 기록 삭제(허용 기대)", delete_doc(tok_v1, d_v1_bb), True)
        record("A-2) 차량 V2 · 같은 지사 다른 차량(V1) blackbox 기록 삭제(거부 기대)", delete_doc(tok_v2, d_v1_bb2), False)
        record("A-3) 차량 V1 · 다른 지사 차량(V3) ladder 기록 삭제(거부 기대)", delete_doc(tok_v1, d_v3_ld), False)
        record("A-4) 차량 V1 · 본인 ladder 기록 삭제(허용 기대)", delete_doc(tok_v1, d_v1_ld), True)
        record("A-5) 차량 V1 · 본인 extinguisher 기록 삭제(허용 기대)", delete_doc(tok_v1, d_v1_ex), True)
        record("A-6) 차량 V3 · 다른 지사(V1 소속) 기록 삭제 시도 — 이미 없음이어도 규칙 거부(거부 기대)", delete_doc(tok_v3, d_v1_ex), False)

        # ================= B) 소팀장(BRANCH_MANAGER) =================
        record("B-1) 소팀장 BRANCH · 자기 지사 V2 ladder 기록 삭제(허용 기대)", delete_doc(tok_mgr, d_v2_ld), True)
        record("B-2) 소팀장 BRANCH · 다른 지사 V3 blackbox 기록 삭제(거부 기대)", delete_doc(tok_mgr, d_v3_bb), False)
        record("B-3) 다른 지사 소팀장 OTHER · BRANCH V1 blackbox 기록 삭제(거부 기대)", delete_doc(tok_mgr2, d_v1_bb2), False)

        # ================= C) 본부 관리자(HQ) · 비로그인 =================
        record("C-1) 본부 관리자 · 다른 지사 V3 extinguisher 기록 삭제(허용 기대)", delete_doc(tok_hq, d_v3_ex), True)
        record("C-2) 비로그인 · monthly_inspections 삭제(거부 기대)", delete_doc(None, d_v3_ld), False)

        # ================= D) 회귀 =================
        st, _ = http("DELETE", f"{BASE}/submissions/{sub_id}", tok_v1)
        record("D-1) 차량 V1 · 일일 제출(submissions) 삭제 시도(거부 기대 — 규칙 유지)", st, False)
        # 차량 본인 문서 update 는 기존 권한 유지 (표준 점검 데이터 그대로 PUT)
        up_fields = inspection_fields("blackbox", BRANCH, V1_ID, "996호", TS + 4)
        st, _ = http("PATCH", f"{BASE}/monthly_inspections/{urllib.parse.quote(d_v1_bb2, safe='')}", tok_v1, {"fields": up_fields})
        record("D-2) 차량 V1 · 본인 점검 기록 update(기존 권한 유지 · 허용 기대)", st, True)

        # ================= E) 실제 문서 잔존 확인 =================
        print("---- 실제 문서 잔존 확인 (관리자 토큰 GET) ----")
        expect = [
            (d_v1_bb, False, "A-1 차량 본인 삭제 → 없음"),
            (d_v1_ld, False, "A-4 차량 본인 삭제 → 없음"),
            (d_v1_ex, False, "A-5 차량 본인 삭제 → 없음"),
            (d_v1_bb2, True, "A-2·B-3 거부된 문서 그대로 남음"),
            (d_v2_ld, False, "B-1 소팀장 자기 지사 삭제 → 없음"),
            (d_v3_bb, True, "B-2 거부된 타 지사 문서 그대로 남음"),
            (d_v3_ld, True, "C-2 비로그인 거부 문서 그대로 남음"),
            (d_v3_ex, False, "C-1 본부 삭제 → 없음"),
        ]
        for did, should_exist, label in expect:
            exists = admin_get(token, "monthly_inspections", did)
            ok = (exists == should_exist)
            results.append((label, exists, ok))
            print(f"[{'PASS' if ok else 'FAIL'}] E) {label} → exists={exists} (기대 {should_exist})")

    finally:
        # 규칙이 잘못 허용했을 때 남은 문서까지 정리
        for bid in (BRANCH, OTHER_BRANCH):
            for did in run_query_ids(token, "monthly_inspections", "branchId", bid):
                try: admin_delete(token, "monthly_inspections", did)
                except Exception: pass
            for coll in ("vehicles", "submissions"):
                for did in run_query_ids(token, coll, "branchId", bid):
                    try: admin_delete(token, coll, did)
                    except Exception: pass
        for did in (V1_ID, V2_ID, V3_ID):
            try: admin_delete(token, "vehicles", did)
            except Exception: pass
        try: admin_delete(token, "submissions", f"{BRANCH}_{DATE}_{V1_ID}")
        except Exception: pass
        for bid in (BRANCH, OTHER_BRANCH):
            try: admin_delete(token, "branches", bid)
            except Exception: pass
        try: admin_delete(token, "hq_admins", HQ_PHONE)
        except Exception: pass
        for uid in uids:
            try: admin_delete(token, "bindings", uid)
            except Exception: pass
        left = 0
        for bid in (BRANCH, OTHER_BRANCH):
            for coll in ("monthly_inspections", "vehicles", "submissions"):
                left += len(run_query_ids(token, coll, "branchId", bid))
            if admin_get(token, "branches", bid): left += 1
        left += len(run_query_ids(token, "hq_admins", "phone", HQ_PHONE))
        for uid in uids:
            if admin_get(token, "bindings", uid): left += 1
        print(f"PROBE_LEFT {left} {'CLEAN' if left == 0 else 'DIRTY'}")
        print("cleanup done")

    passed = sum(1 for _, _, ok in results if ok)
    print(f"결과: {passed}/{len(results)} PASS")
    return 0 if results and passed == len(results) else 1


if __name__ == "__main__":
    raise SystemExit(main())
