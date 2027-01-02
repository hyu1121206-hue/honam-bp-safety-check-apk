/* 호남안전ON PWA 서비스 워커 — 앱 껍데기(HTML/CSS/JS/아이콘)를 캐시해 빠르게 열고 오프라인에서도 화면이 뜨게 합니다.
   Firestore 데이터는 Firebase SDK 가 직접 처리합니다(오프라인 쓰기 대기 미지원).
   v1.0.7: 웹 푸시(Web Push) push / notificationclick 핸들러 추가.
   v108-1: 차량 로그인 직후 '안전 알림 켜기' 유도 팝업(webpush.js·vehicle.js) 반영.
   v108-2: v1.0.8 — 소팀장 알림 시간표 개편(스케줄 시작·요청 리스트·주간/야간·일자 선택, manager.js·core.js).
   v109-1: v1.0.9 — 오늘의 안전 메시지 카드 클릭 → 체크리스트 이동, 소속 팀명 기반 소팀장 호칭, 알림 끄기 버튼 제거(필수 안전 알림 고정).
   v109-2: 새 버전 자동 업데이트 팝업 — 새 서비스워커는 [업데이트 적용] 메시지(SKIP_WAITING)를 받을 때까지 대기하고,
           첫 설치(기존 서비스워커 없음)일 때만 바로 활성화합니다.
   v110-1: v1.1.0 — 차량 화면 4개 탭(홈·안전체크·안전뉴스·제출기록) 분리 · 알림 회차별 독립 제출·카드 목록 작성 모달.
   v111-1: v1.1.1 — 안전 뉴스 시청 횟수 기록(news_views) · 관리자 현황 ‘안전뉴스 X/3건 (Y회)’ 배지 · CSV 열 추가 ·
           주행 중(GPS 15km/h 이상) 영상 시청 자동 차단 + 정차 확인 체크 폴백.
   v120-1: v1.2.0 — 차량·관리자 3종 점검 메뉴(블랙박스 점검 · 사다리 점검 · 차량용 소화기 점검 · monthly_inspections) ·
           사진 필수 최대 2장·다운로드/공유·재점검 생성 · 소화기 분기(1·4·7·10월 1~2일) 자동 팝업 · 관리자 현황 3종 배지·소팀 필터.
   v121-1: v1.2.1 — 차량 배포 전용 링크(?mode=vehicle) 접속 시 관리자·마스터 로그인 탭 숨김(차량 전용 화면 저장·유지,
           ?mode=admin 으로 해제) · 차량 초대 문자·선택 페이지 링크에 ?mode=vehicle 자동 포함.
   v122-1: v1.2.2 — 차량 가입 상태 판정 수정(웹앱 로그인도 가입 완료) · 실시간 로그인 상태 배지(초록 ● 로그인됨 / 빨강 ● 미로그인) ·
           [로그인 기록] 팝업(vehicle_login_logs) · 호출부호 중복 표기 정리 · 알림 시간표 빠른 시각(02/04/06/12/14/18/22시) ·
           주간 07:00~18:59 / 야간 19:00~06:59 로 기준 변경.
   v123-1: v1.2.3 — 재난문자급 긴급 알림(강한 진동 패턴 vibrate [500,150,500,150,500,150,800] · requireInteraction · renotify) ·
           알림 클릭 시 /app/?mode=vehicle&go=check 로 차량 '안전체크' 탭 직행(열려 있는 창은 포커스 + postMessage).
   v124-1: v1.2.4 — 알림 제목·본문 고정 멘트("호남안전ON" / "오늘도 안전! 안전 메시지 확인하세요." · 재알림 "[재알림 N차] …") ·
           계절×주야 안전 문구 1칸 1항목 개편 · 발송 완료 알림 삭제 · 차량 안전체크 최근 24시간 + 날짜별 넘김.
   v125-1: v1.2.5 — [알림 시간표] → [안전 점검스케줄] 이름 변경 · [점검 항목 관리] 통합(하단 접기/펼치기) ·
           발송 시각 빠른 버튼 09:00 추가(8개) · 안전 문구 최대 7개 확장 · 계절×주야 자동 문구 변주(4세트 순환) ·
           차량 홈·안전체크 알림 일정 실시간 구독(관리자 [삭제] 즉시 반영 · 열린 작성 모달 안전 종료).
   v126-1: v1.2.6 — 소팀장 [요청 리스트] 별도 탭 분리(오늘 현황 · 안전 점검스케줄 · 요청 리스트 … · 실시간 구독) ·
           스케줄 등록 성공 시 [요청 리스트] 탭 자동 이동 · 오늘 현황(소팀장)·현황(본부/마스터) 실시간 구독
           (daily_schedules · submissions · push_receipts · 삭제된 스케줄 제출 흔적 제외) · 회차 요약·배지 카드 하단 컴팩트 시간순 정렬.
           v126-1b: 안전 점검스케줄·요청 리스트 탭 상단에 남아 있던 로딩 스피너 잔상 제거.
   v127-1: v1.2.7 — 계절×주야 자동 문구를 「안전관리 문구 통합본」 10개 대분야 반영 · 계절×주야 8종 × 변주 5세트(총 40세트, 각 7칸)
           순환(변주 1/5 → 5/5) · 교차로 14항목 5세트 분산 · 야간 전 세트 관제 출동 보고 후 출발·
           '01시 이후 심야 지연출발은 휴게시간 사용 외 소명 불가.' 포함 · 세트마다 다른 마지막 당부 문구.
   v127-2: v1.2.7 — 안전 점검스케줄 맨 위 상단 [① 발송 대상 차량 선택] 체크박스(기본 0대 미선택 · 직접 체크 · 전체 선택/해제 ·
           1대 이상 필수) → daily_schedules.targetVehicleIds 저장 · 체크된 차량에만 발송(dispatch_pushes)·표시(vehicle)·
           집계(manager·admin·RoundBadges) · 요청 리스트 '대상: 전체/선택 N대' 배지 · 7일치 랜덤 생성도 대상 차량 적용.
   v128-1: v1.2.8 — 마스터·본부 [현황] 소팀 카드 접기/펼치기(아코디언 · 첫 소팀만 펼침 · 전체 펼치기/전체 접기 · ▼/▲) ·
           차량 카드 항목별 구역 분리(① 헤더 ② 안전메시지 체크 ③ 정기점검 3종 그리드 ④ 안전뉴스 말줄임 ⑤ 마지막 제출) ·
           회차 칩 날짜+시각(MM-DD HH:mm) · 제출 시각 초까지(MM-DD HH:mm:ss) · 실제 회차 기준 상태 배지(미제출 N대/진행중) 모순 수정.
   v128-2: v1.2.8 — 본부·마스터 [현황] 실시간 구독 콜백 tabToken ReferenceError 수정(isAlive 전달).
   v128-3: v1.2.8 — 차량 헤더 상태 배지 복원(미제출 N회/제출 완료/발송 전) · 예정만 있는 회차 요약 문구(발송 전 (예정 N회)/발송 놓침).
   v128-4: v1.2.8 — 소팀장 오늘 현황 푸시 수신 기록을 지사 범위 조회로 변경(규칙상 같은 지사만 목록 허용 · 로딩 지연 제거).
   v129-1: v1.2.9 — 마스터 [보안 관리] ⚡ DB 최적화 · 절약 모드(절약 모드 스위치 economyMode · 원터치 DB 최적화·정리 · 상태 점검 리포트) ·
           마스터·본부 [현황] 접혀 있는 소팀 실시간 구독 끄기(펼친 소팀만 차량·일정·제출·수신 기록 구독) · economyMode 실시간 반영.
   v1210-1: v1.2.10 — 소화기 분기 점검 기간 분리: 작성·업로드(새 점검 생성)는 1·4·7·10월 해당 월 전체(1일~말일) 가능 ·
           미제출 자동 팝업은 1·4·7·10월 1~2일만 · 안내 문구·버튼 활성 기준 통일.
   v1210-2: v1.2.10 — 알림 없는 임의 안전체크 제거: 차량 홈·안전체크 탭에서 대상 스케줄이 0건이면 "오늘 발송된 안전 알림이 없습니다." 빈 상태만 표시
           (기본 회차·작성 모달·알림 클릭 직행 차단) · 관리자/소팀장 현황에서 스케줄 0건 차량은 '발송 알림 없음'(회색) 배지.
   v1211-1: v1.2.11 — 회차 제출 상세 등 배지 줄 세로 줄바꿈 수정(.pill white-space:nowrap + flex-shrink:0 · 배지 줄 row-wrap).
   v1212-1: v1.2.12 — 차량 홈 상단 GPS 날씨 카드(Open-Meteo 무료 API · 현재 기온·최저/최고·안전 한줄 팁 · 20분 캐시) ·
           안전뉴스 4건(공식 방송사 영상 3건 + 4번째 🌤️ 날씨·기상 안전뉴스 · 상세 팝업 · 기상청 링크) ·
           소팀장·본부·마스터 [안전뉴스] 탭 추가(대원 화면 공용 컴포넌트) · 로그인 직후 첫 화면은 항상 홈 탭.
   v1213-1: v1.2.13 — 안전뉴스 영상 재생 수정(Android WebView 전용 player.html · IFrame API 오류 감지 → 썸네일+유튜브 바로 열기 폴백 ·
           로딩 안내 · 웹 모달 referrerpolicy/allow/폴백 보강) · 정기점검 통합 미제출 팝업(매월 1~2일 · 블랙박스·사다리 매월 + 소화기 1·4·7·10월 ·
           이미 제출한 항목 자동 제외 · [오늘 그만 보기] 로컬 저장 · 전부 제출 시 팝업 없음).
   v1214-1: v1.2.14 — 상단 헤더 중복 표시 제거(소팀장 이름·명칭이 같으면 '전휴성 · 전휴성' 대신 한 번만 · joinDistinct 공통 헬퍼) ·
           Android 안전뉴스 영상 전용 플레이어(YoutubePlayerActivity · 순수 View) 준비.
   v1215-1: v1.2.15 — 영상 상단 제목 잘림 수정 · 요청 리스트 날짜 선택기(◀ 이전날·달력·다음날 ▶·오늘).
   v1216-1: v1.2.16 — 안전뉴스 확대: 공식 방송사 영상 4건 + 🌤️ 날씨·기상 안전뉴스 1건 = 안전뉴스 5건 · 시청 목표 4건.
   v1217-1: v1.2.17 — 고정 브랜드 표기 통일: ADT캡스 남원지사 안전관리 → ADT캡스 호남BP팀 (웹앱 로그인 상단·하단, 설치 페이지, 매니페스트 설명, Android 로그인 하단).
   v1218-1: v1.2.18 — 차량 등록/수정: 블루넷(로그인) 번호(phone)와 별개로 통화 가능 번호(contactPhone · 선택) 추가 + 주소록 불러오기 ·
           📞 전화 버튼은 통화 가능 번호가 있으면 그 번호로 연결(없으면 블루넷 번호) · 현황/차량 관리 카드에 '통화:' 표시.
   v1219-1: v1.2.19 — 블랙박스 정기점검 미제출 자동 팝업을 매월 15일~말일로 변경(작성·업로드는 1일~말일 그대로) ·
           매월 1~2일 팝업은 사다리 + 1·4·7·10월 차량용 소화기만 · 팝업 블랙박스 항목에
           '펌웨어 업데이트 확인 후 등록해 주세요 (이상 시 언제든 미리 등록 가능)' 안내 표시.
   v1220-1: v1.2.20 — 1차량 = 1기기 잠금: 처음 로그인한 기기 1대에 차량 고정(boundDeviceId) · 다른 기기 로그인·세션 즉시 차단 안내 ·
           소팀장/본부/마스터 차량 카드 [기기 초기화](고정 해제) · 기기 고정됨/미연결 배지 · 차량 초대 문자 '차량 BP용 웹앱 열기'.
   v1221-1: v1.2.21 — 현황 차량 카드 컴팩트 아코디언(기본 접힘 요약 2줄 · ▼ 펼침 · [전체 펼치기]/[전체 접기]) ·
           점검 관리 항목 [삭제](확인 팝업) · 차량 권한 상태(알림·GPS) 경고 칩/권한 상태 줄 · [재로그인 알림] + 로그아웃/[기기 초기화] 시
           재로그인 안내 푸시 1회 예약 · 차량 가입 안내 문자에 [알림 허용]·[위치(GPS) 허용] 필수 안내 추가.
   v1222-1: v1.2.22 — 접힘 카드 정리(뉴스 미시청 숨김 · 로그인됨/로그아웃됨 배지 표시) · GPS 꺼짐 차량 [📍 GPS 켜기 알림] 푸시 1회 ·
           차량 필수 권한 게이트(알림·GPS 허용 전 홈 진입 차단) + 홈 상단 권한 유도 배너 · 어디서 켜는지 단계별 안내 모달.
   v1223-1: v1.2.23 — 긴급 안전 메시지 즉시 발송(소팀장·본부·마스터 [긴급 발송] 탭 · 차량 다중 선택) ·
           차량 자동 긴급 팝업(닫기 없음 · '확인했습니다 안전하게 근무하겠습니다' 타이핑 확인) · [즉시발송처리 결과] 일별 조회·삭제 ·
           구버전 차량 업데이트 안내 푸시(버전당 최대 5회 · 1시간 간격) · 현황 카드 차량 버전 표시.
   v1224-2: v1.2.24 — 현황 차량 카드 접힘에 알림 허용 초록 칩(● 알림 켜짐 — 소팀장·본부·마스터 공용)
           v1225-1: v1.2.25 — ⚠️ 중대재해 알림 메뉴(차량·소팀장·본부·마스터 공통 · system_config/major_disaster_alerts 2시간 자동 갱신) ·
           사고 유형 배지·요약·재발 방지 수칙·공식 원문 링크 · 새 중대재해 자동 푸시(클릭 → /app/?go=disaster 로 '중대재해' 탭 직행).
   v1226-1: v1.2.26 — 정기점검 3종(블랙박스·사다리·소화기) [삭제] 기능 + 실시간 동기화 ·
           관리자(소팀장·본부·마스터): 점검 카드·상세 모달 [삭제] → 확인 팝업 → 삭제 즉시 목록·집계·현황 배지 갱신 ·
           차량: 정기점검 카드·제출기록 상세 [삭제](본인 차량 기록만) → 관리자 현황·집계에도 실시간 반영.
   v1224-1: 긴급 발송 확인 방식 2종 선택(간편 확인: 버튼만 눌러 확인 / 문구 입력 확인: 기본값) ·
           ackMode 저장(urgent_messages.ackMode: "button"|"text") · 차량 긴급 팝업 버튼 모드(입력창 없이 [확인 완료]) ·
           즉시발송처리 결과 발송 방식 배지(버튼 확인/문구 입력) · 발송 화면 로그아웃 차량 안내 1줄.
   v1228-1: v1.2.28 — 웹 푸시(web_push_subscriptions) 전면 연결: 긴급 안전 메시지·구버전 업데이트 안내·재로그인 안내·
           GPS 켜기 알림을 FCM(Android) 없이 웹앱(PWA) 구독만 있어도 발송 · 상단 새 버전(vX.X.X) 업데이트 배너 +
           원터치 [지금 적용] 버튼(팝업 [나중에] 뒤에도 유지) · 팝업 제목에 새 버전 번호 표시 · Android [즉시발송처리 결과]
           탭 CancellationException 에러 배너 제거(코루틴 정상 취소는 다시 던짐).
   v1234-1: v1.2.34 — 홈 화면 아이콘 미확인 알림 배지(Badging API): 푸시 수신 시 로컬 카운트 +1 → self.registration.setAppBadge(count)
           (push payload에 badgeCount가 있으면 우선 사용 · 미지원 브라우저는 조용히 no-op) · 앱에서 화면 복귀·상태 변경 시
           정확한 미확인 개수로 재동기화(badge.js) · 로그아웃 시 clearAppBadge · 서비스워커 캐시 정리에서 배지 저장소 보존.
   v1233-1: v1.2.33 — Android 네이티브(Compose) 오늘안전다짐 구현·버전 동기화(v1.2.32 웹앱과 100% 동일 동작:
           차량 전체화면 필수 팝업 · 교대 판정 KST · 관리자 [오늘안전다짐] 탭·CSV · 안내 박스·카드 칩) · 앱 버전 표기만 1.2.33 동기화.
   v1232-1: v1.2.32 — 📋 오늘안전다짐: 교대(주간 07:00~18:59 · 정시 07:00~10:00 / 야간 19:00~익일 06:59 · 정시 19:00~21:00)
           회차 미작성 시 차량(BP) 전체화면 필수 팝업(근무자 이름 1명 + 안전운전 다짐 직접 타이핑 공백 제외 12자 이상 · 보기용 예시 5개) ·
           지각 제출(시간 경과 시) · 관리자 [현황] 안에 [오늘안전다짐] 세부 탭(날짜·소팀 필터 · 정시/지각/미작성 · 일별/월별 CSV) ·
           오늘 현황 상단 간략 안내 박스 + 접힘 차량 카드 다짐 칩 · safety_pledges(결정적 ID getDoc 1 read) · pledge.js/pledgeui.js 추가.
   v1231-1-hotfix1: v1.2.31 핫픽스 — fcmToken 이 null/없는 차량이 있으면 소팀장·본부·마스터 [오늘 현황] 진입 시
           safeStr(null).trim() TypeError 로 차량 카드가 0개 뜨던 버그 수정(core.js hasVehicleWebPush·hasVehiclePushChannel·
           hasGpsNoticeChannel·requestGpsNotice). APP_VERSION 은 Android 와 맞추기 위해 1.2.31 유지.
   v1231-1: v1.2.31 — 관리자 수동 [🔄 업데이트 알림 보내기](소팀장 개별 카드 + 구버전 전체 일괄 · 본부·마스터 소팀 선택/전체 일괄 · 즉시 1회 발송) ·
           [🔔 재로그인]·[📍 GPS 켜기] 알림 웹 푸시(PWA) 지원 보완(webPushActive 요약 플래그 · fcmToken 없어도 동작) ·
           오늘의 알림 카드 기본 접힘 아코디언(회차별 1줄 요약 · 누르면 펼침) · 세부 탭 좌우 스와이프 전환(공용 attachSubTabSwipe).
   v1230-1: v1.2.30 — 대원(차량) 화면 하단 고정 내비 5탭(홈 · 안전체크 · 뉴스 · 정기점검 · 제출기록) + 상단 세부 탭
           (뉴스=안전뉴스·중대재해 / 정기점검=블랙박스·사다리·차량용 소화기) — 관리자 하단 내비와 동일 컴포넌트·디자인 ·
           가로 스크롤 제거 · 하단 safe-area(env(safe-area-inset-bottom)) 겹침 방지 · 딥링크(?go=check·?go=disaster) 유지.
   v1229-2: v1.2.29 — 요청 리스트: 접힌 카드 헤더에 제출 현황 요약 배지(제출 N/M · 미제출 N · 발송 전) · 펼친 본문에
           대상 차량(대원)별 제출/미제출 1줄 목록(✅ 호출부호 [지역] · 제출 + MM-DD HH:MM · 탭 → 제출 상세 / ⏳ 미제출) ·
           제출 실시간 구독 · 차량 체크리스트 날씨 선택 필수(미선택 [제출] 시 차단 + "날씨를 선택해 주세요." 안내 + 날씨 영역 스크롤/포커스).
   v1227-1: v1.2.27 — 하단 내비 5탭 고정(현황·알림·점검·뉴스·관리) + 상단 세부 탭(소팀장·본부·마스터 공통) ·
           폰 기종별 시스템 내비바 겹침 방지(viewport-fit=cover · env(safe-area-inset-bottom) · 본문 하단 패딩) ·
           마스터·본부 보안 잠금/감사 로그에 소팀명·호출부호 [지역] 표시(기존 기록 linkedUid 보조 매칭) ·
           595호 가입/입장 권한 오류 단계 표시(list/binding/update) + 바인딩 정리 1회 재시도. */
const CACHE = 'honam-safety-on-pwa-v1236-1';
const SHELL = [
  './',
  './index.html',
  './styles.css',
  './manifest.json',
  './js/config.js',
  './js/cache.js',
  './js/util.js',
  './js/core.js',
  './js/messages.js',
  './js/webpush.js',
  './js/vehicle.js',
  './js/weather.js',
  './js/news.js',
  './js/disaster.js',
  './js/inspection.js',
  './js/loginlog.js',
  './js/manager.js',
  './js/admin.js',
  './js/rounds.js',
  './js/vehiclecard.js',
  './js/urgent.js',
  './js/adminschedule.js',
  './js/nav.js',
  './js/pledge.js',
  './js/pledgeui.js',
  './js/badge.js',
  './js/safetyculture.js',
  './js/app.js',
  './player.html',
  '../assets/icon-192.png',
  '../assets/icon-512.png',
  '../assets/apple-touch-icon.png',
  '../assets/adt-logo.png',
  '../assets/adt-logo-white.png',
  '../assets/favicon-32.png',
];

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(CACHE).then((cache) => cache.addAll(SHELL.map((u) => new Request(u, { cache: 'reload' }))))
      .catch(() => {})
      .then(() => {
        // 첫 설치(기존 서비스워커 없음)는 바로 활성화.
        // 새 버전 교체는 사용자가 팝업에서 [업데이트 적용]을 눌러 SKIP_WAITING 메시지를 보낼 때까지 대기합니다.
        if (!self.registration.active) return self.skipWaiting();
      })
  );
});

// 새 버전 업데이트 팝업의 [업데이트 적용] → 대기 중인 새 서비스워커를 활성화
self.addEventListener('message', (event) => {
  const data = event && event.data;
  if (data && data.type === 'SKIP_WAITING') {
    self.skipWaiting();
  }
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    // v1.2.34: 배지 카운트 저장소(BADGE_STORE)는 캐시 교체 때 지우지 않고 보존합니다.
    caches.keys().then((keys) => Promise.all(keys.filter((k) => k !== CACHE && k !== BADGE_STORE).map((k) => caches.delete(k))))
      .then(() => self.clients.claim())
  );
});

self.addEventListener('fetch', (event) => {
  const req = event.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);

  // Firebase/Firestore/인증(firestore.googleapis.com, identitytoolkit, gstatic firebasejs 등) 요청은 건드리지 않습니다.
  if (url.hostname.includes('googleapis.com') || url.hostname.includes('firebaseio.com') || url.hostname.includes('firebaseapp.com')) return;

  // gstatic JS SDK 모듈(같은 출처 아님): 캐시 우선, 없으면 네트워크 후 캐시
  if (url.hostname === 'www.gstatic.com') {
    event.respondWith(
      caches.match(req).then((cached) => cached || fetch(req).then((res) => {
        if (res && res.ok) {
          const copy = res.clone();
          caches.open(CACHE).then((c) => c.put(req, copy)).catch(() => {});
        }
        return res;
      }).catch(() => cached))
    );
    return;
  }

  if (url.origin !== self.location.origin) return;

  // 같은 출처 앱 껍데기: 캐시 우선 + 백그라운드 갱신(network fallback)
  event.respondWith(
    caches.match(req).then((cached) => {
      const network = fetch(req).then((res) => {
        if (res && res.ok) {
          const copy = res.clone();
          caches.open(CACHE).then((c) => c.put(req, copy)).catch(() => {});
        }
        return res;
      }).catch(() => cached || caches.match('./index.html'));
      return cached || network;
    })
  );
});

/* ---------------- 웹 푸시: 잠금화면 알림 표시 (v1.2.3 재난문자급 긴급 스타일) ---------------- */
const URGENT_VIBRATE = [500, 150, 500, 150, 500, 150, 800];

/* ---------------- v1.2.34: 홈 화면 아이콘 미확인 알림 배지 (Badging API) ----------------
   · 푸시가 오면 Cache Storage(BADGE_STORE)에 저장된 로컬 카운트를 +1 → self.registration.setAppBadge(next)
   · push payload에 명시적 badgeCount(또는 data.badgeCount)가 있으면 그 값을 우선 사용
   · 미지원 환경(구형 브라우저 등)은 조용히 no-op — 어떤 경우에도 throw 하지 않습니다.
   · BADGE_STORE / BADGE_KEY 는 docs/app/js/badge.js 와 동일한 키입니다. */
const BADGE_STORE = 'honam-badge-store-v1';
const BADGE_KEY = 'https://honam-badge.local/count';
const BADGE_MAX_COUNT = 999;

function normalizeSwBadgeCount(value) {
  const n = Number(value);
  if (!Number.isFinite(n)) return 0;
  const i = Math.floor(n);
  if (i <= 0) return 0;
  return Math.min(i, BADGE_MAX_COUNT);
}

async function readBadgeCount() {
  try {
    const cache = await caches.open(BADGE_STORE);
    const res = await cache.match(BADGE_KEY);
    if (!res) return 0;
    return normalizeSwBadgeCount(parseInt(await res.text(), 10));
  } catch (e) { return 0; }
}

async function writeBadgeCount(count) {
  try {
    const cache = await caches.open(BADGE_STORE);
    await cache.put(BADGE_KEY, new Response(String(normalizeSwBadgeCount(count)), { status: 200, headers: { 'Content-Type': 'text/plain' } }));
    return true;
  } catch (e) { return false; }
}

/** 다음 배지 카운트 — payload.badgeCount(명시) 우선, 없으면 저장된 카운트 +1 */
async function nextBadgeCount(payload) {
  const explicitFromData = payload && payload.data && typeof payload.data.badgeCount === 'number' ? payload.data.badgeCount : null;
  const explicit = payload && typeof payload.badgeCount === 'number' ? payload.badgeCount : explicitFromData;
  if (explicit != null && Number.isFinite(explicit) && explicit >= 0) return normalizeSwBadgeCount(explicit);
  return normalizeSwBadgeCount((await readBadgeCount()) + 1);
}

/** 실제 아이콘 배지 반영 — ServiceWorkerRegistration.setAppBadge 우선, 없으면 self.setAppBadge, 미지원이면 no-op */
async function applyBadge(count) {
  const n = normalizeSwBadgeCount(count);
  try {
    const reg = self.registration;
    if (reg && typeof reg.setAppBadge === 'function') {
      if (n > 0) await reg.setAppBadge(n);
      else if (typeof reg.clearAppBadge === 'function') await reg.clearAppBadge();
      return;
    }
  } catch (e) { /* 배지 미지원/권한 없음 → 조용히 무시 */ }
  try {
    if (n > 0 && typeof self.setAppBadge === 'function') await self.setAppBadge(n);
    else if (n <= 0 && typeof self.clearAppBadge === 'function') await self.clearAppBadge();
  } catch (e) { /* 조용히 무시 */ }
}

self.addEventListener('push', (event) => {
  let payload = {};
  try { payload = event.data ? event.data.json() : {}; }
  catch (e) { payload = { title: '호남안전ON', body: event.data ? event.data.text() : '' }; }

  const data = (payload && payload.data) || {};
  // v1.2.4: 알림 제목·본문 고정 멘트 (1차 · 재알림 공통)
  const FIXED_TITLE = '호남안전ON';
  const FIXED_BODY = '오늘도 안전! 안전 메시지 확인하세요.';
  const round = data.repeatRound ? String(data.repeatRound) : '';
  const title = (payload && payload.title) || FIXED_TITLE;
  const body = (payload && payload.body) || (round ? `[재알림 ${round}차] ${FIXED_BODY}` : FIXED_BODY);
  const scopeUrl = self.registration.scope;
  // v1.2.3: 알림 클릭 → 차량 '안전체크' 탭 직행 (/app/?mode=vehicle&go=check)
  const qs = ['mode=vehicle', 'go=check', 'push=1'];
  if (data.date) qs.push('date=' + encodeURIComponent(data.date));
  if (data.time) qs.push('time=' + encodeURIComponent(data.time));
  const targetUrl = (payload && payload.url) || new URL('./?' + qs.join('&'), scopeUrl).href;
  const iconUrl = new URL('../assets/icon-192.png', scopeUrl).href;
  const tag = (payload && payload.tag) || (data.type === 'urgent_message'
    ? ('urgent-' + (data.msgId || 'msg') + '-' + (data.round || '1'))
    : ('honam-safety-' + (data.date || 'today') + '-' + (data.repeatRound || '1')));

  event.waitUntil((async () => {
    await self.registration.showNotification(title, {
      body,
      icon: iconUrl,
      badge: iconUrl,
      tag,
      vibrate: URGENT_VIBRATE,          // 긴급 재난문자 스타일 강한 진동
      requireInteraction: true,         // 사용자가 직접 누르기 전까지 상단 배너 유지
      renotify: true,                   // 재알림(같은 tag) 시 다시 진동·소리
      data: Object.assign({ url: targetUrl, title, body }, data),
    });
    // v1.2.34: 푸시 수신 → 미확인 카운트 +1(또는 payload.badgeCount) → 홈 화면 아이콘 배지 갱신
    try {
      const next = await nextBadgeCount(payload);
      await writeBadgeCount(next);
      await applyBadge(next);
    } catch (e) { /* 배지 실패가 알림 표시를 막지 않음 */ }
  })());
});

/* ---------------- 웹 푸시: 알림 탭 → 호남안전ON 열기/포커스 후 안전체크 탭 직행 ----------------
   v1.2.34: 알림을 눌러 앱을 열 때는 배지 카운트를 그대로 두고, 앱이 미확인 목록·오늘안전다짐 상태를 읽으면
            badge.js 의 syncAppBadge(count) 로 정확한 개수(0이면 clearAppBadge)로 재동기화합니다. */
self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  const data = event.notification.data || {};
  const scopeUrl = self.registration.scope;
  const targetUrl = data.url || new URL('./?mode=vehicle&go=check&push=1', scopeUrl).href;
  event.waitUntil((async () => {
    try {
      const all = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
      for (const c of all) {
        if (c.url && c.url.indexOf(scopeUrl) === 0) {
          try { await c.focus(); } catch (e) {}
          // 열려 있는 창에는 postMessage 로 '안전체크' 탭 직행 요청 → 확인(ACK)이 오면 새로고침 없이 처리,
          // 응답이 없으면(구버전 화면 등) go=check 주소로 이동시킵니다.
          let acked = false;
          try {
            if (c.postMessage) {
              const channel = new MessageChannel();
              channel.port1.onmessage = (ev) => {
                if (ev && ev.data && ev.data.type === 'OPEN_SAFETY_CHECK_ACK') acked = true;
              };
              c.postMessage({ type: 'OPEN_SAFETY_CHECK', date: data.date || '', time: data.time || '', go: data.go || '', url: targetUrl }, [channel.port2]);
              await new Promise((resolve) => setTimeout(resolve, 400));
            }
          } catch (e) {}
          if (!acked && 'navigate' in c) { try { await c.navigate(targetUrl); } catch (e) {} }
          return;
        }
      }
      if (self.clients.openWindow) await self.clients.openWindow(targetUrl);
    } catch (e) {
      if (self.clients.openWindow) { try { await self.clients.openWindow(targetUrl); } catch (_) {} }
    }
  })());
});
