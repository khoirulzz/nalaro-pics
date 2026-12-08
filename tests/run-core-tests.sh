#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d);trap 'rm -rf "$T"' EXIT
kotlinc app/src/main/java/id/nalaro/pics/{EditorCore,Cube,Segmentation}.kt tests/CoreTest.kt -include-runtime -d "$T/test.jar"
java -jar "$T/test.jar" app/src/main/assets/luts
