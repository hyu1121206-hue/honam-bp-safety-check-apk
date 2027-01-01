#!/usr/bin/env python3
"""호남안전ON v1.2.25 Firestore 규칙 실측 프로브 (Cloud Shell · gcloud 로그인 필요).

  python3 tools/publish_rules.py && python3 tools/probe_v1225_rules.py

검증 항목
  A) system_config/major_disaster_alerts (중대재해 알림)
     - 로그인한 차량·관리자(익명 인증 사용자) get ALLOW
     - 비로그인 get DENY
     - 클라이언트 create / update / delete DENY (GitHub Actions 서비스 계정만 쓰기)
     - 실제 문서 구조 확인: alerts 15건 이하, 필수 필드 11개, updatedAt integerValue,
       alertNotifiedIds 가 현재 alerts id 를 모두 포함(부트스트랩 푸시 방지 상태)
  B) 회귀 확인
     - app_release: 로그인 사용자 get ALLOW / master_admin get DENY / system_config list DENY
"""
from __future__ import annotations

import json
import subprocess
import urllib.error
import urllib.parse
import urllib.request

PROJECT = "honam-safety-on"
API_KEY = "AIzaSyBwt6PnQTWMQ3F5Ra5Qc1vid7yyCV89Dws"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
DOC = "system_config/major_disaster_alerts"
ALERT_FIELDS = {"id", "title", "date", "region", "industry", "accidentType", "summary", "prevention", "source", "url", "fetchedAt"}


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


def anon_signup():
    st, j = http("POST", f"https://identitytoolkit.googleapis.com/v1/accounts:signUp?key={API_KEY}", None, {"returnSecureToken": True})
    if st != 200:
        raise SystemExit(f"익명 가입 실패: {st} {j}")
    return j["localId"], j["idToken"]


def main() -> int:
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    results = []

    def record(name, status, expect_allow):
        ok = (status == 200) if expect_allow else (status in (400, 401, 403))
        results.append((name, status, ok))
        print(f"[{'PASS' if ok else 'FAIL'}] {name} → HTTP {status} (기대 {'ALLOW' if expect_allow else 'DENY'})")

    uid, id_token = anon_signup()
    print("anon uid:", uid)

    # ---------- A) major_disaster_alerts 규칙 ----------
    st, _ = http("GET", f"{BASE}/{DOC}")
    record("비로그인 get major_disaster_alerts", st, False)
    st, doc = http("GET", f"{BASE}/{DOC}", id_token)
    record("로그인 사용자 get major_disaster_alerts", st, True)

    st, _ = http("PATCH", f"{BASE}/{DOC}", id_token, {"fields": {"updatedAt": {"integerValue": "1"}}})
    record("클라이언트 update major_disaster_alerts", st, False)
    st, _ = http("PATCH", f"{BASE}/system_config/zz_p1225_new", id_token, {"fields": {"x": {"stringValue": "1"}}})
    record("클라이언트 create system_config(zz) — 우회 시도", st, False)
    st, _ = http("DELETE", f"{BASE}/{DOC}", id_token)
    record("클라이언트 delete major_disaster_alerts", st, False)

    # 실제 문서 내용 검증
    print("---- 문서 구조 검증 ----")
    if st == 200 or doc:
        fields = doc.get("fields", {})
        alerts = fields.get("alerts", {}).get("arrayValue", {}).get("values", [])
        notified = [v.get("stringValue") for v in fields.get("alertNotifiedIds", {}).get("arrayValue", {}).get("values", [])]
        latest = fields.get("latestAlertId", {}).get("stringValue", "")
        updated_is_int = "integerValue" in fields.get("updatedAt", {})
        boot = fields.get("bootstrapDone", {}).get("booleanValue") is True
        ids = []
        fields_ok = True
        for a in alerts:
            m = a.get("mapValue", {}).get("fields", {})
            ids.append(m.get("id", {}).get("stringValue", ""))
            if not ALERT_FIELDS.issubset(set(m.keys())):
                fields_ok = False
        checks = [
            ("alerts 1~15건", 1 <= len(alerts) <= 15, len(alerts)),
            ("필수 필드 11개 모두 존재", fields_ok, fields_ok),
            ("updatedAt integerValue", updated_is_int, updated_is_int),
            ("bootstrapDone true", boot, boot),
            ("latestAlertId = alerts[0].id", bool(latest) and latest == (ids[0] if ids else ""), latest),
            ("alertNotifiedIds 에 현재 alerts 모두 포함(초기 폭탄 푸시 방지)", set(ids).issubset(set(notified)), len(notified)),
        ]
        for name, ok, val in checks:
            results.append((name, val, bool(ok)))
            print(f"[{'PASS' if ok else 'FAIL'}] {name} → {val}")
        types = [a.get("mapValue", {}).get("fields", {}).get("accidentType", {}).get("stringValue", "") for a in alerts]
        print("사고 유형 분포:", {t: types.count(t) for t in sorted(set(types))})
    else:
        results.append(("문서 존재", None, False))
        print("[FAIL] major_disaster_alerts 문서가 없습니다")

    # ---------- B) 회귀 확인 ----------
    st, _ = http("GET", f"{BASE}/system_config/app_release", id_token)
    record("로그인 사용자 get app_release (회귀)", st, True)
    st, _ = http("GET", f"{BASE}/system_config/master_admin", id_token)
    record("로그인 사용자 get master_admin (차단 유지)", st, False)
    st, _ = http("GET", f"{BASE}/system_config?pageSize=30", id_token)
    record("로그인 사용자 list system_config (마스터 전용 유지)", st, False)

    passed = sum(1 for _, _, ok in results if ok)
    print(f"\n결과: {passed}/{len(results)} PASS")
    # 임시 익명 계정 정리(실패해도 무시)
    try:
        http("POST", f"https://identitytoolkit.googleapis.com/v1/accounts:delete?key={API_KEY}", None, {"idToken": id_token})
    except Exception:
        pass
    return 0 if passed == len(results) else 1


if __name__ == "__main__":
    raise SystemExit(main())
