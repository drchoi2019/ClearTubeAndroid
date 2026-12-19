# ClearTube for Android — 작업 규칙

자세한 구조는 HANDOFF.md, 앱 공통 방침은 /Volumes/Storage/apps/APPS.md 맨 위 "공통" 항목을 본다.

## 설치는 로컬 빌드설치.command로 한다 (주인님 지시, 2026-12-19)
- 코드를 고친 뒤 안내는 "빌드설치.command 더블클릭"으로 한다. 앱 안 Check for Updates로 받으라고 안내하지 않는다 (주인님이 귀찮아함).
- 빌드설치.command는 주인님이 직접 돌린다. 나는 로컬 빌드·설치·adb 조작을 하지 않는다.
- 다만 코드를 고치면 묻지 않고 `main`에 커밋하고 `git push`도 해 둔다 (주인님 손은 안 감). 이유: GitHub Actions(`.github/workflows/release.yml`)가 새 NewPipeExtractor로 자동 빌드할 때 최신 코드를 써야 하고, 빌드설치.command가 최신 릴리스 번호로 versionCode를 맞추기 때문. push를 빼먹으면 앱이 옛 코드의 릴리스를 "업데이트"로 내밀 수 있다.
- `.md`만 바꾼 push는 빌드하지 않는다(paths-ignore). 커밋 메시지는 영어로 짧게.

## 환경 메모
- 저장소: drchoi2019/ClearTubeAndroid (공개). 서명 키는 저장소에 없고 secret `KEYSTORE_B64`로만 있다.
- `git push`·`gh`는 샌드박스 안에서는 키체인 로그인이 안 보여 실패한다 → 샌드박스를 끄고 실행한다.
- 즐겨찾기 동기화: 공개 저장소 drchoi2019/apps-data 의 `cleartube/favorites.json`, 마지막 저장이 이김. 토큰은 모든 앱 공유(새로 만들지 않는다).
