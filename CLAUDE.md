# ClearTube for Android — 작업 규칙

자세한 구조는 HANDOFF.md, 앱 공통 방침은 /Volumes/Storage/apps/APPS.md 맨 위 "공통" 항목을 본다.

## 코드를 고치면 커밋하고 push까지 한다 (주인님 지시, 2026-12-19)
- 코드를 고쳤으면 따로 묻지 않고 `main`에 커밋하고 `git push`까지 한다. 커밋 메시지는 영어로 짧게.
- push하면 GitHub Actions(`.github/workflows/release.yml`)가 서명된 APK를 빌드해 릴리스 `v<실행번호>`로 올린다. 폰 앱은 설정 → Check for Updates로 받는다.
- push 뒤 빌드 결과를 확인해 보고한다: `gh run list -R drchoi2019/ClearTubeAndroid -L 1`, 실패하면 `gh run view <id> --log-failed`에서 ` e: ` 줄만 본다.
- `.md`만 바꾼 push는 빌드하지 않는다(paths-ignore).
- 로컬 빌드·설치·adb 조작은 하지 않는다. 확인은 주인님이 폰에서 한다.

## 환경 메모
- 저장소: drchoi2019/ClearTubeAndroid (공개). 서명 키는 저장소에 없고 secret `KEYSTORE_B64`로만 있다.
- `git push`·`gh`는 샌드박스 안에서는 키체인 로그인이 안 보여 실패한다 → 샌드박스를 끄고 실행한다.
- 즐겨찾기 동기화: 공개 저장소 drchoi2019/apps-data 의 `cleartube/favorites.json`, 마지막 저장이 이김. 토큰은 모든 앱 공유(새로 만들지 않는다).
