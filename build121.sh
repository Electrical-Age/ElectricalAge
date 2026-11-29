#!/usr/bin/env bash
# Runs Gradle on JDK 21 (Electrical Age 1.21.1 backport). Usage: ./build121.sh [gradle tasks...]
# JDK21 names the JDK 21 home; without it, ~/.jdks/jdk-21* is used when present. With neither, Gradle runs on the
# current JAVA_HOME and finds or downloads a JDK 21 for the build itself (gradle.properties).
set -euo pipefail
cd "$(dirname "$0")"
if [ -z "${JDK21:-}" ]; then
    for d in "$HOME"/.jdks/jdk-21*; do
        [ -x "$d/bin/java" ] && JDK21="$d"
    done
fi
if [ -n "${JDK21:-}" ]; then
    export JDK21
    export JAVA_HOME="$JDK21"
fi
exec ./gradlew "$@"
