#!/bin/bash
# Keyo manual build: no Gradle. Requires JDK 17+, Android SDK
# platform 34 and build-tools 34.0.0. Set ANDROID_HOME (or
# ANDROID_SDK_ROOT) if the SDK is not in a default location.
# Third-party jars are downloaded once into libs/ (gitignored)
# from Maven Central / Google Maven and SHA-256 verified.
set -e
export LANG=C.UTF-8 LC_ALL=C.UTF-8
cd "$(dirname "$0")"

TOOLCHAIN="$HOME/workspace/android-toolchain"
if [ -z "${JAVA_HOME:-}" ] && [ -x "$TOOLCHAIN/jdk/bin/javac" ]; then
  export JAVA_HOME="$TOOLCHAIN/jdk"
fi
if [ -n "${JAVA_HOME:-}" ]; then export PATH="$JAVA_HOME/bin:$PATH"; fi

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ] && [ -d "$TOOLCHAIN/sdk" ]; then SDK="$TOOLCHAIN/sdk"; fi
if [ -z "$SDK" ] && [ -d "$HOME/Android/Sdk" ]; then SDK="$HOME/Android/Sdk"; fi
if [ -z "$SDK" ] && [ -d "$HOME/Library/Android/sdk" ]; then SDK="$HOME/Library/Android/sdk"; fi
if [ -z "$SDK" ] || [ ! -d "$SDK" ]; then
  echo "Android SDK not found. Set ANDROID_HOME to your SDK directory." >&2
  exit 1
fi
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
if [ ! -x "$BT/aapt2" ] || [ ! -f "$ANDROID_JAR" ]; then
  echo "Need Android SDK platform 34 and build-tools 34.0.0 under $SDK" >&2
  exit 1
fi

mkdir -p libs
fetch() { # url sha256 dest
  if [ -f "$3" ]; then return; fi
  echo "Downloading $3"
  tmp="$3.tmp"
  if command -v curl >/dev/null 2>&1; then
    curl -fsSL -o "$tmp" "$1"
  elif command -v wget >/dev/null 2>&1; then
    wget -q -O "$tmp" "$1"
  else
    echo "curl or wget is required to download dependencies." >&2
    exit 1
  fi
  actual="$(sha256sum "$tmp" | awk '{print $1}')"
  if [ "$actual" != "$2" ]; then
    echo "SHA-256 mismatch for $3: $actual" >&2
    rm -f "$tmp"
    exit 1
  fi
  mv "$tmp" "$3"
}
fetch https://repo1.maven.org/maven2/com/google/zxing/core/3.5.3/core-3.5.3.jar \
  8d8064c1636fdaef7189dd9055c7d59950a8940a12f2293956446ec3c109fd82 \
  libs/zxing-core-3.5.3.jar
fetch https://repo1.maven.org/maven2/com/squareup/okio/okio/1.17.4/okio-1.17.4.jar \
  d78fac588458fc099e6c82e91fe5f0375c67434626451a3a77772c65d9eee85b \
  libs/okio-1.17.4.jar
fetch https://dl.google.com/dl/android/maven2/androidx/collection/collection/1.1.0/collection-1.1.0.jar \
  632a0e5407461de774409352940e292a291037724207a787820c77daf7d33b72 \
  libs/collection-1.1.0.jar

# AAR dependencies: extract classes.jar. Lottie is slimmed by
# dropping LottieAnimationView (needs AppCompat); Keyo only uses
# LottieDrawable on a plain ImageView. AndroidX core is reduced
# to the five classes Lottie/DynamicAnimation actually reference.
python3 - <<'PY'
import hashlib, io, os, urllib.request, zipfile

def download(url, sha):
    data = urllib.request.urlopen(url).read()
    actual = hashlib.sha256(data).hexdigest()
    if actual != sha:
        raise SystemExit(f"SHA-256 mismatch for {url}: {actual}")
    return data

def classes_from_aar(url, sha):
    aar = zipfile.ZipFile(io.BytesIO(download(url, sha)))
    return aar.read("classes.jar")

def write_filtered(src_bytes, dest, keep):
    src = zipfile.ZipFile(io.BytesIO(src_bytes))
    with zipfile.ZipFile(dest, "w", zipfile.ZIP_DEFLATED) as out:
        for item in src.infolist():
            if keep(item.filename):
                out.writestr(item, src.read(item.filename))

jobs = [
    ("libs/dynamicanimation-1.0.0.jar",
     "https://dl.google.com/dl/android/maven2/androidx/dynamicanimation/dynamicanimation/1.0.0/dynamicanimation-1.0.0.aar",
     "ce005162c229bf308d2d5b12fb6cad0874069cbbeaccee63a8193bd08d40de04",
     lambda name: True),
    ("libs/lottie-4.2.2.jar",
     "https://repo1.maven.org/maven2/com/airbnb/android/lottie/4.2.2/lottie-4.2.2.aar",
     "0e5797771e86c3970ea980dfaaa38027f66527d79eeb46a10c5c6209d5f0e41b",
     lambda name: not name.startswith("com/airbnb/lottie/LottieAnimationView")),
    ("libs/androidx-core-min.jar",
     "https://dl.google.com/dl/android/maven2/androidx/core/core/1.13.1/core-1.13.1.aar",
     "2c27de199535675005553066597a4b20fa1eea7c228ab4ef6b32b5fe39ca1f59",
     lambda name: name in {
         "androidx/core/os/TraceCompat.class",
         "androidx/core/util/ObjectsCompat.class",
         "androidx/core/util/Pair.class",
         "androidx/core/view/animation/PathInterpolatorApi14.class",
         "androidx/core/view/animation/PathInterpolatorCompat.class",
     }),
]
for dest, url, sha, keep in jobs:
    if os.path.exists(dest):
        continue
    print("Downloading", dest)
    write_filtered(classes_from_aar(url, sha), dest, keep)
PY

BUILD=build; rm -rf "$BUILD"; mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex"
"$BT/aapt2" compile --dir res -o "$BUILD/res.zip"
# stable-ids.txt pins resource IDs so they never drift between builds.
"$BT/aapt2" link -o "$BUILD/unsigned.apk" -I "$ANDROID_JAR" --manifest AndroidManifest.xml -A assets --java "$BUILD/gen" --min-sdk-version 26 --target-sdk-version 34 --stable-ids stable-ids.txt "$BUILD/res.zip"
find src "$BUILD/gen" -name '*.java' > "$BUILD/sources.txt"
LIBS="libs/zxing-core-3.5.3.jar:libs/dynamicanimation-1.0.0.jar:libs/lottie-4.2.2.jar:libs/okio-1.17.4.jar:libs/collection-1.1.0.jar:libs/androidx-core-min.jar"
javac -J-Xmx384m -encoding UTF-8 -source 8 -target 8 -cp "$ANDROID_JAR:$LIBS" -d "$BUILD/classes" @"$BUILD/sources.txt"
jar cf "$BUILD/classes.jar" -C "$BUILD/classes" .
java -Xmx512m -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --lib "$ANDROID_JAR" --min-api 26 --output "$BUILD/dex" "$BUILD/classes.jar" libs/zxing-core-3.5.3.jar libs/dynamicanimation-1.0.0.jar libs/lottie-4.2.2.jar libs/okio-1.17.4.jar libs/collection-1.1.0.jar libs/androidx-core-min.jar
for dex in "$BUILD"/dex/*.dex; do jar uf "$BUILD/unsigned.apk" -C "$BUILD/dex" "$(basename "$dex")"; done
"$BT/zipalign" -p -f 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"
# Local debug signing only. Release builds must use your own keystore;
# never commit a signing key.
if [ ! -f debug.keystore ]; then
  keytool -genkeypair -keystore debug.keystore -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
fi
java -Xmx256m -jar "$BT/lib/apksigner.jar" sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android --v4-signing-enabled false --out passvault.apk "$BUILD/aligned.apk"
java -Xmx256m -jar "$BT/lib/apksigner.jar" verify --verbose passvault.apk
"$BT/aapt2" dump badging passvault.apk | head -5
ls -la passvault.apk; echo BUILD_OK
