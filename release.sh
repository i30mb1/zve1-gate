#!/usr/bin/env bash
# Выпуск APK: собирает из закоммиченного кода (HEAD) в отдельном worktree, с набором ArcaneLantern из
# ../zve1-open-gate-test как он есть в его HEAD, и выкладывает GitHub-релиз v<versionName>:
#   zve1-gate.apk                          — ссылка .../releases/latest/download/zve1-gate.apk всегда ведёт на него
#   zve1-open-gate-test-<коммит>.zip       — исходники набора внутри APK (GPL-3.0); код приложения — архив тега
# Перед запуском: поднять versionCode/versionName в app/build.gradle.kts, написать release-notes.md, закоммитить, git push.
set -euo pipefail
cd "$(dirname "$0")"
ROOT=$(pwd)
KIT=$(cd ../zve1-open-gate-test && pwd)
WT=$(cd .. && pwd)/zve1-gate-release
REPO=i30mb1/zve1-gate

ver=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)
tag="v$ver"
[ -n "$ver" ] || { echo "versionName не найден"; exit 1; }
gh release view "$tag" -R "$REPO" >/dev/null 2>&1 && { echo "Релиз $tag уже есть: подними versionName"; exit 1; }
[ -z "$(git -C "$KIT" status --porcelain)" ] || { echo "В наборе $KIT незакоммиченные правки"; exit 1; }
git fetch -q origin
git merge-base --is-ancestor HEAD origin/master || { echo "HEAD не запушен: git push"; exit 1; }
kit_sha=$(git -C "$KIT" rev-parse --short HEAD)

if [ -z "${JAVA_HOME:-}" ] || [ ! -f "$JAVA_HOME/lib/jvm.cfg" ]; then
  JAVA_HOME=$(ls -d "$HOME"/.gradle/jdks/eclipse_adoptium-21* 2>/dev/null | grep -v lock | head -1)
  export JAVA_HOME
fi

rm -rf "$WT"
git worktree add -q --detach "$WT" HEAD
trap 'git -C "$ROOT" worktree remove --force "$WT" 2>/dev/null; rm -rf "$WT"' EXIT
cp local.properties "$WT/"
(cd "$WT" && ./gradlew.bat -q :app:assembleRelease)

out=$(mktemp -d)
cp "$WT/app/build/outputs/apk/release/app-release.apk" "$out/zve1-gate.apk"
bt=$(ls -d "$LOCALAPPDATA/Android/Sdk/build-tools/"* | sort -V | tail -1)
if PATH="$JAVA_HOME/bin:$PATH" "$bt/apksigner.bat" verify --print-certs "$out/zve1-gate.apk" | grep -q "CN=Android Debug"; then
  echo "APK подписан отладочным ключом: нет n7.upload.* / kcal.upload.* в ~/.gradle/gradle.properties"; exit 1
fi
git -C "$KIT" archive --format=zip --prefix="zve1-open-gate-test-$kit_sha/" -o "$out/zve1-open-gate-test-$kit_sha.zip" HEAD -- . ':!android'

# the kit may carry commits that are not upstream yet (a patch from an issue): name the upstream base and list them
git -C "$KIT" fetch -q origin
if [ -n "$(git -C "$KIT" branch -r --contains HEAD)" ]; then
  kit_line="Набор: [ArcaneLantern/zve1-open-gate-test@$kit_sha](https://github.com/ArcaneLantern/zve1-open-gate-test/commit/$kit_sha)"
else
  base=$(git -C "$KIT" merge-base HEAD origin/main); base_s=$(git -C "$KIT" rev-parse --short "$base")
  kit_line="Набор: [ArcaneLantern/zve1-open-gate-test@$base_s](https://github.com/ArcaneLantern/zve1-open-gate-test/commit/$base_s) и поверх него:
$(git -C "$KIT" log --reverse --format='- %h %s' "$base"..HEAD)
"
fi
{ cat release-notes.md; echo; echo "$kit_line"; echo "Точные исходники набора — в архиве zve1-open-gate-test-$kit_sha.zip (GPL-3.0)."; } > "$out/notes.md"
gh release create "$tag" -R "$REPO" --target "$(git rev-parse HEAD)" --title "ZV-E1 Gate $ver" --notes-file "$out/notes.md" \
  "$out/zve1-gate.apk" "$out/zve1-open-gate-test-$kit_sha.zip"
rm -rf "$out"
echo "Готово: https://github.com/$REPO/releases/tag/$tag"
