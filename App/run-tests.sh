#!/usr/bin/env bash
# Protocol tests. They run on a Mac and need only the Command Line Tools.
set -euo pipefail
cd "$(dirname "$0")"
OUT="$(mktemp -d)/tests"
swiftc -swift-version 5 -o "$OUT" Sources/MeterProtocol.swift Sources/MediaControl.swift Tests/main.swift
"$OUT"
