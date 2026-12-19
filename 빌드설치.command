#!/bin/zsh
# ClearTube 빌드 + 픽셀폰 설치 + 실행 (더블클릭)
cd "$(dirname "$0")"
export JAVA_HOME=/opt/homebrew/opt/openjdk@17
ADB=/Volumes/Storage/apps/android-sdk/platform-tools/adb
GRADLE_VER=8.14.3
APK=app/build/outputs/apk/debug/app-debug.apk
PKG=com.cleartube

fail() { echo "\n❌ $1"; echo "엔터를 누르면 닫혀요"; read; exit 1; }

[ -x "$JAVA_HOME/bin/java" ] || fail "JDK 17 이 없어요: brew install openjdk@17"
[ -x "$ADB" ] || fail "adb 가 없어요: $ADB"

# 1) Gradle 래퍼가 없으면 한 번 받아서 만든다
if [ ! -x ./gradlew ]; then
  echo "▶ Gradle 래퍼 준비 (최초 1회)"
  mkdir -p .gradle-bootstrap
  ZIP=.gradle-bootstrap/gradle-$GRADLE_VER-bin.zip
  [ -f "$ZIP" ] || curl -fL -o "$ZIP" "https://services.gradle.org/distributions/gradle-$GRADLE_VER-bin.zip" || { rm -f "$ZIP"; fail "Gradle 다운로드 실패 (인터넷 확인)"; }
  [ -d .gradle-bootstrap/gradle-$GRADLE_VER ] || unzip -q "$ZIP" -d .gradle-bootstrap || fail "Gradle 압축 해제 실패"
  .gradle-bootstrap/gradle-$GRADLE_VER/bin/gradle wrapper --gradle-version $GRADLE_VER || fail "래퍼 생성 실패"
fi

# 2) 빌드
echo "▶ 빌드"
# 앱 내 업데이트(GitHub 릴리스 v<번호>)로 깔린 것보다 낮으면 설치가 거부되니, 최신 릴리스 번호를 같이 쓴다
LATEST=$(curl -fsS https://api.github.com/repos/drchoi2019/ClearTubeAndroid/releases/latest 2>/dev/null | grep -o '"tag_name": *"v[0-9]*' | grep -o '[0-9]*$')
./gradlew assembleDebug -PversionCode=${LATEST:-1} || fail "빌드 실패 (위 로그 확인)"
[ -f "$APK" ] || fail "APK 가 없어요: $APK"

# 3) 기기 확인
DEVICES=$("$ADB" devices | awk 'NR>1 && $2=="device"{print $1}')
if [ -z "$DEVICES" ]; then
  "$ADB" devices
  fail "폰이 안 보여요. USB 연결 → 개발자 옵션의 'USB 디버깅' 켜기 → 폰에 뜬 '허용' 누르기"
fi

# 4) 설치 (서명 불일치면 지우고 다시)
echo "▶ 설치"
OUT=$("$ADB" install -r "$APK" 2>&1); echo "$OUT"
if echo "$OUT" | grep -qE "INSTALL_FAILED_UPDATE_INCOMPATIBLE|signatures do not match|INSTALL_FAILED_VERSION_DOWNGRADE"; then
  echo "▶ 기존 앱과 서명/버전이 달라 지우고 다시 설치해요 (즐겨찾기는 지워지니 먼저 Export 해 두세요. 다운로드한 음성은 Music/ClearTube 에 남아요)"
  "$ADB" uninstall $PKG
  "$ADB" install "$APK" || fail "설치 실패"
elif ! echo "$OUT" | grep -q Success; then
  fail "설치 실패"
fi

# 5) 실행 (맥의 공유 GitHub 토큰이 있으면 앱에 같이 넘겨 즐겨찾기 업로드를 켠다)
TOKEN_FILE="$HOME/Library/Application Support/SharedGitHub/token"
if [ -s "$TOKEN_FILE" ]; then
  "$ADB" shell am start -n $PKG/.MainActivity --es githubToken "$(tr -d '[:space:]' < "$TOKEN_FILE")" >/dev/null
  echo "▶ 공유 GitHub 토큰을 앱에 넣었어요 (즐겨찾기 동기화 켜짐)"
else
  "$ADB" shell am start -n $PKG/.MainActivity >/dev/null
  echo "▶ 공유 GitHub 토큰이 없어 즐겨찾기는 받아오기만 해요 ($TOKEN_FILE)"
fi
echo "\n✅ 설치하고 실행했어요"
sleep 2
