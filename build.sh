#!/bin/bash
# 사용법: SDK=<android sdk 폴더> KEY=<키스토어> PASS=<비밀번호> ./build.sh <versionCode> <versionName> "<변경 내용>" "<일본어 변경 내용>"
set -euo pipefail
cd "$(dirname "$0")"; BT=${BT:-$SDK/android-15}; JAR=${JAR:-$SDK/android-35/android.jar}; O=$(mktemp -d); OUT=apk/NamuPanel-$2.apk
mkdir -p apk $O/gen $O/cls
$BT/aapt2 compile --dir app/res -o $O/res.zip
$BT/aapt2 link -o $O/a.apk -I $JAR --manifest app/AndroidManifest.xml -A app/assets --java $O/gen --min-sdk-version 28 --target-sdk-version 34 --version-code $1 --version-name $2 $O/res.zip
javac -nowarn -source 17 -target 17 -cp $JAR:$BT/core-lambda-stubs.jar:$(echo libs/*.jar | tr " " :) -d $O/cls $(find app/java $O/gen -name '*.java')
$BT/d8 --release --min-api 28 --lib $JAR --output $O $(find $O/cls -name '*.class') libs/*.jar
(cd $O && zip -q a.apk classes.dex)
$BT/zipalign -f 4 $O/a.apk $O/b.apk
$BT/apksigner sign --ks "$KEY" --ks-pass env:PASS --out $OUT $O/b.apk; rm -f $OUT.idsig
python3 - "$1" "$2" "$OUT" "$3" "${4:-$3}" <<'P'
import sys,json,hashlib
c,n,a,t,j=sys.argv[1:];json.dump(dict(versionCode=int(c),versionName=n,apk=a,sha256=hashlib.sha256(open(a,'rb').read()).hexdigest(),notes=t,notes_ja=j),open('update.json','w'),ensure_ascii=False,indent=2)
P
