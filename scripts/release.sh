#!/usr/bin/env bash
# Publica la APK firmada como GitHub Release. Uso: scripts/release.sh "notas de la versión"
set -euo pipefail
cd "$(dirname "$0")/.."
VER=$(sed -n 's/^val appVersionName = "\(.*\)"$/\1/p' app/build.gradle.kts)
APK=app/build/outputs/apk/release/app-release.apk
NOTES=${1:-"Setlist $VER"}
TOKEN=$(printf 'protocol=https\nhost=github.com\nusername=venturadria\n\n' | git credential fill | sed -n 's/^password=//p')
mkdir -p dist && cp "$APK" "dist/Setlist-$VER.apk"
BODY=$(printf '%s' "$NOTES" | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>process.stdout.write(JSON.stringify(s).replace(/[\u007f-\uffff]/g,c=>"\\u"+c.charCodeAt(0).toString(16).padStart(4,"0"))))')
REL=$(curl -sf -H "Authorization: Bearer $TOKEN" -H "Accept: application/vnd.github+json" \
  https://api.github.com/repos/venturadria/setlist/releases \
  -d "{\"tag_name\":\"v$VER\",\"target_commitish\":\"main\",\"name\":\"Setlist $VER\",\"body\":$BODY}")
ID=$(printf '%s' "$REL" | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>console.log(JSON.parse(s).id))')
curl -sf -o /dev/null -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/vnd.android.package-archive" \
  --data-binary "@dist/Setlist-$VER.apk" "https://uploads.github.com/repos/venturadria/setlist/releases/$ID/assets?name=Setlist-$VER.apk"
echo "Publicada v$VER → https://github.com/venturadria/setlist/releases/tag/v$VER"
