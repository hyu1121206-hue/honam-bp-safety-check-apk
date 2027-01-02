"""v1.2.36 일회성 배포·정리 작업 (GitHub Actions 스케줄러 워크플로 전용 · 시크릿 값은 출력하지 않음).

- 491236: Hosting·Firestore 규칙 배포 → system_config/app_release 갱신 → 임시 지사 시드(zz_v1236_branch)
- 491237: 임시 지사·관련 문서 정리(CHECK_LEFT 0 CLEAN 확인)
"""
from __future__ import annotations

import os
import subprocess
import sys
import tempfile

DEPLOY = 491236
CLEANUP = 491237


def _run(cmd: list[str], env: dict, title: str) -> int:
    print(f"\n===== {title} =====", flush=True)
    print("$", " ".join(cmd), flush=True)
    p = subprocess.run(cmd, env=env, cwd=os.getcwd(), text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    out = p.stdout or ""
    for line in out.splitlines()[-160:]:
        print(line, flush=True)
    print(f"----- {title}: exit={p.returncode} -----", flush=True)
    return p.returncode


def run_task(code: int) -> int:
    raw = os.environ.get("FIREBASE_SERVICE_ACCOUNT", "").strip()
    if not raw:
        print("FIREBASE_SERVICE_ACCOUNT 환경변수가 없습니다.")
        return 1
    fd, sa_path = tempfile.mkstemp(prefix="sa_v1236_", suffix=".json")
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            f.write(raw)
        os.chmod(sa_path, 0o600)
        env = dict(os.environ)
        env["GOOGLE_APPLICATION_CREDENTIALS"] = sa_path

        if code == DEPLOY:
            rc_h = _run(["npx", "--yes", "firebase-tools@13", "deploy", "--only", "hosting",
                         "--project", "honam-safety-on", "--non-interactive", "--force"], env, "firebase deploy (hosting)")
            rc_r = _run(["npx", "--yes", "firebase-tools@13", "deploy", "--only", "firestore:rules",
                         "--project", "honam-safety-on", "--non-interactive", "--force"], env, "firebase deploy (firestore:rules)")
            print(f"DEPLOY_RESULTS hosting={rc_h} rules={rc_r}", flush=True)
            rc = _run([sys.executable, "tools/apply_v1_2_36_release.py"], env, "app_release 갱신")
            if rc != 0:
                print("APPLY_FAILED exit", rc, flush=True)
                return rc
            rc = _run([sys.executable, "tools/webcheck_v1236_seed.py", "create"], env, "임시 지사 시드 zz_v1236_branch")
            if rc != 0:
                print("SEED_FAILED exit", rc, flush=True)
                return rc
            print("V1236_DEPLOY_DONE", flush=True)
            return 0

        if code == CLEANUP:
            rc = _run([sys.executable, "tools/webcheck_v1236_seed.py", "cleanup"], env, "임시 지사 정리")
            print("V1236_CLEANUP_DONE", flush=True)
            return rc

        print("알 수 없는 작업 코드:", code)
        return 2
    finally:
        try:
            os.remove(sa_path)
        except Exception:
            pass
