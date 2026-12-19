# ClearTube for Android — 계획 (2026-12-18, 확정: Drive는 A+C, 캐시 영상 4GB·썸네일 1GB·설정에서 비우기 추가)

맥판(`/Volumes/Storage/apps/ClearTube`, HANDOFF.md)과 같은 규칙: 자동재생·PiP·백그라운드 플레이어·로그인·구독 없음, UI 영어, 목록은 영상을 열어도 안 바뀜, 썸네일은 `i.ytimg.com/vi/<id>/mq2.jpg`.

## 기술
| 항목 | 선택 | 근거 |
|---|---|---|
| 언어/UI | Kotlin 2.0.21 + Jetpack Compose (Material3) | 기존 Andrecord와 같은 버전대 |
| 빌드 | Gradle 8.11.1, compileSdk/targetSdk 35, minSdk 29 | SDK에 android-35/36 설치됨 |
| 유튜브 | `com.github.teamnewpipe:NewPipeExtractor:v0.27.1` (JitPack) | GitHub 최신 릴리스 2026-11-10, JitPack 빌드 ok 확인 |
| 필수 설정 | core library desugaring (`desugar_jdk_libs_nio`) | README: minSdk 33 미만이면 필요 |
| 플레이어 | Media3 ExoPlayer (+ HLS/DASH) | |
| 이미지 | Coil | |
| HTTP | OkHttp (Extractor용 Downloader 구현 + SponsorBlock) | |
| 패키지 | `com.cleartube` | |

## 화면
- 세로: 위 16:9 플레이어 / 아래 탭 [Search · Favorites · Downloads]. 채널·재생목록을 열면 목록 위에 페이지가 쌓이고 Back으로 돌아가도 스크롤 위치 유지.
- 가로로 돌리면 플레이어 전체 화면(시스템 바 숨김), 세로로 돌리면 원래대로.
- 영상 아래(목록 위)에 제목·채널·⭐·Download audio·Sleep timer·Comments 접기.
- 테마: Light(베이지 `#FAF9F5`, 강조 `#D97757`) / Dark, 상단 버튼으로 전환.

## 기능 (맥판과 동일)
1. **검색 필터** — Type / Duration / Upload date / Features / Prioritize, 맥판 `Filters.swift`의 sp 바이트 그대로.
   - 조사 결과: NewPipeExtractor는 sp를 `all/videos/channels/playlists`용 고정값만 넣는다(`YoutubeSearchQueryHandlerFactory.getSearchParameter`). 그래서 **`YoutubeSearchExtractor`를 본뜬 작은 검색 클래스를 앱 안에 두고 우리 sp를 `params`에 넣는다**(Extractor의 공개 함수 `getJsonPostResponse`와 아이템 파서 재사용).
   - Language(All/Korean/English) 필터: 맥판처럼 `gl` 힌트 + 한글 포함 여부로 거름 (NaturalLanguage 대신 간단한 문자 판정 — 추측: 이 정도면 충분할 것).
2. **재생** — Extractor의 HLS/DASH/progressive 스트림, 최대 1080p. 재생목록 Autoplay 토글(기본 끔), 켜져 있으면 다음 영상 미리 로딩.
3. **SponsorBlock** — sha256 앞 4자리 조회, sponsor/selfpromo/interaction 자동 건너뜀(각 1회).
4. **댓글** — 영상 열면 자동 로드(인기순 첫 페이지).
5. **즐겨찾기** — 무제한, 폴더 중첩, 영상·쇼츠·재생목록·채널. 파일 형식은 맥판과 같음
   `{"app":"ClearTube","version":1,"items":[...]}` (키 정렬, 날짜 ISO8601, id는 UUID 문자열) → 서로 가져오기/내보내기 가능. 가져오기는 병합(같은 이름 폴더 합침, 중복 건너뜀). 폴더 먼저 정렬.
6. **재생 중지 타이머** — 15/30/60/90분, End of video.
7. **음성 다운로드** — m4a 원본 오디오 스트림 그대로 저장(변환 없음). 진행률 표시. 기본 저장: `Music/ClearTube` (MediaStore, 권한 불필요). Google Drive 연동은 아래에서 선택.

## 빼는 것
자동재생, PiP, 백그라운드/알림 플레이어, 로그인, 구독, 영상 다운로드, 단축키 설정 화면(폰이라 불필요 — 추측).

## Google Drive "ClearTube" 폴더로 바로 넣기 — 선택지
| | 방법 | 장점 | 단점 |
|---|---|---|---|
| **A** | **SAF 폴더 선택**(설정에서 한 번 Drive의 ClearTube 폴더를 고름 → 다운로드마다 그 폴더에 파일 생성) | 로그인·Google Cloud 설정 없음, 코드 단순, 업로드는 Drive 앱이 처리 | Drive 앱이 "폴더 선택"을 지원해야 함. 옛 자료는 미지원, 최근(Android 16) 사례는 Drive가 폴더 선택기에 뜸 → **폰에서 직접 확인 필요(미검증)** |
| B | Drive REST API + Google 권한(`drive.file` 범위) | 확실하게 직접 업로드, 폴더 자동 생성 | 주인님이 Google Cloud Console에서 프로젝트·OAuth 클라이언트(디버그 키 SHA-1)를 만들어야 함, 앱에 Google 계정 권한 요청 화면이 생김(로그인 없음 원칙과 충돌) |
| C | 다운로드 끝나면 공유 버튼 → "Drive에 저장" | 설정 없음, 반드시 동작 | 매번 손으로 폴더 고르고 저장 |

**제안: A + C** — 로컬(`Music/ClearTube`)에는 항상 저장하고, 설정에서 폴더를 골라 두면 그 폴더(Drive)에도 복사. 폴더 선택기에 Drive가 안 뜨는 폰이면 각 다운로드의 Share 버튼(C)으로 보냄. B는 A가 안 될 때 다시 논의.

## 프로젝트 파일
- `빌드설치.command` (Andrecord 것과 같은 구조: 래퍼 생성 → assembleDebug → adb 설치·실행)
- `local.properties` (`sdk.dir=/Volumes/Storage/apps/android-sdk`), 디버그 keystore `keystore/debug.keystore` (프로젝트 안)
- 아이콘: 청록 둥근 사각형 + 흰 재생 삼각형 (adaptive icon 벡터)
- `/Volumes/Storage/apps/APPS.md`에 ClearTube Android 항목 추가

## 검증
빌드·설치·adb 안 함(§6). 주인님이 `빌드설치.command`로 돌려 보고 알려주시기.
