import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile


def verified(repository):
    expected = set()
    for line in (repository / "SHA256SUMS").read_text().splitlines():
        digest, relative = line.split("  ", 1)
        path = repository / relative
        if Path(relative).is_absolute() or ".." in Path(relative).parts or path.is_symlink() or not path.resolve().is_relative_to(repository.resolve()):
            raise ValueError(f"unsafe repository entry: {relative}")
        if hashlib.sha256(path.read_bytes()).hexdigest() != digest:
            raise ValueError(f"repository checksum mismatch: {relative}")
        expected.add(relative)
    actual = {str(path.relative_to(repository)) for path in repository.rglob("*") if path.is_file()}
    if not expected or actual != expected | {"SHA256SUMS"}:
        raise ValueError("repository manifest does not cover every file")


def classpath(repository, name):
    paths = (repository / "tools" / f"{name}.txt").read_text().splitlines()
    if not paths:
        raise ValueError(f"empty {name} classpath")
    result = []
    for relative in paths:
        path = repository / relative
        if Path(relative).is_absolute() or ".." in Path(relative).parts or not path.is_file() or not path.resolve().is_relative_to(repository.resolve()):
            raise ValueError(f"unsafe {name} classpath entry: {relative}")
        result.append(str(path))
    return os.pathsep.join(result)


def maven_closure(repository):
    namespace = {"m": "http://maven.apache.org/POM/4.0.0"}
    for descriptor in (repository / "maven" / "com" / "histmersion").rglob("*.pom"):
        root = ET.fromstring(descriptor.read_bytes())
        for dependency in root.findall("m:dependencies/m:dependency", namespace):
            if dependency.findtext("m:scope", namespaces=namespace) == "test":
                continue
            group = dependency.findtext("m:groupId", namespaces=namespace)
            if group != "com.histmersion":
                continue
            artifact = dependency.findtext("m:artifactId", namespaces=namespace)
            version = dependency.findtext("m:version", namespaces=namespace)
            if not artifact or not version or "/" in artifact or "/" in version:
                raise ValueError(f"invalid Maven dependency in {descriptor.name}")
            base = repository / "maven" / "com" / "histmersion" / artifact / version / f"{artifact}-{version}"
            if not Path(str(base) + ".pom").is_file() or not Path(str(base) + ".jar").is_file():
                raise ValueError(f"missing transitive Maven artifact: {artifact}:{version}")


def execute(command, directory, environment):
    result = subprocess.run(command, cwd=directory, env=environment, text=True, stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT, check=False, timeout=180)
    if result.returncode:
        raise RuntimeError(f"{command[0]} exited {result.returncode}:\n{result.stdout}")
    if "[warn]" in result.stdout or "Warning:" in result.stdout:
        raise RuntimeError(f"template warned:\n{result.stdout}")
    return result.stdout


def check(repository, requested):
    repository = repository.resolve()
    verified(repository)
    maven_closure(repository)
    compiler = classpath(repository, "compiler")
    testing = classpath(repository, "test")
    api = classpath(repository, "api")
    cli = classpath(repository, "cli")
    java = shutil.which("java")
    if java is None:
        raise ValueError("java is not on PATH")
    target = Path(__file__).resolve().parents[2] / "target"
    target.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="plugin-template-check-", dir=target) as scratch:
        work = Path(scratch)
        home = work / "home"
        home.mkdir()
        config = work / "empty.conf"
        config.write_text("")
        environment = {"PATH": os.environ.get("PATH", ""), "HOME": str(home), "TMPDIR": str(work),
                       "XDG_CACHE_HOME": str(work / "cache"), "XDG_CONFIG_HOME": str(work / "config"),
                       "COURSIER_CACHE": str(work / "coursier"), "COURSIER_REPOSITORIES": "",
                       "HISTMERSION_INSTALL_DIR": str(repository), "HISTMERSION_DATA_DIR": str(work / "data"),
                       "HISTMERSION_CONFIG": str(config)}
        common = [java, "-Xmx1g", f"-Duser.home={home}"]

        def command(*arguments):
            return execute(common + ["-cp", cli, "com.histmersion.cli.histmersionCli", *arguments], work, environment)

        kinds = command("plugin", "kinds").strip().splitlines()
        if not kinds or len(kinds) != len(set(kinds)):
            raise ValueError("plugin kinds are empty or repeated")
        if requested and set(requested) != set(kinds):
            raise ValueError("template check must cover the complete registered kind matrix")
        command("plugin", "repo", "--m2")
        installed = home / ".m2" / "repository"
        original = {str(path.relative_to(repository / "maven")): path.read_bytes()
                    for path in (repository / "maven").rglob("*") if path.is_file()}
        copied = {str(path.relative_to(installed)): path.read_bytes()
                  for path in installed.rglob("*") if path.is_file()}
        if not original or copied != original:
            raise ValueError("plugin repo --m2 changed or omitted installed artifacts")
        installed_times = {str(path.relative_to(installed)): path.stat().st_mtime_ns
                           for path in installed.rglob("*") if path.is_file()}
        command("plugin", "repo", "--m2")
        repeated_times = {str(path.relative_to(installed)): path.stat().st_mtime_ns
                          for path in installed.rglob("*") if path.is_file()}
        if repeated_times != installed_times:
            raise ValueError("plugin repo --m2 rewrote unchanged installed artifacts")
        main_options = (repository / "tools/main-options.txt").read_text().splitlines()
        test_options = (repository / "tools/test-options.txt").read_text().splitlines()
        scala_version, api_version, munit_version = (repository / "tools/versions.txt").read_text().splitlines()
        for kind in kinds:
            project = work / "projects" / kind
            identifier = f"check-{kind}"
            package = "check" + kind.replace("-", "")
            command("plugin", "new", identifier, "--kind", kind, "--dir", str(project), "--package", package)
            directives = (project / "project.scala").read_text().splitlines()
            main_dependencies = {line.removeprefix("//> using compileOnly.dep ") for line in directives
                                 if line.startswith("//> using compileOnly.dep ")}
            test_dependencies = {line.removeprefix("//> using test.dep ") for line in directives
                                 if line.startswith("//> using test.dep ")}
            api_dependency = f"com.histmersion::histmersion-plugin-api:{api_version}"
            platform_dependency = f"com.histmersion::histmersion-plugin-platform:{api_version}"
            if main_dependencies != {api_dependency, platform_dependency} or any(line.startswith("//> using dep ") for line in directives):
                raise ValueError(f"template has unexpected main dependencies: {kind}")
            if test_dependencies != {platform_dependency, f"com.histmersion::histmersion-plugin-testkit:{api_version}",
                                     f"org.scalameta::munit:{munit_version}"} or f"//> using scala {scala_version}" not in directives:
                raise ValueError(f"template has unexpected test dependencies or compiler: {kind}")
            for source in project.glob("*.scala"):
                text = source.read_text()
                if "@id@" in text or str(work) in text or "file:/" in text or "-experimental" in text:
                    raise ValueError(f"nonportable template: {source.name}")
            main = project / "target" / "main"
            tests = project / "target" / "test"
            main.mkdir(parents=True)
            tests.mkdir()
            sources = [source for source in project.glob("*.scala")
                       if source.name != "project.scala" and not source.name.endswith(".test.scala")]
            if len(sources) != 1:
                raise ValueError(f"expected one main source for {kind}")
            execute(common + ["-cp", compiler, "dotty.tools.dotc.Main", *main_options,
                              "-classpath", api, "-d", str(main), sources[0].name], project, environment)
            runtime = os.pathsep.join([str(main), str(project / "resources"), testing])
            execute(common + ["-cp", compiler, "dotty.tools.dotc.Main", *test_options,
                              "-classpath", runtime, "-d", str(tests), "Example.test.scala"], project, environment)
            output = execute(common + ["-cp", os.pathsep.join([str(tests), runtime]), "org.junit.runner.JUnitCore",
                                       f"{package}.ExampleSuite"], work, environment)
            if "OK (2 tests)" not in output:
                raise ValueError(f"testkit tests did not run for {kind}:\n{output}")
            consumer = project / "Consumer.scala"
            plugin_class = (project / "resources/META-INF/services/com.histmersion.plugin.api.Plugin").read_text().strip()
            simple_plugin_class = plugin_class.rsplit(".", 1)[1]
            consumer.write_text("import com.histmersion.plugin.api.Plugin\n" +
                                f"import {plugin_class}\n" +
                                f"final class Consumer:\n  def info: Plugin.Info = (new {simple_plugin_class}).info\n")
            consumer_classes = project / "target" / "consumer"
            consumer_classes.mkdir()
            execute(common + ["-cp", compiler, "dotty.tools.dotc.Main", "-Werror", "-classpath", os.pathsep.join([str(main), api]),
                              "-d", str(consumer_classes), "Consumer.scala"], project, environment)
            published = project / "repo" / package / f"{identifier}_3" / "0.1.0"
            published.mkdir(parents=True)
            jar = published / f"{identifier}_3-0.1.0.jar"
            with zipfile.ZipFile(jar, "w", zipfile.ZIP_DEFLATED) as archive:
                for directory in [main, project / "resources"]:
                    for file in sorted(directory.rglob("*")):
                        if file.is_file():
                            relative = str(file.relative_to(directory))
                            if not relative.startswith((package + "/", "META-INF/")):
                                raise ValueError(f"unexpected plugin jar entry: {relative}")
                            entry = zipfile.ZipInfo(relative, (1980, 1, 1, 0, 0, 0))
                            entry.compress_type = zipfile.ZIP_DEFLATED
                            content = file.read_bytes()
                            if str(work).encode() in content:
                                raise ValueError(f"machine path in published plugin: {relative}")
                            archive.writestr(entry, content)
            jar.with_suffix(".pom").write_text(
                '<project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion>' +
                f"<groupId>{package}</groupId><artifactId>{identifier}_3</artifactId>" +
                "<version>0.1.0</version></project>\n")
            print(f"{kind}: compiled, 2 testkit tests passed, ordinary consumer compiled, jar/POM published", flush=True)
        if (work / "coursier").exists():
            raise ValueError("offline check unexpectedly used a dependency cache")
        print(f"{len(kinds)} kinds passed with isolated HOME and empty caches; no resolver or network used")


def main(arguments):
    if not arguments:
        raise ValueError("usage: plugin-template-check.sh <staged-repository> [complete kind matrix]")
    check(Path(arguments[0]), arguments[1:])


if __name__ == "__main__":
    try:
        main(sys.argv[1:])
    except (OSError, ValueError, RuntimeError, ET.ParseError, subprocess.TimeoutExpired) as error:
        print(f"plugin template check: {error}", file=sys.stderr)
        sys.exit(1)
