#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_JAR:?Set ANDROID_JAR to the Android SDK platform jar}"
export PYTHONDONTWRITEBYTECODE=1
python3 -m unittest discover -s tests -p 'test_*.py'
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
mapfile -t sources < <(find src tests -name '*.java' -print)
javac -source 8 -target 8 -encoding UTF-8 -cp "$ANDROID_JAR:libs/v2ray-classes.jar" -d "$classes" "${sources[@]}"
for test in ProxyConfigTest SubFetcherTest ManualNodesTest ConnectionCardTest NodeListStorageTest; do
    java -cp "$classes:$ANDROID_JAR:libs/v2ray-classes.jar" "com.dsh.novaproxy.$test"
done
for test in GithubDnsTest SessionShutdownTest; do
    java -cp "$classes:$ANDROID_JAR:libs/v2ray-classes.jar" "com.dsh.novaproxy.ghaccel.$test"
done
