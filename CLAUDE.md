# ClearTube for Android — 작업 규칙

자세한 구조는 HANDOFF.md, 앱 공통 방침은 /Volumes/Storage/apps/APPS.md 맨 위 "공통" 항목을 본다.

## 빌드·설치는 Claude가 로컬에서 한다 (주인님 지시, 2026-12-19)
- 이 프로젝트는 전역 규칙 §6(안드로이드 빌드·설치·adb 금지)의 예외다. 코드를 고치면 내가 직접 빌드하고, USB로 연결된 폰에 설치·실행까지 한다. 주인님은 폰에서 확인만 한다.
- 방법: `빌드설치.command`와 같은 순서로 한다 (`JAVA_HOME=/opt/homebrew/opt/openjdk@17 ./gradlew assembleDebug` → `adb install -r` → 공유 토큰을 넘기며 `am start`). adb는 `/Volumes/Storage/apps/android-sdk/platform-tools/adb`. 출력은 에러만 걸러 본다.
- 샌드박스 안에서는 ~/.gradle 쓰기·adb 소켓이 막히니 샌드박스를 끄고 실행한다.
- 폰이 연결돼 있지 않으면 빌드까지만 하고, 폰을 연결해 달라고 말한다.
- 화면 조작·스크린샷으로 동작 확인은 하지 않는다. 확인은 주인님 몫.
- GitHub 자동 빌드·앱 안 업데이트는 없앴다 (주인님이 요청한 적 없음). 다시 만들지 않는다. 코드 저장소 drchoi2019/ClearTubeAndroid에 push할 필요도 없다.
- versionCode는 빌드 시각(분)으로 자동 증가한다 → 항상 `adb install -r`로 덮어쓰기가 된다.

## GitHub는 즐겨찾기 공유에만 쓴다
- 공개 저장소 drchoi2019/apps-data 의 `cleartube/favorites.json`, 마지막 저장이 이김. 맥 ClearTube와 공유.
- 토큰은 모든 앱 공유(새로 만들지 않는다). 맥 `~/Library/Application Support/SharedGitHub/token`, 폰에는 설치 때 `am start --es githubToken`으로 넘긴다.
