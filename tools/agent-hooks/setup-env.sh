#!/bin/bash
# Sets up a disposable cloud container to build Quartz: proxy credentials for Gradle and Maven,
# JDK 25, the TLS-inspection CA in the JVM trust stores, the Android SDK, the Gradle
# distribution, and the repo's git hooks. Shared by every agent: Claude Code on the web runs it
# from .claude/hooks/session-start.sh; another agent's cloud environment runs it as its setup
# script:
#
#   QUARTZ_AGENT_SETUP=1 tools/agent-hooks/setup-env.sh
#
# It writes to $HOME (~/.gradle, ~/.m2, the JDK, the SDK), so it refuses to run on a machine
# that didn't ask for it. Idempotent: a second run only re-checks.
#
# Environment variables the session needs (JAVA_HOME, ANDROID_HOME, PATH) are appended as
# `export` lines to $AGENT_ENV_FILE when it is set (Claude Code passes its CLAUDE_ENV_FILE), and
# to ~/.bashrc otherwise.
set -euo pipefail

if [ "${QUARTZ_AGENT_SETUP:-}" != "1" ]; then
  echo "setup-env.sh changes \$HOME for a cloud container; set QUARTZ_AGENT_SETUP=1 to run it." >&2
  exit 0
fi

REPO_ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
ENV_FILE="${AGENT_ENV_FILE:-$HOME/.bashrc}"

# Appends an export line to the env file once.
export_env() {
  touch "$ENV_FILE"
  grep -qxF "$1" "$ENV_FILE" || echo "$1" >> "$ENV_FILE"
}

# --- Proxy credentials: configure Maven/Gradle if an authenticated proxy is set ---
proxy="${https_proxy:-${HTTPS_PROXY:-}}"
if [ -n "$proxy" ] && echo "$proxy" | grep -q '@'; then
  rest="${proxy#*://}"
  userpass="${rest%@*}"
  hostport="${rest##*@}"
  user="${userpass%%:*}"
  pass="${userpass#*:}"
  host="${hostport%%:*}"
  port="${hostport##*:}"
  port="${port%/}"

  mkdir -p ~/.m2
  cat > ~/.m2/settings.xml << EOF
<settings>
  <proxies>
    <proxy>
      <id>ccw</id><active>true</active><protocol>https</protocol>
      <host>$host</host><port>$port</port>
      <username>$user</username>
      <password><![CDATA[$pass]]></password>
    </proxy>
  </proxies>
</settings>
EOF

  # Force wagon transport for Maven 3.9+ proxy auth compatibility
  cat > ~/.mavenrc << 'MAVENRC'
MAVEN_OPTS="$MAVEN_OPTS -Dmaven.resolver.transport=wagon"
MAVENRC

  mkdir -p ~/.gradle
  cat > ~/.gradle/gradle.properties << EOF
systemProp.https.proxyHost=$host
systemProp.https.proxyPort=$port
systemProp.https.proxyUser=$user
systemProp.https.proxyPassword=$pass
systemProp.http.proxyHost=$host
systemProp.http.proxyPort=$port
systemProp.http.proxyUser=$user
systemProp.http.proxyPassword=$pass
# Override nonProxyHosts: route all external traffic (incl. *.google.com) through proxy
systemProp.http.nonProxyHosts=localhost|127.0.0.1
systemProp.https.nonProxyHosts=localhost|127.0.0.1
# Use Ubuntu's Java trust store (includes the TLS inspection CA) for all Gradle JVMs.
# This is needed because Gradle may download a custom JDK (e.g. JetBrains) whose bundled
# trust store doesn't include that CA, causing TLS inspection failures.
systemProp.javax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts
systemProp.javax.net.ssl.trustStoreType=JKS
systemProp.javax.net.ssl.trustStorePassword=changeit
systemProp.jdk.http.auth.tunneling.disabledSchemes=
systemProp.jdk.http.auth.proxying.disabledSchemes=
EOF

  echo "Configured Maven/Gradle proxy from HTTPS_PROXY" >&2
fi

# --- JDK 25: the JDK every build runs on (CI, and Android Studio's bundled runtime) ---
# This installs the JetBrains Runtime 25 that CI's Linux legs build with: amethyst's
# .github/actions/setup-jbr pins the same version, build and SHA-512s, so change them together.
# The archive is checked against the pinned SHA-512 before it is unpacked. A failed download
# only warns: the session then stays on the image's JDK.
JBR_VERSION="25.0.4.1"
JBR_BUILD="b635.79"
JDK25_DIR="$HOME/jbr-25"
install_jdk25() {
  [ -x "$JDK25_DIR/bin/java" ] && return 0
  local arch sha512
  case "$(uname -m)" in
    x86_64) arch=x64; sha512=1ad3ba2aef8bb417cb3c15e51fda53a7f7fd3a53db44e55902e926541cbf170c53b241832136ad4ca78e4098cd328f7c59ffeb59ac86e230816fd4f9a0a5b097 ;;
    aarch64 | arm64) arch=aarch64; sha512=07b746512a26c7d459222644c35b1b01861bc81c9e28ce1b24b152e6081d1f4dec1a7214ef8ffd19f0a196d9daf25cfa69422def1f3b6c7dbad8a3a972c8265e ;;
    *) echo "No pinned JDK 25 for $(uname -m): builds stay on the image's JDK" >&2; return 0 ;;
  esac
  local file="jbrsdk-${JBR_VERSION}-linux-${arch}-${JBR_BUILD}.tar.gz"
  local tmp
  tmp=$(mktemp -d)
  if ! curl -fsSL --retry 5 --retry-all-errors -o "$tmp/$file" "https://cache-redirector.jetbrains.com/intellij-jbr/$file"; then
    echo "Could not download JDK 25 ($file): builds stay on the image's JDK" >&2
    rm -rf "$tmp"
    return 0
  fi
  if ! echo "$sha512  $tmp/$file" | sha512sum -c - >/dev/null 2>&1; then
    echo "JDK 25 archive failed its SHA-512 check: not installed" >&2
    rm -rf "$tmp"
    return 0
  fi
  mkdir -p "$tmp/jdk"
  tar -xzf "$tmp/$file" -C "$tmp/jdk" --strip-components=1
  rm -rf "$JDK25_DIR"
  mv "$tmp/jdk" "$JDK25_DIR"
  rm -rf "$tmp"
  echo "Installed JDK 25 (JetBrains Runtime $JBR_VERSION) at $JDK25_DIR" >&2
}
install_jdk25

# --- TLS trust: import a sandbox's TLS-inspection CA into the JVM trust stores ---
# Picks the CA from the system bundle by its subject; a container without one skips this.
INSPECTION_CA_PEM=$(python3 -c "
import re, ssl, sys
try:
    with open('/etc/ssl/certs/ca-certificates.crt') as f:
        certs = re.findall(r'-----BEGIN CERTIFICATE-----.*?-----END CERTIFICATE-----', f.read(), re.DOTALL)
    for cert in certs:
        der = ssl.PEM_cert_to_DER_cert(cert)
        if b'Anthropic' in der and b'sandbox-egress-production' in der:
            print(cert)
            break
except Exception as e:
    sys.stderr.write(f'CA extraction failed: {e}\n')
" 2>/dev/null)

if [ -n "$INSPECTION_CA_PEM" ]; then
  TMPCA=$(mktemp /tmp/inspection-ca.XXXXXX.pem)
  echo "$INSPECTION_CA_PEM" > "$TMPCA"
  for cacerts in \
    /usr/lib/jvm/java-21-openjdk-amd64/lib/security/cacerts \
    "$JDK25_DIR"/lib/security/cacerts \
    "$HOME"/.gradle/jdks/*/lib/security/cacerts; do
    [ -f "$cacerts" ] || continue
    keytool -list -keystore "$cacerts" -storepass changeit \
      -alias anthropic-egress-production-ca >/dev/null 2>&1 && continue
    keytool -import \
      -alias anthropic-egress-production-ca \
      -file "$TMPCA" \
      -keystore "$cacerts" \
      -storepass changeit \
      -noprompt >/dev/null 2>&1 && \
      echo "Imported the TLS-inspection CA into $cacerts" >&2
  done
  rm -f "$TMPCA"
fi

# --- Android SDK: downloaded directly (sdkmanager can't reach its repository through a proxy) ---
ANDROID_SDK_DIR="$HOME/android-sdk"
SDK_REPO_BASE="https://dl.google.com/android/repository"

install_sdk_package() {
  local zip_url="$1"
  local dest_dir="$2"
  local inner_dir="$3"  # top-level dir inside the zip

  if [ -d "$dest_dir" ]; then
    return 0
  fi

  echo "Downloading $zip_url..." >&2
  local TMP_ZIP
  TMP_ZIP=$(mktemp /tmp/sdk-pkg.XXXXXX.zip)
  curl -fsSL "$zip_url" -o "$TMP_ZIP"

  local TMP_DIR
  TMP_DIR=$(mktemp -d)
  unzip -q "$TMP_ZIP" -d "$TMP_DIR"
  rm -f "$TMP_ZIP"

  mkdir -p "$(dirname "$dest_dir")"
  mv "$TMP_DIR/$inner_dir" "$dest_dir"
  rm -rf "$TMP_DIR"
  echo "Installed to $dest_dir" >&2
}

# Platform 37 (compileSdk in gradle/libs.versions.toml)
install_sdk_package \
  "$SDK_REPO_BASE/platform-37.0_r01.zip" \
  "$ANDROID_SDK_DIR/platforms/android-37" \
  "android-37.0"

# build-tools 37.0.0 (the zip uses "android-37.0" as its inner dir name)
install_sdk_package \
  "$SDK_REPO_BASE/build-tools_r37_linux.zip" \
  "$ANDROID_SDK_DIR/build-tools/37.0.0" \
  "android-37.0"

install_sdk_package \
  "$SDK_REPO_BASE/platform-tools_r37.0.0-linux.zip" \
  "$ANDROID_SDK_DIR/platform-tools" \
  "platform-tools"

# Accept the SDK licenses (written by hand, as sdkmanager would)
mkdir -p "$ANDROID_SDK_DIR/licenses"
echo -e "\n24333f8a63b6825ea9c5514f83c2829b004d1fee" > "$ANDROID_SDK_DIR/licenses/android-sdk-license"
echo -e "\n84831b9409646a918e30573bab4c9c91346d8abd" >> "$ANDROID_SDK_DIR/licenses/android-sdk-license"
echo -e "\n84831b9409646a918e30573bab4c9c91346d8abd" > "$ANDROID_SDK_DIR/licenses/android-sdk-preview-license"
echo -e "\n504667f4c0de7af1a06de9f4b1727b84351f2910" >> "$ANDROID_SDK_DIR/licenses/android-sdk-preview-license"
echo -e "\nd975f751698a77b662f1254ddbeed3901e976f5a" > "$ANDROID_SDK_DIR/licenses/intel-android-extra-license"

LOCAL_PROPS="$REPO_ROOT/local.properties"
if [ ! -f "$LOCAL_PROPS" ]; then
  echo "sdk.dir=$ANDROID_SDK_DIR" > "$LOCAL_PROPS"
  echo "Created local.properties with sdk.dir=$ANDROID_SDK_DIR" >&2
fi

export_env "export ANDROID_HOME=$ANDROID_SDK_DIR"
export_env "export ANDROID_SDK_ROOT=$ANDROID_SDK_DIR"
export_env "export PATH=\$PATH:$ANDROID_SDK_DIR/platform-tools"
# Every Gradle run and `java` on the PATH use JDK 25, as CI does.
if [ -x "$JDK25_DIR/bin/java" ]; then
  export_env "export JAVA_HOME=$JDK25_DIR"
  export_env "export PATH=$JDK25_DIR/bin:\$PATH"
fi

# --- Kotlin/Native: Gradle downloads the compiler and its LLVM/GCC dependencies on first use ---
# A dependency directory that isn't listed in ~/.konan/dependencies/.extracted is unpacked
# again over itself, which fails ("liblto_plugin.so.0"). Earlier versions of this setup unpacked
# them by hand without that list: register any such directory so Kotlin/Native reuses it.
KONAN_DEPS_DIR="$HOME/.konan/dependencies"
if [ -d "$KONAN_DEPS_DIR" ]; then
  touch "$KONAN_DEPS_DIR/.extracted"
  for dep in "$KONAN_DEPS_DIR"/*/; do
    name="$(basename "$dep")"
    [ "$name" = cache ] && continue
    grep -qxF "$name" "$KONAN_DEPS_DIR/.extracted" || echo "$name" >> "$KONAN_DEPS_DIR/.extracted"
  done
fi

# --- Gradle distribution: pre-seed the wrapper distribution ---
# The wrapper's distributionUrl (services.gradle.org) 307-redirects to github.com release assets,
# which a git-only GitHub proxy blocks (403), so `./gradlew` can't bootstrap. Download the pinned
# distribution from a mirror instead, but verify it against Gradle's OFFICIAL sha256 (served from
# services.gradle.org) so a tampered or wrong mirror file is rejected and never executed.
seed_gradle_distribution() {
  local props="$REPO_ROOT/gradle/wrapper/gradle-wrapper.properties"
  [ -f "$props" ] || return 0
  local url zip name hash dir ver official mirror ok=""
  url=$(sed -n 's/^distributionUrl=//p' "$props" | sed 's/\\//g')
  [ -n "$url" ] || return 0
  zip=${url##*/}; name=${zip%.zip}
  # Gradle stores the dist under base36(md5(distributionUrl)): derive it so this keeps working
  # across version bumps instead of hardcoding the hash dir.
  hash=$(python3 - "$url" <<'PY'
import hashlib, sys
n = int.from_bytes(hashlib.md5(sys.argv[1].encode()).digest(), 'big')
d = "0123456789abcdefghijklmnopqrstuvwxyz"; s = ""
while n:
    s = d[n % 36] + s; n //= 36
print(s or "0")
PY
)
  dir="${GRADLE_USER_HOME:-$HOME/.gradle}/wrapper/dists/$name/$hash"
  ver=${name%-bin}; ver=${ver%-all}
  if [ -x "$dir/$ver/bin/gradle" ]; then return 0; fi   # already installed
  echo "Seeding Gradle distribution $ver (github release blocked; using verified mirror)..." >&2
  mkdir -p "$dir"
  official=$(curl -fsSL "https://services.gradle.org/distributions/${zip}.sha256") || {
    echo "Could not fetch official Gradle checksum; leaving gradlew to fail as before." >&2
    return 0
  }
  for mirror in \
      "https://mirrors.cloud.tencent.com/gradle" \
      "https://mirrors.huaweicloud.com/gradle"; do
    if curl -fsSL -o "$dir/$zip" "$mirror/$zip" \
       && echo "${official}  $dir/$zip" | sha256sum -c - >/dev/null 2>&1; then
      ok=1; break
    fi
    echo "Mirror $mirror failed download/verify; trying next." >&2
    rm -f "$dir/$zip"
  done
  if [ -z "$ok" ]; then
    echo "Gradle seed failed against all mirrors; leaving gradlew to fail as before." >&2
    return 0
  fi
  unzip -q "$dir/$zip" -d "$dir" && touch "$dir/$zip.ok"
  echo "Gradle $ver seeded and verified against official sha256." >&2
}
seed_gradle_distribution

# --- Git hooks: pre-commit (spotless) and pre-push (CI's build and test-jvm checks) ---
# core.hooksPath runs them from git-hooks/ in place, so they also work in a git worktree.
git -C "$REPO_ROOT" config core.hooksPath git-hooks

cd "$REPO_ROOT"
if [ -x "$JDK25_DIR/bin/java" ]; then export JAVA_HOME="$JDK25_DIR"; fi
./gradlew --version > /dev/null 2>&1 || echo "./gradlew --version failed; see its output by running it." >&2

echo "Quartz build environment ready."
