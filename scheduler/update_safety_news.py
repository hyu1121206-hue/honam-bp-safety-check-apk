#!/usr/bin/env python3
"""호남안전ON — 매일 '오늘의 안전 뉴스' 자동 갱신 (system_config/safety_news).

GitHub Actions 무료 Cron(push-scheduler.yml, 5분마다) 안에서 실행되며,
`system_config/safety_news` 문서의 date 가 오늘(한국시간)과 다를 때만 새 뉴스를 찾아 갱신합니다.
(무료 0원 · YouTube Data API 키 불필요 — 공식 YouTube 검색 페이지/채널 HTML 만 사용)

원칙
  · 공식 방송사(YouTube 공식 뉴스 채널) 뉴스 영상만 사용합니다. (YTN · KBS 뉴스 · MBCNEWS · SBS 뉴스 · JTBC News · 채널A News · MBN News · 연합뉴스)
  · 영상을 퍼오지 않고 임베드(oEmbed 200 확인) 가능한 videoId 만 저장합니다.
  · 교통·안전사고 관련 키워드(교통사고·화재·추락·빙판·한파·대피·음주운전·역주행·충돌·신호위반 등)만 고르고
    정치·경제·연예·국제(미국/중국 등) 기사는 제외합니다.
  · 최대 4건(v1.2.16). 저장 필드: date("YYYY-MM-DD"), updatedAt(epoch millis int), items[{title, source, youtubeUrl, videoId, summary, region}]
  · oEmbed 로 임베드 가능 여부를 확인하지 못한 영상은 넣지 않습니다.

사용 예
  python scheduler/update_safety_news.py --dry-run
  python scheduler/update_safety_news.py --force
"""
from __future__ import annotations

import argparse
import json
import re
import sys
import urllib.parse
import urllib.request
from datetime import datetime
from zoneinfo import ZoneInfo

KST = ZoneInfo("Asia/Seoul")
UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/122.0 Safari/537.36"
)

# 공식 방송사 YouTube 채널명 -> 문서에 저장할 짧은 출처명
OFFICIAL_CHANNELS = {
    "YTN": "YTN",
    "KBS News": "KBS",
    "MBCNEWS": "MBC",
    "SBS 뉴스": "SBS",
    "JTBC News": "JTBC",
    "채널A News": "채널A",
    "MBN News": "MBN",
    "연합뉴스 Yonhapnews": "연합뉴스",
}

SEARCH_QUERIES = ["교통사고", "교통사고 뉴스", "안전사고", "화재 대피", "빙판길 사고", "음주운전 사고", "추락 사고", "한파 사고"]

# 오늘의 안전 뉴스로 쓸 교통·안전사고 키워드
INCLUDE_KEYWORDS = [
    "교통사고", "사고", "화재", "불이", "큰불", "추락", "충돌", "추돌", "전복", "빙판", "블랙아이스",
    "한파", "폭설", "대설", "눈길", "대피", "부상", "사망", "숨져", "숨지", "음주운전", "음주",
    "역주행", "횡단보도", "신호위반", "급발진", "교통통제", "교통 통제", "제설", "안전사고",
]
EXCLUDE_KEYWORDS = [
    "탄핵", "정당", "국회", "대선", "선거", "주식", "코스피", "코스닥", "환율", "물가", "금리",
    "부동산", "아파트값", "야구", "축구", "농구", "배구", "골프", "연예", "아이돌", "드라마",
    "결혼", "이혼", "쿠바", "트럼프", "우크라", "러시아", "이란", "이스라엘", "대만", "F-16", "미국",
    "중국", "일본", "AI", "반도체", "수출", "물가상승", "경제전망", "환급", "카드",
]

REGION_KEYWORDS = [
    "서울", "부산", "대구", "인천", "광주", "대전", "울산", "세종", "경기", "강원", "충북", "충남",
    "전북", "전남", "경북", "경남", "제주",
]


def _http_get(url: str, timeout: int = 25) -> str:
    req = urllib.request.Request(
        url, headers={"User-Agent": UA, "Accept-Language": "ko-KR,ko;q=0.9"}
    )
    with urllib.request.urlopen(req, timeout=timeout) as res:
        return res.read().decode("utf-8", "ignore")


def _search_videos(query: str, sp: str = "EgIIAg%3D%3D") -> list[dict]:
    """YouTube 검색 결과(오늘 업로드 필터)에서 videoRenderer 정보를 뽑는다."""
    url = (
        "https://www.youtube.com/results?search_query="
        + urllib.parse.quote(query)
        + "&sp="
        + sp
        + "&hl=ko&gl=KR"
    )
    try:
        html = _http_get(url)
    except Exception as exc:  # noqa: BLE001
        print(f"    · 검색 실패({query}): {exc}")
        return []
    m = re.search(r"var ytInitialData = (\{.*?\});</script>", html, re.S)
    if not m:
        return []
    try:
        data = json.loads(m.group(1))
    except json.JSONDecodeError:
        return []

    out: list[dict] = []

    def walk(o):
        if isinstance(o, dict):
            if "videoRenderer" in o:
                v = o["videoRenderer"]
                title = "".join(r.get("text", "") for r in (v.get("title") or {}).get("runs", []))
                channel = "".join(r.get("text", "") for r in (v.get("ownerText") or {}).get("runs", [])).strip()
                pub = ((v.get("publishedTimeText") or {}).get("simpleText") or "").strip()
                duration = ((v.get("lengthText") or {}).get("simpleText") or "").strip()
                snippet = ""
                try:
                    runs = v["detailedMetadataSnippets"][0]["snippetText"]["runs"]
                    snippet = "".join(r.get("text", "") for r in runs).strip()
                except Exception:  # noqa: BLE001
                    snippet = ""
                out.append(
                    {
                        "videoId": v.get("videoId"),
                        "title": title.strip(),
                        "channel": channel,
                        "pub": pub,
                        "duration": duration,
                        "snippet": snippet,
                        "query": query,
                    }
                )
            for val in o.values():
                walk(val)
        elif isinstance(o, list):
            for x in o:
                walk(x)

    walk(data)
    return out


def _relative_minutes(pub: str) -> int:
    """'12분 전' / '3시간 전' / '1일 전' 문자열을 분 단위로 바꾼다(모르면 큰 값)."""
    s = (pub or "").replace(" ", "")
    m = re.search(r"(\d+)\s*(분|시간|일|주|개월|년)전", s)
    if m:
        n = int(m.group(1))
        unit = m.group(2)
        return {"분": n, "시간": n * 60, "일": n * 1440, "주": n * 10080, "개월": n * 43200, "년": n * 525600}.get(unit, 999999)
    if "어제" in s:
        return 1440
    if "방금" in s or "초전" in s:
        return 1
    return 999999


def _is_official(channel: str) -> bool:
    c = re.sub(r"\s+", " ", (channel or "").strip())
    return c in OFFICIAL_CHANNELS


def _source_of(channel: str) -> str:
    c = re.sub(r"\s+", " ", (channel or "").strip())
    return OFFICIAL_CHANNELS.get(c, c[:12])


def _score(item: dict) -> int:
    title = item.get("title", "")
    text = title + " " + item.get("snippet", "")
    if any(bad in title for bad in EXCLUDE_KEYWORDS):
        return -1
    hits = sum(1 for k in INCLUDE_KEYWORDS if k in text)
    if hits == 0:
        return -1
    minutes = _relative_minutes(item.get("pub", ""))
    recency = 30 if minutes <= 360 else 22 if minutes <= 1440 else 10 if minutes <= 2880 else 0
    traffic_bonus = 8 if any(k in text for k in ["교통사고", "횡단보도", "음주운전", "역주행", "빙판", "추돌", "교통통제", "교통 통제", "신호위반"]) else 0
    return recency + hits * 3 + traffic_bonus


def _region_of(item: dict) -> str:
    text = item.get("title", "") + " " + item.get("snippet", "")
    for r in REGION_KEYWORDS:
        if r in text:
            return r
    return "전국"


def _clean_summary(item: dict) -> str:
    sn = re.sub(r"\s+", " ", item.get("snippet", "")).strip()
    sn = re.sub(r"#\S+", "", sn).strip()
    if not sn:
        sn = item.get("title", "")
    # 문장 단위로 2문장 또는 140자 안팎
    parts = re.split(r"(?<=[.!?다])\s+", sn)
    out = ""
    for p in parts:
        if not p:
            continue
        if len(out) + len(p) > 140 and out:
            break
        out = (out + " " + p).strip()
        if len(out) >= 90:
            break
    if not out:
        out = sn
    return out[:160].strip()


def _embeddable(video_id: str) -> bool:
    """YouTube oEmbed 200 = 공개 + 임베드 허용 영상."""
    if not re.fullmatch(r"[A-Za-z0-9_-]{11}", video_id or ""):
        return False
    try:
        url = (
            "https://www.youtube.com/oembed?url="
            + urllib.parse.quote(f"https://www.youtube.com/watch?v={video_id}")
            + "&format=json"
        )
        _http_get(url, timeout=15)
        return True
    except Exception:  # noqa: BLE001
        return False


def fetch_daily_news(max_items: int = 4) -> list[dict]:
    """오늘 업로드된 공식 방송사 교통·안전사고 뉴스 영상 2~4건을 고른다."""
    seen: dict[str, dict] = {}
    for sp in ("EgIIAg%3D%3D", "EgIIAw%3D%3D"):  # 오늘 → 이번 주 순으로 부족하면 보충
        for q in SEARCH_QUERIES:
            for v in _search_videos(q, sp=sp):
                vid = v.get("videoId")
                if not vid or vid in seen:
                    continue
                if not _is_official(v.get("channel", "")):
                    continue
                if _score(v) < 0:
                    continue
                seen[vid] = v
            if len(seen) >= max_items * 6:
                break
        if len([s for s in seen.values() if _score(s) > 0]) >= max_items * 2:
            break

    ranked = sorted(seen.values(), key=lambda v: (-_score(v), _relative_minutes(v.get("pub", ""))))
    picked: list[dict] = []
    used_sources: set[str] = set()
    used_titles: set[str] = set()

    def norm_title(t: str) -> str:
        return re.sub(r"[\s\W]+", "", t)[:40]

    # 1차: 출처가 겹치지 않게, 2차: 남은 것에서 채움
    for strict_source in (True, False):
        for v in ranked:
            if len(picked) >= max_items:
                break
            if v in picked:
                continue
            src = _source_of(v.get("channel", ""))
            if strict_source and src in used_sources:
                continue
            nt = norm_title(v.get("title", ""))
            if nt in used_titles:
                continue
            if not _embeddable(v["videoId"]):
                continue
            picked.append(v)
            used_sources.add(src)
            used_titles.add(nt)
        if len(picked) >= max_items:
            break

    items: list[dict] = []
    for v in picked[:max_items]:
        items.append(
            {
                "title": v.get("title", "")[:120],
                "source": _source_of(v.get("channel", "")),
                "youtubeUrl": f"https://www.youtube.com/watch?v={v['videoId']}",
                "videoId": v["videoId"],
                "summary": _clean_summary(v),
                "region": _region_of(v),
            }
        )
    return items


def refresh_safety_news(db, firestore, now_kst: datetime | None = None, force: bool = False, dry_run: bool = False) -> bool:
    """system_config/safety_news 가 오늘 날짜가 아니면 새 뉴스로 갱신한다. 갱신했으면 True."""
    now_kst = now_kst or datetime.now(KST)
    date_str = now_kst.strftime("%Y-%m-%d")
    ref = db.collection("system_config").document("safety_news")
    if not force:
        try:
            snap = ref.get()
            if snap.exists and ((snap.to_dict() or {}).get("date") == date_str):
                print(f"- 오늘의 안전 뉴스: 이미 {date_str} 최신 상태 → 건너뜀")
                return False
        except Exception as exc:  # noqa: BLE001
            print(f"- 오늘의 안전 뉴스 확인 실패: {exc}")

    print(f"- 오늘의 안전 뉴스 갱신 시작 ({date_str})")
    items = fetch_daily_news(max_items=4)
    if not items:
        print("  · 오늘 자 공식 방송사 교통·안전 뉴스 영상을 찾지 못했습니다. (내일 다시 시도)")
        return False
    for it in items:
        print(f"    · {it['source']} [{it['region']}] {it['title']} ({it['videoId']})")
    if dry_run:
        print("  · DRY-RUN → 저장하지 않음")
        return False
    ref.set(
        {
            "date": date_str,
            # ⚠ updatedAt 은 반드시 정수(epoch millis, integerValue) — Timestamp/문자열 금지
            "updatedAt": int(now_kst.timestamp() * 1000),
            "items": items,
        }
    )
    print(f"  → system_config/safety_news 갱신 완료 ({len(items)}건)")
    return True


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="호남안전ON 오늘의 안전 뉴스 자동 갱신")
    parser.add_argument("--force", action="store_true", help="오늘 날짜여도 다시 갱신")
    parser.add_argument("--dry-run", action="store_true", help="저장하지 않고 후보만 출력")
    parser.add_argument("--no-db", action="store_true", help="Firestore 없이 후보 검색만 테스트")
    args = parser.parse_args(argv)

    if args.no_db:
        items = fetch_daily_news(4)
        print(json.dumps(items, ensure_ascii=False, indent=1))
        return 0 if items else 1

    import os
    import firebase_admin
    from firebase_admin import credentials, firestore

    raw = os.environ.get("FIREBASE_SERVICE_ACCOUNT", "").strip()
    if not raw:
        raise SystemExit("환경변수 FIREBASE_SERVICE_ACCOUNT(서비스 계정 JSON)가 필요합니다.")
    if not firebase_admin._apps:
        firebase_admin.initialize_app(credentials.Certificate(json.loads(raw)))
    db = firestore.client()
    refresh_safety_news(db, firestore, force=args.force, dry_run=args.dry_run)
    return 0


if __name__ == "__main__":
    sys.exit(main())
