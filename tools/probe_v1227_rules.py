#!/usr/bin/env python3
"""호남안전ON v1.2.27 Firestore 규칙 실측 프로브 (Cloud Shell · gcloud 로그인 필요).

  python3 tools/publish_rules.py && python3 tools/probe_v1227_rules.py

검증 항목 — v1.2.27: security_blocks · security_audit_logs 에 callsign/branchId(선택) 저장 허용
  1) security_blocks: callsign 포함 생성 ALLOW / 41자 초과 DENY / callsign 없는 기존 형식 ALLOW / 알 수 없는 필드 DENY
  2) security_audit_logs: callsign+branchId 포함 생성 ALLOW / callsign 41자 DENY / branchId 61자 DENY /
     callsign·branchId 없는 기존 형식 ALLOW / 알 수 없는 필드 DENY / callsign 숫자형 DENY
  3) 허용된 문서는 실제 존재하고 DENY 된 문서는 만들어지지 않았는지 관리자 토큰 GET 확인

임시 문서는 finally 에서 모두 삭제합니다.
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
PROBE_BRANCH = "zz_p1227_probe"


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
def ts_at(ms): return {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(ms / 1000))}


def anon_signup():
    st, j = http("POST", f"https://identitytoolkit.googleapis.com/v1/accounts:signUp?key={API_KEY}", None, {"returnSecureToken": True})
    if st != 200:
        raise SystemExit(f"익명 가입 실패: {st} {j}")
    return j["localId"], j["idToken"]


def put(token, coll, doc_id, fields):
    return http("PATCH", f"{BASE}/{coll}/{urllib.parse.quote(doc_id, safe='')}", token, {"fields": fields})


def main() -> int:
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    results = []
    created = []
    now = int(time.time() * 1000)
    block_base = {
        "blockedAt": i(now), "reason": s("v1.2.27 규칙 프로브"), "lockedUntil": ts_at(now + 900_000),
        "permanent": b(False), "active": b(True), "targetRole": s("vehicle"), "branchId": s(PROBE_BRANCH),
    }
    log_base = {
        "createdAt": i(now), "eventType": s("login_failed"), "targetRole": s("vehicle"),
        "detail": s("v1.2.27 규칙 프로브"), "masterRead": b(False),
    }

    def record(name, status, expect_allow):
        ok = (status in (200, 201, 204)) if expect_allow else (status in (400, 401, 403))
        results.append((name, status, ok))
        print(f"[{'PASS' if ok else 'FAIL'}] {name} → HTTP {status} (expect {'ALLOW' if expect_allow else 'DENY'})")

    u1 = u2 = u3 = None
    try:
        u1, t1 = anon_signup()
        u2, t2 = anon_signup()
        u3, t3 = anon_signup()

        # ---------- 1) security_blocks ----------
        st, _ = put(t1, "security_blocks", u1, {**block_base, "callsign": s("595호")})
        record("1-a) security_blocks: callsign '595호' 포함 생성", st, True)
        if st in (200, 201): created.append(("security_blocks", u1))

        st, _ = put(t2, "security_blocks", u2, {**block_base, "callsign": s("가" * 41)})
        record("1-b) security_blocks: callsign 41자 초과 DENY", st, False)

        st, _ = put(t2, "security_blocks", u2, block_base)
        record("1-c) security_blocks: callsign 없는 기존 형식 ALLOW", st, True)
        if st in (200, 201): created.append(("security_blocks", u2))

        st, _ = put(t3, "security_blocks", u3, {**block_base, "callsign": s("595호"), "extra": s("x")})
        record("1-d) security_blocks: 알 수 없는 필드(extra) DENY", st, False)

        # ---------- 2) security_audit_logs ----------
        id1 = "zz_p1227_probe_log_1"
        st, _ = put(t1, "security_audit_logs", id1, {**log_base, "uid": s(u1), "callsign": s("595호"), "branchId": s(PROBE_BRANCH)})
        record("2-a) security_audit_logs: callsign+branchId 포함 생성", st, True)
        if st in (200, 201): created.append(("security_audit_logs", id1))

        id2 = "zz_p1227_probe_log_2"
        st, _ = put(t1, "security_audit_logs", id2, {**log_base, "uid": s(u1), "callsign": s("가" * 41)})
        record("2-b) security_audit_logs: callsign 41자 초과 DENY", st, False)

        id3 = "zz_p1227_probe_log_3"
        st, _ = put(t1, "security_audit_logs", id3, {**log_base, "uid": s(u1), "branchId": s("b" * 61)})
        record("2-c) security_audit_logs: branchId 61자 초과 DENY", st, False)

        id4 = "zz_p1227_probe_log_4"
        st, _ = put(t2, "security_audit_logs", id4, {**log_base, "uid": s(u2)})
        record("2-d) security_audit_logs: callsign·branchId 없는 기존 형식 ALLOW", st, True)
        if st in (200, 201): created.append(("security_audit_logs", id4))

        id5 = "zz_p1227_probe_log_5"
        st, _ = put(t3, "security_audit_logs", id5, {**log_base, "uid": s(u3), "extra": s("x")})
        record("2-e) security_audit_logs: 알 수 없는 필드(extra) DENY", st, False)

        id6 = "zz_p1227_probe_log_6"
        st, _ = put(t1, "security_audit_logs", id6, {**log_base, "uid": s(u1), "callsign": i(595)})
        record("2-f) security_audit_logs: callsign 숫자형 DENY", st, False)

        id7 = "zz_p1227_probe_log_7"
        st, _ = put(t1, "security_audit_logs", id7, {**log_base, "uid": s(u2)})
        record("2-g) security_audit_logs: 남의 uid 로 생성 DENY", st, False)

        # ---------- 3) 실제 잔존 확인 ----------
        for coll, did in created:
            st, _ = http("GET", f"{BASE}/{coll}/{did}", token)
            record(f"3) 허용 문서 실제 존재 확인 {coll}/{did[:22]}", st, True)
        for coll, did in (("security_blocks", u3), ("security_audit_logs", id2), ("security_audit_logs", id3),
                          ("security_audit_logs", id5), ("security_audit_logs", id6), ("security_audit_logs", id7)):
            st, _ = http("GET", f"{BASE}/{coll}/{did}", token)
            ok = st == 404
            results.append((f"3) 거부 문서 미생성 {coll}/{did[:22]}", st, ok))
            print(f"[{'PASS' if ok else 'FAIL'}] 3) 거부 문서 미생성 확인 {coll}/{did[:22]} → HTTP {st}")
    finally:
        for coll, did in created:
            http("DELETE", f"{BASE}/{coll}/{did}", token)
        for coll, did in (("security_blocks", u3), ("security_audit_logs", "zz_p1227_probe_log_2"),
                          ("security_audit_logs", "zz_p1227_probe_log_3"), ("security_audit_logs", "zz_p1227_probe_log_5"),
                          ("security_audit_logs", "zz_p1227_probe_log_6"), ("security_audit_logs", "zz_p1227_probe_log_7")):
            http("DELETE", f"{BASE}/{coll}/{did}", token)

    passed = sum(1 for _, _, ok in results if ok)
    print(f"\nRESULT {passed}/{len(results)} PASS")
    # 잔여 확인
    left = 0
    for coll, did in created:
        st, _ = http("GET", f"{BASE}/{coll}/{did}", token)
        if st == 200:
            left += 1
    for coll, did in (("security_blocks", u1), ("security_blocks", u2), ("security_blocks", u3)):
        if did:
            st, _ = http("GET", f"{BASE}/{coll}/{did}", token)
            if st == 200:
                left += 1
    print(f"PROBE_LEFT {left} {'CLEAN' if left == 0 else 'DIRTY'}")
    return 0 if passed == len(results) and left == 0 else 1


if __name__ == "__main__":
    raise SystemExit(main())
