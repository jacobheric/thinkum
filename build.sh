#!/bin/sh
set -eu
cd "$(dirname "$0")"
if [ -d .tools/jdk/Contents/Home ]; then
    export JAVA_HOME="$PWD/.tools/jdk/Contents/Home"
fi
if [ -d .tools/sdk ]; then
    export ANDROID_HOME="$PWD/.tools/sdk"
fi
export GRADLE_USER_HOME="$PWD/.tools/gradle-home"
mkdir -p .tools/models
source_url=https://huggingface.co/Xenova/distilbert-base-uncased/resolve/5d73105e39e322b779ff7a8fcd11530fa579165b

fetch_model_file() {
    file=".tools/models/$1"
    if [ ! -e "$file" ]; then
        curl --fail --location --retry 2 "$source_url/$2" --output ".tools/$1.part"
        echo "$3  .tools/$1.part" | shasum -a 256 -c -
        mv ".tools/$1.part" "$file"
    fi
    echo "$3  $file" | shasum -a 256 -c -
}

fetch_model_file context.onnx onnx/model_quantized.onnx 52ff4db0aaa896d9af790a1464373a77923dcd27d0479859f429598c888d8b09
fetch_model_file vocab.txt vocab.txt 07eced375cec144d27c900241f3e339478dec958f92fddbc551f295c992038a3

gradle=./gradlew
if [ -x .tools/gradle-8.14.3/bin/gradle ]; then
    gradle=.tools/gradle-8.14.3/bin/gradle
fi
if [ "$#" -eq 0 ]; then
    set -- :app:testDebugUnitTest :app:assemblePersonal
fi
exec "$gradle" "$@"
