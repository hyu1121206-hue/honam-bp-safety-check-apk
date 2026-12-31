#!/usr/bin/env python3
"""호남안전ON v1.2.9 — 마스터 [보안 관리] 탭 E2E 용 임시 마스터 세션 (Cloud Shell · gcloud 로그인 필요).

  python3 tools/webcheck_v129_master_binding.py grant    # 검증 본부(010-0000-0012) 브라우저 세션을 임시 마스터 바인딩으로 전환
  python3 tools/webcheck_v129_master_binding.py remove   # 임시 마스터 바인딩 삭제 (phone == '' 인 master 바인딩만)

- system_config/master_admin 의 해시(name/phoneHash/passwordHash)를 그대로 복사해 isActiveMaster() 를 만족하는 임시 바인딩만 만듭니다.
- master_admin 문서는 수정하지 않으며, 해시 원문은 출력하지 않습니다.
- 임시 바인딩은 검증이 끝나면 remove 로 반드시 삭제합니다.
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
HQ_PHONE = "01000000012"
TEMP_MASTER_PHONE = "01000000000"  # 임시 마스터 바인딩 식별자(실제 마스터 번호 아님 · restoreSession 은 phone 비어있으면 세션 무효)


def s(v): return {"stringValue": v}
def nullv(): return {"nullValue": None}
def ts(): return {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}


def call(method, url, token, body=None):
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(url, data=data, method=method,
                                 headers={"Authorization": "Bearer " + token, "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=40) as r:
            return r.status, json.loads(r.read().decode("utf-8") or "{}")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "ignore")


def run_query(token, collection, field, value, op="EQUAL"):
    body = {"structuredQuery": {
        "from": [{"collectionId": collection}],
        "where": {"fieldFilter": {"field": {"fieldPath": field}, "op": op, "value": s(value)}},
    }}
    st, res = call("POST", f"{BASE}:runQuery", token, body)
    out = []
    if st == 200 and isinstance(res, list):
        for row in res:
            doc = (row or {}).get("document")
            if doc:
                out.append((doc["name"].rsplit("/", 1)[-1], doc.get("fields", {})))
    return out


def main() -> int:
    mode = sys.argv[1] if len(sys.argv) > 1 else "grant"
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()

    if mode == "remove":
        n = 0
        for uid, f in run_query(token, "bindings", "role", "master"):
            if f.get("phone", {}).get("stringValue", "") in ("", TEMP_MASTER_PHONE):
                # E2E 중 이 임시 마스터 세션이 남긴 감사 로그도 함께 삭제 (테스트 문서 정리)
                for log_id, _lf in run_query(token, "security_audit_logs", "uid", uid):
                    st, _ = call("DELETE", f"{BASE}/security_audit_logs/{log_id}", token)
                    print("remove e2e audit log:", log_id, st)
                st, _ = call("DELETE", f"{BASE}/bindings/{uid}", token)
                print("remove temp master binding:", uid, st)
                n += 1
        print("removed temp master bindings:", n)
        return 0

    # 1) 이 브라우저의 바인딩 uid 찾기 — 이미 임시 마스터면 그 uid, 아니면 방금 로그인한 검증 본부 바인딩
    temp = [(uid, f) for uid, f in run_query(token, "bindings", "role", "master")
            if f.get("phone", {}).get("stringValue", "") in ("", TEMP_MASTER_PHONE)]
    if temp:
        uid = temp[0][0]
        print("browser uid (existing temp master binding):", uid)
    else:
        cands = [(uid, f) for uid, f in run_query(token, "bindings", "phone", HQ_PHONE)
                 if f.get("role", {}).get("stringValue") == "hq"]
        if not cands:
            print("HQ binding not found for", HQ_PHONE)
            return 1
        uid, _ = sorted(cands, key=lambda x: x[1].get("createdAt", {}).get("timestampValue", ""))[-1]
        print("browser uid (hq binding):", uid)

    # 2) master_admin 해시 복사 (출력하지 않음)
    st, ma = call("GET", f"{BASE}/system_config/master_admin", token)
    mf = ma.get("fields", {}) if st == 200 else {}
    name = mf.get("name", {}).get("stringValue", "")
    ph = mf.get("phoneHash", {}).get("stringValue", "")
    pw = mf.get("passwordHash", {}).get("stringValue", "")
    if not (name and ph and pw):
        print("master_admin hashes missing:", st)
        return 1

    # 3) 같은 uid 바인딩을 임시 마스터로 교체 (master_admin 문서는 그대로)
    st, res = call("PATCH", f"{BASE}/bindings/{urllib.parse.quote(uid, safe='')}", token, {"fields": {
        "role": s("master"), "name": s(name), "phone": s(TEMP_MASTER_PHONE),
        "phoneHash": s(ph), "passwordHash": s(pw),
        "branchId": nullv(), "vehicleId": nullv(), "pinHash": nullv(), "createdAt": ts(),
    }})
    print("temp master binding write:", st)
    if st != 200:
        print(res)
        return 1
    print("TEMP_MASTER_BINDING_GRANTED", uid)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
