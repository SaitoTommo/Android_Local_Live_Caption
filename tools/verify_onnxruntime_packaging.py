#!/usr/bin/env python3
"""Verify Smart Turn ONNX Runtime packaging after a build.

Checks that:
  * the checked-in Java/JNI-only AAR contains the official 1.28.2 classes/JNI;
  * it contains no libonnxruntime.so (so it cannot silently add a second core);
  * the debug APK contains exactly one libonnxruntime.so and one JNI bridge;
  * both APK natives match the official 1.28.2 hashes.

Run after `:app:assembleDebug`.
"""

from __future__ import annotations

import hashlib
import os
import sys
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
AAR = os.path.join(ROOT, "app", "libs", "onnxruntime-android-1.28.2-jni-only.aar")
APK = os.path.join(ROOT, "app", "build", "outputs", "apk", "debug", "app-debug.apk")

CLASSES_SHA = "3755d307aaa566daa1ebd4e9e792303fac78ea8517f29bfa49da5eb9a7a6051b"
JNI_SHA = "4f36303ae016738df290ad9991df6ce59f188137582a51156ecc757fa7c6963d"
CORE_SHA = "33847ad43bffe204699fd4a27f7f3603452a8cdaf2f9a44983a0bc31ffcf2da1"


def digest(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def fail(message: str) -> None:
    print(f"FAIL: {message}", file=sys.stderr)
    raise SystemExit(1)


def main() -> None:
    with zipfile.ZipFile(AAR) as aar:
        names = aar.namelist()
        if any(name.endswith("libonnxruntime.so") for name in names):
            fail("bridge AAR contains libonnxruntime.so (core must come from sherpa)")
        classes = aar.read("classes.jar")
        jni = aar.read("jni/arm64-v8a/libonnxruntime4j_jni.so")
        if digest(classes) != CLASSES_SHA:
            fail("bridge classes.jar is not the official 1.28.2 classes")
        if digest(jni) != JNI_SHA:
            fail("bridge JNI is not the official 1.28.2 JNI")
        print("bridge AAR: classes/JNI 1.28.2, no libonnxruntime.so")

    with zipfile.ZipFile(APK) as apk:
        cores = [n for n in apk.namelist() if n.endswith("/libonnxruntime.so")]
        jnis = [n for n in apk.namelist() if n.endswith("/libonnxruntime4j_jni.so")]
        if len(cores) != 1:
            fail(f"expected exactly one libonnxruntime.so, found {cores}")
        if len(jnis) != 1:
            fail(f"expected exactly one libonnxruntime4j_jni.so, found {jnis}")
        if digest(apk.read(cores[0])) != CORE_SHA:
            fail(f"APK core {cores[0]} is not the official 1.28.2 core")
        if digest(apk.read(jnis[0])) != JNI_SHA:
            fail(f"APK JNI {jnis[0]} is not the official 1.28.2 JNI")
        print(f"APK: one core ({cores[0]}) and one JNI ({jnis[0]}), both 1.28.2")


if __name__ == "__main__":
    main()
