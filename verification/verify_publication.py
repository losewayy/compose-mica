"""Publish only to a disposable repo and smoke-test the real Maven coordinates.

Run: python verification/verify_publication.py  (JDK 21, Python 3, network/cache)
Set GRADLE_BIN to an existing Gradle executable to use it instead of the wrapper.
"""
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
VERSION = next(line.partition("=")[2].strip() for line in
               (ROOT / "gradle.properties").read_text().splitlines() if line.startswith("VERSION_NAME="))
ARTIFACTS = ("compose-mica", "compose-mica-glass")
NS = {"m": "http://maven.apache.org/POM/4.0.0"}


def verify_metadata(repo):
    for artifact in ARTIFACTS:
        base = repo / "io/github/losewayy" / artifact / VERSION
        name = f"{artifact}-{VERSION}"
        if not (base / f"{name}.jar").is_file():
            raise ValueError(f"Missing local jar for {artifact}")
        pom = ET.parse(base / f"{name}.pom")
        deps = {d.findtext("m:artifactId", namespaces=NS):
                d.findtext("m:scope", default="compile", namespaces=NS)
                for d in pom.findall("m:dependencies/m:dependency", NS)}
        module = json.loads((base / f"{name}.module").read_text(encoding="utf-8"))
        variants = {v["name"]: {d["module"] for d in v.get("dependencies", [])}
                    for v in module["variants"]}
        all_deps = set(deps).union(*variants.values())
        pinned = sorted(d for d in all_deps if d.startswith((
            "desktop-jvm-linux-", "desktop-jvm-macos-", "desktop-jvm-windows-",
            "skiko-awt-runtime-linux-", "skiko-awt-runtime-macos-", "skiko-awt-runtime-windows-",
        )))
        if pinned:
            raise ValueError(f"{artifact} publishes host-specific dependency: {pinned}")
        for api in ["foundation-desktop"] + (["backdrop-desktop"] if artifact == ARTIFACTS[1] else []):
            if deps.get(api) != "compile" or api not in variants.get("apiElements", set()):
                raise ValueError(f"{artifact} does not export {api} in both metadata formats")
        print(f"{artifact}: portable POM + Gradle metadata; public dependencies exported", flush=True)


def main():
    if os.getenv("GRADLE_BIN"):
        launcher = [os.environ["GRADLE_BIN"]]
    elif os.name == "nt":
        launcher = [str(ROOT / "gradlew.bat")]
    else:
        launcher = ["sh", str(ROOT / "gradlew")]
    with tempfile.TemporaryDirectory(prefix="compose-mica-publication-") as tmp:
        repo = Path(tmp, "repo")
        consumer = Path(tmp, "consumer")
        repo.mkdir()
        # Force a wholly separate build: no parent settings, source sets or project dependencies.
        shutil.copytree(ROOT / "verification/published-consumer", consumer,
                        ignore=shutil.ignore_patterns(".gradle", ".kotlin", "build"))
        subprocess.run([*launcher, f"-Dmaven.repo.local={repo}", f"-PVERSION_NAME={VERSION}",
                        "-PsignAllPublications=false", ":mica:publishToMavenLocal",
                        ":glass:publishToMavenLocal"], cwd=ROOT, check=True)
        verify_metadata(repo)
        for pom_only in (False, True):
            opts = [*launcher, f"-PsmokeRepo={repo}", f"-PsmokeVersion={VERSION}", f"-PpomOnly={str(pom_only).lower()}"]
            # The Gradle consumer must work with .module metadata, and with only the local POM.
            subprocess.run([*opts, "verifyRuntimeGraph", "run"], cwd=consumer, check=True)
            # Resolve, but never execute, binaries targeted at another desktop.
            for target in ("linux-x64", "windows-x64", "macos-arm64"):
                subprocess.run([*opts, f"-PsmokeTarget={target}", "verifyRuntimeGraph"],
                               cwd=consumer, check=True)


if __name__ == "__main__":
    main()
