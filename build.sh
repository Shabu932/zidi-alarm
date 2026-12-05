#!/bin/bash
# Build the Zidi Alarm debug APK.
# Environment handling replicates ~/workspace/native-app/build.sh exactly:
# fresh egress proxy creds from env each run, IPv4 forced via JAVA_TOOL_OPTIONS,
# low-memory Gradle settings. Reuses the toolchain under ~/workspace/apk-build/tools/.
set -e
export JAVA_HOME="$HOME/workspace/apk-build/tools/jdk-17.0.21+9"
export ANDROID_HOME="$HOME/workspace/apk-build/tools/android-sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export GRADLE_USER_HOME="$HOME/workspace/apk-build/gradle-home"
export PATH="$JAVA_HOME/bin:$PATH"
export GRADLE_OPTS="-Djava.net.preferIPv4Stack=true"
# Gradle drops preferIPv4Stack from daemon jvmargs; JAVA_TOOL_OPTIONS reaches every JVM.
export JAVA_TOOL_OPTIONS="-Djava.net.preferIPv4Stack=true"
echo "sdk.dir=$ANDROID_HOME" > "$HOME/workspace/zidi-alarm/local.properties"

PROXY_URL="${https_proxy#http://}"
PROXY_AUTH="${PROXY_URL%@*}"
PROXY_HOSTPORT="${PROXY_URL#*@}"
P_HOST="${PROXY_HOSTPORT%:*}"
P_PORT="${PROXY_HOSTPORT#*:}"
P_USER="${PROXY_AUTH%:*}"
P_PASS="${PROXY_AUTH#*:}"

# Gradle only honors proxy config via systemProp entries; rewrite with fresh creds every run.
cat > "$GRADLE_USER_HOME/gradle.properties" <<EOF
org.gradle.jvmargs=-Xmx1g -Djava.net.preferIPv4Stack=true
org.gradle.daemon=false
systemProp.http.proxyHost=$P_HOST
systemProp.http.proxyPort=$P_PORT
systemProp.http.proxyUser=$P_USER
systemProp.http.proxyPassword=$P_PASS
systemProp.https.proxyHost=$P_HOST
systemProp.https.proxyPort=$P_PORT
systemProp.https.proxyUser=$P_USER
systemProp.https.proxyPassword=$P_PASS
systemProp.http.nonProxyHosts=localhost|127.0.0.1
systemProp.https.nonProxyHosts=localhost|127.0.0.1
EOF

cd "$HOME/workspace/zidi-alarm"
"$HOME/workspace/apk-build/tools/gradle-8.7/bin/gradle" assembleDebug --max-workers=1 "$@"
