import hashlib
from pathlib import Path
import re
import struct
import xml.etree.ElementTree as ET
import zipfile

from bundle_common import ROOT, checked_file, checksums, files, read_json, relative, require, run, sha
from runtimes import model_files


VARIANTS = ("native", "jvm")
ORIGINS = ("owner-mac", "ci", "local")
LAUNCHERS = ("histmersion", "histmersion-server", "histmersion-relink", "histmersion-server-jvm",
             "histmersion-signing", "histmersion-toolchain")
INSTALLERS = ("install-linux.sh", "install-macos.sh", "uninstall-linux.sh", "uninstall-macos.sh",
              "install-common.sh", "uninstall-common.sh", "install-build.sh", "user-config.sh",
              "launchagent-env.sh", "installer_state.py", "service_run.py", "histmersion.conf.template",
              "kit-common.sh")


def native_platform(path):
    with path.open("rb") as stream:
        head = stream.read(64)
    if head[:4] == b"\x7fELF" and len(head) >= 20 and head[4:6] == b"\x02\x01":
        return {62: "linux-64", 183: "linux-aarch64"}.get(struct.unpack_from("<H", head, 18)[0])
    if head[:4] == b"\xcf\xfa\xed\xfe" and len(head) >= 8:
        return {0x0100000C: "osx-arm64"}.get(struct.unpack_from("<I", head, 4)[0])
    return None


def kit_layout(kit):
    inventory = files(kit)
    covered = checksums(kit)
    require(covered == set(inventory) - {"SHA256SUMS"}, "kit checksums must cover every shipped kit file")
    names = checked_file(kit, "classpath").read_text().splitlines()
    require(names and len(names) == len(set(names)), "kit classpath is empty or duplicated")
    require(set(names) == {Path(n).name for n in inventory if n.startswith("lib/") and n.endswith(".jar")},
            "kit classpath does not cover its jars")
    for name in names:
        require(relative(name).name == name and name.endswith(".jar"), "nonportable kit classpath")
        with zipfile.ZipFile(checked_file(kit, "lib/" + name)) as jar:
            require(jar.namelist(), f"empty kit jar: {name}")
    checked_file(kit, "native-image.args")
    main = checked_file(kit, "main-class").read_text().strip()
    require(re.fullmatch(r"[A-Za-z_$][\w$]*(?:\.[A-Za-z_$][\w$]*)+", main), "invalid kit main class")
    pins = (ROOT / "scripts/bundle/graalvm-pins.txt").read_text().splitlines()
    pinned = next(line.split()[0] for line in pins if line and not line.startswith("#"))
    require(checked_file(kit, "graalvm-version").read_text().strip() == pinned, "kit GraalVM version differs from pin")
    manifest = read_json(checked_file(kit, "kit.json"))
    require(isinstance(manifest, dict) and manifest.get("mainClass") == main, "kit manifest main class mismatch")
    require(manifest.get("classpath") == names and manifest.get("graalvmVersion") == pinned,
            "kit manifest classpath order or GraalVM version mismatch")
    require(any(n.startswith("tools/resolver/") and n.endswith(".jar") for n in inventory), "missing kit resolver")
    checked_file(kit, "tools/sloth.jar")
    for name in ("classpath", "main-class", "kit.json", "native-image.args"):
        text = (kit / name).read_text()
        require(not re.search(r"(?:/Users/|/home/|/private/|/workspace/|[A-Za-z]:\\|/target/)", text),
                f"checkout path in kit {name}")
        if name == "native-image.args":
            require(not re.search(r"(?:^|[\s=,:])/(?!/)", text), "absolute path in native-image.args")


def maven_layout(repo):
    inventory = files(repo)
    poms = []
    for name in inventory:
        path = repo / name
        sidecar = next((algorithm for algorithm in ("sha1", "md5") if name.endswith("." + algorithm)), None)
        if sidecar is not None:
            require(path.with_suffix("").is_file(), f"orphan Maven checksum: {name}")
            require(path.read_text().split()[0] == hashlib.new(sidecar, path.with_suffix("").read_bytes()).hexdigest(),
                    f"Maven checksum mismatch: {name}")
            continue
        if name.endswith(".sha256"):
            require(path.with_suffix("").is_file(), f"orphan Maven checksum: {name}")
            continue
        require(name.endswith((".pom", ".jar")), f"unexpected Maven asset: {name}")
        digest = checked_file(repo, name + ".sha256").read_text().strip()
        require(digest == sha(path), f"Maven checksum mismatch: {name}")
        if name.endswith(".pom"):
            tree = ET.fromstring(path.read_text())
            for node in tree.iter():
                node.tag = node.tag.split("}")[-1]
            require(tree.findtext("groupId") and tree.findtext("artifactId") and tree.findtext("version"),
                    f"incomplete Maven coordinates: {name}")
            poms.append(tree)
    shipped = {}
    for artifact in ("histmersion-plugin-api_3", "histmersion-plugin-testkit_3", "histmersion-plugin-platform_3"):
        matches = [pom for pom in poms if pom.findtext("artifactId") == artifact]
        require(len(matches) == 1, f"missing or ambiguous Maven artifact: {artifact}")
        pom = matches[0]
        version = pom.findtext("version")
        base = f"{pom.findtext('groupId').replace('.', '/')}/{artifact}/{version}/{artifact}-{version}"
        checked_file(repo, base + ".pom")
        shipped[artifact] = version
        if "platform" not in artifact:
            for suffix in (".jar", "-sources.jar"):
                with zipfile.ZipFile(checked_file(repo, base + suffix)) as jar:
                    require(jar.namelist(), f"empty Maven jar: {base + suffix}")
                    stem = "com/histmersion/plugin/api/Plugin" if "-api_" in artifact else "com/histmersion/plugin/testkit/PluginHarness"
                    expected = stem + (".scala" if suffix == "-sources.jar" else ".class")
                    require(expected in jar.namelist(), f"Maven jar lacks its API/testkit entry: {expected}")
    require(len(set(shipped.values())) == 1, "Maven API/testkit/platform versions differ")
    return poms


def server_records(root, kit, record_directory, variant, origin, spi):
    build = checked_file(root, record_directory + "/histmersion-server.build").read_text().splitlines()
    require(all("=" in line for line in build), "malformed server build record")
    values = dict(line.split("=", 1) for line in build)
    empty = hashlib.sha256(b"").hexdigest()
    require(values.get("mode") == variant and values.get("origin") == origin,
            f"server build record must describe the {origin} {variant} build")
    require(values.get("kit") == sha(kit / "SHA256SUMS") and values.get("plugins") == empty,
            "server build record does not match kit or empty plugin set")
    manifest = read_json(checked_file(root, record_directory + "/histmersion-server.plugin-set.json"))
    require(manifest.get("digest") == empty and manifest.get("jars") == [] and manifest.get("mode") == variant
            and isinstance(spi, int) and spi > 0 and manifest.get("spiVersion") == spi, "server plugin record mismatch")


def cli_jvm_layout(directory):
    names = checked_file(directory, "classpath").read_text().splitlines()
    require(names and len(names) == len(set(names)), "JVM CLI classpath is empty or duplicated")
    require(set(names) == {Path(n).name for n in files(directory) if n.startswith("lib/")},
            "JVM CLI classpath does not cover its jars")
    for name in names:
        require(re.fullmatch(r"[0-9]{3}-[A-Za-z0-9_+.-]+\.jar", name), f"nonportable JVM CLI jar name: {name}")
        with zipfile.ZipFile(checked_file(directory, "lib/" + name)) as jar:
            require(jar.namelist(), f"empty JVM CLI jar: {name}")
    main = checked_file(directory, "main-class").read_text().strip()
    require(re.fullmatch(r"com\.histmersion\.[\w$.]+", main), "invalid JVM CLI main class")


def tracked_seeds():
    tracked = run(["git", "ls-files", "-z", "--", "db/places", "db/periods", "db/gazetteer"],
                  cwd=ROOT, capture_output=True).stdout.decode().split("\0")
    seeds = []
    for name in filter(None, tracked):
        parts = Path(name).parts
        if name.endswith((".py", ".sh")) or "__pycache__" in parts or "testdata" in parts:
            continue
        require(not name.startswith("db/gazetteer/") or name in ("db/gazetteer/README.md", "db/gazetteer/extracts.json"),
                "gazetteer release contains more than readme and extract pins")
        seeds.append(name)
    return seeds


def runtime_layout(root, kind, platform):
    record = read_json(checked_file(root, "runtime.json"))
    require(record.get("schema") == 1 and record.get("kind") == kind and record.get("platform") == platform,
            f"{kind} runtime source/target platform mismatch")
    packages = record.get("packages")
    require(isinstance(packages, list) and packages, f"missing {kind} dependency inventory")
    require(all(all(isinstance(row.get(k), str) and row[k].strip() for k in ("name", "version", "license"))
                for row in packages), f"missing {kind} licence metadata")
    lock = "pixi.lock" if kind == "postgres" else "uv.lock"
    require(record.get("lockSha256") == sha(checked_file(root, lock)), f"{kind} lock digest mismatch")
    source_lock = ROOT / ("runtime/postgres/pixi.lock" if kind == "postgres" else "converter/uv.lock")
    require(sha(source_lock) == record["lockSha256"], f"{kind} runtime uses stale dependency pins")
    if kind == "postgres":
        for binary in ("postgres", "pg_ctl", "initdb", "createdb", "psql", "pg_config"):
            require(native_platform(checked_file(root, "bin/" + binary, True)) == platform,
                    f"PostgreSQL binary platform mismatch: {binary}")
        for extension in ("postgis", "pg_trgm", "btree_gist"):
            checked_file(root, "share/extension/" + extension + ".control")
        prefix = checked_file(root, ".prefix").read_text().strip()
        require(prefix.startswith("/") and "\0" not in prefix, "invalid relocation prefix")
        require(not (root / "data").exists(), "database data must not ship")
    else:
        python = root / "python/bin/python3"
        require(python.resolve().is_relative_to(root.resolve()) and python.is_file(), "escaping standalone Python")
        require(native_platform(python) == platform and python.stat().st_mode & 0o111, "Python platform mismatch")
        require(sha(checked_file(root, "app.py")) == sha(ROOT / "converter/app.py"), "converter application is stale")
        require(model_files(root / "models") == read_json(checked_file(root, "models.json")), "model digest mismatch")
        names = {row["name"].lower().replace("_", "-") for row in packages}
        require({"docling", "pymupdf4llm", "pymupdf", "pillow", "uvicorn", "fastapi"} <= names,
                "converter dependency set incomplete")
    return packages


def validate(stage, verify_manifest=True):
    inventory = files(stage)
    record = read_json(checked_file(stage, "release.json"))
    require(record.get("schema") == 2, "unknown release schema")
    platform = record.get("platform")
    variant = record.get("variant")
    require(variant in VARIANTS, "unknown release variant")
    require(re.fullmatch(r"[0-9a-f]{40}", record.get("commit", "")), "invalid release commit")
    inputs = read_json(checked_file(stage, "release-inputs.json"))
    require(all(inputs.get(key) == record.get(key) for key in ("commit", "platform", "origin")),
            "release provenance differs from its inputs")
    require(record.get("origin") in ORIGINS and (variant == "jvm" or record["origin"] == "owner-mac"),
            "a native release is built only on the owner's Mac")
    expected_root = {"bin", "libexec", "kit", "maven", "pg", "converter", "db", "installers", "LICENSE", "NOTICE",
                     "THIRD-PARTY.md", "dependencies.json", "release-inputs.json", "release.json"}
    require(set(p.name for p in stage.iterdir()) == expected_root | ({"cli-jvm"} if variant == "jvm" else set()),
            "unexpected release root layout")
    for name in LAUNCHERS:
        path = checked_file(stage, "bin/" + name, True)
        if variant == "native" and name in ("histmersion", "histmersion-server"):
            require(native_platform(path) == platform, f"native image source/target platform mismatch: {name}")
    if variant == "jvm":
        require(sha(stage / "bin/histmersion-server") == sha(stage / "bin/histmersion-server-jvm"),
                "a JVM release starts the server through the JVM launcher")
        require(sha(stage / "bin/histmersion") == sha(ROOT / "scripts/bundle/cli-jvm.sh"),
                "a JVM release's CLI is the JVM CLI launcher")
        cli_jvm_layout(stage / "cli-jvm")
    for name in INSTALLERS:
        checked_file(stage, "installers/" + name, name.endswith(".sh"))
    for name in ("kit-common.sh", "graalvm-pins.txt", "codesign-identity-macos.sh", "histmersion-server-verified"):
        checked_file(stage, "libexec/" + name, name in ("codesign-identity-macos.sh", "histmersion-server-verified"))
    for name in ("bin/histmersion-server.build", "bin/histmersion-server.plugin-set.json", "LICENSE", "NOTICE",
                 "THIRD-PARTY.md", "dependencies.json", "release-inputs.json"):
        checked_file(stage, name)
    kit_layout(stage / "kit")
    server_records(stage, stage / "kit", "bin", variant, record["origin"], inputs.get("spiVersion"))
    maven_layout(stage / "maven")
    runtime_layout(stage / "pg", "postgres", platform)
    runtime_layout(stage / "converter", "converter", platform)
    seeds = {name: info for name, info in inventory.items() if name.startswith("db/")}
    require(seeds and seeds == record.get("seeds"), "seed inventory differs from tracked inputs")
    expected_seeds = {name: {"sha256": sha(checked_file(ROOT, name)), "mode": 0o644} for name in tracked_seeds()}
    require(seeds == expected_seeds, "release seeds differ from this head's tracked seed assets")
    for name in seeds:
        require(not any(part in ("testdata", "__pycache__") for part in Path(name).parts)
                and not name.endswith((".py", ".sh", ".pyc", ".gz", ".zip")), f"non-seed asset: {name}")
    if verify_manifest:
        require({name: info for name, info in inventory.items() if name != "release.json"} == record.get("files"),
                "release file inventory/digest/mode mismatch")
    return record
