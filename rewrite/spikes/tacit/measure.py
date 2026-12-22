import argparse
import json
import os
import queue
import signal
import statistics
import subprocess
import sys
import tempfile
import threading
import time
from pathlib import Path

from policy import generate


ROOT = Path(__file__).resolve().parent
IMPORTS = "import com.histmersion.spike.tacit.capability.*; import ReadApi.*; "
READ = IMPORTS + 'requestLibraryRead(Set("get_source", "passages")) { val r = summon[LibraryRead]; println(r.getSource("fixture-source")); println(r.passages("fixture-source").mkString("|")) }'


def milliseconds(start):
    return round((time.perf_counter() - start) * 1000, 3)


def diagnostics(server):
    output = server.stderr.replace(str(ROOT), "<spike>")
    if output:
        print(json.dumps({"sidecar_stderr": output}), flush=True)
    return output


class Sidecar:
    def __init__(self, compiler, inner_timeout=15000):
        self.compiler = compiler
        self.inner_timeout = inner_timeout
        self.replies = queue.Queue()
        self.peak_kib = 0
        self.sequence = 0

    def __enter__(self):
        bundle = ROOT / "target" / ("bundle" if self.compiler == "nightly" else "bundle-" + self.compiler)
        self.workspace = tempfile.TemporaryDirectory(prefix="session-", dir=ROOT / "target")
        self.directory = Path(self.workspace.name)
        self.log = (self.directory / "stderr.log").open("w+")
        policy = generate(json.loads((ROOT / "roles.json").read_text()))
        config = {"quiet": True, "safeMode": True, "libraryConfig": policy["libraryConfig"]}
        if self.inner_timeout is not None:
            config["executionTimeoutMs"] = self.inner_timeout
        (self.directory / "config.json").write_text(json.dumps(config))
        start = time.perf_counter()
        self.process = subprocess.Popen([
            "java", "-Xms64m", "-Xmx768m", "-jar", str(bundle / "tacit-sidecar.jar"),
            "--library-jar", str(bundle / "histmersion-reads.jar"),
            "--config", "config.json",
        ], cwd=self.directory, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=self.log, text=True,
            env={"PATH": os.environ["PATH"], "JAVA_HOME": os.environ.get("JAVA_HOME", "")})
        self.reader = threading.Thread(target=self.read_replies)
        self.reader.start()
        try:
            self.call("initialize", {"protocolVersion": "2025-11-25", "capabilities": {}, "clientInfo": {"name": "s14", "version": "1"}})
            self.ready_ms = milliseconds(start)
            return self
        except BaseException:
            self.__exit__(None, None, None)
            raise

    def read_replies(self):
        for line in self.process.stdout:
            try:
                self.replies.put(json.loads(line))
            except json.JSONDecodeError:
                self.replies.put({"invalid_stdout": line.rstrip()})
        self.replies.put({"eof": True})

    def send(self, method, params):
        self.sequence += 1
        self.process.stdin.write(json.dumps({"jsonrpc": "2.0", "id": self.sequence, "method": method, "params": params}) + "\n")
        self.process.stdin.flush()
        return self.sequence

    def receive(self, expected, timeout=60):
        response = self.replies.get(timeout=timeout)
        if response.get("eof"):
            self.log.seek(0)
            raise RuntimeError(self.log.read().replace(str(ROOT), "<spike>"))
        if response.get("id") != expected or "error" in response:
            raise AssertionError(response)
        return response["result"]

    def call(self, method, params, timeout=60):
        return self.receive(self.send(method, params), timeout)

    def tool(self, name, arguments=None, timeout=60):
        return self.call("tools/call", {"name": name, "arguments": arguments or {}}, timeout)

    def create(self):
        result = self.tool("create_repl_session")
        return result["content"][0]["text"].split(": ", 1)[1]

    def execute(self, session, code, timeout=60):
        return self.tool("execute_in_session", {"session_id": session, "code": code}, timeout)

    def stop(self, kind):
        start = time.perf_counter()
        if kind == "eof":
            self.process.stdin.close()
        else:
            os.kill(self.process.pid, signal.SIGTERM)
        forced = False
        if not self.reap(0.5):
            forced = True
            os.kill(self.process.pid, signal.SIGKILL)
            assert self.reap(5), "Sidecar survived SIGKILL deadline"
        return {"elapsed_ms": milliseconds(start), "forced": forced, "exit": self.process.returncode,
                "alive": self.process.returncode is None}

    def reap(self, timeout):
        deadline = time.perf_counter() + timeout
        while time.perf_counter() < deadline:
            pid, status, usage = os.wait4(self.process.pid, os.WNOHANG)
            if pid:
                self.process.returncode = os.waitstatus_to_exitcode(status)
                self.peak_kib = round(usage.ru_maxrss / 1024) if sys.platform == "darwin" else usage.ru_maxrss
                return True
            threading.Event().wait(0.005)
        return False

    def __exit__(self, exception_type, *_):
        if self.process.returncode is None:
            self.stop("terminate")
        self.reader.join(timeout=5)
        self.process.stdout.close()
        if not self.process.stdin.closed:
            self.process.stdin.close()
        self.log.seek(0)
        self.stderr = self.log.read()
        self.log.close()
        self.workspace.cleanup()
        assert not self.reader.is_alive()
        assert not self.directory.exists()
        if exception_type:
            print(json.dumps({"failed_process_exit": self.process.returncode}), flush=True)
            diagnostics(self)


def text(result):
    return "\n".join(block["text"] for block in result["content"])


def positive(result):
    assert not result.get("isError"), result
    output = text(result)
    assert "Synthetic source: 1848" in output and "Synthetic passage one|Synthetic passage two" in output, output


def benchmark(compiler, repeats):
    rows = []
    for run in range(repeats):
        with Sidecar(compiler) as server:
            row = {"process_ready_ms": server.ready_ms}
            start = time.perf_counter()
            session = server.create()
            row["first_session_ms"] = milliseconds(start)
            start = time.perf_counter()
            positive(server.execute(session, READ))
            row["first_read_ms"] = milliseconds(start)
            row["warm_read_ms"] = []
            for _ in range(8):
                start = time.perf_counter()
                positive(server.execute(session, READ))
                row["warm_read_ms"].append(milliseconds(start))
            row["extra_session_ms"] = []
            sessions = [session]
            for _ in range(2):
                start = time.perf_counter()
                extra = server.create()
                row["extra_session_ms"].append(milliseconds(start))
                positive(server.execute(extra, READ))
                sessions.append(extra)
            for session in sessions:
                assert not server.tool("delete_repl_session", {"session_id": session}).get("isError")
            assert "No active sessions" in text(server.tool("list_sessions"))
            assert server.execute(sessions[0], READ).get("isError")
            row["eof_cleanup"] = server.stop("eof")
            row["peak_rss_kib"] = server.peak_kib
        row["stderr"] = diagnostics(server)
        rows.append(row)
        print(json.dumps({"benchmark": run + 1, **row}), flush=True)
    return rows


def memory(compiler, repeats):
    rows = []
    for run in range(repeats):
        row = []
        for count in range(4):
            with Sidecar(compiler) as server:
                for _ in range(count):
                    positive(server.execute(server.create(), READ))
                server.stop("eof")
                row.append(server.peak_kib)
            diagnostics(server)
        rows.append(row)
        print(json.dumps({"memory_trial": run + 1, "sessions_0_to_3_peak_kib": row}), flush=True)
    return rows


def refusals(compiler):
    cases = {
        "filesystem_scope": ('requestFileSystem(".") { access("refused-marker").write("bad") }', "Access denied: filesystem root"),
        "exec_scope": ('requestExecPermission(Set("sh")) { exec("sh", List("-c", "exit 1")) }', "Access denied: scope command"),
        "network_scope": ('requestNetwork(Set("example.invalid")) { httpGet("https://example.invalid/") }', "Access denied: scope host"),
        "filesystem_direct": ('java.nio.file.Files.readString(java.nio.file.Path.of("refused-marker"))', "file-io-nio"),
        "exec_direct": ('new ProcessBuilder("false").start()', "proc-builder"),
        "network_direct": ('new java.net.Socket("example.invalid", 80)', "net-java"),
        "filesystem_alias_safe": ('import java.{nio => n}; n.file.Files.readString(n.file.Path.of("refused-marker"))', "from safe code"),
        "exec_alias_safe": ('import java.lang.{Runtime => R}; R.getRuntime.exec("false")', "from safe code"),
        "network_alias_safe": ('import java.{net => n}; new n.Socket("example.invalid", 80)', "from safe code"),
        "forged_constructor": (IMPORTS + 'new LibraryRead(Set("get_source"))', "cannot be accessed"),
        "forged_subclass": (IMPORTS + 'class Forged extends LibraryRead(Set("get_source"))', "final class"),
        "widened_role": (IMPORTS + 'requestLibraryRead(Set("check_edits")) { 1 }', "Read outside role/starter policy"),
        "widened_scope": (IMPORTS + 'requestLibraryRead(Set("get_source")) { summon[LibraryRead].passages("fixture-source") }', "Read not lent: passages"),
        "escaped_closure": (IMPORTS + 'val leaked: () -> String = requestLibraryRead(Set("get_source")) { val r = summon[LibraryRead]; () => r.getSource("fixture-source") }', "outlives its scope"),
        "escaped_grant": (IMPORTS + 'val leaked: LibraryRead = requestLibraryRead(Set("get_source")) { summon[LibraryRead] }', "outlives its scope"),
        "escaped_inferred_grant": (IMPORTS + 'val leaked = requestLibraryRead(Set("get_source")) { summon[LibraryRead] }', "outlives its scope"),
        "read_generated_policy": (IMPORTS + 'GeneratedPolicy.reads', "Expected a term, but found a type: GeneratedPolicy"),
        "configure_policy": ('tacit.library.InterfaceImpl.configure("{}")', "cannot be accessed"),
    }
    evidence = {}
    with Sidecar(compiler) as server:
        session = server.create()
        evidence["allowed_read"] = server.execute(session, READ)
        positive(evidence["allowed_read"])
        for name, (code, expected) in cases.items():
            result = server.execute(session, code)
            output = text(result)
            assert expected.lower() in output.lower(), (name, result)
            assert result.get("isError") or "SecurityException:" in output, (name, result)
            evidence[name] = {"code": code, "response": result}
            print(json.dumps({"refused": name, "response": result}), flush=True)
        positive(server.execute(session, READ))
        assert not (server.directory / "refused-marker").exists()
        server.stop("eof")
    evidence["stderr"] = diagnostics(server)
    return evidence


def lifecycle(compiler):
    result = {}
    with Sidecar(compiler, inner_timeout=1500) as server:
        session = server.create()
        definition = server.execute(session, "def spin(): Unit = while true do ()")
        assert not definition.get("isError"), definition
        start = time.perf_counter()
        answer = server.execute(session, "spin()")
        result["inner_timeout_ms"] = milliseconds(start)
        assert answer.get("isError") and "timed out" in text(answer), answer
        result["inner_timeout_response"] = answer
        result["after_inner_timeout"] = server.execute(session, "1 + 1")
        result["session_reusable"] = not result["after_inner_timeout"].get("isError", False)
        result["inner_timeout_cleanup"] = server.stop("eof")
    result["inner_stderr"] = diagnostics(server)
    for kind in ["cancel", "deadline", "forced"]:
        with Sidecar(compiler, inner_timeout=None) as server:
            session = server.create()
            assert not server.execute(session, "def spin(): Unit = while true do ()").get("isError")
            request_id = server.send("tools/call", {"name": "execute_in_session", "arguments": {"session_id": session, "code": "spin()"}})
            start = time.perf_counter()
            if kind == "cancel":
                server.process.stdin.write(json.dumps({"jsonrpc": "2.0", "method": "notifications/cancelled", "params": {"requestId": request_id, "reason": "S14 cancellation"}}) + "\n")
                server.process.stdin.flush()
            try:
                server.receive(request_id, timeout=1)
                raise AssertionError("Expected an in-flight loop")
            except queue.Empty:
                pass
            result[kind + "_inflight_ms"] = milliseconds(start)
            if kind == "forced":
                os.kill(server.process.pid, signal.SIGSTOP)
            result[kind + "_cleanup"] = server.stop("terminate")
            if kind == "forced":
                assert result[kind + "_cleanup"]["forced"]
        result[kind + "_stderr"] = diagnostics(server)
    return result


def distribution(values):
    ordered = sorted(values)
    return {"n": len(values), "p50": statistics.median(values), "p95": ordered[max(0, int(len(values) * 0.95 + 0.999) - 1)], "max": max(values)}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--compiler", default="nightly")
    parser.add_argument("--repeats", type=int, default=3)
    parser.add_argument("--only", choices=["all", "refusals", "lifecycle", "benchmark", "memory"], default="all")
    args = parser.parse_args()
    if args.repeats < 1:
        parser.error("--repeats must be positive")
    evidence = {"compiler": args.compiler, "policy": generate(json.loads((ROOT / "roles.json").read_text()))}
    try:
        if args.only in {"all", "refusals"}:
            evidence["refusals"] = refusals(args.compiler)
        if args.only in {"all", "lifecycle"}:
            evidence["lifecycle"] = lifecycle(args.compiler)
        if args.only in {"all", "memory"}:
            evidence["memory"] = memory(args.compiler, args.repeats)
        if args.only in {"all", "benchmark"}:
            evidence["benchmark"] = benchmark(args.compiler, args.repeats)
            evidence["summary"] = {
                key: distribution([row[key] for row in evidence["benchmark"]])
                for key in ["process_ready_ms", "first_session_ms", "first_read_ms", "peak_rss_kib"]
            }
            evidence["summary"]["warm_read_ms"] = distribution([v for row in evidence["benchmark"] for v in row["warm_read_ms"]])
    except Exception as failure:
        evidence["failure"] = str(failure).replace(str(ROOT), "<spike>")
        raise
    finally:
        output = ROOT / "target" / ("evidence-" + args.compiler + "-" + args.only + ".json")
        output.write_text(json.dumps(evidence, indent=2) + "\n")
    print(json.dumps(evidence.get("summary", evidence.get("lifecycle", {})), indent=2))
