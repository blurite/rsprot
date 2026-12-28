"""Compare each published desktop revision with its standard Kotlin encoder."""
import argparse
import ctypes
import hashlib
import os
from pathlib import Path
import platform
import shutil
import subprocess
import sys
import tempfile
import urllib.request
import zipfile

HERE = Path(__file__).resolve().parent
REPLAY = HERE / "consumer/build/replay"
# Chrome for Testing distributes the SwiftShader Vulkan driver on both Intel
# and Apple Silicon. Only extract the driver. Never start a browser.
SWIFTSHADER = {
    "windows-x64": ("win64", "vk_swiftshader.dll",
                    "143ac74e6dba022ecfebeff70ad399060ffec0348d93adc5c31d9e4020ab702c"),
    "macos-arm64": ("mac-arm64", "libvk_swiftshader.dylib",
                    "b0bafb0c23996ced6994e7eb327c881ea0d4f4803424246ce7cef70dfef0cc56"),
    "macos-x64": ("mac-x64", "libvk_swiftshader.dylib",
                  "4eab0a528bfc0a00b9935eb8a37c5154705146392060e7a44c744f16c293ba7f"),
}


def software(target, work, env):
    env["RSPROT_PORTABLE"] = "1"
    if target.startswith("linux-"):
        manifest = next(Path("/usr/share/vulkan/icd.d").glob("lvp_icd*.json"))
        env["VK_ICD_FILENAMES"] = env["VK_DRIVER_FILES"] = str(manifest)
        env["RSPROT_ALLOW_SOFTWARE"] = "1"
        print(f"Using Mesa Lavapipe via {manifest}", flush=True)
        return
    arch, library, digest = SWIFTSHADER[target]
    source = f"chrome-headless-shell-{arch}"
    url = f"https://storage.googleapis.com/chrome-for-testing-public/139.0.7258.154/{arch}/{source}.zip"
    path = work / "driver.zip"
    with urllib.request.urlopen(url, timeout=180) as response, path.open("wb") as out:
        shutil.copyfileobj(response, out)
    with path.open("rb") as stream:
        if hashlib.file_digest(stream, "sha256").hexdigest() != digest:
            raise RuntimeError("SwiftShader archive checksum mismatch")
    with zipfile.ZipFile(path) as archive:
        driver = work / library
        driver.write_bytes(archive.read(f"{source}/{library}"))
    env["RSPROT_TEST_VULKAN"] = str(driver)
    print(f"Using SwiftShader for {arch}", flush=True)


def check_jar(target, work, replay):
    paths = (replay / "current.cp").read_text().strip().split(os.pathsep)
    jar, = [Path(p) for p in paths if Path(p).name.startswith("protocol-") and p.endswith(".jar")]
    digest = hashlib.sha256(jar.read_bytes()).hexdigest()
    manifest = HERE.parent / "build/update-repository/protocol.sha256"
    if manifest.exists() and manifest.read_text().split()[0] != digest:
        raise RuntimeError("Resolved protocol JAR differs from the original Maven artifact")
    with zipfile.ZipFile(jar) as archive:
        for system, arches, library in [
            ("macos", ("x64", "arm64"), "librsprot_updates.dylib"),
            ("windows", ("x64",), "rsprot_updates.dll"),
            ("linux", ("x64", "arm64"), "librsprot_updates.so"),
        ]:
            for arch in arches:
                prefix = f"META-INF/rsprot/{system}-{arch}/"
                if archive.getinfo(prefix + library).file_size == 0:
                    raise RuntimeError(f"Empty JNI library for {system}-{arch}")
                if system == "macos":
                    data = archive.read(prefix + "libMoltenVK.dylib")
                    if target == f"macos-{arch}":
                        # A hosted Mac may lack a Metal device. Still load and
                        # resolve the packaged runtime before the SwiftShader run.
                        dylib = work / "libMoltenVK.dylib"
                        dylib.write_bytes(data)
                        getattr(ctypes.CDLL(str(dylib)), "vkGetInstanceProcAddr")
        print(f"Testing {jar.name} SHA-256 {digest}", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("target", help="Expected host platform, e.g. linux-x64")
    parser.add_argument("--hardware", action="store_true", help="Require a physical Vulkan/Metal device")
    parser.add_argument("--full", action="store_true", help="Use 2,000 players, 10,000–25,964 NPCs and 240 captures per backend")
    args = parser.parse_args()
    os_name = {"darwin": "macos", "win32": "windows", "linux": "linux"}[sys.platform]
    arch = {"amd64": "x64", "x86_64": "x64", "arm64": "arm64", "aarch64": "arm64"}[platform.machine().lower()]
    if args.target != f"{os_name}-{arch}":
        parser.error(f"Expected {args.target}, detected {os_name}-{arch}")
    revisions = (REPLAY / "revisions.txt").read_text().splitlines()
    if not revisions or not all(revision.isdecimal() for revision in revisions):
        raise RuntimeError("Missing or invalid revision list from prepareReplay")
    profile = "full" if args.full or args.hardware else "smoke"
    env = dict(os.environ)
    for name in ("RSPROT_TEST_VULKAN", "RSPROT_ALLOW_SOFTWARE", "RSPROT_PORTABLE"):
        env.pop(name, None)

    with tempfile.TemporaryDirectory() as temp:
        work = Path(temp)
        if not args.hardware:
            software(args.target, work, env)
        for revision in revisions:
            replay = REPLAY / revision
            print(f"Testing revision {revision} ({profile})", flush=True)
            check_jar(args.target, work, replay)
            output = replay / ("hardware" if args.hardware else profile)
            output.mkdir(parents=True, exist_ok=True)
            compare(replay, output, env.copy(), profile, args.hardware)


def compare(replay, output, env, profile, hardware):
    def verify(backend, *extra):
        cmd = [sys.executable, HERE / "verify.py", replay, backend,
               "--output", output, "--bundled", *extra]
        if profile == "smoke":
            cmd.append("--smoke")
        subprocess.run(cmd, env=env, check=True)

    # Separate processes prevent state sharing. All use the very same classpath.
    verify("standard")
    if hardware:
        verify("gpu")
        (output / "gpu.csv").replace(output / "gpu-default.csv")
        env["RSPROT_PORTABLE"] = "1"
    else:
        verify("cpu")
        verify("simd")
        verify("simd", "--workers", "4")
    verify("gpu")


if __name__ == "__main__":
    main()
