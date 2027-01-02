#!/usr/bin/env python3
"""호남안전ON - 매일 다른 시각 안전점검 푸시 스케줄러 (+ 미제출 차량 5분 단위 재알림).

GitHub Actions 무료 Cron(push-scheduler.yml)이 이 스크립트를 5분마다 실행합니다.
(무료 원칙 유지: 결제/유료 전환 없음. GitHub Actions Cron 은 최소 5분 주기이며
 실행이 몇 분 지연될 수 있습니다. 정확한 5분 간격이 꼭 필요하면 ARCHITECTURE.md 의
 무료 Cloudflare Workers Cron 대안을 참고하세요.)

== 1차 발송 ==
  1. 한국 시간(KST) 기준 오늘 날짜의 `daily_schedules` 문서 중 status == "scheduled" 조회
  2. `time`(HH:mm) 이 지금 시각 ~ (시각 + grace 분) 사이이면 발송 (아직 전이면 건너뜀, grace 초과면 missed)
  3. 해당 지사(`branchId`)의 활성 차량(`vehicles` where active == true) 중 FCM 토큰이 있는 차량에게 푸시
  4. 스케줄 status = "sent", repeatCount = 0, push_logs 에 기록

== 2차~ 재알림 (미확인 차량 대상, 기본 5분 간격 · 최대 6회) ==
  - 오늘 status == "sent" 인 스케줄을 다시 조회
  - 경과 시간에서 `floor(경과분 / repeatIntervalMinutes)` 로 지금 보내야 할 회차(due_round)를 계산
  - due_round > repeatCount 이고 repeatCount < maxRepeatCount 이면:
      · 오늘 `submissions` 문서가 없는(= 아직 미제출) 활성 차량에게만
        "[재알림 N차]" 푸시 발송 (제출 완료 차량은 즉시 제외)
      · repeatCount = due_round 로 갱신, push_logs 에 `{date}_{branchId}_r{N}` 로그 기록
  - 미제출 차량이 없거나 maxRepeatCount 에 도달하면 재알림 종료

== v1.1.0: 알림 회차별 제출 확인 ==
  - 그날 첫 예약({branchId}_{date}) → 기존 하루 1건 제출 문서({branchId}_{date}_{vehicleId})로 확인(호환 유지)
  - 추가 예약({branchId}_{date}_{HH:mm}) → 회차 제출 문서({branchId}_{date}_{HHmm}_{vehicleId})로 확인
  - 그래서 오전에 이미 제출했어도 오후·야간 새 알림은 정상 발송·재알림됩니다.

푸시 내용 (v1.2.4: 정해진 고정 멘트):
  제목: "호남안전ON" (1차·재알림 동일)
  본문(1차): "오늘도 안전! 안전 메시지 확인하세요."
  본문(재알림): "[재알림 N차] 오늘도 안전! 안전 메시지 확인하세요."
  데이터: type=daily_check, date, time, branchId, go=check → 알림 탭 시 앱 체크리스트 화면으로 바로 진입
  채널: honam_safety_urgent_v2 (v1.2.3 · Android 재난문자급 긴급 알림 채널 — 알람 음량·강한 진동)

== v1.2.3: 1차·재알림 동시 발송 방지 ==
  - 1차 발송을 막 마친(이번 실행에서 status=sent 로 바뀐) 스케줄은 "just_sent_ids" 로 재알림 루프에서 제외합니다.
  - 재알림 회차 계산은 예약 시각이 아니라 실제 1차 발송 시각(sentAtMs/sentAt) 기준 경과 분으로 합니다.
    → 1차 발송 후 최소 repeatIntervalMinutes(기본 5분)이 지나야 재알림 1차가 나갑니다.

환경 변수:
  FIREBASE_SERVICE_ACCOUNT : Firebase 서비스 계정 JSON 문자열 (GitHub Secrets)
  VAPID_PRIVATE_KEY        : 웹 푸시(Web Push) VAPID 개인키 (base64url, GitHub Secrets — 저장소에 절대 커밋 금지)
  VAPID_SUBJECT            : VAPID 연락처 (기본 https://honam-safety-on.web.app/)

매일 자동: 맨 처음에 system_config/safety_news 가 오늘 날짜가 아니면 공식 방송사 유튜브 뉴스 2~4건으로
            갱신합니다(update_safety_news.py).
v1.2.25 자동: 110분마다 system_config/major_disaster_alerts(중대재해 알림)를 새로 수집·갱신하고,
            새 글이 생겼을 때만 1회 자동 푸시합니다(update_major_disasters.py · --no-major-disaster 로 건너뜀).

== v1.2.30: Firestore 무료(Spark) 일일 읽기 50,000 한도 보호 — 읽기 최적화 ==
  · 로그 마지막 줄에 `📊 Firestore reads: estimated_reads=N (섹션별=…)` 를 남깁니다(ReadMeter 프록시로 실제 과금 규칙대로 카운트).
  · 재알림 단계: daily_schedules 를 status=sent 전체 재조회하지 않고 `repeatDueMs <= now_ms` 인 스케줄만 조회.
      1차 발송 시 repeatDueMs(=sentAtMs+간격)를 기록하고, 재알림을 보낼 때마다 다음 시각으로 갱신, 끝나면 None.
  · 업데이트 안내 단계: 5분 경계(매시 00·05·10…분)에서만 확인(실행 시작 지연으로 경계를 놓쳐도 다음 5분에 재시도).
      웹 푸시 구독은 후보 차량(구버전+발송 여유)이 있을 때만 그 차량의 (active, vehicleId) 구독만 조회.
  · 안전뉴스·중대재해 문서 확인: 30분 경계(매시 00·01·30·31분)에서만(force 플래그는 항상).
  · 회차 제출 확인: 차량별 문서 get 대신 (branchId, date) 쿼리 1번으로 제출 문서를 읽어 대조.
  · 웹 푸시 구독: 전체 active 스캔 대신 지사(branchId==)·차량(vehicleId==) 등가 필터 조회.

== v1.2.31: 관리자 수동 업데이트 알림 (즉시 1회) ==
  · 관리자(소팀장·본부·마스터)가 [🔄 업데이트 알림 보내기]를 누르면 vehicles/{id} 에
      manualUpdateNoticePending=true · manualUpdateNoticeRequestedAtMs · manualUpdateNoticeRequestedBy 를 기록합니다.
  · 스케줄러는 매 실행(5분 경계와 무관) vehicles where manualUpdateNoticePending == true 를 1회 조회(대기 없으면 1 read)하고,
      대기 차량이 있으면 최신 버전(latestVersionName) 업데이트 요청을 FCM + 웹 푸시로 1회 즉시 발송한 뒤
      manualUpdateNoticePending=false 로 해제합니다. 이미 최신 버전·수신 채널 없음은 발송 없이 대기만 해제합니다.
  · 기존 자동 업데이트 안내(1시간 간격 최대 5회)는 그대로 유지되며, 수동 발송 성공 시 같은 자동 안내가 곧바로
      겹치지 않도록 updateNoticeLastSentAt 만 갱신합니다(자동 발송 횟수는 늘리지 않음).

사용 예:
  python scheduler/dispatch_pushes.py --dry-run
  python scheduler/dispatch_pushes.py --grace-minutes 180
  python scheduler/dispatch_pushes.py --date 2026-12-31 --now 04:30 --dry-run
  python scheduler/dispatch_pushes.py --skip-news-refresh
"""
from __future__ import annotations

import argparse
import json
import os
import sys
from datetime import datetime
from zoneinfo import ZoneInfo

KST = ZoneInfo("Asia/Seoul")
CHANNEL_ID = "honam_safety_urgent_v2"  # v1.2.3: Android 재난문자급 긴급 알림 채널(알람 음량·강한 진동)
DEFAULT_GRACE_MINUTES = 180
APP_NAME = "호남안전ON"
DEFAULT_SAFETY_MESSAGE = "심야 지연출발 금지 · 출발 전 차량 점검 후 안전운행 하세요."
MAX_SAFETY_MESSAGES = 7  # v1.2.5: 안전 문구 최대 7개

# v1.2.4: 알림 제목·본문 고정 멘트 (1차·재알림 공통 — 지사팀장 안전 문구는 앱 안에서 확인)
PUSH_TITLE = APP_NAME
PUSH_BODY_FIRST = "오늘도 안전! 안전 메시지 확인하세요."

# 미제출 재알림 기본값 (스케줄 문서에 값이 없을 때 사용)
DEFAULT_REPEAT_INTERVAL_MINUTES = 5
DEFAULT_MAX_REPEAT_COUNT = 6

# v1.2.21: 재로그인 안내 푸시 (로그아웃 · [기기 초기화] · 관리자 [재로그인 알림])
RELOGIN_TITLE = f"{APP_NAME} · 재로그인 필요"
RELOGIN_BODY = "로그인이 해제되었습니다. 안전 알림 수신을 위해 다시 로그인해 주세요."
RELOGIN_CLICK_URL = "https://honam-safety-on.web.app/app/?mode=vehicle"
RELOGIN_CHANNEL_ID = "safety_daily_check"  # 일반 알림 채널 (재난문자급 긴급 알람 아님)
RELOGIN_MAX_ATTEMPTS = 3  # 발송 실패 시 최대 3회까지 재시도 후 대기 해제

# v1.2.22: 위치(GPS) 허용 요청 푸시 (소팀장 [📍 GPS 켜기 알림])
GPS_NOTICE_TITLE = f"{APP_NAME} · 위치(GPS) 허용 요청"
GPS_NOTICE_BODY = "현재 위치 날씨·안전 확인을 위해 [위치(GPS) 허용]을 켜 주세요."
GPS_NOTICE_CLICK_URL = "https://honam-safety-on.web.app/app/?mode=vehicle"
GPS_NOTICE_CHANNEL_ID = "safety_daily_check"  # 일반 알림 채널 (재난문자급 긴급 알람 아님)
GPS_NOTICE_MAX_ATTEMPTS = 3  # 발송 실패 시 최대 3회까지 재시도 후 대기 해제

# v1.2.23: 구버전 차량 업데이트 안내 푸시 (버전당 최대 5회 · 최소 1시간 간격)
UPDATE_NOTICE_MAX_COUNT = 5
UPDATE_NOTICE_INTERVAL_MS = 60 * 60 * 1000  # 1시간
UPDATE_NOTICE_BODY = "새 버전이 출시되었습니다. 앱을 열어 업데이트를 적용해 주세요."
UPDATE_NOTICE_CLICK_URL = "https://honam-safety-on.web.app/app/?mode=vehicle"
UPDATE_NOTICE_CHANNEL_ID = "safety_daily_check"


def update_notice_title(latest_version):
    return f"{APP_NAME} · 새 버전(v{latest_version}) 업데이트 안내"

# v1.2.31: 관리자 수동 [🔄 업데이트 알림 보내기] — 5분 경계·1시간 간격·5회 제한 없이 다음 실행에서 1회 즉시 발송
MANUAL_UPDATE_NOTICE_BODY = "새 버전이 출시되었습니다. 지금 앱을 열어 업데이트해 주세요."
MANUAL_UPDATE_NOTICE_MAX_ATTEMPTS = 3  # 발송 실패 시 최대 3회까지 재시도 후 대기 해제


def manual_update_notice_title(latest_version):
    return f"{APP_NAME} · 새 버전(v{latest_version}) 업데이트 요청"

# v1.2.23: 긴급 안전 메시지 반복 푸시 (3분 간격 · 최대 10회 · 확인(acked) 시 즉시 중단)
URGENT_TITLE_PREFIX = "🚨 긴급 안전 메시지"
URGENT_ACK_HINT = "확인했습니다 안전하게 근무하겠습니다 입력 필요"
# v1.2.24: 확인 방식 2종 — ackMode == "button"(간편 확인) 이면 버튼 안내, 그 외("text"·필드 없음)는 기존 문구 입력 안내
URGENT_ACK_HINT_BUTTON = "확인 완료 버튼을 눌러 주세요"
URGENT_CLICK_URL = "https://honam-safety-on.web.app/app/?mode=vehicle&go=urgent"
URGENT_CHANNEL_ID = CHANNEL_ID  # 재난문자급 긴급 알림 채널
DEFAULT_URGENT_MAX_SENDS = 10
DEFAULT_URGENT_INTERVAL_MS = 180000  # 3분
URGENT_BODY_SUMMARY_LIMIT = 40

# ======================= v1.2.30: Firestore 무료(Spark) 한도 보호 — 읽기 최적화 =======================
# 2027-01-02 Firestore 읽기 50,000/day 소진(HTTP 429) 재발 방지.
#  · 매분 실행되던 무거운 단계(구버전 업데이트 안내 · 안전뉴스/중대재해 확인)를 주기 확인으로 바꿈
#  · 재알림 대기 스케줄은 repeatDueMs(다음 재알림 시각) 필드로만 조회 (status=sent 전체 재조회 제거)
#  · 웹 푸시 구독은 전체 active 스캔 대신 차량별(vehicleId ==) 조회
#  · 회차 제출 확인은 차량별 문서 get 대신 (branchId, date) 쿼리 1번으로
# v1.2.36: 뉴스·중대재해 갱신 확인을 하루 3회(KST 07:00 · 13:00 · 19:00)로 축소 (기존 30분 경계 → 하루 72회 확인 → 3회)
NEWS_REFRESH_HOURS_KST = (7, 13, 19)   # 하루 3회 갱신 경계 시각 (KST)
NEWS_REFRESH_CHECK_WINDOW_MIN = 2      # GitHub Actions 시작 지연(수십 초)대비 경계 뒤 2분까지 허용
DAILY_REFRESH_WINDOW_MIN = 2
# (하위 호환 상수 — v1.2.36 부터 아래 주기 값 대신 NEWS_REFRESH_HOURS_KST 경계를 사용)
NEWS_REFRESH_CHECK_EVERY_MIN = 30
MAJOR_DISASTER_CHECK_EVERY_MIN = 30    # 중대재해 갱신 확인도 뉴스와 함께 하루 3회(07·13·19시) 경계에서만
MAJOR_DISASTER_CHECK_WINDOW_MIN = 2
UPDATE_NOTICE_CHECK_EVERY_MIN = 5      # 구버전 업데이트 안내 확인: 5분마다 (원래 1시간 간격 재안내)
UPDATE_NOTICE_CHECK_WINDOW_MIN = 1


def daily_refresh_due(now_kst, hours=NEWS_REFRESH_HOURS_KST, window_minutes=DAILY_REFRESH_WINDOW_MIN):
    """v1.2.36: 안전뉴스·중대재해 갱신 확인 — 하루 3회 KST 07:00 · 13:00 · 19:00 경계(뒤 window_minutes분 포함)에만.

    GitHub Actions 시작 지연을 고려해 정각 포함 뒤 2분(예: 07:00·07:01)까지 허용합니다.
    그 외 시각에는 system_config/safety_news·major_disaster_alerts 문서를 읽지 않습니다(읽기 절약).
    """
    if not hours:
        return True
    return now_kst.hour in hours and now_kst.minute < max(1, int(window_minutes))


def periodic_check_due(now_kst, every_minutes, window_minutes=1):
    """v1.2.30: now_kst 분(minute)이 every_minutes 주기 경계(뒤 window_minutes분 포함)에 걸리는지.

    예) every=5, window=1 → 매시 00·05·10…분 / every=30, window=2 → 매시 00·01·30·31분
    (경계 뒤 1~2분을 허용해 GitHub Actions 시작 지연으로 확인 시각을 놓치지 않게 함)
    """
    if not every_minutes or every_minutes <= 0:
        return True
    return (now_kst.minute % every_minutes) < max(1, int(window_minutes))


# v1.2.30: 마지막 실행의 ReadMeter (테스트·진단용. main() 이 채운다)
LAST_RUN_METER = None


class ReadMeter:
    """v1.2.30: 한 번의 스케줄러 실행에서 발생한 Firestore 문서 읽기 수를 센다.

    Firestore(Spark) 과금: 문서 get() = 1 read, 쿼리 stream() = 결과 문서 수(0건이어도 최소 1 read).
    섹션별(news·disaster·first·repeat·relogin·gps·urgent·update) 합계와 총계를 로그로 남깁니다.
    """

    def __init__(self):
        self.total = 0
        self.sections = {}
        self._section = "init"

    def set_section(self, name):
        self._section = name

    def charge(self, n=1):
        n = int(n)
        if n <= 0:
            return
        self.total += n
        self.sections[self._section] = self.sections.get(self._section, 0) + n

    def wrap(self, db):
        return _MeteredDB(db, self)

    def summary(self):
        parts = " ".join(f"{k}={v}" for k, v in self.sections.items())
        return f"estimated_reads={self.total}" + (f" ({parts})" if parts else "")


class _MeteredDocRef:
    def __init__(self, ref, meter):
        self._ref = ref
        self._meter = meter

    def get(self, *args, **kwargs):
        self._meter.charge(1)
        return self._ref.get(*args, **kwargs)

    def __getattr__(self, name):
        return getattr(self._ref, name)


class _MeteredQuery:
    def __init__(self, query, meter):
        self._query = query
        self._meter = meter

    def where(self, *args, **kwargs):
        return _MeteredQuery(self._query.where(*args, **kwargs), self._meter)

    def limit(self, *args, **kwargs):
        return _MeteredQuery(self._query.limit(*args, **kwargs), self._meter)

    def stream(self, *args, **kwargs):
        snaps = list(self._query.stream(*args, **kwargs))
        self._meter.charge(max(1, len(snaps)))
        return iter(snaps)

    def __getattr__(self, name):
        return getattr(self._query, name)


class _MeteredCollection:
    def __init__(self, coll, meter):
        self._coll = coll
        self._meter = meter

    def document(self, doc_id=None, *args, **kwargs):
        return _MeteredDocRef(self._coll.document(doc_id, *args, **kwargs), self._meter)

    def where(self, *args, **kwargs):
        return _MeteredQuery(self._coll.where(*args, **kwargs), self._meter)

    def stream(self, *args, **kwargs):
        snaps = list(self._coll.stream(*args, **kwargs))
        self._meter.charge(max(1, len(snaps)))
        return iter(snaps)

    def __getattr__(self, name):
        return getattr(self._coll, name)


class _MeteredDB:
    """db.collection(...) 호출을 그대로 통과시키며 읽기만 세는 프록시."""

    def __init__(self, db, meter):
        self._db = db
        self._meter = meter

    def collection(self, name):
        return _MeteredCollection(self._db.collection(name), self._meter)

    def __getattr__(self, name):
        return getattr(self._db, name)


def parse_args(argv=None):
    parser = argparse.ArgumentParser(
        description=f"{APP_NAME} - 오늘 예정된 지사별 안전체크 푸시와 미제출 재알림을 FCM으로 발송합니다."
    )
    parser.add_argument("--dry-run", action="store_true", help="실제 푸시 없이 발송 대상만 출력합니다.")
    parser.add_argument(
        "--grace-minutes",
        type=int,
        default=DEFAULT_GRACE_MINUTES,
        help=f"예정 시각 이후 1차 발송을 허용하는 시간(분). 기본 {DEFAULT_GRACE_MINUTES}분.",
    )
    parser.add_argument("--date", default=None, help="기준 날짜 YYYY-MM-DD (기본: 한국 시간 오늘)")
    parser.add_argument("--now", default=None, help="현재 시각 강제 지정 HH:MM (테스트용, 한국 시간)")
    parser.add_argument("--no-repeat", action="store_true", help="재알림 단계를 건너뜁니다.")
    parser.add_argument("--no-relogin", action="store_true", help="재로그인 안내 푸시 단계를 건너뜁니다.")
    parser.add_argument("--no-gps-notice", action="store_true", help="위치(GPS) 켜기 알림 푸시 단계를 건너뜁니다.")
    parser.add_argument("--no-urgent", action="store_true", help="긴급 안전 메시지 반복 푸시 단계를 건너뜁니다.")
    parser.add_argument("--no-update-notice", action="store_true", help="구버전 차량 업데이트 안내 푸시 단계를 건너뜁니다.")
    parser.add_argument("--no-manual-update", action="store_true", help="관리자 수동 업데이트 알림(즉시 1회) 단계를 건너뜁니다.")
    parser.add_argument("--skip-news-refresh", action="store_true", help="오늘의 안전 뉴스·중대재해 알림 자동 갱신을 건너뜁니다.")
    parser.add_argument("--force-news-refresh", action="store_true", help="오늘 날짜여도 오늘의 안전 뉴스를 다시 갱신합니다.")
    # v1.2.25: 중대재해 알림 자동 수집(2시간마다 · 새 건 1회 자동 푸시)
    parser.add_argument("--no-major-disaster", action="store_true", help="중대재해 알림 자동 갱신 단계를 건너뜁니다.")
    parser.add_argument("--force-major-disaster", action="store_true", help="2시간 주기와 관계없이 중대재해 알림을 지금 갱신합니다.")
    return parser.parse_args(argv)


def hm_to_minutes(value):
    """'HH:mm' 문자열을 자정 기준 분(minute)으로 변환. 형식이 틀리면 None."""
    if not isinstance(value, str):
        return None
    parts = value.strip().split(":")
    if len(parts) != 2:
        return None
    try:
        hour, minute = int(parts[0]), int(parts[1])
    except ValueError:
        return None
    if not (0 <= hour <= 23 and 0 <= minute <= 59):
        return None
    return hour * 60 + minute


def extract_safety_messages(schedule):
    """스케줄 문서에서 안전 문구 목록(최대 7개)을 꺼낸다.

    - 새 형식: safetyMessages: [str, ...]
    - 예전 형식 호환: safetyMessage: str
    - 없으면 기본 문구 1개
    """
    messages = []
    raw_list = schedule.get("safetyMessages")
    if isinstance(raw_list, list):
        messages = [str(m).strip() for m in raw_list if isinstance(m, str) and str(m).strip()]
    if not messages:
        single = schedule.get("safetyMessage")
        if isinstance(single, str) and single.strip():
            messages = [single.strip()]
    if not messages:
        messages = [DEFAULT_SAFETY_MESSAGE]
    return messages[:MAX_SAFETY_MESSAGES]


def summarize_messages(messages):
    extra = len(messages) - 1
    return f"{messages[0]} 외 {extra}건" if extra > 0 else messages[0]


# ======================= v1.2.7: 발송 대상 차량(targetVehicleIds) =======================
def extract_target_vehicle_ids(schedule):
    """스케줄 문서의 발송 대상 차량 ID 목록(targetVehicleIds).

    - 비어 있거나 필드가 없으면 []  → 기존 스케줄과 동일하게 전체 활성 차량 대상(하위 호환)
    - 값이 있으면 그 차량 ID 들에게만 1차 발송 + 재알림
    """
    raw = schedule.get("targetVehicleIds") if isinstance(schedule, dict) else None
    if not isinstance(raw, list):
        return []
    ids = []
    for v in raw:
        if isinstance(v, str) and v.strip() and v.strip() not in ids:
            ids.append(v.strip())
    return ids


def filter_target_vehicles(vehicles, schedule):
    """targetVehicleIds 가 비어 있지 않으면 그 차량 ID 들만 남긴다. 없으면 전체(기존 동작)."""
    targets = extract_target_vehicle_ids(schedule)
    if not targets:
        return list(vehicles)
    target_set = set(targets)
    return [v for v in vehicles if v.get("_id") in target_set]


def build_push_text(messages, repeat_round=None, time_str=None):
    """v1.2.4: 푸시 제목/본문 고정 멘트.

    - 제목: 항상 "호남안전ON"
    - 1차 본문: "오늘도 안전! 안전 메시지 확인하세요."
    - 재알림 본문: "[재알림 N차] 오늘도 안전! 안전 메시지 확인하세요."
    지사팀장이 설정한 안전 문구(messages)는 알림을 눌러 앱 안에서 확인합니다.
    """
    title = PUSH_TITLE
    if repeat_round:
        body = f"[재알림 {repeat_round}차] {PUSH_BODY_FIRST}"
    else:
        body = PUSH_BODY_FIRST
    return title, body


# ======================= v1.1.0: 알림 회차별 제출 문서 =======================
def hhmm_of(time_str):
    """'HH:mm' → 'HHmm' (문서 ID 안전 형식, 콜론 제거)."""
    return str(time_str or "").replace(":", "").strip()


def submission_doc_id(branch_id, date_str, schedule_id, time_str, vehicle_id):
    """알림 회차(스케줄 문서)별 제출 문서 ID.

    - 그날 첫 예약 문서 `{branchId}_{date}`      → 기존 하루 1건 ID `{branchId}_{date}_{vehicleId}` (호환 유지)
    - 추가 예약 문서 `{branchId}_{date}_{HH:mm}` → `{branchId}_{date}_{HHmm}_{vehicleId}`
    """
    legacy_id = f"{branch_id}_{date_str}"
    if not schedule_id or schedule_id == legacy_id:
        return f"{branch_id}_{date_str}_{vehicle_id}"
    return f"{branch_id}_{date_str}_{hhmm_of(time_str)}_{vehicle_id}"


def load_round_submission_state(db, branch_id, date_str, schedule, vehicle_ids):
    """이 회차(알림)에 이미 제출한 차량 집합을 돌려준다.

    - 첫 예약 회차: 기존 하루 1건 문서(`{branchId}_{date}_{vehicleId}`) 존재 여부
    - 추가 예약 회차: 회차 문서(`{branchId}_{date}_{HHmm}_{vehicleId}`) 존재 여부
      + v1.1.0 이전 앱 호환: 하루 1건 문서의 scheduledTime 이 이 회차 시각과 같으면 제출된 것으로 간주
    """
    sched_id = schedule.get("_id") or ""
    time_str = str(schedule.get("time") or "")
    legacy_id = f"{branch_id}_{date_str}"
    is_legacy_round = (not sched_id) or sched_id == legacy_id
    submitted = set()
    # v1.2.30: 차량별 문서 get(2×N reads) 대신 그 지사·그 날짜 제출 문서를 쿼리 1번(등가 필터 2개 · 인덱스 병합)으로 읽어 메모리에서 대조
    docs = {}
    try:
        snaps = list(
            db.collection("submissions")
            .where("branchId", "==", branch_id)
            .where("date", "==", date_str)
            .stream()
        )
    except Exception as exc:  # noqa: BLE001
        print(f"    · 제출 현황 조회 실패: {exc}")
        snaps = []
    for snap in snaps:
        try:
            docs[snap.id] = snap.to_dict() or {}
        except Exception:  # noqa: BLE001
            docs[snap.id] = {}

    for vid in vehicle_ids:
        legacy_doc_id = f"{branch_id}_{date_str}_{vid}"
        if is_legacy_round:
            # 그날 첫 예약 회차: 기존 하루 1건 문서가 있으면 그 회차를 제출한 것
            if legacy_doc_id in docs:
                submitted.add(vid)
            continue
        slot_doc_id = submission_doc_id(branch_id, date_str, sched_id, time_str, vid)
        if slot_doc_id in docs:
            submitted.add(vid)
            continue
        # v1.1.0 이전 앱 호환: 하루 1건 문서의 scheduledTime 이 이 회차 시각이면 제출된 것으로 간주
        legacy = docs.get(legacy_doc_id)
        if legacy is not None and str(legacy.get("scheduledTime") or "") == time_str:
            submitted.add(vid)
    return submitted


def log_suffix(date_str, branch_id, schedule_id, time_str, repeat_round=None):
    """push_logs 문서 ID 접미사 — 첫 예약 회차는 기존 형식(`_rN`), 추가 회차는 `_{HHmm}` 를 붙인다."""
    legacy_id = f"{branch_id}_{date_str}"
    slot = "" if (not schedule_id or schedule_id == legacy_id) else f"_{hhmm_of(time_str)}"
    return f"{slot}_r{repeat_round}" if repeat_round else slot


def extract_sent_ms(schedule):
    """스케줄 문서에서 실제 1차 발송 시각(epoch millis)을 꺼낸다.

    - v1.2.3부터 1차 발송 시 `sentAtMs`(숫자)를 함께 저장
    - 예전 문서 호환: `sentAt`(Firestore Timestamp 또는 숫자)
    - 둘 다 없으면 None → 예약 시각 기준(기존 방식)으로 계산
    """
    raw = schedule.get("sentAtMs")
    if isinstance(raw, (int, float)) and not isinstance(raw, bool) and raw > 0:
        return int(raw)
    if isinstance(raw, str) and raw.strip().isdigit():
        return int(raw.strip())
    sent_at = schedule.get("sentAt")
    if sent_at is not None:
        ts = getattr(sent_at, "timestamp", None)
        if callable(ts):
            try:
                return int(ts() * 1000)
            except Exception:  # noqa: BLE001
                pass
        if isinstance(sent_at, (int, float)) and not isinstance(sent_at, bool):
            return int(sent_at)
    return None


def compute_repeat_due(schedule, now_ms, now_min, interval, max_repeat):
    """재알림 회차(due_round)를 계산한다. 아직 보낼 때가 아니면 None.

    - 실제 1차 발송 시각(sentAtMs/sentAt)이 있으면 그 시각 이후 경과 분으로 계산
      (발송이 지연돼도 1차 발송 직후 같은 실행/직후 실행에 재알림이 튀지 않음)
    - 없으면 예약 시각(now_min - sched_min) 기준
    """
    repeat_count = int(schedule.get("repeatCount") or 0)
    if max_repeat <= 0 or repeat_count >= max_repeat:
        return None
    sent_ms = extract_sent_ms(schedule)
    if sent_ms is not None:
        elapsed_min = (now_ms - sent_ms) // 60000
    else:
        sched_min = hm_to_minutes(schedule.get("time") or "")
        if sched_min is None:
            return None
        elapsed_min = now_min - sched_min
    if elapsed_min < interval:
        return None
    due_round = min(max_repeat, int(elapsed_min) // interval)
    if due_round <= repeat_count:
        return None
    return due_round


def init_firebase():
    """환경 변수의 서비스 계정 JSON으로 firebase-admin 초기화."""
    import firebase_admin
    from firebase_admin import credentials, firestore, messaging

    raw = os.environ.get("FIREBASE_SERVICE_ACCOUNT", "").strip()
    if not raw:
        raise SystemExit(
            "환경변수 FIREBASE_SERVICE_ACCOUNT(서비스 계정 JSON)가 없습니다. "
            "GitHub 저장소 Secrets 에 FIREBASE_SERVICE_ACCOUNT 를 등록하세요."
        )
    try:
        info = json.loads(raw)
    except json.JSONDecodeError as exc:
        raise SystemExit(f"FIREBASE_SERVICE_ACCOUNT 값이 올바른 JSON 이 아닙니다: {exc}")
    cred = credentials.Certificate(info)
    firebase_admin.initialize_app(cred)
    return firestore.client(), firestore, messaging


def write_push_log(db, firestore, payload, suffix=""):
    """push_logs/{date}_{branchId}{suffix} 문서에 발송 결과 기록 (마스터 화면 '발송 로그'에서 조회)."""
    log_id = f"{payload['date']}_{payload['branchId']}{suffix}"
    data = dict(payload)
    data["updatedAt"] = firestore.SERVER_TIMESTAMP
    db.collection("push_logs").document(log_id).set(data)


def fetch_active_vehicles(db, branch_id):
    snaps = list(
        db.collection("vehicles")
        .where("branchId", "==", branch_id)
        .where("active", "==", True)
        .stream()
    )
    return [dict(s.to_dict() or {}, _id=s.id) for s in snaps]


def send_to_tokens(messaging, tokens, title, body, data, channel_id=CHANNEL_ID):
    """(vehicleId, token) 목록으로 푸시 발송. (성공 수, 실패 수, 만료 토큰 vehicleId 목록) 반환."""
    success = 0
    failed = 0
    invalid_vehicle_ids = []
    for vid, token in tokens:
        message = messaging.Message(
            notification=messaging.Notification(title=title, body=body),
            data=data,
            token=token,
            android=messaging.AndroidConfig(
                priority="high",
                notification=messaging.AndroidNotification(
                    title=title,
                    body=body,
                    channel_id=channel_id,
                    sound="default",
                ),
            ),
        )
        try:
            messaging.send(message)
            success += 1
        except messaging.UnregisteredError:
            failed += 1
            invalid_vehicle_ids.append(vid)
        except Exception as exc:  # noqa: BLE001 - 개별 토큰 실패가 전체를 막지 않게 함
            failed += 1
            print(f"    ✗ {vid} 발송 오류: {exc}")
    return success, failed, invalid_vehicle_ids


def clear_invalid_tokens(db, invalid_vehicle_ids):
    for vid in invalid_vehicle_ids:
        db.collection("vehicles").document(vid).update({"fcmToken": None})
        print(f"    · {vid} 만료된 토큰 → fcmToken 삭제")


# ======================= v1.2.21: 재로그인 안내 푸시 =======================
def fetch_relogin_targets(db):
    """reloginNoticePending == True 인 차량(대기열)을 돌려준다. 실패해도 전체발송을 막지 않는다."""
    try:
        snaps = list(db.collection("vehicles").where("reloginNoticePending", "==", True).stream())
    except Exception as exc:  # noqa: BLE001
        print(f"- 재로그인 안내 대기열 조회 실패: {exc}")
        return []
    return [dict(s.to_dict() or {}, _id=s.id) for s in snaps]


def decide_relogin_action(vehicle, has_web_push=False):
    """재로그인 안내 1건 처리 결정 — 'send' | 'clear'.

    - send : isLoggedIn 이 false 이고 · (fcmToken 있음 또는 활성 웹 푸시 구독 있음 · v1.2.28) 이고 ·
             고정 기기(boundDeviceId)가 요청 당시 기기(reloginNoticeDeviceId)와 같거나 비어 있을 때 → 1회 발송
    - clear: 이미 로그인됨 · FCM 토큰도 웹 푸시 구독도 없음 · 새 기기로 고정이 바뀜 · 재시도 한도 초과 → 발송 없이 대기 해제
      (새 기기로 로그인이 끝난 뒤 옛 토큰·옛 구독으로 잘못 쏘는 것을 방지)
    """
    if vehicle.get("isLoggedIn") is True:
        return "clear"
    has_fcm = bool(str(vehicle.get("fcmToken") or "").strip())
    if not has_fcm and not has_web_push:
        return "clear"
    bound = str(vehicle.get("boundDeviceId") or "").strip()
    prev_device = str(vehicle.get("reloginNoticeDeviceId") or "").strip()
    if bound and bound != prev_device:
        return "clear"
    try:
        attempts = int(vehicle.get("reloginNoticeAttempts") or 0)
    except (TypeError, ValueError):
        attempts = 0
    if attempts >= RELOGIN_MAX_ATTEMPTS:
        return "clear"
    return "send"


def process_relogin_notices(db, firestore, messaging, now_ms, date_str, dry_run=False):
    """재로그인 안내 대기 차량에 1회 푸시 발송 후 reloginNoticePending=false 로 해제. 발송 성공 수 반환.

    v1.2.28: FCM(Android) 뿐 아니라 웹 푸시 구독(web_push_subscriptions)이 있는 웹앱 차량에도 발송합니다.
    """
    targets = fetch_relogin_targets(db)
    if not targets:
        print("- 재로그인 안내 대기 차량 없음")
        return 0
    print(f"- 재로그인 안내 대기 {len(targets)}대")
    web_map = fetch_vehicle_web_push_subscriptions(db, [v["_id"] for v in targets])
    sent_total = 0
    time_str = datetime.fromtimestamp(now_ms / 1000, KST).strftime("%H:%M")
    for v in targets:
        vid = v["_id"]
        reason = str(v.get("reloginNoticeReason") or "manual")
        token = v.get("fcmToken")
        web_subs = web_map.get(vid, [])
        if decide_relogin_action(v, has_web_push=bool(web_subs)) != "send":
            print(f"    · {vid}: 발송 불필요 → 대기 해제")
            if not dry_run:
                db.collection("vehicles").document(vid).update(
                    {"reloginNoticePending": False, "updatedAt": firestore.SERVER_TIMESTAMP}
                )
            continue
        if dry_run:
            channels = []
            if str(token or "").strip():
                channels.append(f"FCM {str(token)[:14]}…")
            if web_subs:
                channels.append(f"웹 푸시 {len(web_subs)}건")
            print(f"    · DRY-RUN 재로그인 안내 대상 {vid}: {' + '.join(channels)} (사유 {reason})")
            continue
        data = {
            "type": "relogin",
            "go": "login",
            "url": RELOGIN_CLICK_URL,
            "vehicleId": vid,
        }
        fcm_success, fcm_failed, web_success, web_failed, invalid_vehicle_ids = send_vehicle_channels(
            db, messaging, vid, token, web_subs, RELOGIN_TITLE, RELOGIN_BODY, data,
            channel_id=RELOGIN_CHANNEL_ID, web_tag=f"relogin-{vid}",
        )
        success = fcm_success + web_success
        failed = fcm_failed + web_failed
        if success > 0:
            db.collection("vehicles").document(vid).update(
                {
                    "reloginNoticePending": False,
                    "reloginNoticeSentAt": now_ms,
                    "reloginNoticeAttempts": 0,
                    "updatedAt": firestore.SERVER_TIMESTAMP,
                }
            )
            sent_total += success
        else:
            # 실패: 재시도 횟수 증가 — 한도 초과 또는 만료 토큰이면 대기 해제(무한 재시도 방지)
            try:
                attempts = int(v.get("reloginNoticeAttempts") or 0) + 1
            except (TypeError, ValueError):
                attempts = 1
            patch = {"reloginNoticeAttempts": attempts, "updatedAt": firestore.SERVER_TIMESTAMP}
            if attempts >= RELOGIN_MAX_ATTEMPTS or invalid_vehicle_ids:
                patch["reloginNoticePending"] = False
            db.collection("vehicles").document(vid).update(patch)
        # 발송 로그 (마스터 [발송 로그] 탭)
        db.collection("push_logs").document(f"{date_str}_relogin_{vid}").set(
            {
                "date": date_str,
                "time": time_str,
                "branchId": v.get("branchId") or "",
                "callSign": v.get("callsign") or "",
                "status": "relogin",
                "sentAtMs": now_ms,
                "sentCount": fcm_success,
                "failedCount": fcm_failed,
                "webSentCount": web_success,
                "webFailedCount": web_failed,
                "webTargetCount": len(web_subs),
                "targetCount": 1,
                "note": f"재로그인 안내 ({reason}) · 로그아웃 차량 1회 안내",
                "updatedAt": firestore.SERVER_TIMESTAMP,
            }
        )
        print(
            f"  → {vid} 재로그인 안내: FCM 성공 {fcm_success}건/실패 {fcm_failed}건 · "
            f"웹 푸시 성공 {web_success}건/실패 {web_failed}건 (사유 {reason})"
        )
    return sent_total


# ======================= v1.2.22: 위치(GPS) 켜기 알림 푸시 =======================
def fetch_gps_notice_targets(db):
    """gpsNoticePending == True 인 차량(대기열)을 돌려준다. 실패해도 전체발송을 막지 않는다."""
    try:
        snaps = list(db.collection("vehicles").where("gpsNoticePending", "==", True).stream())
    except Exception as exc:  # noqa: BLE001
        print(f"- GPS 켜기 알림 대기열 조회 실패: {exc}")
        return []
    return [dict(s.to_dict() or {}, _id=s.id) for s in snaps]


def decide_gps_notice_action(vehicle, has_web_push=False):
    """GPS 켜기 알림 1건 처리 결정 — 'send' | 'clear'.

    - send : 위치(GPS)가 꺼져 있고 · (FCM 토큰 + 알림 권한 granted) 또는 활성 웹 푸시 구독(v1.2.28) 이 있고 ·
             재시도 한도 미만
    - clear: 이미 GPS 허용(granted) · FCM 토큰도 웹 푸시 구독도 없음 · 알림 권한 꺼짐(푸시 수신 불가) ·
             재시도 한도 초과 → 발송 없이 대기 해제
    """
    if str(vehicle.get("locationPermission") or "").strip() == "granted":
        return "clear"
    fcm_ok = bool(str(vehicle.get("fcmToken") or "").strip())
    if fcm_ok and str(vehicle.get("notificationPermission") or "").strip() in ("denied", "default"):
        fcm_ok = False
    if not fcm_ok and not has_web_push:
        return "clear"
    try:
        attempts = int(vehicle.get("gpsNoticeAttempts") or 0)
    except (TypeError, ValueError):
        attempts = 0
    if attempts >= GPS_NOTICE_MAX_ATTEMPTS:
        return "clear"
    return "send"


def process_gps_notices(db, firestore, messaging, now_ms, date_str, dry_run=False):
    """위치(GPS) 켜기 알림 대기 차량에 1회 푸시 발송 후 gpsNoticePending=false 로 해제. 발송 성공 수 반환.

    v1.2.28: FCM(Android) 뿐 아니라 웹 푸시 구독(web_push_subscriptions)이 있는 웹앱 차량에도 발송합니다.
    """
    targets = fetch_gps_notice_targets(db)
    if not targets:
        print("- GPS 켜기 알림 대기 차량 없음")
        return 0
    print(f"- GPS 켜기 알림 대기 {len(targets)}대")
    web_map = fetch_vehicle_web_push_subscriptions(db, [v["_id"] for v in targets])
    sent_total = 0
    time_str = datetime.fromtimestamp(now_ms / 1000, KST).strftime("%H:%M")
    for v in targets:
        vid = v["_id"]
        token = v.get("fcmToken")
        web_subs = web_map.get(vid, [])
        if decide_gps_notice_action(v, has_web_push=bool(web_subs)) != "send":
            print(f"    · {vid}: 발송 불필요 → 대기 해제")
            if not dry_run:
                db.collection("vehicles").document(vid).update(
                    {"gpsNoticePending": False, "updatedAt": firestore.SERVER_TIMESTAMP}
                )
            continue
        if dry_run:
            channels = []
            if str(token or "").strip():
                channels.append(f"FCM {str(token)[:14]}…")
            if web_subs:
                channels.append(f"웹 푸시 {len(web_subs)}건")
            print(f"    · DRY-RUN GPS 켜기 알림 대상 {vid}: {' + '.join(channels)}")
            continue
        data = {
            "type": "gps_notice",
            "url": GPS_NOTICE_CLICK_URL,
            "vehicleId": vid,
        }
        fcm_success, fcm_failed, web_success, web_failed, invalid_vehicle_ids = send_vehicle_channels(
            db, messaging, vid, token, web_subs, GPS_NOTICE_TITLE, GPS_NOTICE_BODY, data,
            channel_id=GPS_NOTICE_CHANNEL_ID, web_tag=f"gps-{vid}",
        )
        success = fcm_success + web_success
        failed = fcm_failed + web_failed
        if success > 0:
            db.collection("vehicles").document(vid).update(
                {
                    "gpsNoticePending": False,
                    "gpsNoticeSentAt": now_ms,
                    "gpsNoticeAttempts": 0,
                    "updatedAt": firestore.SERVER_TIMESTAMP,
                }
            )
            sent_total += success
        else:
            # 실패: 재시도 횟수 증가 — 한도 초과 또는 만료 토큰이면 대기 해제(무한 재시도 방지)
            try:
                attempts = int(v.get("gpsNoticeAttempts") or 0) + 1
            except (TypeError, ValueError):
                attempts = 1
            patch = {"gpsNoticeAttempts": attempts, "updatedAt": firestore.SERVER_TIMESTAMP}
            if attempts >= GPS_NOTICE_MAX_ATTEMPTS or invalid_vehicle_ids:
                patch["gpsNoticePending"] = False
            db.collection("vehicles").document(vid).update(patch)
        # 발송 로그 (마스터 [발송 로그] 탭)
        db.collection("push_logs").document(f"{date_str}_gps_{vid}").set(
            {
                "date": date_str,
                "time": time_str,
                "branchId": v.get("branchId") or "",
                "callSign": v.get("callsign") or "",
                "status": "gps_notice",
                "sentAtMs": now_ms,
                "sentCount": fcm_success,
                "failedCount": fcm_failed,
                "webSentCount": web_success,
                "webFailedCount": web_failed,
                "webTargetCount": len(web_subs),
                "targetCount": 1,
                "note": "위치(GPS) 허용 요청 · GPS 꺼짐 차량 1회 안내",
                "updatedAt": firestore.SERVER_TIMESTAMP,
            }
        )
        print(
            f"  → {vid} GPS 켜기 알림: FCM 성공 {fcm_success}건/실패 {fcm_failed}건 · "
            f"웹 푸시 성공 {web_success}건/실패 {web_failed}건"
        )
    return sent_total


# ======================= v1.2.23: 구버전 차량 업데이트 안내 푸시 (버전당 최대 5회 · 1시간 간격) =======================
def fetch_release_state(db):
    """system_config/app_release 에서 (latestVersionName, lastUpdateNoticeAtMs) 를 한 번에 읽는다.

    v1.2.35: lastUpdateNoticeAtMs — 업데이트 안내를 마지막으로 보낸 전역 시각(ms).
    버전이 바뀌어도 같은 차량이 1시간 안에 두 번 받지 않도록 전역 1시간 쿨타임의 기준이 된다.
    """
    try:
        snap = db.collection("system_config").document("app_release").get()
    except Exception as exc:  # noqa: BLE001
        print(f"- 최신 버전 조회 실패: {exc}")
        return "", 0
    if not getattr(snap, "exists", False):
        return "", 0
    data = snap.to_dict() or {}
    version = str(data.get("latestVersionName") or "").strip()
    try:
        last_global = int(data.get("lastUpdateNoticeAtMs") or 0)
    except (TypeError, ValueError):
        last_global = 0
    return version, max(0, last_global)


def fetch_latest_release_version(db):
    """system_config/app_release.latestVersionName — 없으면 빈 문자열."""
    return fetch_release_state(db)[0]


def fetch_all_vehicles(db):
    """업데이트 안내 대상 차량 전체(소수) — 필터 없이 조회 후 파이썬에서 판단."""
    try:
        snaps = list(db.collection("vehicles").stream())
    except Exception as exc:  # noqa: BLE001
        print(f"- 차량 목록 조회 실패: {exc}")
        return []
    return [dict(s.to_dict() or {}, _id=s.id) for s in snaps]


def update_notice_state(vehicle, latest_version, global_last_ms=0):
    """(count, lastSentAt) — 저장된 버전이 최신 버전과 다르면 새 버전이므로 0부터 다시 시작.

    v1.2.35: 버전이 바뀐 직후에도 전역 마지막 발송 시각(system_config/app_release.lastUpdateNoticeAtMs)에서
    60분이 지나지 않았으면 발송하지 않도록 last 를 전역 시각과 비교한다(같은 차량이 15분 만에 두 번 받는 문제 해결).
    """
    try:
        global_last = max(0, int(global_last_ms or 0))
    except (TypeError, ValueError):
        global_last = 0
    saved_version = str(vehicle.get("updateNoticeVersion") or "").strip()
    if saved_version != latest_version:
        return 0, global_last
    try:
        count = int(vehicle.get("updateNoticeCount") or 0)
    except (TypeError, ValueError):
        count = 0
    try:
        last = int(vehicle.get("updateNoticeLastSentAt") or 0)
    except (TypeError, ValueError):
        last = 0
    return max(0, count), max(max(0, last), global_last)


def decide_update_notice_channels(vehicle, latest_version, now_ms, web_subs=None, global_last_ms=0):
    """업데이트 안내 1건의 채널별 발송 여부 (v1.2.28). None 이면 건너뜀.

    반환: {"app_version": str, "fcm": bool, "web": [구독...], "next_count": int} 또는 None
    - skip: appVersion == latest(최신으로 접속 완료) · 이번 버전에서 이미 5회 발송 · 마지막 발송 후 1시간 미경과
    - FCM: fcmToken 있음 + 알림 권한 granted (기존 동작 그대로)
    - 웹 푸시(v1.2.28): 활성 web_push_subscriptions 가 있으면 fcmToken·알림 권한 필드가 없어도 발송
      (웹앱 PWA 구독은 알림을 허용해야 만들어지므로 살아 있는 구독 자체가 수신 가능 표시)
    - 두 채널 모두 없으면 skip
    """
    if not latest_version:
        return None
    app_version = str(vehicle.get("appVersion") or "").strip()
    if app_version == latest_version:
        return None
    count, last = update_notice_state(vehicle, latest_version, global_last_ms)
    if count >= UPDATE_NOTICE_MAX_COUNT:
        return None
    if last > 0 and (now_ms - last) < UPDATE_NOTICE_INTERVAL_MS:
        return None
    fcm_ok = bool(str(vehicle.get("fcmToken") or "").strip()) and str(vehicle.get("notificationPermission") or "").strip() == "granted"
    web = [s for s in (web_subs or []) if usable_web_push_sub(s)]
    if not fcm_ok and not web:
        return None
    return {"app_version": app_version, "fcm": fcm_ok, "web": web, "next_count": count + 1}


def decide_update_notice(vehicle, latest_version, now_ms, web_subs=None, global_last_ms=0):
    """업데이트 안내 1건 처리 결정 — 'send' | 'skip'.

    - skip: appVersion == latest(최신으로 접속 완료) · fcmToken 없음 · 알림 권한 granted 아님 ·
            이번 버전에서 이미 5회 발송 · 마지막 발송 후 1시간 미경과(전역 쿨타임 포함)
    - send: 그 밖의 구버전(appVersion 없음 포함) 차량 — v1.2.28: web_subs(활성 웹 푸시 구독)를 넘기면
            fcmToken 이 없어도 웹 push 로 발송 대상
    """
    return "send" if decide_update_notice_channels(vehicle, latest_version, now_ms, web_subs, global_last_ms) else "skip"


def is_update_candidate(vehicle, latest_version, now_ms, global_last_ms=0):
    """v1.2.30: 웹 푸시 구독을 조회할 가치가 있는 차량인지 (채널 확인 전 단계).

    - appVersion != latest · 이번 버전 5회 미만 · 마지막 발송 후 1시간 경과.
    - 이 후보가 없으면 웹 푸시 구독을 전혀 조회하지 않는다(읽기 0).
    """
    if not latest_version:
        return False
    if str(vehicle.get("appVersion") or "").strip() == latest_version:
        return False
    count, last = update_notice_state(vehicle, latest_version, global_last_ms)
    if count >= UPDATE_NOTICE_MAX_COUNT:
        return False
    if last > 0 and (now_ms - last) < UPDATE_NOTICE_INTERVAL_MS:
        return False
    return True


def process_update_notices(db, firestore, messaging, now_ms, date_str, dry_run=False):
    """구버전 차량에 새 버전 안내 푸시(최소 1시간 간격 · 버전당 최대 5회). 발송 성공 수 반환.

    v1.2.28: FCM(Android) 뿐 아니라 웹 푸시 구독(web_push_subscriptions)이 있는 웹앱 차량에도 발송합니다.
    v1.2.30: 웹 푸시 구독은 후보 차량(구버전 + 발송 여유)이 있을 때만 그 차량들만 조회합니다.
    """
    latest, global_last_ms = fetch_release_state(db)
    if not latest:
        print("- 최신 버전 정보 없음 → 업데이트 안내 건너뜀")
        return 0
    if global_last_ms > 0 and (now_ms - global_last_ms) < UPDATE_NOTICE_INTERVAL_MS:
        print("- 업데이트 안내 전역 1시간 쿨타임 중 → 건너뜀")
        return 0
    vehicles = fetch_all_vehicles(db)
    candidate_ids = [v["_id"] for v in vehicles if is_update_candidate(v, latest, now_ms, global_last_ms)]
    web_map = fetch_vehicle_web_push_subscriptions(db, candidate_ids) if candidate_ids else {}
    targets = []
    for v in vehicles:
        ch = decide_update_notice_channels(v, latest, now_ms, web_map.get(v["_id"], []), global_last_ms)
        if ch is not None:
            targets.append((v, ch))
    if not targets:
        print(f"- 업데이트 안내 대상 없음 (최신 v{latest})")
        return 0
    print(f"- 업데이트 안내 대상 {len(targets)}대 (최신 v{latest} · 최대 {UPDATE_NOTICE_MAX_COUNT}회 · 1시간 간격)")
    sent_total = 0
    time_str = datetime.fromtimestamp(now_ms / 1000, KST).strftime("%H:%M")
    for v, ch in targets:
        vid = v["_id"]
        token = v.get("fcmToken") if ch["fcm"] else None
        web_subs = ch["web"]
        app_version = ch["app_version"] or "미확인"
        next_count = ch["next_count"]
        if dry_run:
            channels = []
            if ch["fcm"]:
                channels.append("FCM")
            if web_subs:
                channels.append(f"웹 푸시 {len(web_subs)}건")
            print(
                f"    · DRY-RUN 업데이트 안내 대상 {vid} (v{app_version} → v{latest}, "
                f"{next_count}/{UPDATE_NOTICE_MAX_COUNT}회 · {' + '.join(channels)})"
            )
            continue
        data = {
            "type": "update_notice",
            "version": latest,
            "go": "update",
            "url": UPDATE_NOTICE_CLICK_URL,
            "vehicleId": vid,
        }
        fcm_success, fcm_failed, web_success, web_failed, _invalid = send_vehicle_channels(
            db, messaging, vid, token, web_subs, update_notice_title(latest), UPDATE_NOTICE_BODY, data,
            channel_id=UPDATE_NOTICE_CHANNEL_ID, web_tag=f"update-{vid}-{latest}",
        )
        success = fcm_success + web_success
        failed = fcm_failed + web_failed
        if success > 0:
            db.collection("vehicles").document(vid).update(
                {
                    "updateNoticeVersion": latest,
                    "updateNoticeCount": next_count,
                    "updateNoticeLastSentAt": now_ms,
                    "updatedAt": firestore.SERVER_TIMESTAMP,
                }
            )
            # v1.2.35: 전역 1시간 쿨타임 기준 시각 — 같은 실행에서 보낸 여러 대가 같은 시각으로 기록된다
            try:
                db.collection("system_config").document("app_release").update(
                    {"lastUpdateNoticeAtMs": now_ms, "updatedAt": firestore.SERVER_TIMESTAMP}
                )
            except Exception as exc:  # noqa: BLE001
                print(f"  ! 전역 업데이트 안내 시각 기록 실패: {exc}")
            sent_total += success
            print(
                f"  → {vid} 업데이트 안내(v{app_version} → v{latest}) {next_count}/{UPDATE_NOTICE_MAX_COUNT}회: "
                f"FCM 성공 {fcm_success}건/실패 {fcm_failed}건 · 웹 푸시 성공 {web_success}건/실패 {web_failed}건"
            )
            try:
                db.collection("push_logs").document(f"{date_str}_update_{vid}").set(
                    {
                        "date": date_str,
                        "time": time_str,
                        "branchId": v.get("branchId") or "",
                        "callsign": v.get("callsign") or "",
                        "status": "update_notice",
                        "sentAtMs": now_ms,
                        "sentCount": fcm_success,
                        "failedCount": fcm_failed,
                        "webSentCount": web_success,
                        "webFailedCount": web_failed,
                        "webTargetCount": len(web_subs),
                        "targetCount": 1 if ch["fcm"] else 0,
                        "note": f"업데이트 안내 v{latest} ({next_count}/{UPDATE_NOTICE_MAX_COUNT}회 · 차량 v{app_version})",
                        "updatedAt": firestore.SERVER_TIMESTAMP,
                    }
                )
            except Exception:  # noqa: BLE001
                pass
        else:
            print(f"  ✗ {vid} 업데이트 안내 발송 실패 (성공 0/실패 {failed}) — 다음 실행에서 재시도")
    return sent_total


# ======================= v1.2.31: 관리자 수동 업데이트 알림 (즉시 1회) =======================
def fetch_manual_update_targets(db):
    """manualUpdateNoticePending == True 인 차량(관리자 수동 요청 대기열)을 돌려준다."""
    try:
        snaps = list(db.collection("vehicles").where("manualUpdateNoticePending", "==", True).stream())
    except Exception as exc:  # noqa: BLE001
        print(f"- 수동 업데이트 알림 대기열 조회 실패: {exc}")
        return []
    return [dict(s.to_dict() or {}, _id=s.id) for s in snaps]


def manual_update_channels(vehicle, web_subs=None):
    """수동 업데이트 알림 발송 채널 — FCM 토큰이 있으면 FCM, 활성 웹 푸시 구독이 있으면 웹 푸시를 함께 쓴다."""
    fcm_ok = bool(str(vehicle.get("fcmToken") or "").strip())
    web = [s for s in (web_subs or []) if usable_web_push_sub(s)]
    return fcm_ok, web


def process_manual_update_notices(db, firestore, messaging, now_ms, date_str, dry_run=False):
    """관리자가 수동으로 요청한 구버전 차량 업데이트 알림을 즉시 1회 발송하고 대기 해제. 발송 성공 수 반환.

    - 매 실행(5분 경계와 무관) 대기열을 확인한다. 대기 차량이 없으면 쿼리 1 read 로 끝난다.
    - 이미 최신 버전(appVersion == latestVersionName) · 수신 채널 없음 → 대기만 해제.
    - 자동 업데이트 안내(1시간 간격 최대 5회)는 그대로 유지하되, 수동 발송 성공 시
      updateNoticeVersion/updateNoticeLastSentAt 를 함께 기록해 곧바로 자동 안내가 겹치지 않게 한다(횟수는 늘리지 않음).
    - 발송 실패 시 최대 MANUAL_UPDATE_NOTICE_MAX_ATTEMPTS 회까지 재시도 후 대기 해제.
    """
    targets = fetch_manual_update_targets(db)
    if not targets:
        print("- 수동 업데이트 알림 대기 차량 없음")
        return 0
    print(f"- 수동 업데이트 알림 대기 {len(targets)}대")
    latest = fetch_latest_release_version(db)
    if not latest:
        print("- 최신 버전 정보 없음 → 수동 업데이트 알림 보류(대기 유지)")
        return 0
    web_map = fetch_vehicle_web_push_subscriptions(db, [v["_id"] for v in targets])
    sent_total = 0
    time_str = datetime.fromtimestamp(now_ms / 1000, KST).strftime("%H:%M")
    for v in targets:
        vid = v["_id"]
        app_version = str(v.get("appVersion") or "").strip()
        requested_by = str(v.get("manualUpdateNoticeRequestedBy") or "").strip()
        token = v.get("fcmToken")
        web_subs = web_map.get(vid, [])
        fcm_ok, web = manual_update_channels(v, web_subs)
        if app_version == latest:
            print(f"    · {vid}: 이미 최신 버전(v{latest}) → 수동 요청 해제")
            if not dry_run:
                db.collection("vehicles").document(vid).update(
                    {
                        "manualUpdateNoticePending": False,
                        "manualUpdateNoticeResult": "already_latest",
                        "updatedAt": firestore.SERVER_TIMESTAMP,
                    }
                )
            continue
        if not fcm_ok and not web:
            print(f"    · {vid}: FCM 토큰·웹 푸시 구독 없음 → 수동 요청 해제(발송 불가)")
            if not dry_run:
                db.collection("vehicles").document(vid).update(
                    {
                        "manualUpdateNoticePending": False,
                        "manualUpdateNoticeResult": "no_channel",
                        "updatedAt": firestore.SERVER_TIMESTAMP,
                    }
                )
                try:
                    db.collection("push_logs").document(f"{date_str}_update_manual_{vid}").set(
                        {
                            "date": date_str,
                            "time": time_str,
                            "branchId": v.get("branchId") or "",
                            "callsign": v.get("callsign") or "",
                            "status": "update_notice",
                            "sentAtMs": now_ms,
                            "sentCount": 0,
                            "failedCount": 0,
                            "webSentCount": 0,
                            "webFailedCount": 0,
                            "webTargetCount": 0,
                            "targetCount": 0,
                            "note": f"수동 업데이트 요청 v{latest} — 수신 채널 없음(차량 v{app_version or '미확인'})",
                            "updatedAt": firestore.SERVER_TIMESTAMP,
                        }
                    )
                except Exception:  # noqa: BLE001
                    pass
            continue
        if dry_run:
            channels = []
            if fcm_ok:
                channels.append(f"FCM {str(token)[:14]}…")
            if web:
                channels.append(f"웹 푸시 {len(web)}건")
            print(
                f"    · DRY-RUN 수동 업데이트 알림 대상 {vid} (v{app_version or '미확인'} → v{latest} · "
                f"{' + '.join(channels)} · 요청 {requested_by or '-'})"
            )
            continue
        data = {
            "type": "update_notice",
            "version": latest,
            "go": "update",
            "url": UPDATE_NOTICE_CLICK_URL,
            "vehicleId": vid,
            "manual": "1",
        }
        fcm_success, fcm_failed, web_success, web_failed, invalid_vehicle_ids = send_vehicle_channels(
            db, messaging, vid, token if fcm_ok else None, web, manual_update_notice_title(latest), MANUAL_UPDATE_NOTICE_BODY, data,
            channel_id=UPDATE_NOTICE_CHANNEL_ID, web_tag=f"update-manual-{vid}-{latest}",
        )
        success = fcm_success + web_success
        failed = fcm_failed + web_failed
        if success > 0:
            saved_version = str(v.get("updateNoticeVersion") or "").strip()
            try:
                auto_count = int(v.get("updateNoticeCount") or 0) if saved_version == latest else 0
            except (TypeError, ValueError):
                auto_count = 0
            db.collection("vehicles").document(vid).update(
                {
                    "manualUpdateNoticePending": False,
                    "manualUpdateNoticeSentAtMs": now_ms,
                    "manualUpdateNoticeTargetVersion": latest,
                    "manualUpdateNoticeResult": "sent",
                    "manualUpdateNoticeAttempts": 0,
                    "updateNoticeVersion": latest,
                    "updateNoticeCount": max(0, auto_count),
                    "updateNoticeLastSentAt": now_ms,
                    "updatedAt": firestore.SERVER_TIMESTAMP,
                }
            )
            sent_total += success
            print(
                f"  → {vid} 수동 업데이트 알림(v{app_version or '미확인'} → v{latest}): "
                f"FCM 성공 {fcm_success}건/실패 {fcm_failed}건 · 웹 푸시 성공 {web_success}건/실패 {web_failed}건"
                + (f" · 요청 {requested_by}" if requested_by else "")
            )
            try:
                db.collection("push_logs").document(f"{date_str}_update_manual_{vid}").set(
                    {
                        "date": date_str,
                        "time": time_str,
                        "branchId": v.get("branchId") or "",
                        "callsign": v.get("callsign") or "",
                        "status": "update_notice",
                        "sentAtMs": now_ms,
                        "sentCount": fcm_success,
                        "failedCount": fcm_failed,
                        "webSentCount": web_success,
                        "webFailedCount": web_failed,
                        "webTargetCount": len(web),
                        "targetCount": 1 if fcm_ok else 0,
                        "note": f"수동 업데이트 요청 v{latest} (요청 {requested_by or '-'} · 차량 v{app_version or '미확인'})",
                        "updatedAt": firestore.SERVER_TIMESTAMP,
                    }
                )
            except Exception:  # noqa: BLE001
                pass
        else:
            try:
                attempts = int(v.get("manualUpdateNoticeAttempts") or 0) + 1
            except (TypeError, ValueError):
                attempts = 1
            patch = {"manualUpdateNoticeAttempts": attempts, "updatedAt": firestore.SERVER_TIMESTAMP}
            if attempts >= MANUAL_UPDATE_NOTICE_MAX_ATTEMPTS or invalid_vehicle_ids:
                patch["manualUpdateNoticePending"] = False
                patch["manualUpdateNoticeResult"] = "failed"
            db.collection("vehicles").document(vid).update(patch)
            print(f"  ✗ {vid} 수동 업데이트 알림 발송 실패 (성공 0/실패 {failed}, 시도 {attempts}/{MANUAL_UPDATE_NOTICE_MAX_ATTEMPTS})")
            try:
                db.collection("push_logs").document(f"{date_str}_update_manual_{vid}").set(
                    {
                        "date": date_str,
                        "time": time_str,
                        "branchId": v.get("branchId") or "",
                        "callsign": v.get("callsign") or "",
                        "status": "update_notice",
                        "sentAtMs": now_ms,
                        "sentCount": fcm_success,
                        "failedCount": fcm_failed,
                        "webSentCount": web_success,
                        "webFailedCount": web_failed,
                        "webTargetCount": len(web),
                        "targetCount": 1 if fcm_ok else 0,
                        "note": f"수동 업데이트 요청 v{latest} 실패 {attempts}/{MANUAL_UPDATE_NOTICE_MAX_ATTEMPTS} (차량 v{app_version or '미확인'})",
                        "updatedAt": firestore.SERVER_TIMESTAMP,
                    }
                )
            except Exception:  # noqa: BLE001
                pass
    return sent_total


# ======================= v1.2.23: 긴급 안전 메시지 반복 푸시 (3분 · 최대 10회 · 확인 시 중단) =======================
def summarize_urgent_body(body_text, limit=URGENT_BODY_SUMMARY_LIMIT):
    """긴급 메시지 본문을 푸시 한 줄 요약으로 — 공백 정리 + limit 자 초과 시 …"""
    s = " ".join(str(body_text or "").split())
    if len(s) <= limit:
        return s
    return s[: max(1, limit - 1)].rstrip() + "…"


def urgent_ack_hint(message):
    """v1.2.24: 확인 방식별 푸시 본문 끝 안내 — ackMode == "button" 이면 버튼 확인, 아니면 문구 입력."""
    mode = str((message or {}).get("ackMode") or "text").strip().lower()
    return URGENT_ACK_HINT_BUTTON if mode == "button" else URGENT_ACK_HINT


def build_urgent_push_text(message, round_no, max_sends):
    """긴급 푸시 제목/본문 — 제목: 🚨 긴급 안전 메시지 (n/10회), 본문: 문구 요약 + 확인 방식별 안내(버튼/문구 입력)."""
    summary = summarize_urgent_body(message.get("body") or "")
    hint = urgent_ack_hint(message)
    title = f"{URGENT_TITLE_PREFIX} ({round_no}/{max_sends}회)"
    body = f"{summary} · {hint}" if summary else f"{APP_NAME} 긴급 안전 메시지 · {hint}"
    return title, body


def fetch_active_urgent_messages(db):
    """deleted != true 인 긴급 메시지 — 실패해도 전체 스케줄러를 막지 않는다."""
    try:
        snaps = list(db.collection("urgent_messages").where("deleted", "==", False).stream())
    except Exception as exc:  # noqa: BLE001
        print(f"- 긴급 메시지 조회 실패: {exc}")
        return []
    return [dict(s.to_dict() or {}, _id=s.id) for s in snaps]


def urgent_target_state(target):
    """대상 차량 상태(맵) 정규화 — 없으면 status pending·sendCount 0."""
    t = target if isinstance(target, dict) else {}
    status = str(t.get("status") or "pending")
    try:
        send_count = int(t.get("sendCount") or 0)
    except (TypeError, ValueError):
        send_count = 0
    try:
        last_sent = int(t.get("lastSentAt") or 0)
    except (TypeError, ValueError):
        last_sent = 0
    return status, max(0, send_count), max(0, last_sent)


def decide_urgent_send(target, now_ms, max_sends, interval_ms):
    """긴급 메시지 1대 처리 결정 — 'send' | 'skip'.

    - skip: 확인 완료(acked) · 최대 발송 횟수 도달 · 마지막 발송 후 interval(기본 3분) 미경과
    """
    status, send_count, last_sent = urgent_target_state(target)
    if status == "acked":
        return "skip"
    if send_count >= max_sends:
        return "skip"
    if last_sent > 0 and (now_ms - last_sent) < interval_ms:
        return "skip"
    return "send"


def process_urgent_messages(db, firestore, messaging, now_ms, date_str, dry_run=False):
    """미확인 긴급 메시지를 대상 차량에 반복 푸시(기본 3분 간격 · 최대 10회). 발송 성공 수 반환."""
    messages = fetch_active_urgent_messages(db)
    if not messages:
        print("- 긴급 메시지 없음")
        return 0
    sent_total = 0
    for msg in messages:
        msg_id = msg["_id"]
        if msg.get("deleted") is True:
            continue
        targets = msg.get("targets") if isinstance(msg.get("targets"), dict) else {}
        target_ids = msg.get("targetVehicleIds") if isinstance(msg.get("targetVehicleIds"), list) else []
        ids = []
        for vid in list(target_ids) + list(targets.keys()):
            if isinstance(vid, str) and vid.strip() and vid.strip() not in ids:
                ids.append(vid.strip())
        try:
            max_sends = int(msg.get("maxSends") or DEFAULT_URGENT_MAX_SENDS)
        except (TypeError, ValueError):
            max_sends = DEFAULT_URGENT_MAX_SENDS
        try:
            interval_ms = int(msg.get("intervalMs") or DEFAULT_URGENT_INTERVAL_MS)
        except (TypeError, ValueError):
            interval_ms = DEFAULT_URGENT_INTERVAL_MS
        due_ids = [vid for vid in ids if decide_urgent_send(targets.get(vid), now_ms, max_sends, interval_ms) == "send"]
        if not due_ids:
            print(f"- 긴급 [{msg_id}] 발송 대상 없음 (확인 완료·최대 횟수·간격 대기)")
            continue
        print(f"- 긴급 [{msg_id}] 발송 대상 {len(due_ids)}대 / 전체 {len(ids)}대 (최대 {max_sends}회 · {interval_ms // 1000}초 간격)")
        # v1.2.28: 대상 차량들의 활성 웹 푸시 구독을 한 번에 조회 — fcmToken 없는 웹앱 차량에도 발송
        web_map = fetch_vehicle_web_push_subscriptions(db, due_ids)
        for vid in due_ids:
            _status, send_count, _last = urgent_target_state(targets.get(vid))
            round_no = send_count + 1
            snap = db.collection("vehicles").document(vid).get()
            vehicle = (snap.to_dict() or {}) if getattr(snap, "exists", False) else {}
            token = vehicle.get("fcmToken")
            has_token = bool(str(token or "").strip())
            web_subs = web_map.get(vid, [])
            if not has_token and not web_subs:
                print(f"    · {vid}: fcmToken·웹 푸시 구독 없음 → 건너뜀")
                continue
            title, body = build_urgent_push_text(msg, round_no, max_sends)
            if dry_run:
                channels = []
                if has_token:
                    channels.append("FCM")
                if web_subs:
                    channels.append(f"웹 푸시 {len(web_subs)}건")
                print(f"    · DRY-RUN 긴급 대상 {vid}: {round_no}/{max_sends}회 · {' + '.join(channels)} · {title}")
                continue
            data = {
                "type": "urgent_message",
                "msgId": msg_id,
                "round": str(round_no),
                "go": "urgent",
                "url": URGENT_CLICK_URL,
            }
            fcm_success, fcm_failed, web_success, web_failed, _invalid = send_vehicle_channels(
                db, messaging, vid, token if has_token else None, web_subs, title, body, data,
                channel_id=URGENT_CHANNEL_ID, web_tag=f"urgent-{msg_id}-{round_no}",
            )
            success = fcm_success + web_success
            failed = fcm_failed + web_failed
            if success > 0:
                db.collection("urgent_messages").document(msg_id).update(
                    {
                        f"targets.{vid}.sendCount": round_no,
                        f"targets.{vid}.lastSentAt": now_ms,
                        "updatedAt": firestore.SERVER_TIMESTAMP,
                    }
                )
                # 같은 실행에서 같은 차량에 중복 발송되지 않도록 메모리 상태도 갱신
                cur = targets.get(vid) if isinstance(targets.get(vid), dict) else {}
                cur = dict(cur or {})
                cur["sendCount"] = round_no
                cur["lastSentAt"] = now_ms
                targets[vid] = cur
                sent_total += success
                print(
                    f"  → {vid} 긴급 {round_no}/{max_sends}회: FCM 성공 {fcm_success}건/실패 {fcm_failed}건 · "
                    f"웹 푸시 성공 {web_success}건/실패 {web_failed}건 · {title}"
                )
            else:
                print(f"  ✗ {vid} 긴급 {round_no}/{max_sends}회 발송 실패 (성공 0/실패 {failed}) — 다음 실행에서 재시도")
    return sent_total


# ======================= 웹 푸시 (PWA · Web Push · VAPID) =======================

def fetch_web_push_subscribers(db, branch_id, vehicle_ids, include_managers=True):
    """활성 웹 푸시 구독자(web_push_subscriptions) 조회.

    - role == 'vehicle'  : 해당 지사 + vehicle_ids(활성/미제출 차량) 에 포함된 차량 구독
    - role == 'branch_manager': 해당 지사 소팀장 구독(include_managers=True 일 때)
    """
    try:
        # v1.2.30: 전체 active 스캔 제거 — 이 지사(branchId ==) 구독만 조회 (등가 필터 2개 · 인덱스 병합)
        snaps = list(
            db.collection("web_push_subscriptions")
            .where("active", "==", True)
            .where("branchId", "==", branch_id)
            .stream()
        )
    except Exception as exc:  # noqa: BLE001
        print(f"    · 웹 푸시 구독 조회 실패: {exc}")
        return []
    vids = set(vehicle_ids or [])
    out = []
    for s in snaps:
        d = dict(s.to_dict() or {}, _id=s.id)
        if d.get("branchId") != branch_id:
            continue
        role = d.get("role")
        if role == "vehicle" and d.get("vehicleId") in vids:
            out.append(d)
        elif role == "branch_manager" and include_managers:
            out.append(d)
    return out


def send_vehicle_channels(db, messaging, vid, token, web_subs, title, body, data, channel_id=CHANNEL_ID, web_tag=""):
    """차량 1대에 FCM(토큰 있으면) + 웹 푸시(활성 구독 있으면)를 동시에 발송 (v1.2.28).

    반환: (fcm_success, fcm_failed, web_success, web_failed, invalid_vehicle_ids)
    - 만료된 FCM 토큰은 fcmToken 삭제, 만료된 웹 푸시 구독(404/410)은 active=false 처리.
    - 웹 푸시에는 data.url(있으면)을 payload.url 로도 실어 서비스워커가 그 주소로 엽니다.
    """
    token = str(token or "").strip()
    fcm_success = fcm_failed = 0
    invalid_ids = []
    if token:
        fcm_success, fcm_failed, invalid_ids = send_to_tokens(
            messaging, [(vid, token)], title, body, data, channel_id=channel_id
        )
        if invalid_ids:
            clear_invalid_tokens(db, invalid_ids)
    web_success = web_failed = 0
    if web_subs:
        web_success, web_failed, expired = send_web_pushes(
            web_subs, title, body, data, tag=web_tag, url=data.get("url")
        )
        if expired:
            deactivate_web_push_subscriptions(db, expired)
    return fcm_success, fcm_failed, web_success, web_failed, invalid_ids


def usable_web_push_sub(sub):
    """발송 가능한 웹 푸시 구독 문서인지 — endpoint·p256dh·auth 가 모두 있어야 발송됩니다."""
    return (
        isinstance(sub, dict)
        and bool(str(sub.get("endpoint") or "").strip())
        and bool(str(sub.get("p256dh") or "").strip())
        and bool(str(sub.get("auth") or "").strip())
    )


def fetch_vehicle_web_push_subscriptions(db, vehicle_ids=None):
    """활성 웹 푸시 구독(role == 'vehicle')을 vehicleId 기준 dict 로 묶어 돌려준다 (v1.2.28).

    - 1차·재알림은 지사 단위 fetch_web_push_subscribers 를 쓰고, 재로그인·GPS·긴급·업데이트 안내는
      차량 1대 단위로 발송하므로 vehicleId 로 바로 찾는다(차량 문서에 branchId 가 비어 있어도 동작).
    - vehicle_ids 를 넘기면 그 차량들만 본다.
    - 발송 키(endpoint·p256dh·auth)가 없는 구독은 제외한다.
    - v1.2.30: vehicle_ids 가 있으면 전체 active 스캔 대신 차량별 (active == True · vehicleId == vid) 조회만 한다.
      (대상이 없으면 조회문도 0개 → reads 0. 대입 차량이 없을 때 매분 전체 스캔하던 부담 제거)
    """
    wanted = sorted(set(vehicle_ids)) if vehicle_ids is not None else None
    if wanted is not None and not wanted:
        return {}
    raws = []
    if wanted is None:
        try:
            raws = list(db.collection("web_push_subscriptions").where("active", "==", True).stream())
        except Exception as exc:  # noqa: BLE001
            print(f"    · 웹 푸시 구독 조회 실패: {exc}")
            return {}
    else:
        coll = db.collection("web_push_subscriptions").where("active", "==", True)
        for vid in wanted:
            try:
                raws.extend(coll.where("vehicleId", "==", vid).stream())
            except Exception as exc:  # noqa: BLE001
                print(f"    · 웹 푸시 구독 조회 실패({vid}): {exc}")
    out = {}
    for s in raws:
        d = dict(s.to_dict() or {}, _id=s.id)
        if str(d.get("role") or "").strip() != "vehicle":
            continue
        vid = str(d.get("vehicleId") or "").strip()
        if not vid or (wanted is not None and vid not in wanted):
            continue
        if not usable_web_push_sub(d):
            continue
        out.setdefault(vid, []).append(d)
    return out


def send_web_pushes(subscriptions, title, body, data, tag, url=None):
    """pywebpush 로 웹 푸시 발송. (성공 수, 실패 수, 만료(404/410) 구독 doc id 목록) 반환.

    v1.2.25: url 을 넘기면 payload.url 로 실어 보내 서비스워커가 그 주소로 엽니다(중대재해 알림 → ?go=disaster).
    """
    if not subscriptions:
        return 0, 0, []
    raw_key = os.environ.get("VAPID_PRIVATE_KEY", "").strip()
    raw_subject = os.environ.get("VAPID_SUBJECT", "").strip()
    # pywebpush 일부 버전은 https:// URL 대신 mailto: 형식을 요구하거나 claims dict를 변조함
    if raw_subject.startswith("mailto:"):
        subject = raw_subject
    else:
        subject = "mailto:honam-safety-on@users.noreply.github.com"
    if not raw_key:
        print("    · VAPID_PRIVATE_KEY 없음 → 웹 푸시 건너뜀 (GitHub Secrets 에 등록하세요)")
        return 0, 0, []
    try:
        from pywebpush import webpush, WebPushException
    except Exception as exc:  # noqa: BLE001
        print(f"    · pywebpush 미설치 → 웹 푸시 건너뜀 ({exc})")
        return 0, 0, []

    payload_obj = {"title": title, "body": body, "data": data, "tag": tag}
    if url:
        payload_obj["url"] = url
    payload = json.dumps(payload_obj, ensure_ascii=False)
    success = 0
    failed = 0
    expired = []
    for s in subscriptions:
        endpoint = s.get("endpoint") or ""
        p256dh = s.get("p256dh") or ""
        auth = s.get("auth") or ""
        if not endpoint or not p256dh or not auth:
            continue
        try:
            webpush(
                subscription_info={"endpoint": endpoint, "keys": {"p256dh": p256dh, "auth": auth}},
                data=payload,
                vapid_private_key=raw_key,
                vapid_claims={"sub": subject},
                ttl=1800,
                timeout=20,
            )
            success += 1
        except WebPushException as exc:  # noqa: F821
            failed += 1
            code = getattr(getattr(exc, "response", None), "status_code", None)
            if code in (404, 410):
                expired.append(s.get("_id"))
            else:
                print(f"    ✗ 웹 푸시 오류({code}) {s.get('_id')}: {str(exc)[:140]}")
        except Exception as exc:  # noqa: BLE001
            failed += 1
            print(f"    ✗ 웹 푸시 오류 {s.get('_id')}: {exc}")
    return success, failed, expired


def deactivate_web_push_subscriptions(db, ids):
    for sid in ids:
        try:
            db.collection("web_push_subscriptions").document(sid).update({"active": False})
            print(f"    · {sid} 만료된 웹 푸시 구독 → active=false")
        except Exception:  # noqa: BLE001
            pass


def main(argv=None):
    args = parse_args(argv)
    # v1.2.36 일회성 배포·정리 훅 (GitHub Actions workflow_dispatch sentinel 값으로만 실행 — 일반 스케줄러 동작과 무관)
    if args.grace_minutes in (491236, 491237, 491238, 491239):
        from one_shot_v1236 import run_task

        raise SystemExit(run_task(args.grace_minutes))
    now_kst = datetime.now(KST)
    if args.now:
        try:
            forced = datetime.strptime(args.now, "%H:%M")
        except ValueError:
            raise SystemExit("--now 는 HH:MM 형식이어야 합니다. 예: --now 04:30")
        now_kst = now_kst.replace(hour=forced.hour, minute=forced.minute, second=0, microsecond=0)

    date_str = args.date or now_kst.strftime("%Y-%m-%d")
    now_min = now_kst.hour * 60 + now_kst.minute
    now_ms = int(now_kst.timestamp() * 1000)

    print(
        f"[{now_kst.strftime('%Y-%m-%d %H:%M')} KST] {APP_NAME} 스케줄러 시작 "
        f"(date={date_str}, grace={args.grace_minutes}분, dry_run={args.dry_run})"
    )

    db, firestore, messaging = init_firebase()
    # v1.2.30: 이번 실행의 Firestore 읽기 수를 세는 프록시로 감싼다 (로그에 estimated_reads 로 남김)
    meter = ReadMeter()
    db = meter.wrap(db)

    # ==================== 0) 오늘의 안전 뉴스 자동 갱신 (매일 1회) ====================
    #   v1.2.36: 매분/30분마다 system_config/safety_news 를 읽지 않고 하루 3회 KST 07:00 · 13:00 · 19:00 경계에서만 확인(force 는 항상)
    meter.set_section("news")
    if not args.skip_news_refresh:
        if args.force_news_refresh or daily_refresh_due(now_kst):
            try:
                from update_safety_news import refresh_safety_news

                refresh_safety_news(db, firestore, now_kst=now_kst, force=args.force_news_refresh, dry_run=args.dry_run)
            except Exception as exc:  # noqa: BLE001
                print(f"- 오늘의 안전 뉴스 갱신 오류(계속 진행): {exc}")
        else:
            print("- 오늘의 안전 뉴스 확인: 하루 3회(07:00·13:00·19:00) 갱신 시각이 아님 → 건너뜀(읽기 절약)")

    # ==================== 0-b) v1.2.25: 중대재해 알림 자동 갱신 (2시간마다 · 새 건 1회 자동 푸시) ====================
    #   · Google News RSS + 고용노동부 보도자료 → system_config/major_disaster_alerts (최대 15건)
    #   · 최초 적재분은 alertNotifiedIds 에 미리 채워 푸시하지 않고, 이후 새 글 id 가 생겼을 때만 1회 푸시
    #   v1.2.36: 매분/30분마다 문서를 읽지 않고 뉴스와 함께 하루 3회 KST 07:00 · 13:00 · 19:00 경계에서만 확인(force 는 항상)
    meter.set_section("disaster")
    if not args.skip_news_refresh and not args.no_major_disaster:
        if args.force_major_disaster or daily_refresh_due(now_kst):
            try:
                try:
                    from update_major_disasters import MAJOR_DISASTER_INTERVAL_MS, refresh_major_disaster_alerts
                except ImportError:
                    from scheduler.update_major_disasters import MAJOR_DISASTER_INTERVAL_MS, refresh_major_disaster_alerts
                refresh_major_disaster_alerts(
                    db, firestore, messaging, now_kst=now_kst, dry_run=args.dry_run,
                    min_interval_ms=0 if args.force_major_disaster else MAJOR_DISASTER_INTERVAL_MS,
                )
            except Exception as exc:  # noqa: BLE001
                print(f"- 중대재해 알림 갱신 오류(계속 진행): {exc}")
        else:
            print("- 중대재해 알림 확인: 하루 3회(07:00·13:00·19:00) 갱신 시각이 아님 → 건너뜀(읽기 절약)")

    # ==================== 1) 1차 예정 발송 ====================
    meter.set_section("first")
    sent_total = 0
    web_sent_total = 0
    # v1.2.3: 이번 실행에서 1차 발송(status=sent 로 전환)한 스케줄 ID — 재알림 루프에서 반드시 제외
    just_sent_ids = set()
    schedule_snaps = list(
        db.collection("daily_schedules")
        .where("date", "==", date_str)
        .where("status", "==", "scheduled")
        .stream()
    )
    if not schedule_snaps:
        print("오늘 예정된(status=scheduled) 스케줄이 없습니다.")
    for snap in schedule_snaps:
        sched = snap.to_dict() or {}
        branch_id = sched.get("branchId") or snap.id.rsplit("_", 1)[0]
        time_str = sched.get("time") or ""
        messages = extract_safety_messages(sched)
        summary_msg = summarize_messages(messages)

        sched_min = hm_to_minutes(time_str)
        if sched_min is None:
            print(f"- [{snap.id}] 시각 형식 오류({time_str!r}) → missed 처리")
            if not args.dry_run:
                snap.reference.update(
                    {"status": "missed", "note": "시각 형식 오류", "updatedAt": firestore.SERVER_TIMESTAMP}
                )
                write_push_log(
                    db,
                    firestore,
                    {
                        "date": date_str,
                        "time": time_str,
                        "branchId": branch_id,
                        "safetyMessages": messages,
                        "safetyMessage": messages[0],
                        "status": "missed",
                        "sentAtMs": now_ms,
                        "sentCount": 0,
                        "failedCount": 0,
                        "targetCount": 0,
                        "note": "시각 형식 오류",
                    },
                    suffix=log_suffix(date_str, branch_id, snap.id, time_str),
                )
            continue

        delta = now_min - sched_min
        if delta < 0:
            print(f"- [{snap.id}] {time_str} 예정 → 아직 시간 전 ({-delta}분 남음). 건너뜀")
            continue

        if delta > args.grace_minutes:
            print(
                f"- [{snap.id}] {time_str} 예정 → 허용 시간({args.grace_minutes}분) 초과({delta}분 지남) → missed 처리"
            )
            if not args.dry_run:
                snap.reference.update(
                    {
                        "status": "missed",
                        "note": f"발송 허용 시간 초과({delta}분 지남)",
                        "updatedAt": firestore.SERVER_TIMESTAMP,
                    }
                )
                write_push_log(
                    db,
                    firestore,
                    {
                        "date": date_str,
                        "time": time_str,
                        "branchId": branch_id,
                        "safetyMessages": messages,
                        "safetyMessage": messages[0],
                        "status": "missed",
                        "sentAtMs": now_ms,
                        "sentCount": 0,
                        "failedCount": 0,
                        "targetCount": 0,
                        "note": f"발송 허용 시간 초과({delta}분 지남)",
                    },
                    suffix=log_suffix(date_str, branch_id, snap.id, time_str),
                )
            continue

        vehicles = fetch_active_vehicles(db, branch_id)
        # v1.2.7: targetVehicleIds 가 있으면 그 차량들만 1차 발송 대상 (없으면 기존처럼 전체)
        target_ids = extract_target_vehicle_ids(sched)
        if target_ids:
            vehicles = filter_target_vehicles(vehicles, sched)
        targets = [(v["_id"], v.get("fcmToken")) for v in vehicles if v.get("fcmToken")]
        web_subs = fetch_web_push_subscribers(db, branch_id, [v["_id"] for v in vehicles], include_managers=True)
        print(
            f"- [{snap.id}] {time_str} 예정 → 활성 차량 {len(vehicles)}대"
            + (f" (대상 선택 {len(target_ids)}대)" if target_ids else " (전체 대상)")
            + f", 토큰 보유 {len(targets)}대, 웹 푸시 {len(web_subs)}대, 문구 {len(messages)}개"
        )
        print(f"    · 문구: {summary_msg}")

        if args.dry_run:
            for vid, token in targets:
                print(f"    · DRY-RUN 대상 {vid}: {str(token)[:14]}…")
            for s in web_subs:
                print(f"    · DRY-RUN 웹 푸시 대상 {s.get('_id')} ({s.get('role')}/{s.get('vehicleId') or '-'})")
            continue

        title, body = build_push_text(messages)
        data = {
            "type": "daily_check",
            "date": date_str,
            "time": time_str,
            "branchId": branch_id,
            "go": "check",  # v1.2.3: 알림 탭 → 차량 '안전체크' 탭 직행
        }

        if not vehicles and not web_subs:
            just_sent_ids.add(snap.id)
            empty_note = "선택한 대상 차량 없음" if target_ids else "활성 차량 없음"
            snap.reference.update(
                {
                    "status": "sent",
                    "sentAt": firestore.SERVER_TIMESTAMP,
                    "sentAtMs": now_ms,
                    "sentCount": 0,
                    "targetCount": 0,
                    "webSentCount": 0,
                    "webTargetCount": 0,
                    "repeatCount": 0,
                    # v1.2.30: 받을 차량이 없으면 재알림 대기 없음(repeatDueMs 없음 → 매분 재조회 대상에서 제외)
                    "repeatDueMs": None,
                    "note": empty_note,
                    "updatedAt": firestore.SERVER_TIMESTAMP,
                }
            )
            write_push_log(
                db,
                firestore,
                {
                    "date": date_str,
                    "time": time_str,
                    "branchId": branch_id,
                    "safetyMessages": messages,
                    "safetyMessage": messages[0],
                    "status": "sent",
                    "sentAtMs": now_ms,
                    "sentCount": 0,
                    "failedCount": 0,
                    "targetCount": 0,
                    "webSentCount": 0,
                    "webTargetCount": 0,
                    "note": empty_note,
                },
                suffix=log_suffix(date_str, branch_id, snap.id, time_str),
            )
            continue

        success, failed, invalid_vehicle_ids = send_to_tokens(messaging, targets, title, body, data) if targets else (0, 0, [])
        clear_invalid_tokens(db, invalid_vehicle_ids)
        web_success, web_failed, web_expired = send_web_pushes(web_subs, title, body, data, tag=f"{date_str}_{branch_id}_{hhmm_of(time_str)}_1")
        deactivate_web_push_subscriptions(db, web_expired)

        notes = []
        if vehicles and not targets:
            notes.append("앱에 가입(FCM 토큰 등록)된 차량 없음")
        if invalid_vehicle_ids:
            notes.append(f"만료된 토큰 {len(invalid_vehicle_ids)}개 삭제")
        if web_expired:
            notes.append(f"만료된 웹 푸시 구독 {len(web_expired)}개 해제")
        note = " · ".join(notes)

        just_sent_ids.add(snap.id)
        # v1.2.30: 다음 재알림 시각(repeatDueMs)을 함께 기록 → 재알림 단계는 이 필드가 지난 스케줄만 조회(매분 status=sent 전체 재조회 제거)
        first_interval = max(int(sched.get("repeatIntervalMinutes") or DEFAULT_REPEAT_INTERVAL_MINUTES), 5)
        raw_first_max = sched.get("maxRepeatCount")
        first_max_repeat = DEFAULT_MAX_REPEAT_COUNT if raw_first_max is None else int(raw_first_max)
        first_next_due = (now_ms + first_interval * 60000) if first_max_repeat > 0 else None
        snap.reference.update(
            {
                "status": "sent",
                "sentAt": firestore.SERVER_TIMESTAMP,
                "sentAtMs": now_ms,  # v1.2.3: 재알림 경과 시간 계산 기준(실제 1차 발송 시각)
                "sentCount": success,
                "failedCount": failed,
                "targetCount": len(targets),
                "webSentCount": web_success,
                "webFailedCount": web_failed,
                "webTargetCount": len(web_subs),
                "repeatCount": 0,
                "repeatDueMs": first_next_due,
                "note": note,
                "updatedAt": firestore.SERVER_TIMESTAMP,
            }
        )
        write_push_log(
            db,
            firestore,
            {
                "date": date_str,
                "time": time_str,
                "branchId": branch_id,
                "safetyMessages": messages,
                "safetyMessage": messages[0],
                "status": "sent",
                "sentAtMs": now_ms,
                "sentCount": success,
                "failedCount": failed,
                "targetCount": len(targets),
                "webSentCount": web_success,
                "webFailedCount": web_failed,
                "webTargetCount": len(web_subs),
                "note": note,
            },
            suffix=log_suffix(date_str, branch_id, snap.id, time_str),
        )
        sent_total += success
        web_sent_total += web_success
        print(f"  → FCM 성공 {success}건/실패 {failed}건 · 웹 푸시 성공 {web_success}건/실패 {web_failed}건")

    # ==================== 2) 미제출 차량 재알림 (5분 간격) ====================
    #   v1.2.30: 매분 status=sent 스케줄을 전부 다시 읽지 않고, 다음 재알림 시각(repeatDueMs <= now_ms)이
    #            지난 스케줄만 조회한다(대기 중이 아니면 쿼리 1 read). 처리 후 repeatDueMs 를 다음 시각으로
    #            갱신하고, 재알림이 끝나면(repeatDueMs=None) 다시는 조회되지 않는다.
    meter.set_section("repeat")
    repeat_total = 0
    web_repeat_total = 0
    if args.no_repeat:
        print("재알림 단계 건너뜀 (--no-repeat)")
    else:
        sent_snaps = list(
            db.collection("daily_schedules")
            .where("repeatDueMs", "<=", now_ms)
            .stream()
        )
        for snap in sent_snaps:
            if snap.id in just_sent_ids:
                # v1.2.3: 이번 실행에서 방금 1차 발송한 스케줄 → 같은 실행 안에서 재알림 금지
                print(f"- 재알림 제외 [{snap.id}] 이번 실행에서 1차 발송됨 → 최소 {DEFAULT_REPEAT_INTERVAL_MINUTES}분 뒤 재알림")
                continue
            sched = snap.to_dict() or {}
            # v1.2.30: 지난 날짜 스케줄이 남아 있으면(발송 중단 등) 알림을 보내지 않고 재알림 대기만 정리
            if (sched.get("date") or date_str) != date_str:
                print(f"- 재알림 정리 [{snap.id}] 지난 날짜({sched.get('date')}) → 재알림 대기 해제")
                if not args.dry_run:
                    snap.reference.update({"repeatDueMs": None, "updatedAt": firestore.SERVER_TIMESTAMP})
                continue
            if str(sched.get("status") or "") != "sent":
                # 상태가 sent 가 아니면(취소 등) 재알림 대상에서 제외
                if not args.dry_run:
                    snap.reference.update({"repeatDueMs": None, "updatedAt": firestore.SERVER_TIMESTAMP})
                continue
            branch_id = sched.get("branchId") or snap.id.rsplit("_", 1)[0]
            time_str = sched.get("time") or ""
            sched_min = hm_to_minutes(time_str)
            if sched_min is None:
                if not args.dry_run:
                    snap.reference.update({"repeatDueMs": None, "updatedAt": firestore.SERVER_TIMESTAMP})
                continue

            interval = int(sched.get("repeatIntervalMinutes") or DEFAULT_REPEAT_INTERVAL_MINUTES)
            interval = max(interval, 5)
            raw_max = sched.get("maxRepeatCount")
            max_repeat = DEFAULT_MAX_REPEAT_COUNT if raw_max is None else int(raw_max)
            repeat_count = int(sched.get("repeatCount") or 0)

            if max_repeat <= 0 or repeat_count >= max_repeat:
                # 재알림 종료된 스케줄 → 더 이상 조회되지 않게 repeatDueMs 해제
                if not args.dry_run:
                    snap.reference.update({"repeatDueMs": None, "updatedAt": firestore.SERVER_TIMESTAMP})
                continue

            # v1.2.3: 실제 1차 발송 시각(sentAtMs/sentAt) 이후 경과 분 기준 — 예약 시각 기준이면 지연 발송 직후 재알림이 튀는 버그
            due_round = compute_repeat_due(sched, now_ms, now_min, interval, max_repeat)
            if due_round is None:
                continue
            sent_ms = extract_sent_ms(sched)
            delta = ((now_ms - sent_ms) // 60000) if sent_ms is not None else (now_min - sched_min)
            # v1.2.30: 이번 회차를 보낸 뒤의 다음 재알림 시각(마지막 회차면 None → 재알림 종료)
            if due_round >= max_repeat:
                next_due_ms = None
            else:
                base_ms = sent_ms if sent_ms is not None else now_ms
                next_due_ms = base_ms + (due_round + 1) * interval * 60000

            vehicles = fetch_active_vehicles(db, branch_id)
            # v1.2.7: 발송 대상 차량이 지정된 스케줄은 그 차량들만 재알림 대상(없으면 기존처럼 전체)
            repeat_target_ids = extract_target_vehicle_ids(sched)
            if repeat_target_ids:
                vehicles = filter_target_vehicles(vehicles, sched)
            # v1.1.0: 이 회차(알림)의 제출 문서가 있는 차량만 제외 — 오전에 제출했어도 오후/야간 새 알림은 정상 발송
            sched_with_id = dict(sched, _id=snap.id)
            submitted_ids = load_round_submission_state(
                db, branch_id, date_str, sched_with_id, [v["_id"] for v in vehicles]
            )
            unsubmitted = [v for v in vehicles if v["_id"] not in submitted_ids]
            tokens = [(v["_id"], v.get("fcmToken")) for v in unsubmitted if v.get("fcmToken")]
            web_subs = fetch_web_push_subscribers(db, branch_id, [v["_id"] for v in unsubmitted], include_managers=False)
            messages = extract_safety_messages(sched)

            print(
                f"- 재알림 [{snap.id}] {time_str} 예정 · 경과 {delta}분 → {due_round}차 (전송 {repeat_count}차)"
                + (f" · 대상 선택 {len(repeat_target_ids)}대" if repeat_target_ids else " · 전체 대상")
                + f" · 미제출 {len(unsubmitted)}대 / 토큰 {len(tokens)}개 / 웹 푸시 {len(web_subs)}대"
            )

            if args.dry_run:
                for vid, token in tokens:
                    print(f"    · DRY-RUN 재알림 대상 {vid}: {str(token)[:14]}…")
                for s in web_subs:
                    print(f"    · DRY-RUN 재알림 웹 푸시 대상 {s.get('_id')} ({s.get('vehicleId') or '-'})")
                continue

            if not unsubmitted or (not tokens and not web_subs):
                snap.reference.update(
                    {
                        "repeatCount": max_repeat,
                        "repeatDueMs": None,
                        "note": "미제출(수신 가능) 차량 없음 → 재알림 종료",
                        "updatedAt": firestore.SERVER_TIMESTAMP,
                    }
                )
                print("  → 재알림 받을 미제출 차량 없음 → 재알림 종료")
                continue

            title, body = build_push_text(messages, repeat_round=due_round, time_str=time_str)
            data = {
                "type": "daily_check",
                "date": date_str,
                "time": time_str,
                "branchId": branch_id,
                "repeatRound": str(due_round),
                "go": "check",  # v1.2.3: 알림 탭 → 차량 '안전체크' 탭 직행
            }
            success, failed, invalid_vehicle_ids = send_to_tokens(messaging, tokens, title, body, data) if tokens else (0, 0, [])
            clear_invalid_tokens(db, invalid_vehicle_ids)
            web_success, web_failed, web_expired = send_web_pushes(web_subs, title, body, data, tag=f"{date_str}_{branch_id}_{hhmm_of(time_str)}_r{due_round}")
            deactivate_web_push_subscriptions(db, web_expired)

            note = f"미제출 {len(unsubmitted)}대 중 토큰 {len(tokens)}대 · 웹 푸시 {len(web_subs)}대 · 재알림 {due_round}차"
            snap.reference.update(
                {
                    "repeatCount": due_round,
                    "repeatDueMs": next_due_ms,
                    "lastRepeatAt": firestore.SERVER_TIMESTAMP,
                    "lastRepeatSentCount": success,
                    "lastRepeatWebSentCount": web_success,
                    "updatedAt": firestore.SERVER_TIMESTAMP,
                }
            )
            write_push_log(
                db,
                firestore,
                {
                    "date": date_str,
                    "time": time_str,
                    "branchId": branch_id,
                    "safetyMessages": messages,
                    "safetyMessage": messages[0],
                    "status": "repeat",
                    "sentAtMs": now_ms,
                    "sentCount": success,
                    "failedCount": failed,
                    "targetCount": len(tokens),
                    "webSentCount": web_success,
                    "webFailedCount": web_failed,
                    "webTargetCount": len(web_subs),
                    "note": note,
                },
                suffix=log_suffix(date_str, branch_id, snap.id, time_str, repeat_round=due_round),
            )
            repeat_total += success
            web_repeat_total += web_success
            print(f"  → 재알림 {due_round}차: FCM 성공 {success}건/실패 {failed}건 · 웹 푸시 성공 {web_success}건/실패 {web_failed}건")

    # ==================== 3) v1.2.21: 재로그인 안내 푸시 (로그아웃/[기기 초기화]/관리자 [재로그인 알림]) ====================
    meter.set_section("relogin")
    relogin_total = 0
    if args.no_relogin:
        print("재로그인 안내 단계 건너뜀 (--no-relogin)")
    else:
        relogin_total = process_relogin_notices(db, firestore, messaging, now_ms, date_str, dry_run=args.dry_run)

    # ==================== 4) v1.2.22: 위치(GPS) 켜기 알림 푸시 (소팀장 [📍 GPS 켜기 알림]) ====================
    meter.set_section("gps")
    gps_notice_total = 0
    if args.no_gps_notice:
        print("GPS 켜기 알림 단계 건너뜀 (--no-gps-notice)")
    else:
        gps_notice_total = process_gps_notices(db, firestore, messaging, now_ms, date_str, dry_run=args.dry_run)

    # ==================== 5) v1.2.23: 긴급 안전 메시지 반복 푸시 (3분 간격 · 최대 10회 · 확인 시 중단) ====================
    meter.set_section("urgent")
    urgent_total = 0
    if args.no_urgent:
        print("긴급 메시지 단계 건너뜀 (--no-urgent)")
    else:
        urgent_total = process_urgent_messages(db, firestore, messaging, now_ms, date_str, dry_run=args.dry_run)

    # ==================== 5.5) v1.2.31: 관리자 수동 업데이트 알림 (즉시 1회 · 5분 경계 없이 매 실행) ====================
    #   대기 차량은 관리자 화면 [🔄 업데이트 알림 보내기] 버튼이 vehicles/{id}.manualUpdateNoticePending=true 로 기록합니다.
    #   대기 차량이 없으면 쿼리 1 read 만 쓰고 끝납니다.
    meter.set_section("manual_update")
    manual_update_notice_total = 0
    if args.no_manual_update:
        print("수동 업데이트 알림 단계 건너뜀 (--no-manual-update)")
    else:
        manual_update_notice_total = process_manual_update_notices(db, firestore, messaging, now_ms, date_str, dry_run=args.dry_run)

    # ==================== 6) v1.2.23: 구버전 차량 업데이트 안내 푸시 (버전당 최대 5회 · 1시간 간격) ====================
    #   v1.2.30: 매분 app_release·전체 vehicles·전체 웹 구독을 읽지 않고 5분 경계에서만 확인.
    #            후보 차량(구버전·발송 여유)이 없으면 웹 구독은 조회하지 않는다(0 read).
    meter.set_section("update")
    update_notice_total = 0
    if args.no_update_notice:
        print("업데이트 안내 단계 건너뜀 (--no-update-notice)")
    elif not periodic_check_due(now_kst, UPDATE_NOTICE_CHECK_EVERY_MIN, UPDATE_NOTICE_CHECK_WINDOW_MIN):
        print(f"- 업데이트 안내 확인: {UPDATE_NOTICE_CHECK_EVERY_MIN}분 간격 확인 시각이 아님 → 건너뜀(읽기 절약)")
    else:
        update_notice_total = process_update_notices(db, firestore, messaging, now_ms, date_str, dry_run=args.dry_run)

    print(
        f"완료: 1차 FCM {sent_total}건 · 웹 푸시 {web_sent_total}건 / 재알림 FCM {repeat_total}건 · 웹 푸시 {web_repeat_total}건"
        f" / 재로그인 안내 {relogin_total}건 / GPS 켜기 알림 {gps_notice_total}건"
        f" / 긴급 메시지 {urgent_total}건 / 업데이트 안내 {update_notice_total}건"
        f" / 수동 업데이트 알림 {manual_update_notice_total}건"
    )
    # v1.2.30: 이번 실행의 Firestore reads 요약 — 하루 총 reads 계산용(로그·GitHub Actions 요약에 남김)
    global LAST_RUN_METER
    LAST_RUN_METER = meter
    read_line = f"[{now_kst.strftime('%H:%M')}] {meter.summary()}"
    print("📊 Firestore reads: " + read_line)
    try:
        summary_path = os.environ.get("GITHUB_STEP_SUMMARY", "").strip()
        if summary_path:
            with open(summary_path, "a", encoding="utf-8") as fh:
                fh.write(f"- 스케줄러 Firestore reads ({date_str}): {meter.summary()}\n")
    except Exception:  # noqa: BLE001
        pass
    return 0


if __name__ == "__main__":
    sys.exit(main())
