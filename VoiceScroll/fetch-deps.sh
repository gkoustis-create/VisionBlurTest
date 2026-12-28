#!/usr/bin/env bash
# Κατεβάζει τη μηχανή αναγνώρισης (sherpa-onnx, Apache 2.0) και τα δύο μοντέλα (ASR, NVIDIA TitaNet CC BY 4.0)
set -euo pipefail
cd "$(dirname "$0")"
R=https://github.com/k2-fsa/sherpa-onnx/releases/download
M=sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01
A=app/src/main/assets; mkdir -p "$A" app/libs; T=$(mktemp -d)
get() { curl -fsSL --retry 4 -o "$2" "$1"; echo "$3  $2" | sha256sum -c -; }
get "$R/v1.13.8/sherpa-onnx-1.13.8.aar" app/libs/sherpa-onnx.aar 633c24321e06b1fe79feafa03ea16cbc0f8a286641e2da3559bac91bdb13bd96
get "$R/kws-models/$M.tar.bz2" "$T/m.tbz" f170013b4716e41b62b9bfd809687c207cef798ef9bc6534d524e17af9b6561a
get "$R/speaker-recongition-models/nemo_en_titanet_small.onnx" "$A/speaker.onnx" ad4a1802485d8b34c722d2a9d04249662f2ece5d28a7a039063ca22f515a789e
tar xjf "$T/m.tbz" -C "$T"
for p in encoder decoder joiner; do cp "$T/$M/$p-epoch-12-avg-2-chunk-16-left-64.int8.onnx" "$A/$p.onnx"; done
cp "$T/$M/tokens.txt" "$A/tokens.txt"
