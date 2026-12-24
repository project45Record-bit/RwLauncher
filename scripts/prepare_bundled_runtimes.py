#!/usr/bin/env python3
"""Download and verify the launcher's bundled Android Java runtimes.

The release archives are transport artifacts only; they are downloaded during CI
and are deliberately not committed to this repository.  Each archive is checked
against the SHA-256 published with the release before any file is unpacked.
"""

from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path, PurePosixPath
import shutil
import tarfile
import tempfile
import urllib.request
import zipfile


RELEASE_ROOT = "https://github.com/SouhardyaMaybe/EclipseJRE/releases/download/jres-v1.0.0"
RUNTIMES = (
    {
        "version": 8,
        "asset": "jre8-android-multiarch.zip",
        "sha256": "dab1046718578d8da02c86665945a7ea3a735d3ce5149152f2583327e8a865a5",
        "destination": "jre",
        "architectures": ("arm", "arm64", "x86", "x86_64"),
    },
    {
        "version": 17,
        "asset": "jre17-android-multiarch.zip",
        "sha256": "481303a676d01740e52b693c7332e0f4d0fab0e44c8d2cd80278589a7c7944cb",
        "destination": "jre-new",
        "architectures": ("arm", "arm64", "x86", "x86_64"),
    },
    {
        "version": 21,
        "asset": "jre21-android-multiarch.zip",
        "sha256": "41484051a943dfde2fbd9009832aac42c3859b473db0fda1afe4e4b8d92a8dd1",
        "destination": "jre-21",
        "architectures": ("arm", "arm64", "x86", "x86_64"),
    },
    {
        "version": 25,
        "asset": "jre25-android-multiarch.zip",
        "sha256": "4a3b773a523857896fcb95bc7d599e584672b6bf659fe04383b4a29c2ebae27f",
        "destination": "jre-25",
        # OpenJDK 25 upstream no longer provides a 32-bit x86 port.
        "architectures": ("arm", "arm64", "x86_64"),
    },
)


class RuntimePreparationError(RuntimeError):
    pass


def download_verified(url: str, expected_sha256: str, destination: Path) -> None:
    digest = hashlib.sha256()
    request = urllib.request.Request(url, headers={"User-Agent": "RwLauncher-runtime-preparer"})
    try:
        with urllib.request.urlopen(request, timeout=180) as response, destination.open("wb") as output:
            while True:
                chunk = response.read(1024 * 1024)
                if not chunk:
                    break
                digest.update(chunk)
                output.write(chunk)
    except Exception as exc:
        raise RuntimePreparationError(f"Failed to download {url}: {exc}") from exc
    actual = digest.hexdigest()
    if actual != expected_sha256:
        raise RuntimePreparationError(
            f"SHA-256 mismatch for {url}: expected {expected_sha256}, got {actual}"
        )


def safe_member_name(name: str) -> str:
    path = PurePosixPath(name)
    if path.is_absolute() or ".." in path.parts:
        raise RuntimePreparationError(f"Unsafe path in runtime archive: {name}")
    return name[2:] if name.startswith("./") else name


def extract_bundle(archive: Path, destination: Path, runtime: dict) -> None:
    expected = {"version", "universal.tar.xz"}
    expected.update(f"bin-{arch}.tar.xz" for arch in runtime["architectures"])
    staging = destination.parent / (destination.name + ".staging")
    if staging.exists():
        shutil.rmtree(staging)
    staging.mkdir(parents=True)
    try:
        with zipfile.ZipFile(archive) as bundle:
            members = {}
            for info in bundle.infolist():
                if info.is_dir():
                    continue
                name = safe_member_name(info.filename)
                basename = PurePosixPath(name).name
                if basename in expected:
                    if basename in members:
                        raise RuntimePreparationError(f"Duplicate {basename} in {archive.name}")
                    members[basename] = info
            missing = expected - members.keys()
            if missing:
                raise RuntimePreparationError(f"{archive.name} is missing: {sorted(missing)}")
            for basename, info in members.items():
                with bundle.open(info) as source, (staging / basename).open("wb") as output:
                    shutil.copyfileobj(source, output)
        for name in expected:
            if (staging / name).stat().st_size == 0:
                raise RuntimePreparationError(f"Empty runtime file: {staging / name}")
        if destination.exists():
            shutil.rmtree(destination)
        staging.replace(destination)
    finally:
        if staging.exists():
            shutil.rmtree(staging)


def normalized_tar_name(name: str) -> str:
    return name[2:] if name.startswith("./") else name


def inspect_tar(archive: Path, version: int, universal: bool) -> None:
    """Check the payload and, for ABI archives, the Java release metadata."""
    found_java = False
    found_jvm = False
    found_release = False
    found_payload = False
    try:
        with tarfile.open(archive, mode="r:xz") as tar:
            for member in tar:
                if not member.isfile():
                    continue
                name = normalized_tar_name(member.name)
                if name == "bin/java":
                    found_java = True
                if name.endswith("/libjvm.so") and ("/server/" in name or "/client/" in name):
                    found_jvm = True
                if name == "release":
                    found_release = True
                    extracted = tar.extractfile(member)
                    if extracted is not None:
                        release = extracted.read(64 * 1024).decode("utf-8", errors="replace")
                        expected = 'JAVA_VERSION="1.8.' if version == 8 else f'JAVA_VERSION="{version}.'
                        if expected not in release:
                            raise RuntimePreparationError(
                                f"{archive.name} has unexpected Java release metadata"
                            )
                if universal:
                    if version == 8 and (name == "lib/rt.jar" or name == "lib/rt.jar.pack"):
                        found_payload = True
                    elif version != 8 and name == "lib/modules":
                        found_payload = True
    except (tarfile.TarError, EOFError, OSError) as exc:
        raise RuntimePreparationError(f"Cannot read runtime archive {archive}: {exc}") from exc

    if universal:
        if not found_payload:
            raise RuntimePreparationError(f"{archive.name} does not contain the Java runtime payload")
        return
    if not found_java or not found_jvm or not found_release:
        raise RuntimePreparationError(
            f"{archive.name} is incomplete (java={found_java}, jvm={found_jvm}, release={found_release})"
        )


def verify_apk(apk_path: Path) -> None:
    """Verify that Gradle packaged every runtime component into the APK."""
    expected = set()
    for runtime in RUNTIMES:
        directory = f"assets/components/{runtime['destination']}"
        expected.add(f"{directory}/version")
        expected.add(f"{directory}/universal.tar.xz")
        expected.update(
            f"{directory}/bin-{architecture}.tar.xz"
            for architecture in runtime["architectures"]
        )
    with zipfile.ZipFile(apk_path) as apk:
        names = set(apk.namelist())
        missing = sorted(expected - names)
        if missing:
            raise RuntimePreparationError(f"APK is missing runtime assets: {missing}")
        empty = sorted(name for name in expected if apk.getinfo(name).file_size == 0)
        if empty:
            raise RuntimePreparationError(f"APK contains empty runtime assets: {empty}")
        unexpected_x86 = "assets/components/jre-25/bin-x86.tar.xz"
        if unexpected_x86 in names:
            raise RuntimePreparationError("Java 25 must not contain the unsupported x86 runtime")
    print(f"APK contains all bundled Java 8/17/21/25 runtime assets: {apk_path}")


def prepare(output_root: Path, manifest_path: Path) -> list[dict]:
    output_root.mkdir(parents=True, exist_ok=True)
    manifest_path.parent.mkdir(parents=True, exist_ok=True)
    manifest = []
    with tempfile.TemporaryDirectory(prefix="rw-runtime-downloads-") as temporary:
        temporary_path = Path(temporary)
        for runtime in RUNTIMES:
            version = runtime["version"]
            url = f"{RELEASE_ROOT}/{runtime['asset']}"
            archive = temporary_path / runtime["asset"]
            print(f"Preparing Java {version}: {url}", flush=True)
            download_verified(url, runtime["sha256"], archive)
            destination = output_root / runtime["destination"]
            extract_bundle(archive, destination, runtime)
            inspect_tar(destination / "universal.tar.xz", version, universal=True)
            for architecture in runtime["architectures"]:
                inspect_tar(destination / f"bin-{architecture}.tar.xz", version, universal=False)
            manifest.append(
                {
                    "java": version,
                    "assetDirectory": runtime["destination"],
                    "architectures": list(runtime["architectures"]),
                    "source": url,
                    "sha256": runtime["sha256"],
                }
            )
            print(f"Java {version} verified: {', '.join(runtime['architectures'])}", flush=True)
    manifest_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    return manifest


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--output-root",
        type=Path,
        default=Path("app_pojavlauncher/src/main/assets/components"),
        help="Directory under which the runtime asset directories are created",
    )
    parser.add_argument(
        "--manifest",
        type=Path,
        default=Path("out/runtime-sources.json"),
        help="Write source URLs and checksums here for CI provenance",
    )
    parser.add_argument(
        "--verify-apk",
        type=Path,
        metavar="APK",
        help="Verify an already-built APK instead of downloading runtimes",
    )
    args = parser.parse_args()
    try:
        if args.verify_apk:
            verify_apk(args.verify_apk)
        else:
            prepare(args.output_root, args.manifest)
    except (RuntimePreparationError, zipfile.BadZipFile) as exc:
        raise SystemExit(f"Runtime preparation failed: {exc}") from exc


if __name__ == "__main__":
    main()
