"""Refresh both offline license indexes using the release graph and locked native targets."""
from pathlib import Path
from collections import defaultdict
import json
import os
import subprocess
import tempfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
GRADLE = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle"))
MAVEN = GRADLE / "caches/modules-2/files-2.1"
REPORT = """
gradle.projectsEvaluated {
    def app = gradle.rootProject.findProject(':app')
    app.tasks.register('reportLibraries') {
        doLast {
            app.configurations.releaseRuntimeClasspath.resolvedConfiguration.resolvedArtifacts
                .collect { it.moduleVersion.id.toString() }.toSorted().unique().each { println("LIBRARY\\t"+it) }
        }
    }
}
"""


def maven_licenses(coordinates):
    group, name, version = coordinates.split(":")
    pom, = (MAVEN / group / name / version).glob("*/*.pom")
    project = ET.parse(pom)
    values = [x.text for x in project.findall("./{*}licenses/{*}license/{*}name")]
    if not values:
        parent = project.find("./{*}parent")
        if parent is None:
            raise ValueError(f"No license metadata for {coordinates}")
        return maven_licenses(":".join(parent.findtext("{*}" + k) for k in ("groupId", "artifactId", "version")))
    return " / ".join("Apache-2.0" if "Apache" in v and "2.0" in v else v for v in values)


def android_components():
    with tempfile.TemporaryDirectory() as tmp:
        report = Path(tmp) / "report.gradle"
        report.write_text(REPORT)
        text = subprocess.check_output(
            ["./gradlew", "--offline", "-I", report, ":app:reportLibraries", "-q"],
            cwd=ROOT / "android", text=True)
    for line in text.splitlines():
        if line.startswith("LIBRARY\t"):
            name = line.split("\t")[1]
            yield name, maven_licenses(name)


def native_components(manifest, target, notices):
    args = ["--manifest-path", ROOT / manifest, "--locked", "--offline"]
    metadata = json.loads(subprocess.check_output(
        ["cargo", "metadata", *args, "--format-version", "1", "--filter-platform", target]))
    license_files = {
        f"{p['name']} v{p['version']}": Path(p["manifest_path"]).parent / p["license_file"]
        for p in metadata["packages"] if p["license_file"]
    }
    graph = subprocess.check_output(
        ["cargo", "tree", *args, "--target", target,
         "--edges", "normal,no-proc-macro", "--prefix", "none", "--no-dedupe", "--format", "{p}|{l}"], text=True)
    for line in sorted(set(graph.splitlines())):
        package, license_name = line.split("|", 1)
        name = package.partition(" (")[0]
        if name.split()[0] in {"xjtu-launcher-mobile", "launcher_apple"}:
            continue
        if not license_name:
            text = license_files[name].read_text().strip()
            notices.add(text)
            license_name = next(t.split(":", 1)[1].strip() for t in text.splitlines()
                                if t.startswith("SPDX-License-Identifier:"))
        yield name, license_name


def section(title, components):
    groups = defaultdict(set)
    for name, license_name in components:
        if "/" in name or not license_name:
            raise ValueError(name)
        groups[license_name].add(name)
    if not groups:
        raise ValueError(title)
    lines = [title]
    for kind in sorted(groups):
        lines.extend(["", f"〔{kind}〕", *sorted(groups[kind])])
    return "\n".join(lines)


def write(title, path, manifest, target, android=False):
    sections = ["XJTU Launcher · " + title + "\n随附组件的版本与许可声明。部分组件允许从多种许可中选择。"]
    if android:
        sections.append(section("Android 运行时依赖", android_components()))
    notices = set()
    sections.append(section("Rust 原生依赖", native_components(manifest, target, notices)))
    sections.extend(sorted(notices))
    (ROOT / path).write_text("\n\n".join(sections) + "\n")


if __name__ == "__main__":
    write("Android", "android/app/src/main/assets/OpenSource.txt", "rust/Cargo.toml", "aarch64-linux-android", True)
    write("iOS", "ios/OpenSource.txt", "ios/rust/Cargo.toml", "aarch64-apple-ios")
