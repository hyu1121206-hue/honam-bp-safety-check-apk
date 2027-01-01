#!/usr/bin/env python3
"""호남안전ON v1.2.24 Firestore 규칙 실측 프로브 (Cloud Shell · gcloud 로그인 필요).

  python3 tools/publish_rules.py && python3 tools/probe_v1224_rules.py

검증 항목
  A) vehicles — 차량 본인의 appVersion · appVersionUpdatedAt 기록(ALLOW) / 잘못된 값·updateNotice* 변조(DENY)
  B) urgent_messages (긴급 안전 메시지)
     - 소팀장: 자기 소팀(branchIds=[자기 지사]) 생성 ALLOW · 다른 소팀/여러 소팀 생성 DENY · 자기 지사 목록(array-contains) ALLOW · 전체 목록 DENY
     - 본부 관리자: 전체 생성 ALLOW · 날짜(dateKey) 목록 ALLOW
     - 차량: 대상(targetVehicleIds array-contains) 목록 ALLOW · 본인 대상 문서 get ALLOW · 대상 아닌 문서 get/ack DENY · 생성 DENY
     - 차량 확인 완료: targets[myVehicleId] pending → acked(ackedAt·ackText) ALLOW · 추가 필드 변조 DENY · 이미 acked 재변경 DENY
     - 삭제: 소팀장 자기 지사 문서 ALLOW · 타 지사 문서 DENY
     - v1.2.24 ackMode: "text"/"button" 생성 ALLOW · 그 외 값 DENY · ackMode 없는 기존 클라이언트 ALLOW · button 문서 버튼 확인(ackText "버튼 확인") ALLOW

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
BRANCH = "zz_p1224_branch"
OTHER_BRANCH = "zz_p1224_other"
MGR_PHONE, MGR_NAME = "01000000101", "프로브24소팀장"
VEH1_PHONE, VEH2_PHONE = "01000000102", "01000000103"
VEH1_ID, VEH2_ID = "zz_p1224_v1", "zz_p1224_v2"
HQ_PHONE, HQ_NAME = "01000000104", "프로브24본부"
DATE_KEY = "2026-12-31"
ACK_TEXT = "확인했습니다 안전하게 근무하겠습니다"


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


def anon_signup():
    st, j = http("POST", f"https://identitytoolkit.googleapis.com/v1/accounts:signUp?key={API_KEY}", None, {"returnSecureToken": True})
    if st != 200:
        raise SystemExit(f"익명 가입 실패: {st} {j}")
    return j["localId"], j["idToken"]


def urgent_fields(target_ids, branch_ids, role, branch_id, by_name, body="폭우로 교량 통행 금지. 우회하세요.", deleted=False, ack_mode="text"):
    """ack_mode: "text" | "button" | 그 외 값 | None(필드 자체를 넣지 않음 — v1.2.23 이하 기존 클라이언트)"""
    targets = {vid: mp({"status": s("pending"), "ackedAt": nullv(), "ackText": nullv(), "sendCount": i(0), "lastSentAt": i(0)}) for vid in target_ids}
    fields = {
        "title": s("🚨 긴급 안전 메시지"), "body": s(body),
        "branchId": s(branch_ids[0]),
        "branchIds": lst([s(x) for x in branch_ids]),
        "targetVehicleIds": lst([s(x) for x in target_ids]),
        "targets": mp(targets),
        "createdByName": s(by_name), "createdByRole": s(role), "createdByBranchId": s(branch_id),
        "createdAt": i(int(time.time() * 1000)), "dateKey": s(DATE_KEY), "deleted": b(deleted),
        "maxSends": i(10), "intervalMs": i(180000),
    }
    if ack_mode is not None:
        fields["ackMode"] = s(ack_mode)
    return fields


def main() -> int:
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    results = []
    uids = []
    created_msgs = []

    def record(name, status, expect_allow):
        ok = (status in (200, 201)) if expect_allow else (status in (400, 403))
        results.append((name, status, ok))
        print(f"[{'PASS' if ok else 'FAIL'}] {name} → HTTP {status} (기대 {'ALLOW' if expect_allow else 'DENY'})")

    try:
        # ---------- 임시 지사 · 차량 · 본부 관리자 ----------
        admin_put(token, "branches", BRANCH, {
            "name": s("프로브BP소팀"), "managerTitle": s(MGR_NAME), "managerName": s(MGR_NAME),
            "managerPhone": s(MGR_PHONE), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": ts(),
        })
        admin_put(token, "vehicles", VEH1_ID, {
            "branchId": s(BRANCH), "callsign": s("994호"), "area": s("검증"), "phone": s(VEH1_PHONE),
            "active": b(True), "contactPhone": nullv(), "createdAt": ts(), "updatedAt": ts(),
        })
        admin_put(token, "vehicles", VEH2_ID, {
            "branchId": s(OTHER_BRANCH), "callsign": s("995호"), "area": s("검증"), "phone": s(VEH2_PHONE),
            "active": b(True), "contactPhone": nullv(), "createdAt": ts(), "updatedAt": ts(),
        })
        admin_put(token, "hq_admins", HQ_PHONE, {
            "name": s(HQ_NAME), "approvalStatus": s("APPROVED"), "createdAt": ts(),
        })

        uid_mgr, tok_mgr = anon_signup()
        uid_v1, tok_v1 = anon_signup()
        uid_v2, tok_v2 = anon_signup()
        uid_hq, tok_hq = anon_signup()
        uids = [uid_mgr, uid_v1, uid_v2, uid_hq]
        for uid, role, name, phone, bid, vid in (
            (uid_mgr, "branch_manager", MGR_NAME, MGR_PHONE, BRANCH, None),
            (uid_v1, "vehicle", "994호", VEH1_PHONE, BRANCH, VEH1_ID),
            (uid_v2, "vehicle", "995호", VEH2_PHONE, OTHER_BRANCH, VEH2_ID),
            (uid_hq, "hq", HQ_NAME, HQ_PHONE, "", None),
        ):
            st, res = http("PATCH", f"{BASE}/bindings/{uid}", token, {"fields": {
                "role": s(role), "name": s(name), "phone": s(phone), "branchId": s(bid),
                "vehicleId": s(vid) if vid else nullv(), "pinHash": nullv(), "createdAt": ts(),
            }})
            if st != 200:
                print("bind 실패:", role, st, res)
                return 1

        def veh_update(tok, vid, fields, mask):
            q = "&".join(f"updateMask.fieldPaths={urllib.parse.quote(x, safe='.')}" for x in mask)
            return http("PATCH", f"{BASE}/vehicles/{vid}?{q}", tok, {"fields": fields})[0]

        # ================= A) vehicles — appVersion · appVersionUpdatedAt =================
        now_ms = int(time.time() * 1000)
        record("A-1) 차량 본인 · appVersion '1.2.23' · appVersionUpdatedAt 기록(허용 기대)",
               veh_update(tok_v1, VEH1_ID, {"appVersion": s("1.2.23"), "appVersionUpdatedAt": i(now_ms), "updatedAt": ts()},
                          ["appVersion", "appVersionUpdatedAt", "updatedAt"]), True)
        record("A-2) 차량 본인 · appVersion 30자 초과(거부 기대)",
               veh_update(tok_v1, VEH1_ID, {"appVersion": s("1" * 30), "updatedAt": ts()},
                          ["appVersion", "updatedAt"]), False)
        record("A-3) 차량 본인 · appVersion 숫자(거부 기대)",
               veh_update(tok_v1, VEH1_ID, {"appVersion": i(123), "updatedAt": ts()},
                          ["appVersion", "updatedAt"]), False)
        record("A-4) 차량 본인 · appVersionUpdatedAt 문자열(거부 기대)",
               veh_update(tok_v1, VEH1_ID, {"appVersionUpdatedAt": s("now"), "updatedAt": ts()},
                          ["appVersionUpdatedAt", "updatedAt"]), False)
        record("A-5) 차량 본인 · updateNoticeCount 변조(거부 기대 — 워커 전용)",
               veh_update(tok_v1, VEH1_ID, {"updateNoticeCount": i(5), "updatedAt": ts()},
                          ["updateNoticeCount", "updatedAt"]), False)

        # ================= B) urgent_messages =================
        # B-1) 소팀장 · 자기 소팀 차량 대상 생성 ALLOW
        st, created = http("POST", f"{BASE}/urgent_messages", tok_mgr,
                           {"fields": urgent_fields([VEH1_ID], [BRANCH], "branch_manager", BRANCH, MGR_NAME)})
        record("B-1) 소팀장 · 자기 소팀(branchIds=[자기 지사]) 긴급 메시지 생성(허용 기대)", st, True)
        msg_id = created.get("name", "").rsplit("/", 1)[-1] if st == 200 else None
        if msg_id:
            created_msgs.append(msg_id)

        # B-2) 소팀장 · 다른 소팀 대상 생성 DENY
        record("B-2) 소팀장 · 다른 소팀(branchIds=[타 지사]) 생성(거부 기대)",
               http("POST", f"{BASE}/urgent_messages", tok_mgr,
                    {"fields": urgent_fields([VEH2_ID], [OTHER_BRANCH], "branch_manager", BRANCH, MGR_NAME)})[0], False)
        # B-3) 소팀장 · 여러 소팀(branchIds 2개) 생성 DENY
        record("B-3) 소팀장 · 여러 소팀(branchIds=[자기, 타 지사]) 생성(거부 기대)",
               http("POST", f"{BASE}/urgent_messages", tok_mgr,
                    {"fields": urgent_fields([VEH1_ID, VEH2_ID], [BRANCH, OTHER_BRANCH], "branch_manager", BRANCH, MGR_NAME)})[0], False)
        # B-4) 차량 · 생성 DENY
        record("B-4) 차량 본인 · 긴급 메시지 생성(거부 기대)",
               http("POST", f"{BASE}/urgent_messages", tok_v1,
                    {"fields": urgent_fields([VEH1_ID], [BRANCH], "branch_manager", BRANCH, "994호")})[0], False)
        # B-5) 본부 관리자 · 전체 생성 ALLOW (대상 = VEH2 · 타 지사만)
        st, created_hq = http("POST", f"{BASE}/urgent_messages", tok_hq,
                              {"fields": urgent_fields([VEH2_ID], [OTHER_BRANCH], "hq", "", HQ_NAME)})
        record("B-5) 본부 관리자 · 전체 긴급 메시지 생성(허용 기대)", st, True)
        hq_msg_id = created_hq.get("name", "").rsplit("/", 1)[-1] if st == 200 else None
        if hq_msg_id:
            created_msgs.append(hq_msg_id)

        def run_query(tok, coll, field, op, values=None):
            where = None
            if field:
                where = {"fieldFilter": {"field": {"fieldPath": field}, "op": op,
                                         "value": lst([s(x) for x in values]) if op == "ARRAY_CONTAINS" else s(values)}}
            q = {"from": [{"collectionId": coll}]}
            if where:
                q["where"] = where
            return http("POST", f"{BASE}:runQuery", tok, {"structuredQuery": q})

        # B-6) 소팀장 목록 — branchIds array-contains 자기 지사 ALLOW
        st, rows = run_query(tok_mgr, "urgent_messages", "branchId", "EQUAL", BRANCH)
        record("B-6) 소팀장 · branchId == 자기 지사 목록(허용 기대)", st, True)
        # B-7) 소팀장 목록 — 전체 list (제약 없음) DENY
        st, _ = run_query(tok_mgr, "urgent_messages", None, None)
        record("B-7) 소팀장 · 긴급 메시지 전체 목록(거부 기대 — 자기 소팀 제약 필요)", st, False)
        # B-8) 본부 관리자 목록 — dateKey == 날짜 ALLOW
        st, _ = run_query(tok_hq, "urgent_messages", "dateKey", "EQUAL", DATE_KEY)
        record("B-8) 본부 관리자 · dateKey 목록(허용 기대)", st, True)
        # B-9) 차량 본인 목록 — targetVehicleIds array-contains 내 차량 ALLOW
        st, rows = run_query(tok_v1, "urgent_messages", "branchId", "EQUAL", BRANCH)
        record("B-9) 차량 본인 · branchId == 자기 소팀 목록(허용 기대)", st, True)
        if st == 200:
            ids = [((r or {}).get("document") or {}).get("name", "").rsplit("/", 1)[-1] for r in rows]
            ok = msg_id in ids and (hq_msg_id not in ids if hq_msg_id else True)
            results.append(("B-9-b) 차량 목록 결과에 내 대상 문서만 포함", st, ok))
            print(f"[{'PASS' if ok else 'FAIL'}] B-9-b) 차량 목록 문서 IDs={ids} (기대 {msg_id} 포함 · {hq_msg_id} 미포함)")

        # B-10) 차량 본인 get — 내 대상 문서 ALLOW
        record("B-10) 차량 본인 · 내 대상 문서 get(허용 기대)",
               http("GET", f"{BASE}/urgent_messages/{msg_id}", tok_v1)[0], True)
        # B-11) 차량 본인 get — 타인 대상 문서(hq 메시지 = VEH2 대상) DENY
        record("B-11) 차량 본인 · 타인 대상 문서 get(거부 기대)",
               http("GET", f"{BASE}/urgent_messages/{hq_msg_id}", tok_v1)[0], False)
        # B-12) 소팀장 get — 자기 지사 문서 ALLOW
        record("B-12) 소팀장 · 자기 지사 문서 get(허용 기대)",
               http("GET", f"{BASE}/urgent_messages/{msg_id}", tok_mgr)[0], True)

        # ---- 차량 확인 완료(타이핑 확인) ----
        def ack(tok, msg, vid, extra=None, ack_text=ACK_TEXT):
            fields = {"status": s("acked"), "ackedAt": i(int(time.time() * 1000)), "ackText": s(ack_text)}
            mask = [f"targets.{vid}.status", f"targets.{vid}.ackedAt", f"targets.{vid}.ackText"]
            if extra:
                fields.update(extra)
                mask += list(extra.keys())
            q = "&".join(f"updateMask.fieldPaths={urllib.parse.quote(x, safe='.')}" for x in mask)
            return http("PATCH", f"{BASE}/urgent_messages/{msg}?{q}", tok,
                        {"fields": {"targets": mp({vid: mp(fields)})}})[0]

        # B-13) 대상 아닌 차량(VEH2)이 VEH1 대상 문서에 ack DENY
        record("B-13) 대상 아닌 차량 · targets[타 차량] acked 시도(거부 기대)",
               ack(tok_v2, msg_id, VEH1_ID), False)
        # B-14) 차량 본인이 ack 하면서 문서의 다른 최상위 필드(deleted)까지 바꾸려는 시도 DENY
        def ack_with_deleted():
            url = f"{BASE}/urgent_messages/{msg_id}?updateMask.fieldPaths=deleted&updateMask.fieldPaths=targets.{VEH1_ID}.status"
            fields = {"deleted": b(True), "targets": mp({VEH1_ID: mp({"status": s("acked")})})}
            return http("PATCH", url, tok_v1, {"fields": fields})[0]
        record("B-14) 차량 본인 · ack 와 함께 deleted=true 변조(거부 기대)", ack_with_deleted(), False)
        # B-15) 차량 본인 정상 ack ALLOW
        record("B-15) 차량 본인 · targets[내 차량] pending → acked(ackedAt·ackText)(허용 기대)",
               ack(tok_v1, msg_id, VEH1_ID), True)
        # B-16) 이미 acked 된 항목 다시 ack DENY
        record("B-16) 차량 본인 · 이미 acked 된 항목 재변경(거부 기대)",
               ack(tok_v1, msg_id, VEH1_ID), False)
        # B-17) 저장 상태 확인 — ackedAt/ackText/status 저장
        st, got = http("GET", f"{BASE}/urgent_messages/{msg_id}", token)
        f = (got.get("fields", {}) or {}).get("targets", {}).get("mapValue", {}).get("fields", {}).get(VEH1_ID, {}).get("mapValue", {}).get("fields", {})
        ok = (st == 200 and f.get("status", {}).get("stringValue") == "acked"
              and f.get("ackText", {}).get("stringValue") == ACK_TEXT
              and "integerValue" in f.get("ackedAt", {}))
        results.append(("B-17) 저장 상태: targets[VEH1] status=acked · ackedAt(int) · ackText", st, ok))
        print(f"[{'PASS' if ok else 'FAIL'}] B-17) 저장 상태 targets[VEH1] = {f}")

        # B-18) 소팀장 삭제 — 타인 지사 문서(hq 메시지 = OTHER_BRANCH 대상, branchIds OTHER) DENY
        record("B-18) 소팀장 · 타 지사 문서 삭제(거부 기대)",
               http("DELETE", f"{BASE}/urgent_messages/{hq_msg_id}", tok_mgr)[0], False)
        # B-19) 소팀장 삭제 — 자기 지사 문서 ALLOW
        st = http("DELETE", f"{BASE}/urgent_messages/{msg_id}", tok_mgr)[0]
        record("B-19) 소팀장 · 자기 지사 문서 삭제(허용 기대)", st, True)
        if st == 200 and msg_id in created_msgs:
            created_msgs.remove(msg_id)
        # B-20) 본부 관리자 삭제 ALLOW
        st = http("DELETE", f"{BASE}/urgent_messages/{hq_msg_id}", tok_hq)[0]
        record("B-20) 본부 관리자 · 문서 삭제(허용 기대)", st, True)
        if st == 200 and hq_msg_id in created_msgs:
            created_msgs.remove(hq_msg_id)

        # ================= v1.2.24: ackMode 확인 방식 2종 =================
        # B-21) 소팀장 · ackMode "button" 생성 ALLOW + 저장값 확인
        st, created_btn = http("POST", f"{BASE}/urgent_messages", tok_mgr,
                               {"fields": urgent_fields([VEH1_ID], [BRANCH], "branch_manager", BRANCH, MGR_NAME, ack_mode="button")})
        record("B-21) 소팀장 · ackMode=\"button\" 생성(허용 기대)", st, True)
        btn_msg_id = created_btn.get("name", "").rsplit("/", 1)[-1] if st == 200 else None
        if btn_msg_id:
            created_msgs.append(btn_msg_id)
            _, gotb = http("GET", f"{BASE}/urgent_messages/{btn_msg_id}", token)
            am = (gotb.get("fields", {}) or {}).get("ackMode", {}).get("stringValue")
            ok = am == "button"
            results.append(("B-21-b) 저장된 ackMode == \"button\"", 200, ok))
            print(f"[{'PASS' if ok else 'FAIL'}] B-21-b) 저장된 ackMode = {am!r} (기대 'button')")
        # B-22) 소팀장 · ackMode 허용 외 값("voice") 생성 DENY
        record("B-22) 소팀장 · ackMode=\"voice\"(허용 외 값) 생성(거부 기대)",
               http("POST", f"{BASE}/urgent_messages", tok_mgr,
                    {"fields": urgent_fields([VEH1_ID], [BRANCH], "branch_manager", BRANCH, MGR_NAME, ack_mode="voice")})[0], False)
        # B-23) 소팀장 · ackMode 숫자(123) 생성 DENY
        record("B-23) 소팀장 · ackMode=123(문자열 아님) 생성(거부 기대)",
               http("POST", f"{BASE}/urgent_messages", tok_mgr,
                    {"fields": {**urgent_fields([VEH1_ID], [BRANCH], "branch_manager", BRANCH, MGR_NAME, ack_mode=None), "ackMode": i(123)}})[0], False)
        # B-24) 소팀장 · ackMode 필드 없는 기존 클라이언트 문서 생성 ALLOW(하위 호환 → ackMode 없으면 text 로 간주)
        st, created_old = http("POST", f"{BASE}/urgent_messages", tok_mgr,
                               {"fields": urgent_fields([VEH1_ID], [BRANCH], "branch_manager", BRANCH, MGR_NAME, ack_mode=None)})
        record("B-24) 소팀장 · ackMode 없는 기존 클라이언트 생성(허용 기대 · 하위 호환)", st, True)
        old_msg_id = created_old.get("name", "").rsplit("/", 1)[-1] if st == 200 else None
        if old_msg_id:
            created_msgs.append(old_msg_id)
        # B-25) 차량 본인 · button 문서 targets[내 차량] pending → acked(ackText "버튼 확인") ALLOW
        record("B-25) 차량 본인 · button 문서 targets[내 차량] pending → acked(ackText \"버튼 확인\")(허용 기대)",
               ack(tok_v1, btn_msg_id, VEH1_ID, ack_text="버튼 확인") if btn_msg_id else 500, True)
        if btn_msg_id:
            _, gotc = http("GET", f"{BASE}/urgent_messages/{btn_msg_id}", token)
            tf = (gotc.get("fields", {}) or {}).get("targets", {}).get("mapValue", {}).get("fields", {}).get(VEH1_ID, {}).get("mapValue", {}).get("fields", {})
            ok = tf.get("status", {}).get("stringValue") == "acked" and tf.get("ackText", {}).get("stringValue") == "버튼 확인" and "integerValue" in tf.get("ackedAt", {})
            results.append(("B-25-b) button 문서 저장 상태: acked · ackedAt(int) · ackText=\"버튼 확인\"", 200, ok))
            print(f"[{'PASS' if ok else 'FAIL'}] B-25-b) 저장 상태 targets[VEH1] = {tf}")
            # B-26) 이미 acked 된 button 문서 재변경 DENY
            record("B-26) 차량 본인 · 이미 acked 된 button 문서 재변경(거부 기대)",
                   ack(tok_v1, btn_msg_id, VEH1_ID, ack_text="버튼 확인"), False)
            # B-27) 소팀장 삭제 ALLOW
            st = http("DELETE", f"{BASE}/urgent_messages/{btn_msg_id}", tok_mgr)[0]
            record("B-27) 소팀장 · button 문서 삭제(허용 기대)", st, True)
            if st == 200 and btn_msg_id in created_msgs:
                created_msgs.remove(btn_msg_id)
        if old_msg_id:
            st = http("DELETE", f"{BASE}/urgent_messages/{old_msg_id}", tok_mgr)[0]
            record("B-28) 소팀장 · ackMode 없는 문서 삭제(허용 기대)", st, True)
            if st == 200 and old_msg_id in created_msgs:
                created_msgs.remove(old_msg_id)

    finally:
        for mid in created_msgs:
            try: admin_delete(token, "urgent_messages", mid)
            except Exception: pass
        # 규칙이 잘못 허용했을 때 남은 문서까지 정리 — 이 프로브 지사(branchId == BRANCH)의 긴급 메시지 전부 삭제
        try:
            body = {"structuredQuery": {"from": [{"collectionId": "urgent_messages"}], "where": {"fieldFilter": {
                "field": {"fieldPath": "branchId"}, "op": "EQUAL", "value": s(BRANCH)}}}}
            st, rows = http("POST", f"{BASE}:runQuery", token, body)
            if st == 200 and isinstance(rows, list):
                for r in rows:
                    doc_name = ((r or {}).get("document") or {}).get("name", "")
                    mid = doc_name.rsplit("/", 1)[-1]
                    if mid:
                        try: admin_delete(token, "urgent_messages", mid)
                        except Exception: pass
        except Exception: pass
        for doc_id in (VEH1_ID, VEH2_ID):
            try: admin_delete(token, "vehicles", doc_id)
            except Exception: pass
        try: admin_delete(token, "branches", BRANCH)
        except Exception: pass
        try: admin_delete(token, "hq_admins", HQ_PHONE)
        except Exception: pass
        for uid in uids:
            try: admin_delete(token, "bindings", uid)
            except Exception: pass
        print("cleanup done")

    passed = sum(1 for _, _, ok in results if ok)
    print(f"결과: {passed}/{len(results)} PASS")
    return 0 if results and passed == len(results) else 1


if __name__ == "__main__":
    raise SystemExit(main())
