#!/usr/bin/env python3
"""Allowed-dependencies guard (base design §3.2, §11.1 K0.2).

Only project dependencies, the Kotlin stdlib, JUnit, okhttp, onnxruntime-android and the
pre-existing org.json test dependency in the legacy :app module may appear in a module build file.
"""
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from common import REPO, iter_files, read_text  # noqa: E402

ALLOWED_COORDINATES = {
    "junit:junit",
    "com.squareup.okhttp3:okhttp",
    "com.microsoft.onnxruntime:onnxruntime-android",
    "org.jetbrains.kotlin:kotlin-stdlib",
}
APP_ONLY_COORDINATES = {"org.json:json"}
DEP_CALL = re.compile(
    r'\b(?:implementation|api|compileOnly|runtimeOnly|testImplementation|testRuntimeOnly|'
    r'debugImplementation|releaseImplementation|androidTestImplementation|kapt|ksp|annotationProcessor)\s*\('
)
STRING = re.compile(r'"([^"]*)"')
COORDINATE = re.compile(r"^([A-Za-z0-9_.-]+):([A-Za-z0-9_.-]+)(?::[^:\s]+)?$")


def allowed(coord, path):
    group_artifact = ":".join(coord.split(":")[:2])
    if group_artifact in ALLOWED_COORDINATES:
        return True
    return os.path.normpath(path) == os.path.join("app", "build.gradle.kts") and group_artifact in APP_ONLY_COORDINATES


def findings(base=REPO):
    out = []
    roots = ["core", "platform", "app", "build-logic"]
    files = list(iter_files(base, roots, suffixes=(".gradle.kts",)))
    root_build = os.path.join(base, "build.gradle.kts")
    if os.path.isfile(root_build):
        files.append("build.gradle.kts")
    for rel in files:
        text = read_text(base, rel)
        for lineno, line in enumerate(text.splitlines(), start=1):
            if not DEP_CALL.search(line):
                continue
            if "libs." in line:
                out.append(f"{rel}:{lineno}: version catalog library aliases are not allowed; use project dependencies")
                continue
            for coord in STRING.findall(line):
                if coord.startswith(":"):
                    continue  # project(":module") path
                if COORDINATE.match(coord) and not allowed(coord, rel):
                    out.append(f'{rel}:{lineno}: external dependency "{coord}" is not in the allowlist')
    return out


def main():
    found = findings()
    for line in found:
        print(line)
    sys.exit(1 if found else 0)


if __name__ == "__main__":
    main()
