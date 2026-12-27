"""Build the JNI library for this machine or all five Maven targets."""
import argparse
import hashlib
import os
from pathlib import Path
import platform
import shutil
import subprocess
import sys
import tarfile
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parent
BUILD = ROOT / "build"
CACHE = BUILD / "downloads"
BUNDLE = BUILD / "bundle" / "META-INF" / "rsprot"
TARGETS = {
    "linux-x64": "x86_64-linux-gnu.2.28",
    "linux-arm64": "aarch64-linux-gnu.2.28",
    "windows-x64": "x86_64-windows-gnu",
    "macos-x64": "x86_64-macos.12.0",
    "macos-arm64": "aarch64-macos.12.0",
}
LIBRARIES = {
    "windows": "rsprot_updates.dll",
    "macos": "librsprot_updates.dylib",
    "linux": "librsprot_updates.so",
}
SHADERS = {
    "pack": ("pack",),
    "clear": ("resident/clear",),
    "changePlayers": ("resident/changes", "-DPLAYER"),
    "changeNpcs": ("resident/changes",),
    "zones": ("resident/zones",),
    "players": ("resident/players",),
    "npcs": ("resident/npcs",),
    "warpPlayers": ("resident/players", "-DISPC_FULL32", "-DISPC_GROUP_SIZE=256", "-DSKIP_EMPTY"),
    "warpNpcs": ("resident/npcs", "-DISPC_FULL32"),
}


def dependency(url, digest):
    CACHE.mkdir(parents=True, exist_ok=True)
    path = CACHE / url.rsplit("/", 1)[1]
    if not path.is_file():
        with urllib.request.urlopen(url, timeout=120) as source, path.open("wb") as dest:
            shutil.copyfileobj(source, dest)
    if hashlib.sha256(path.read_bytes()).hexdigest() != digest:
        path.unlink()
        raise ValueError(f"Checksum mismatch for {url}")
    return path


def headers():
    archive = dependency(
        "https://codeload.github.com/KhronosGroup/Vulkan-Headers/tar.gz/refs/tags/v1.3.290",
        "f38a653bf93cab7a2a229a53d2d53b1cba9a2819e4c0a7de13c54085bde9bcf5",
    )
    include = BUILD / "include"
    with tarfile.open(archive) as tar:
        for item in tar:
            relative = item.name.removeprefix("Vulkan-Headers-1.3.290/include/")
            if item.isfile() and relative.startswith(("vulkan/", "vk_video/")) and relative.endswith(".h"):
                path = include / relative
                path.parent.mkdir(exist_ok=True, parents=True)
                path.write_bytes(tar.extractfile(item).read())
    return include


def moltenvk(arch, dest):
    suffix, digest = {
        "x64": ("", "e31fd1b169b263b303ca561332141af08c001d32774c1ca891c9c7b776160496"),
        "arm64": ("-arm64", "2aac6c9dd3cc49916aa213b61ddf6e14aae6c1fc01a6b0965becb6d923f7b39f"),
    }[arch]
    archive = dependency(
        "https://repo.maven.apache.org/maven2/org/lwjgl/lwjgl-vulkan/3.3.6/"
        f"lwjgl-vulkan-3.3.6-natives-macos{suffix}.jar", digest,
    )
    with zipfile.ZipFile(archive) as jar:
        dest.write_bytes(jar.read(f"macos/{arch}/org/lwjgl/vulkan/libMoltenVK.dylib"))


def notices(path):
    path.mkdir(exist_ok=True, parents=True)
    for name, url, digest in [
        ("Apache-2.0", "https://raw.githubusercontent.com/KhronosGroup/MoltenVK/v1.2.11/LICENSE",
         "cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30"),
        ("LWJGL", "https://raw.githubusercontent.com/LWJGL/lwjgl3/3.3.6/LICENSE.md",
         "4c2f770897d0cfda4d9a65bb4d6d6983dccfd57d4c7eb74ea5ded0762cbc0e75"),
        ("LLVM", "https://raw.githubusercontent.com/llvm/llvm-project/llvmorg-19.1.7/libcxx/LICENSE.TXT",
         "539dd7aed86e8a4f12cbdd0e6c50c189c7d74847e4fecc64ce2c6ee3a01da38b"),
    ]:
        shutil.copyfile(dependency(url, digest), path / name)
    shutil.copyfile(ROOT.parent / "update-benchmark/LICENSE-IspcSharp", path / "IspcSharp")
    (path / "NOTICE").write_text(
        "MoltenVK 1.2.11 (Khronos Group), distributed by LWJGL 3.3.6, and Vulkan-Headers 1.3.290 "
        "(Copyright 2015-2024 The Khronos Group Inc.) use the Apache License 2.0.\n"
        "The cross-built library includes the LLVM C++ runtime. Shader code adapts IspcSharp.\n",
        encoding="utf-8",
    )


def shaders(validate):
    for name, (source, *defines) in SHADERS.items():
        args = ["glslangValidator", "-V", "--target-env", "vulkan1.1", "-DRESIDENT", *defines, source + ".comp"]
        subprocess.run([*args, "--vn", name + "Code", "-o", BUILD / (name + ".h")], check=True, cwd=ROOT)
        if validate:
            binary = BUILD / (name + ".spv")
            subprocess.run([*args, "-o", binary], check=True, cwd=ROOT)
            subprocess.run(["spirv-val", "--target-env", "vulkan1.1", binary], check=True)


def build(target, cross, simd_only, include):
    system, arch = target.split("-")
    name = LIBRARIES[system]
    jdk = Path(os.environ["JAVA_HOME"]) / "include"
    jni = jdk / {"macos": "darwin", "linux": "linux", "windows": "win32"}[system]
    if cross:
        compiler = [sys.executable, "-m", "ziglang", "c++", "-target", TARGETS[target], "-s"]
        # macOS and Linux use the same LP64 JNI types. Win64 uses LLP64.
        jni = jdk / "linux"
        if system == "windows":
            jni = dependency(
                "https://raw.githubusercontent.com/openjdk/jdk21u/jdk-21.0.7%2B6/"
                "src/java.base/windows/native/include/jni_md.h",
                "dbf96659c4c840b15ef40237db0c65657eca7a70904225fc984deb38999df515",
            ).parent
    else:
        compiler = [os.environ.get("CXX", "clang++" if system != "linux" else "c++")]
    out = BUNDLE / target if cross else BUILD
    out.mkdir(parents=True, exist_ok=True)
    flags = ["-std=c++17", "-O3", "-shared", "-fvisibility=hidden", "-Wall", "-Wextra",
             "-Wno-missing-field-initializers", f"-I{jdk}", f"-I{jni}", f"-I{BUILD}"]
    if system != "windows":
        flags.append("-fPIC")
    if not simd_only:
        flags.append("-DWITH_VULKAN")
        if include:
            flags.append(f"-I{include}")
        if system == "macos":
            moltenvk(arch, out / "libMoltenVK.dylib")
        if system == "linux":
            flags.append("-ldl")
    print(f"Building {target}", flush=True)
    subprocess.run([*compiler, *flags, "updates.cpp", "-o", out / name], check=True, cwd=ROOT)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--all", action="store_true", help="Cross-compile the complete Maven resource tree on Linux")
    mode.add_argument("--simd-only", action="store_true", help="Build just the host SIMD library")
    args = parser.parse_args()
    BUILD.mkdir(exist_ok=True)
    if args.all:
        if sys.platform != "linux":
            parser.error("Use Linux with a Linux JDK and ziglang 0.14.1 to cross-compile the Maven JAR")
        include = headers()
        shaders(True)
        notices(BUNDLE / "licenses")
        for target in TARGETS:
            build(target, True, False, include)
    else:
        system = {"Darwin": "macos", "Linux": "linux", "Windows": "windows"}[platform.system()]
        arch = {"arm64": "arm64", "aarch64": "arm64", "amd64": "x64", "x86_64": "x64"}[platform.machine().lower()]
        target = f"{system}-{arch}"
        if target not in TARGETS:
            parser.error(f"Unsupported platform {target}")
        include = None
        if not args.simd_only:
            shaders(False)
            sdk = os.environ.get("VULKAN_SDK")
            if sdk:
                include = Path(sdk) / "include"
            elif not os.environ.get("CPATH") and not Path("/usr/include/vulkan/vulkan.h").exists():
                include = headers()
        build(target, False, args.simd_only, include)


if __name__ == "__main__":
    main()
