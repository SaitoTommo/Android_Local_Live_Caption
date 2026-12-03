#!/usr/bin/env python3
"""Build the reproducible ONNX Runtime 1.28.2 Java/JNI-only bridge AAR.

Why this exists
---------------
`sherpa-onnx-2.0.2.aar` ships native ONNX Runtime 1.28.2 (verified by its
`libonnxruntime.so` and JNI symbols), but Maven Central has no 1.28.2
`onnxruntime-android` artifact. Using a different patch-level Java/JNI bridge
would mix versions and is not acceptable.

The sherpa project itself fetches the complete official 1.28.2 Android package
from:

  https://github.com/csukuangfj/onnxruntime-libs/releases/download/v1.28.2/onnxruntime-android-1.28.2.zip

This script verifies that exact archive, then emits a small AAR containing only:

  * AndroidManifest.xml
  * classes.jar (official 1.28.2 Java classes)
  * R.txt
  * META-INF/com/android/build/gradle/aar-metadata.properties
  * jni/arm64-v8a/libonnxruntime4j_jni.so (official 1.28.2 JNI bridge)
  * META-INF/LICENSE and META-INF/ONNXRUNTIME_PROVENANCE.txt

It deliberately does NOT include `libonnxruntime.so`: the single native core in
the APK continues to come from sherpa-onnx, and that core is byte-identical to
the core inside the official 1.28.2 archive.

Output is deterministic (fixed zip timestamps) so the checked-in AAR can be
reproduced and compared by SHA-256.
"""

from __future__ import annotations

import hashlib
import io
import os
import sys
import urllib.request
import zipfile

URL = (
    "https://github.com/csukuangfj/onnxruntime-libs/releases/download/"
    "v1.28.2/onnxruntime-android-1.28.2.zip"
)
EXPECTED_ZIP_SHA256 = "01518867f78241138b6aa25925802e843a4fa9085af8d303d49e35bbb52aff4d"
EXPECTED_CORE_SHA256 = "33847ad43bffe204699fd4a27f7f3603452a8cdaf2f9a44983a0bc31ffcf2da1"
EXPECTED_CLASSES_SHA256 = "3755d307aaa566daa1ebd4e9e792303fac78ea8517f29bfa49da5eb9a7a6051b"
EXPECTED_JNI_SHA256 = "4f36303ae016738df290ad9991df6ce59f188137582a51156ecc757fa7c6963d"

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUTPUT = os.path.join(ROOT, "app", "libs", "onnxruntime-android-1.28.2-jni-only.aar")
CACHE = os.path.join(os.environ.get("TEMP", "/tmp"), "onnxruntime-android-1.28.2.zip")

MIT_LICENSE = """MIT License

Copyright (c) Microsoft Corporation. All rights reserved.

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
"""


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def download() -> bytes:
    if os.path.isfile(CACHE):
        with open(CACHE, "rb") as handle:
            data = handle.read()
    else:
        print(f"downloading {URL}")
        with urllib.request.urlopen(URL) as response:
            data = response.read()
        with open(CACHE, "wb") as handle:
            handle.write(data)
    actual = sha256(data)
    if actual != EXPECTED_ZIP_SHA256:
        raise SystemExit(f"archive SHA-256 mismatch: {actual}")
    return data


def add(zf: zipfile.ZipFile, name: str, data: bytes) -> None:
    info = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
    # Store, not deflate: bytes remain identical across zlib versions.
    info.compress_type = zipfile.ZIP_STORED
    info.external_attr = 0o644 << 16
    zf.writestr(info, data)


def main() -> None:
    archive = download()
    with zipfile.ZipFile(io.BytesIO(archive)) as source:
        classes = source.read("classes.jar")
        jni = source.read("jni/arm64-v8a/libonnxruntime4j_jni.so")
        core = source.read("jni/arm64-v8a/libonnxruntime.so")
        manifest = source.read("AndroidManifest.xml")
        metadata = source.read("META-INF/com/android/build/gradle/aar-metadata.properties")
        r_txt = source.read("R.txt")

    if sha256(classes) != EXPECTED_CLASSES_SHA256:
        raise SystemExit("classes.jar differs from the official 1.28.2 package")
    if sha256(jni) != EXPECTED_JNI_SHA256:
        raise SystemExit("libonnxruntime4j_jni.so differs from the official 1.28.2 package")
    if sha256(core) != EXPECTED_CORE_SHA256:
        raise SystemExit("official 1.28.2 core differs from the sherpa-verified core")

    provenance = (
        "ONNX Runtime 1.28.2 Java/JNI bridge AAR (core omitted)\n"
        f"archive: {URL}\n"
        f"archive sha256: {EXPECTED_ZIP_SHA256}\n"
        f"classes.jar sha256: {EXPECTED_CLASSES_SHA256}\n"
        f"libonnxruntime4j_jni.so sha256: {EXPECTED_JNI_SHA256}\n"
        f"libonnxruntime.so (omitted; sherpa supplies it) sha256: {EXPECTED_CORE_SHA256}\n"
        "license: MIT (Microsoft Corporation)\n"
    ).encode("utf-8")

    os.makedirs(os.path.dirname(OUTPUT), exist_ok=True)
    with zipfile.ZipFile(OUTPUT, "w") as target:
        add(target, "AndroidManifest.xml", manifest)
        add(target, "classes.jar", classes)
        add(target, "R.txt", r_txt)
        add(target, "META-INF/com/android/build/gradle/aar-metadata.properties", metadata)
        add(target, "jni/arm64-v8a/libonnxruntime4j_jni.so", jni)
        add(target, "META-INF/LICENSE", MIT_LICENSE.encode("utf-8"))
        add(target, "META-INF/ONNXRUNTIME_PROVENANCE.txt", provenance)

    with open(OUTPUT, "rb") as handle:
        output_sha = sha256(handle.read())
    print(f"wrote {OUTPUT}")
    print(f"sha256: {output_sha}")
    print(f"size: {os.path.getsize(OUTPUT)} bytes")

    with zipfile.ZipFile(OUTPUT) as check:
        names = check.namelist()
        if any(name.endswith("libonnxruntime.so") for name in names):
            raise SystemExit("refusing to leave a native core in the bridge AAR")
        print("entries:")
        for name in names:
            print(f"  {name} ({check.getinfo(name).file_size} bytes)")


if __name__ == "__main__":
    try:
        main()
    except Exception as error:  # noqa: BLE001 - CLI report
        print(f"error: {error}", file=sys.stderr)
        raise
