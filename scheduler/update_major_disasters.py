#!/usr/bin/env python3
"""호남안전ON — '중대재해 알림' 자동 수집·갱신 + 새 건 1회 자동 푸시 (v1.2.25).

GitHub Actions 무료 Cron(update-major-disasters.yml · 2시간마다)에서 실행되며
`system_config/major_disaster_alerts` 문서를 최신 중대재해 알림(최대 15건)으로 갱신합니다.
(무료 0원 · 유료 API 키 없음)

== 수집 소스 (실제 접근·파싱 안정성 직접 검증 후 선정) ==
  1) Google News RSS (공개 뉴스 RSS · 무료)
       https://news.google.com/rss/search?q=<검색어>&hl=ko&gl=KR&ceid=KR:ko
       → 최근 14일 산업현장 사망·부상 사고 보도만 골라
         발생일·사고유형(추락/끼임/감전/질식/화재·폭발/기타)·지역·업종·요약·예방수칙으로 정리.
       → 같은 사고를 여러 언론사가 보도한 경우 제목 유사도로 묶어 1건만 남깁니다.
  2) 고용노동부 보도자료 (공식 · 무료)
       https://www.moel.go.kr/news/enews/report/enewsList.do (POST 검색 '중대재해')
       → 특별감독·감독 결과·공표·사고백서 등 중대재해 관련 공식 발표만 상세 본문에서 요약을 뽑아 보조로 포함(최대 3건).

== 저장: system_config/major_disaster_alerts ==
  alerts: [ { id, title, date, region, industry, accidentType, summary, prevention, source, url, fetchedAt } ]
  latestAlertId: 최신 글 id
  updatedAt: 정수 epoch millis (반드시 integerValue)
  alertNotifiedIds: 이미 푸시한 글 id 목록 (중복 푸시 방지)
  bootstrapDone: true (최초 적재 완료 표시)

== 푸시 안전 원칙 ==
  · 문서가 없거나 bootstrapDone != true 이면 '부트스트랩' → 초기 적재분 전체를 alertNotifiedIds 에 채우고 푸시는 절대 보내지 않음.
  · 이후 alertNotifiedIds 에 없는 새 id 가 생겼을 때만 1회 자동 푸시.
      제목: ⚠️ 중대재해 알림 · {accidentType}
      본문: {title 요약} — 현장 안전 수칙을 꼭 확인해 주세요.
      클릭: https://honam-safety-on.web.app/app/?go=disaster
  · 대상: 활성 차량 중 notificationPermission == "granted" + fcmToken 보유
          + 토큰 보유 관리자(소팀장 branches.managerFcmToken · 본부 hq_admins.fcmToken)
          + 활성 웹 푸시 구독자(web_push_subscriptions)
  · --dry-run 은 저장·발송을 하지 않고 대상/내용만 출력합니다.

사용 예
  python scheduler/update_major_disasters.py --no-db        # Firestore 없이 수집 결과만 출력
  python scheduler/update_major_disasters.py --dry-run      # DB 읽기만(저장·발송 없음)
  python scheduler/update_major_disasters.py                # 실제 갱신 + 새 건 1회 푸시
"""
from __future__ import annotations

import argparse
import hashlib
import html
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from datetime import datetime, timedelta
from email.utils import parsedate_to_datetime
from zoneinfo import ZoneInfo

KST = ZoneInfo("Asia/Seoul")
UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/122.0 Safari/537.36"
)

APP_NAME = "호남안전ON"
DOC_COLLECTION = "system_config"
DOC_ID = "major_disaster_alerts"
CHANNEL_ID = "honam_safety_urgent_v2"  # 안드로이드 알림 채널 (dispatch_pushes.py 와 동일)
PUSH_TITLE_PREFIX = "⚠️ 중대재해 알림"
PUSH_BODY_SUFFIX = "현장 안전 수칙을 꼭 확인해 주세요."
PUSH_BODY_TITLE_LIMIT = 48
CLICK_URL = "https://honam-safety-on.web.app/app/?go=disaster"

MAX_ALERTS = 15
MAX_OFFICIAL = 3          # 고용노동부 보도자료 최대 포함 건수
MAX_NOTIFIED_IDS = 300    # alertNotifiedIds 보관 상한
MAX_SUMMARY_LEN = 140
MAX_TITLE_LEN = 110
FETCH_WINDOW_DAYS = 14
# 기존 5분 푸시 스케줄러(dispatch_pushes.py) 안에서 '2시간마다' 실행하기 위한 최소 간격 (110분)
MAJOR_DISASTER_INTERVAL_MS = 110 * 60 * 1000

GOOGLE_NEWS_QUERIES = [
    "중대재해 사고 when:14d",
    "산업재해 사망사고 when:14d",
    "근로자 사망 사고 when:14d",
    "건설현장 추락 when:14d",
    "공장 끼임 사고 when:14d",
    "작업자 감전 사고 when:14d",
    "질식 사고 작업자 when:14d",
    "공장 폭발 화재 근로자 when:14d",
]

ACCIDENT_TYPES = ["추락", "끼임", "감전", "질식", "화재·폭발", "기타"]

PREVENTION_BY_TYPE = {
    "추락": "작업 전 안전난간·개구부 덮개·안전대 착용과 고정을 반드시 확인하세요.",
    "끼임": "가동부 방호덮개를 설치하고, 정비·청소 전 전원 차단(LOTO)을 지키세요.",
    "감전": "작업 전 무전압 확인·접지·절연 보호구를 확인하고, 활선 작업은 정전 후 실시하세요.",
    "질식": "밀폐공간 작업 전 산소·유해가스 측정, 충분한 환기와 감시인 배치를 지키세요.",
    "화재·폭발": "인화물질·용접 불꽃 주변을 정리하고 소화기 비치·가스 누출 점검을 확인하세요.",
    "기타": "작업 전 위험성평가와 안전 작업 절차를 확인하고 보호구를 반드시 착용하세요.",
}

# 뉴스 제목 1차 필터 — 사고 '사례'가 아닌 정책·행정·기획·칼럼 기사 제외
EXCLUDE_WORDS = [
    "예방", "캠페인", "점검", "감독", "지도", "교육", "훈련", "세미나", "토론회", "기고", "칼럼",
    "결산", "리포트", "특집", "연재", "좌담", "인터뷰", "발간", "백서", "통계", "감소", "줄었",
    "줄인다", "늘어", "수상", "최우수", "선정", "협약", "MOU", "포상", "공표", "제정", "개정",
    "국회", "정책", "가이드", "매뉴얼", "포상금", "과징금", "처벌", "시행", "달라졌나", "해법",
    "방안", "논란", "로봇", "기술", "발표", "설명회", "간담회", "회의", "행사", "사건·사고",
    "주간", "신고하면", "이주노동자", "지원", "안전문화", "안전보건", "안전경영", "인증",
    "A등급", "준수", "우수", "모범", "실천", "다짐", "서약", "공모", "아이디어", "시상",
    "우수사례", "행정예고", "제도", "사각지대", "정부혁신", "개최", "위한", "만든다", "마련",
    "추진", "확대", "강화", "해소", "마무리", "착수", "돌입", "압수수색",
    "로톡", "변호사", "판결", "배상", "양형", "구형", "수사대응", "소송", "잇따라", "잇따른", "사례", "전략",
    "올해", "지난해", "집계", "적어", "늘어난", "건…", "명…", "대통령", "정부", "줄여", "줄인다",
]
# 해외 사고(국내 현장 아님) 제외
FOREIGN_WORDS = [
    "중국", "中 ", " 산시", "산시성", "베이징", "상하이", "미국", "일본", "베트남", "태국",
    "인도네시아", "필리핀", "러시아", "우크라", "이스라엘", "이란", "튀르키예", "독일", "프랑스",
    "영국", "캐나다", "호주", "대만", "홍콩", "호치민", "하노이", "다낭", "방콕", "자카르타",
    "뉴델리", "도쿄", "오사카", "타이베이", "시드니", "뉴욕", "런던", "파리", "두바이",
    "사우디", "카타르", "네팔", "캄보디아", "미얀마", "몽골", "우즈벡", "카자흐", "인도 ",
]
# 일상·교통 사고(산업현장 아님) 제외
NON_WORK_WORDS = ["운전자", "승용차", "SUV", "버스", "택시", "오토바이", "전동킥보드", "가로수", "음주운전", "주택 화재", "아파트 화재"]
# 사고 사실을 나타내는 말 (하나라도 있어야 함)
CASE_WORDS = [
    "사망", "숨져", "숨진", "숨졌", "부상", "중상", "경상", "의식불명", "끼여", "끼임", "끼인",
    "추락", "떨어져", "떨어진", "감전", "질식", "폭발", "화재", "붕괴", "매몰", "깔려", "협착",
    "전도", "부딪", "충돌", "화상", "실종", "사고사",
]
# 일터·작업 맥락 (하나라도 있어야 함)
WORK_WORDS = [
    "근로자", "작업자", "노동자", "직원", "공장", "현장", "건설", "공사", "조선소", "사업장",
    "산재", "중대재해", "물류", "창고", "공사장", "발전소", "변전소", "하청", "외주", "용접",
    "지게차", "크레인", "리프트", "비계", "탱크", "배관", "밀폐", "작업 중", "작업중", "생산직",
    "협력업체", "하역", "정비", "보수", "철거", "굴착", "작업하던", "일하던",
]

# 지역(시·군) → 시·도
CITY_TO_PROVINCE = {
    # 수도권
    "서울": "서울", "인천": "인천", "수원": "경기", "성남": "경기", "용인": "경기", "화성": "경기",
    "평택": "경기", "안산": "경기", "안성": "경기", "김포": "경기", "파주": "경기", "양주": "경기",
    "시흥": "경기", "부천": "경기", "광명": "경기", "군포": "경기", "의왕": "경기", "이천": "경기",
    "여주": "경기", "포천": "경기", "남양주": "경기", "구리": "경기", "하남": "경기", "오산": "경기",
    "과천": "경기", "의정부": "경기", "동두천": "경기", "가평": "경기", "양평": "경기", "연천": "경기",
    # 강원
    "춘천": "강원", "원주": "강원", "강릉": "강원", "동해": "강원", "태백": "강원", "속초": "강원",
    "삼척": "강원", "철원": "강원", "평창": "강원", "정선": "강원", "영월": "강원", "인제": "강원",
    # 충청
    "대전": "대전", "세종": "세종", "청주": "충북", "충주": "충북", "제천": "충북", "음성": "충북",
    "진천": "충북", "오송": "충북", "천안": "충남", "아산": "충남", "당진": "충남", "서산": "충남",
    "예산": "충남", "홍성": "충남", "논산": "충남", "계룡": "충남", "공주": "충남", "보령": "충남",
    "서천": "충남", "부여": "충남", "태안": "충남",
    # 전라
    "광주": "광주", "전주": "전북", "군산": "전북", "익산": "전북", "정읍": "전북", "김제": "전북",
    "완주": "전북", "부안": "전북", "목포": "전남", "여수": "전남", "순천": "전남", "광양": "전남",
    "나주": "전남", "영광": "전남", "완도": "전남", "신안": "전남", "무안": "전남", "화순": "전남",
    "담양": "전남", "보성": "전남", "장성": "전남", "해남": "전남", "진도": "전남",
    # 경상
    "대구": "대구", "울산": "울산", "부산": "부산", "포항": "경북", "구미": "경북", "경주": "경북",
    "안동": "경북", "김천": "경북", "영주": "경북", "문경": "경북", "상주": "경북", "칠곡": "경북",
    "성주": "경북", "예천": "경북", "울진": "경북", "창원": "경남", "김해": "경남", "양산": "경남",
    "거제": "경남", "통영": "경남", "사천": "경남", "밀양": "경남", "진주": "경남", "함안": "경남",
    "창녕": "경남", "고성": "경남", "남해": "경남", "하동": "경남", "울주": "울산",
    # 제주
    "제주": "제주", "서귀포": "제주",
}
PROVINCE_NAMES = {
    "경기도": "경기", "강원도": "강원", "강원특별자치도": "강원", "충청북도": "충북",
    "충청남도": "충남", "전북특별자치도": "전북", "전라북도": "전북", "전라남도": "전남",
    "경상북도": "경북", "경상남도": "경남", "제주특별자치도": "제주",
}

INDUSTRY_RULES = [
    ("조선", ["조선소", "조선", "한화오션", "현대중공업", "HD현대", "삼호", "도크"]),
    ("건설", ["건설", "공사장", "신축", "철근", "비계", "굴착", "터파기", "콘크리트", "타워크레인", "건축", "재개발", "공사 현장", "공사현장"]),
    ("물류", ["물류", "창고", "택배", "하역", "대한통운", "유통"]),
    ("전기", ["변전소", "발전소", "송전", "배전", "전기공사", "한전", "발전"]),
    ("화학", ["화학", "정유", "위험물", "유류", "가스", "석유", "배관"]),
    ("제조", ["공장", "제조", "생산", "반도체", "자동차", "현대차", "철강", "제철", "기계", "프레스", "컨베이어", "식품", "사업장"]),
    ("서비스", ["청소", "경비", "음식점", "식당", "마트", "편의점", "요양", "병원", "학교", "호텔"]),
]

# 같은 사고를 보도한 여러 기사 중 대표 기사 선정 우선순위 (낮을수록 우선)
SOURCE_PRIORITY = {
    "연합뉴스": 1, "KBS 뉴스": 2, "SBS 뉴스": 3, "MBCNEWS": 4, "JTBC": 5, "뉴스1": 6,
    "뉴시스": 7, "경향신문": 8, "한겨레": 9, "조선일보": 10, "중앙일보": 11, "동아일보": 12,
    "세계일보": 13, "한국일보": 14, "경기일보": 15, "머니투데이": 16, "아시아경제": 17,
    "파이낸셜뉴스": 18, "전남일보|진일보": 19, "경북매일": 20,
}

MOEL_LIST_URL = "https://www.moel.go.kr/news/enews/report/enewsList.do"
MOEL_VIEW_URL = "https://www.moel.go.kr/news/enews/report/enewsView.do?news_seq={seq}"
MOEL_SEARCH_TEXT = "중대재해"
MOEL_TITLE_MUST = ["특별감독", "감독 결과", "감독·점검 결과", "합동 감독", "공표", "집중 감독", "집중감독", "사망", "숨져", "사고 발생"]


# ============================ 공통 유틸 ============================

def _norm_text(s: str) -> str:
    return re.sub(r"[\s\W_]+", "", html.unescape(s or "")).lower()


def _http_get(url: str, timeout: int = 25, retries: int = 2) -> bytes:
    last_exc: Exception | None = None
    for attempt in range(retries + 1):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept-Language": "ko-KR,ko;q=0.9"})
            with urllib.request.urlopen(req, timeout=timeout) as res:
                return res.read()
        except urllib.error.HTTPError as exc:
            last_exc = exc
            if exc.code == 429 and attempt < retries:
                time.sleep(2.0 * (attempt + 1))
                continue
            raise
        except Exception as exc:  # noqa: BLE001
            last_exc = exc
            if attempt < retries:
                time.sleep(1.0 * (attempt + 1))
                continue
            raise
    raise last_exc if last_exc else RuntimeError("http failed")


def classify_accident_type(text: str) -> str:
    t = text or ""
    if any(k in t for k in ["질식", "중독", "가스 누출", "밀폐", "이산화탄소", "일산화탄소", "산소 결핍"]):
        return "질식"
    if any(k in t for k in ["감전", "누전", "합선", "전류"]):
        return "감전"
    if any(k in t for k in ["끼임", "끼여", "끼인", "협착", "말려", "감기", "깔려", "압착", "프레스", "리프트", "컨베이어"]):
        return "끼임"
    if any(k in t for k in ["추락", "떨어져", "떨어진", "낙하", "비계", "지붕", "사다리", "고소작업"]):
        return "추락"
    if any(k in t for k in ["폭발", "화재", "불이", "화상", "방화"]):
        return "화재·폭발"
    return "기타"


def classify_accident_type_by_frequency(text: str) -> str:
    """긴 본문(보도자료)용 — 여러 유형이 언급되면 가장 많이 언급된 유형을 고른다."""
    t = text or ""
    keyword_map = {
        "추락": ["추락", "떨어져", "떨어진", "낙하", "비계", "지붕", "사다리", "고소작업"],
        "끼임": ["끼임", "끼여", "끼인", "협착", "말려", "감기", "깔려", "압착", "프레스", "리프트", "컨베이어"],
        "감전": ["감전", "누전", "합선", "전류"],
        "질식": ["질식", "중독", "가스 누출", "밀폐", "이산화탄소", "일산화탄소", "산소 결핍"],
        "화재·폭발": ["폭발", "화재", "불이", "화상", "방화"],
    }
    best, best_score = "기타", 0
    for name, keys in keyword_map.items():
        score = sum(t.count(k) for k in keys)
        if score > best_score:
            best, best_score = name, score
    return best


def classify_industry(text: str) -> str:
    t = text or ""
    for name, keys in INDUSTRY_RULES:
        if any(k in t for k in keys):
            return name
    return "기타"


def classify_region(text: str) -> str:
    t = text or ""
    # 긴 지명부터 확인해 부분 일치 오류를 줄임 (예: '고성' 같은 짧은 지명 뒤로)
    for city in sorted(CITY_TO_PROVINCE, key=len, reverse=True):
        if city in t:
            prov = CITY_TO_PROVINCE[city]
            return city if prov == city else f"{prov} {city}"
    for full, short in PROVINCE_NAMES.items():
        if full in t:
            return short
    return "전국"


def build_alert_id(title: str) -> str:
    return "md_" + hashlib.sha1(_norm_text(title).encode("utf-8")).hexdigest()[:12]


def build_news_summary(title: str, accident_type: str, region: str, industry: str) -> str:
    """제목에서 확인되는 사실만으로 1줄 요약을 만든다(없는 내용을 지어내지 않음)."""
    industry_label = {
        "제조": "제조업", "건설": "건설업", "물류": "물류업", "조선": "조선업",
        "전기": "전력업", "화학": "화학업", "서비스": "서비스업",
    }.get(industry, "")
    site = []
    if region and region != "전국":
        site.append(region)
    if industry_label:
        site.append(f"{industry_label} 현장")
    site_txt = " ".join(site) if site else "국내 산업 현장"

    death = any(k in title for k in ["사망", "숨져", "숨진", "숨졌", "숨지", "사망사고"])
    injured = any(k in title for k in ["부상", "중상", "경상", "의식불명", "화상", "다쳐"])
    count_m = re.search(r"(\d{1,2})\s*명[^.]{0,10}?(사망|숨|중상|부상|의식불명)", title)
    count_txt = f" {count_m.group(1)}명이" if count_m else "가"
    type_txt = f"{accident_type} 사고" if accident_type != "기타" else "산업재해"

    if death:
        tail = f"근로자{count_txt} 숨진 것으로 보도됐습니다."
    elif injured:
        tail = f"근로자{count_txt} 다친 것으로 보도됐습니다."
    else:
        tail = "근로자가 사고를 당한 것으로 보도됐습니다."
    summary = f"{site_txt}에서 {type_txt}로 {tail}"
    return summary[:MAX_SUMMARY_LEN].strip()


def build_prevention(accident_type: str) -> str:
    return PREVENTION_BY_TYPE.get(accident_type, PREVENTION_BY_TYPE["기타"])


def clean_news_title(raw_title: str, source: str) -> str:
    t = html.unescape(raw_title or "").strip()
    if source:
        for sep in (" - ", " | ", " – ", " — "):
            suffix = sep + source
            if t.endswith(suffix):
                t = t[: -len(suffix)].strip()
    return t[:MAX_TITLE_LEN].strip()


# ============================ Google News RSS ============================

def is_accident_case_title(title: str) -> bool:
    t = title or ""
    if any(w in t for w in EXCLUDE_WORDS):
        return False
    if any(w in t for w in FOREIGN_WORDS):
        return False
    if any(w in t for w in NON_WORK_WORDS):
        return False
    if not any(w in t for w in CASE_WORDS):
        return False
    if not any(w in t for w in WORK_WORDS):
        return False
    return True


def is_korean_outlet(source: str) -> bool:
    """해외 언론(한자·가나 문자 또는 .vn 등 해외 도메인) 기사 제외."""
    s = (source or "").strip()
    if not s:
        return True
    if re.search(r"[\u4e00-\u9fff\u3040-\u30ff]", s):
        return False
    if re.search(r"\.(vn|cn|jp|tw|hk|th|id|ph|in|ru)$", s, re.I):
        return False
    return True


def parse_google_news_rss(xml_bytes: bytes) -> list[dict]:
    """Google News RSS XML → 원시 기사 목록."""
    out: list[dict] = []
    try:
        root = ET.fromstring(xml_bytes)
    except ET.ParseError:
        return out
    for it in root.findall("./channel/item"):
        title_raw = it.findtext("title") or ""
        link = (it.findtext("link") or "").strip()
        pub = (it.findtext("pubDate") or "").strip()
        src_el = it.find("source")
        source = (src_el.text or "").strip() if src_el is not None else ""
        try:
            dt = parsedate_to_datetime(pub)
            if dt.tzinfo is None:
                dt = dt.replace(tzinfo=ZoneInfo("UTC"))
            dt_kst = dt.astimezone(KST)
        except Exception:  # noqa: BLE001
            continue
        out.append({
            "title": clean_news_title(title_raw, source),
            "source": source,
            "url": link,
            "pub_dt": dt_kst,
            "date": dt_kst.strftime("%Y-%m-%d"),
        })
    return out


def _news_candidate(raw: dict, now_kst: datetime) -> dict | None:
    title = raw.get("title") or ""
    if len(title) < 8 or not raw.get("url"):
        return None
    if not is_accident_case_title(title) or not is_korean_outlet(raw.get("source") or ""):
        return None
    pub_dt: datetime = raw["pub_dt"]
    if pub_dt > now_kst + timedelta(hours=1):
        return None
    if pub_dt < now_kst - timedelta(days=FETCH_WINDOW_DAYS + 1):
        return None
    accident_type = classify_accident_type(title)
    region = classify_region(title)
    industry = classify_industry(title)
    return {
        "id": build_alert_id(title),
        "title": title,
        "date": raw["date"],
        "region": region,
        "industry": industry,
        "accidentType": accident_type,
        "summary": build_news_summary(title, accident_type, region, industry),
        "prevention": build_prevention(accident_type),
        "source": raw.get("source") or "뉴스",
        "url": raw["url"],
        "fetchedAt": int(now_kst.timestamp() * 1000),
        "_ts": pub_dt.timestamp(),
        "_kind": "news",
    }


def fetch_google_news_items(queries: list[str] | None = None, pause: float = 0.6) -> list[dict]:
    """여러 검색어로 Google News RSS 를 조회해 원시 기사(제목·출처·시각)를 모은다."""
    raw_items: list[dict] = []
    for i, q in enumerate(queries or GOOGLE_NEWS_QUERIES):
        url = (
            "https://news.google.com/rss/search?q="
            + urllib.parse.quote(q)
            + "&hl=ko&gl=KR&ceid=KR:ko"
        )
        try:
            body = _http_get(url, timeout=25)
            got = parse_google_news_rss(body)
            print(f"    · Google News RSS '{q}' → {len(got)}건")
            raw_items.extend(got)
        except Exception as exc:  # noqa: BLE001
            print(f"    · Google News RSS '{q}' 실패(계속): {exc}")
        if pause and i < len(queries or GOOGLE_NEWS_QUERIES) - 1:
            time.sleep(pause)
    return raw_items


# 같은 사고를 다뤄도 '사건 식별'이 안 되는 흔한 낱말
_GENERIC_TOKENS = {
    "근로자", "작업자", "노동자", "일용직", "사망사고", "중대재해", "중대재해처벌법", "산업재해", "산재",
    "사고", "현장", "공장", "공사장", "공사현장", "건설현장", "사업장", "숨져", "숨진", "숨졌다",
    "사망", "부상", "중상", "경상", "의식불명", "추락", "추락사", "끼임", "감전", "질식", "폭발",
    "화재", "붕괴", "매몰", "깔려", "발생", "단독", "속보", "오늘", "이번", "지난", "관련", "원인",
    "조사", "경찰", "노동부", "고용노동부", "작업", "작업중", "작업중이던", "일하던", "작업하던",
    "아파트", "건설", "제조", "물류", "창고", "조선소", "반도체", "자동차", "서울", "부산", "대구",
    "인천", "광주", "대전", "울산", "세종", "경기", "강원", "충북", "충남", "전북", "전남", "경북", "경남", "제주",
    "공사장서", "현장서", "공장서", "야적장서", "사업장서", "노동자", "작업자", "노조", "촉구", "작업중지",
    "흙덩이에", "연기", "주민들", "대피하고",
}



def _title_bigrams(title: str) -> set[str]:
    """흔한 낱말(근로자·사망 등)을 뺀 핵심 어절로 제목 2-gram 집합을 만든다."""
    toks = _TOKEN_SPLIT.split(title or "")
    core = [
        t for t in toks
        if t and t not in _GENERIC_TOKENS and not re.fullmatch(r"\d+대?", t)
        and t not in ("속보", "단독", "영상", "사진", "종합", "단독입수", "확인")
    ]
    t = "".join(core) if core else _norm_text(title)
    return {t[i:i + 2] for i in range(max(0, len(t) - 1))}


def title_similarity(a: str, b: str) -> float:
    sa, sb = _title_bigrams(a), _title_bigrams(b)
    if not sa or not sb:
        return 0.0
    inter = len(sa & sb)
    return inter / min(len(sa), len(sb))  # 겹침 계수(짧은 제목 기준)


_TOKEN_SPLIT = re.compile(r"[^0-9A-Za-z가-힣]+")
def _specific_tokens(title: str) -> set[str]:
    toks = {t for t in _TOKEN_SPLIT.split(title or "") if len(t) >= 4}
    return {t for t in toks if t not in _GENERIC_TOKENS}


def same_event_by_name(a: str, b: str) -> bool:
    """화재·사고 기사 제목에 회사·현장 고유명사(4자 이상)가 같이 있으면 같은 사고로 본다.
    (조사가 붙어 '한화오션에'처럼 달라도 한쪽이 다른 쪽을 포함하면 같은 이름으로 본다)"""
    ta, tb = _specific_tokens(a), _specific_tokens(b)
    if ta & tb:
        return True
    for x in ta:
        if len(x) < 4:
            continue
        for y in tb:
            if len(y) >= 4 and (x in y or y in x):
                return True
    return False


def cluster_news_candidates(candidates: list[dict], sim_threshold: float = 0.42) -> list[dict]:
    """같은 사고를 다룬 여러 기사를 하나로 묶어 대표 기사 1건만 남긴다."""
    dedup: dict[str, dict] = {}
    for c in candidates:
        dedup.setdefault(c["id"], c)
    ordered = sorted(
        dedup.values(),
        key=lambda c: (SOURCE_PRIORITY.get(c["source"], 50), c["title"].count("…"), c["title"].count("..."), len(c["title"])),
    )
    clusters: list[list[dict]] = []
    for c in ordered:
        placed = False
        for cl in clusters:
            rep = cl[0]
            delta = abs(rep["_ts"] - c["_ts"])
            # 같은 회사·현장 고유명사가 함께 나오면 유형 표기가 달라도 같은 사고로 묶는다(보도 간격 6일까지)
            if delta <= 6 * 86400 and same_event_by_name(rep["title"], c["title"]):
                cl.append(c)
                placed = True
                break
            if delta > 3 * 86400:
                continue
            if rep["accidentType"] != c["accidentType"]:
                continue
            sim = title_similarity(rep["title"], c["title"])
            same_area = (
                rep["accidentType"] != "기타" and rep["region"] != "전국"
                and rep["region"] == c["region"]
            )
            day_diff = abs((rep["_ts"] // 86400) - (c["_ts"] // 86400))
            # 같은 지역·같은 유형의 사고가 하루 안에 보도됐다면 제목 표현이 달라도 같은 사고일 가능성이 크다
            if sim >= sim_threshold or (same_area and day_diff <= 1 and sim >= 0.12):
                cl.append(c)
                placed = True
                break
        if not placed:
            clusters.append([c])
    reps = []
    for cl in clusters:
        rep = dict(cl[0])
        # 대표 기사가 '기타'인데 같은 사고 다른 기사가 유형을 밝혔으면 그 유형을 쓴다
        if rep["accidentType"] == "기타":
            typed = next((x for x in cl if x["accidentType"] != "기타"), None)
            if typed:
                rep["accidentType"] = typed["accidentType"]
                rep["prevention"] = build_prevention(typed["accidentType"])
                rep["summary"] = build_news_summary(rep["title"], rep["accidentType"], rep["region"], rep["industry"])
        rep["date"] = max(x["date"] for x in cl)  # 가장 최근 보도일
        rep["_ts"] = max(x["_ts"] for x in cl)
        reps.append(rep)
    reps.sort(key=lambda c: -c["_ts"])
    return reps


def collect_news_alerts(raw_items: list[dict], now_kst: datetime) -> list[dict]:
    cands = []
    for raw in raw_items:
        c = _news_candidate(raw, now_kst)
        if c:
            cands.append(c)
    return cluster_news_candidates(cands)


# ============================ 고용노동부 보도자료 ============================

def _strip_tags(segment: str) -> str:
    txt = re.sub(r"<br\s*/?>", "\n", segment)
    txt = re.sub(r"<[^>]+>", "", txt)
    txt = html.unescape(txt).replace("\xa0", " ")
    lines = [re.sub(r"[ \t]+", " ", ln).strip() for ln in txt.split("\n")]
    return "\n".join([ln for ln in lines if ln])


def parse_moel_list(html_text: str) -> list[dict]:
    rows = re.findall(
        r'<a href="enewsView\.do\?news_seq=(\d+)"[^>]*title="([^"]*)"',
        html_text,
    )
    dates = re.findall(r'<td aria-label="등록일">([\d.]+)</td>', html_text)
    out = []
    for i, (seq, title) in enumerate(rows):
        if i >= len(dates):
            break
        d = dates[i].strip(".").split(".")
        if len(d) != 3:
            continue
        out.append({
            "seq": seq,
            "title": html.unescape(title).strip(),
            "date": f"{d[0]}-{d[1]}-{d[2]}",
            "url": MOEL_VIEW_URL.format(seq=seq),
        })
    return out


def parse_moel_detail(html_text: str) -> tuple[str, str, str]:
    """상세 페이지 → (제목, 등록일 YYYY-MM-DD, 본문 텍스트)."""
    m = re.search(r"<dt>제목</dt>\s*<dd>(.*?)</dd>", html_text, re.S)
    title = html.unescape(re.sub(r"<[^>]+>", "", m.group(1))).strip() if m else ""
    dm = re.search(r"<dt>등록일</dt>\s*<dd>([^<]+)", html_text)
    date = dm.group(1).replace("&nbsp;", "").strip().replace(".", "-") if dm else ""
    idx = html_text.find("b_content news_content")
    body = ""
    if idx >= 0:
        seg = html_text[idx:]
        seg = seg[seg.find(">") + 1:]
        end = seg.find("</div>")
        body = _strip_tags(seg[: end if end > 0 else 40000])
    return title, date, body


def summarize_moel_body(body: str, max_len: int = 120) -> str:
    """본문 첫머리의 핵심 문장(보통 첫 불릿 요약)을 1줄로 줄인다."""
    lines = [ln.lstrip("-•· ").strip() for ln in (body or "").split("\n") if len(ln.strip()) >= 8]
    if not lines:
        return ""
    out = re.split(r"(?<=다\.)\s", lines[0])[0].strip()
    if len(out) < 30 and len(lines) > 1:
        out = f"{out} · {lines[1].strip()}"
    if len(out) > max_len:
        out = out[: max_len - 1].rstrip() + "…"
    return out


def moel_title_relevant(title: str) -> bool:
    t = title or ""
    if not any(k in t for k in MOEL_TITLE_MUST):
        return False
    if any(k in t for k in ["예방합니다", "행정예고", "포상금", "사각지대 해소", "제도적 기반", "나눠요", "위험성평가를 반드시"]):
        return False
    return True


def fetch_moel_press(now_kst: datetime, limit_items: int = 8, max_official: int = MAX_OFFICIAL) -> list[dict]:
    """고용노동부 보도자료 검색('중대재해') → 최근 글 중 중대재해 관련 공식 발표만 상세 요약과 함께 반환."""
    try:
        data = urllib.parse.urlencode({
            "pageIndex": 1, "bbs_id": 12, "searchField": 3, "searchText": MOEL_SEARCH_TEXT, "pageUnit": 20,
        }).encode("utf-8")
        req = urllib.request.Request(MOEL_LIST_URL, data=data, headers={"User-Agent": UA, "Accept-Language": "ko-KR,ko;q=0.9"})
        with urllib.request.urlopen(req, timeout=30) as res:
            html_text = res.read().decode("utf-8", "ignore")
        rows = parse_moel_list(html_text)
    except Exception as exc:  # noqa: BLE001
        print(f"    · 고용노동부 보도자료 목록 실패(계속): {exc}")
        return []

    cutoff = (now_kst - timedelta(days=21)).strftime("%Y-%m-%d")  # 공식 발표는 빈도가 낮아 21일까지
    picked: list[dict] = []
    for row in rows:
        if row["date"] < cutoff:
            continue
        if not moel_title_relevant(row["title"]):
            continue
        try:
            detail_html = _http_get(row["url"], timeout=30).decode("utf-8", "ignore")
            d_title, d_date, body = parse_moel_detail(detail_html)
        except Exception as exc:  # noqa: BLE001
            print(f"    · 고용노동부 상세 실패 {row['seq']}(계속): {exc}")
            continue
        if not body:
            continue
        text_for_class = (d_title or row["title"]) + " " + body[:4000]
        accident_type = classify_accident_type_by_frequency(text_for_class)
        region = classify_region((d_title or row["title"]) + " " + body[:1500])
        industry = classify_industry((d_title or row["title"]) + " " + body[:1500])
        title = (d_title or row["title"])[:MAX_TITLE_LEN]
        picked.append({
            "id": "moel_" + row["seq"],
            "title": title,
            "date": d_date or row["date"],
            "region": region,
            "industry": industry,
            "accidentType": accident_type,
            "summary": summarize_moel_body(body),
            "prevention": build_prevention(accident_type),
            "source": "고용노동부",
            "url": row["url"],
            "fetchedAt": int(now_kst.timestamp() * 1000),
            "_ts": datetime.strptime(d_date or row["date"], "%Y-%m-%d").replace(tzinfo=KST).timestamp() + 43200,
            "_kind": "official",
        })
        if len(picked) >= max_official:
            break
        time.sleep(0.4)
    picked.sort(key=lambda x: -x["_ts"])
    return picked


# ============================ 합치기 ============================

def public_alert(a: dict) -> dict:
    """저장용 필드만 추린다(내부 정렬 키 제거)."""
    return {
        "id": a["id"], "title": a["title"], "date": a["date"], "region": a["region"],
        "industry": a["industry"], "accidentType": a["accidentType"], "summary": a["summary"],
        "prevention": a["prevention"], "source": a["source"], "url": a["url"], "fetchedAt": a["fetchedAt"],
    }


def merge_alerts(news: list[dict], official: list[dict], max_alerts: int = MAX_ALERTS, max_official: int = MAX_OFFICIAL) -> list[dict]:
    """최신 뉴스 사고 + 공식 발표(최대 3건)를 날짜순으로 합쳐 최대 15건."""
    off = sorted(official, key=lambda x: -x["_ts"])[:max_official]
    news_sorted = sorted(news, key=lambda x: -x["_ts"])
    news_slots = max_alerts - len(off)
    picked = news_sorted[: max(0, news_slots)]
    # 뉴스가 부족하면 남은 공식 발표로 채움
    if len(picked) < max_alerts and len(official) > len(off):
        extra = sorted(official, key=lambda x: -x["_ts"])[len(off): len(off) + (max_alerts - len(picked))]
        off = off + extra
    combined = sorted(picked + off, key=lambda x: -x["_ts"])[:max_alerts]
    return [public_alert(a) for a in combined]


def collect_alerts(now_kst: datetime | None = None, fetch_news=fetch_google_news_items, fetch_official=fetch_moel_press) -> list[dict]:
    now_kst = now_kst or datetime.now(KST)
    print(f"[{now_kst.strftime('%Y-%m-%d %H:%M')} KST] 중대재해 알림 수집 시작")
    raw = fetch_news(GOOGLE_NEWS_QUERIES)
    news = collect_news_alerts(raw, now_kst)
    print(f"  · 뉴스 사고 후보 {len(news)}건(중복 사고 묶음 후)")
    official = fetch_official(now_kst)
    print(f"  · 고용노동부 공식 발표 {len(official)}건")
    alerts = merge_alerts(news, official)
    print(f"  · 최종 알림 {len(alerts)}건")
    for a in alerts:
        print(f"    - {a['date']} [{a['accidentType']}] {a['region']}/{a['industry']} · {a['title']} ({a['source']})")
    return alerts


# ============================ 푸시 대상·문구 ============================

def collect_push_targets(db) -> dict:
    """푸시 대상: (a) 알림 허용+토큰 차량 (b) 토큰 보유 소팀장·본부 (c) 활성 웹 푸시 구독자."""
    fcm: list[tuple[str, str]] = []
    vehicle_ids_active: set[str] = set()
    try:
        for snap in db.collection("vehicles").where("active", "==", True).stream():
            v = snap.to_dict() or {}
            vehicle_ids_active.add(snap.id)
            token = (v.get("fcmToken") or "").strip() if isinstance(v.get("fcmToken"), str) else ""
            perm = str(v.get("notificationPermission") or "").strip()
            if token and perm == "granted":
                fcm.append((f"vehicle:{snap.id}", token))
    except Exception as exc:  # noqa: BLE001
        print(f"    · 차량 대상 조회 실패: {exc}")
    try:
        for snap in db.collection("branches").stream():
            b = snap.to_dict() or {}
            token = b.get("managerFcmToken") if isinstance(b.get("managerFcmToken"), str) else ""
            if token and token.strip() and b.get("managerActive") is True and b.get("approvalStatus") == "APPROVED":
                fcm.append((f"manager:{snap.id}", token.strip()))
    except Exception as exc:  # noqa: BLE001
        print(f"    · 소팀장 대상 조회 실패: {exc}")
    try:
        for snap in db.collection("hq_admins").stream():
            h = snap.to_dict() or {}
            token = h.get("fcmToken") if isinstance(h.get("fcmToken"), str) else ""
            if token and token.strip() and h.get("approvalStatus") == "APPROVED":
                fcm.append((f"hq:{snap.id}", token.strip()))
    except Exception as exc:  # noqa: BLE001
        print(f"    · 본부 대상 조회 실패: {exc}")

    web: list[dict] = []
    try:
        for snap in db.collection("web_push_subscriptions").where("active", "==", True).stream():
            s = dict(snap.to_dict() or {}, _id=snap.id)
            role = s.get("role")
            if role == "vehicle" and s.get("vehicleId") not in vehicle_ids_active:
                continue
            if role not in ("vehicle", "branch_manager", "hq", "master"):
                continue
            if not (s.get("endpoint") and s.get("p256dh") and s.get("auth")):
                continue
            web.append(s)
    except Exception as exc:  # noqa: BLE001
        print(f"    · 웹 푸시 구독 조회 실패: {exc}")
    return {"fcm": fcm, "web": web}


def build_push_notification(new_alerts: list[dict]) -> tuple[str, str]:
    """새 글(최신순) 목록 → (제목, 본문). 여러 건이면 최신 1건 + '외 N건'."""
    first = new_alerts[0]
    title = f"{PUSH_TITLE_PREFIX} · {first.get('accidentType') or '기타'}"
    headline = (first.get("title") or "").strip()
    if len(headline) > PUSH_BODY_TITLE_LIMIT:
        headline = headline[: PUSH_BODY_TITLE_LIMIT - 1].rstrip() + "…"
    extra = f" 외 {len(new_alerts) - 1}건" if len(new_alerts) > 1 else ""
    body = f"{headline}{extra} — {PUSH_BODY_SUFFIX}"
    return title, body


def select_new_alerts(alerts: list[dict], notified_ids: list[str] | set[str]) -> list[dict]:
    notified = set(notified_ids or [])
    return [a for a in alerts if a["id"] not in notified]


def cap_notified_ids(ids: list[str], limit: int = MAX_NOTIFIED_IDS) -> list[str]:
    seen: list[str] = []
    for x in ids:
        if x and x not in seen:
            seen.append(x)
    return seen[-limit:]


# ============================ Firestore 반영·푸시 ============================

def init_firebase():
    """환경 변수 FIREBASE_SERVICE_ACCOUNT 로 firebase-admin 초기화(dispatch_pushes 와 동일)."""
    import firebase_admin
    from firebase_admin import credentials, firestore, messaging

    raw = os.environ.get("FIREBASE_SERVICE_ACCOUNT", "").strip()
    if not raw:
        raise SystemExit("환경변수 FIREBASE_SERVICE_ACCOUNT(서비스 계정 JSON)가 필요합니다.")
    info = json.loads(raw)
    if not firebase_admin._apps:
        firebase_admin.initialize_app(credentials.Certificate(info))
    return firestore.client(), firestore, messaging


def _dp():
    try:
        import dispatch_pushes as dp  # 실행: python scheduler/update_major_disasters.py
    except ImportError:  # 패키지로 import 되는 경우
        from scheduler import dispatch_pushes as dp  # type: ignore
    return dp


def send_major_disaster_push(db, messaging, new_alerts: list[dict], dry_run: bool = False) -> dict:
    """새 중대재해 알림 1회 푸시(FCM + 웹 푸시). dry_run 이면 대상만 출력."""
    title, body = build_push_notification(new_alerts)
    targets = collect_push_targets(db)
    fcm = targets["fcm"]
    web = targets["web"]
    data = {
        "type": "major_disaster",
        "go": "disaster",
        "alertId": new_alerts[0]["id"],
        "url": CLICK_URL,
    }
    print(f"  → 자동 푸시 1회: '{title}' / '{body}'")
    print(f"    · FCM 대상 {len(fcm)}개(차량 {sum(1 for k, _ in fcm if k.startswith('vehicle:'))} · 소팀장 {sum(1 for k, _ in fcm if k.startswith('manager:'))} · 본부 {sum(1 for k, _ in fcm if k.startswith('hq:'))}) · 웹 푸시 {len(web)}개")
    if dry_run:
        for key, token in fcm:
            print(f"    · DRY-RUN FCM 대상 {key}: {str(token)[:14]}…")
        for s in web:
            print(f"    · DRY-RUN 웹 푸시 대상 {s.get('_id')} ({s.get('role')}/{s.get('vehicleId') or '-'})")
        return {"fcm": 0, "web": 0, "targets": {"fcm": len(fcm), "web": len(web)}}

    dp = _dp()
    success, failed, invalid = (0, 0, [])
    if fcm and messaging is not None:
        success, failed, invalid = dp.send_to_tokens(messaging, fcm, title, body, data, channel_id=CHANNEL_ID)
        # 만료 토큰 정리: vehicle:{id} → vehicles.fcmToken=None (관리자는 건드리지 않음)
        for key in invalid:
            if key.startswith("vehicle:"):
                vid = key.split(":", 1)[1]
                try:
                    db.collection("vehicles").document(vid).update({"fcmToken": None})
                except Exception:  # noqa: BLE001
                    pass
    web_success, web_failed, web_expired = (0, 0, [])
    if web:
        web_success, web_failed, web_expired = dp.send_web_pushes(
            web, title, body, data, tag=f"major_disaster_{new_alerts[0]['id']}", url=CLICK_URL
        )
        for sid in web_expired:
            try:
                db.collection("web_push_subscriptions").document(sid).update({"active": False})
            except Exception:  # noqa: BLE001
                pass
    print(f"    → 결과: FCM 성공 {success}/실패 {failed} · 웹 푸시 성공 {web_success}/실패 {web_failed}")
    return {"fcm": success, "web": web_success, "targets": {"fcm": len(fcm), "web": len(web)}}


def major_disaster_refresh_due(existing: dict | None, now_ms: int, min_interval_ms: int) -> bool:
    """기존 문서의 updatedAt 기준으로 갱신 주기(기본 110분)가 지났는지 판단한다."""
    if min_interval_ms <= 0:
        return True
    if not existing or existing.get("bootstrapDone") is not True:
        return True
    try:
        last = int(existing.get("updatedAt"))
    except (TypeError, ValueError):
        return True
    return (now_ms - last) >= min_interval_ms


def refresh_major_disaster_alerts(
    db,
    firestore,
    messaging=None,
    now_kst: datetime | None = None,
    dry_run: bool = False,
    force_bootstrap: bool = False,
    min_interval_ms: int = 0,
    alerts_fetcher=collect_alerts,
    push_sender=send_major_disaster_push,
) -> bool:
    """system_config/major_disaster_alerts 갱신 + 새 글 1회 푸시. 갱신했으면 True.

    min_interval_ms > 0 이면 기존 문서 updatedAt 이 그보다 최근일 때 건너뜁니다
    (dispatch_pushes.py 가 5분마다 실행되므로 MAJOR_DISASTER_INTERVAL_MS=110분으로 2시간 주기 실행).
    """
    now_kst = now_kst or datetime.now(KST)
    now_ms = int(now_kst.timestamp() * 1000)
    ref = db.collection(DOC_COLLECTION).document(DOC_ID)

    existing = None
    try:
        snap = ref.get()
        if snap.exists:
            existing = snap.to_dict() or {}
    except Exception as exc:  # noqa: BLE001
        print(f"- 기존 중대재해 알림 문서 조회 실패(새로 적재 시도): {exc}")

    if existing is not None and force_bootstrap is False and not major_disaster_refresh_due(existing, now_ms, min_interval_ms):
        print(f"- 중대재해 알림: 최근 갱신 후 {min_interval_ms // 60000}분 경과 전 → 건너뜀")
        return False

    alerts = alerts_fetcher(now_kst)
    if not alerts:
        print("- 수집된 중대재해 알림이 없습니다 → 기존 문서 유지")
        return False

    bootstrap = force_bootstrap or existing is None or existing.get("bootstrapDone") is not True
    old_notified = list(existing.get("alertNotifiedIds") or []) if isinstance(existing, dict) else []

    if bootstrap:
        new_alerts: list[dict] = []
        notified = cap_notified_ids(old_notified + [a["id"] for a in alerts])
        print(f"- 부트스트랩: 초기 적재 {len(alerts)}건을 alertNotifiedIds 에 채웁니다(푸시 없음)")
    else:
        new_alerts = select_new_alerts(alerts, old_notified)
        notified = list(old_notified)
        print(f"- 새 중대재해 알림: {len(new_alerts)}건 (기존 알림 {len(alerts) - len(new_alerts)}건 유지)")

    doc = {
        "alerts": alerts,
        "latestAlertId": alerts[0]["id"] if alerts else "",
        "updatedAt": now_ms,
        "alertNotifiedIds": notified,
        "bootstrapDone": True,
    }

    if dry_run:
        if new_alerts:
            print(f"- DRY-RUN: 새 글 {len(new_alerts)}건 → 푸시 1회 예정")
            try:
                push_sender(db, messaging, new_alerts, True)
            except TypeError:
                push_sender(db, messaging, new_alerts)
        else:
            print("- DRY-RUN: 새 글 없음 → 푸시 없음")
        print("- DRY-RUN → 저장하지 않음")
        return False

    if new_alerts:
        push_sender(db, messaging, new_alerts)
        notified = cap_notified_ids(notified + [a["id"] for a in new_alerts])
        doc["alertNotifiedIds"] = notified

    ref.set(doc)
    print(f"  → system_config/major_disaster_alerts 갱신 완료 ({len(alerts)}건 · latestAlertId={doc['latestAlertId']})")
    return True


def parse_args(argv=None):
    parser = argparse.ArgumentParser(description="호남안전ON 중대재해 알림 자동 수집·푸시")
    parser.add_argument("--dry-run", action="store_true", help="저장·발송 없이 수집 결과와 푸시 대상만 출력")
    parser.add_argument("--no-db", action="store_true", help="Firestore 없이 수집 결과만 출력")
    parser.add_argument("--force-bootstrap", action="store_true", help="기존 문서가 있어도 부트스트랩(푸시 없이 전체 알림 id 채움)으로 다시 적재")
    parser.add_argument("--min-interval-minutes", type=int, default=0, help="기존 문서 updatedAt 이후 이 시간(분)이 안 지났으면 건너뜀 (0=항상 갱신)")
    return parser.parse_args(argv)


def main(argv=None) -> int:
    args = parse_args(argv)
    if args.no_db:
        alerts = collect_alerts()
        print(json.dumps(alerts, ensure_ascii=False, indent=1))
        return 0 if alerts else 1

    db, firestore, messaging = init_firebase()
    ok = refresh_major_disaster_alerts(
        db, firestore, messaging, dry_run=args.dry_run, force_bootstrap=args.force_bootstrap,
        min_interval_ms=max(0, args.min_interval_minutes) * 60 * 1000,
    )
    return 0 if (ok or args.dry_run) else 1


if __name__ == "__main__":
    sys.exit(main())
