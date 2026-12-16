import argparse
from pathlib import Path
import subprocess


ROOT = Path(__file__).resolve().parents[2]
PIN = "411ba5c21f77bb722d9e4423279904fb4d9ef256"
TEST = "modules/server/src/test/scala/com/histmersion/"
EDITS = {
    TEST + "server/agents/RunTranscripts.scala": [
        ('        val block = record()\n', '        val block = M9Capture.redact(record())\n'),
        ('        startXid = query(transcriptDs, "SELECT (pg_current_xact_id()::text::bigint % 4294967296)::text").head.toLong',
         '        startXid = query(transcriptDs, "SELECT (pg_current_xact_id()::text::bigint % 4294967296)::text").head.toLong\n'
         '        M9Capture.begin(suiteName, context.test.name, transcriptDs)'),
        ('        val name = context.test.name\n',
         '        val name = context.test.name\n        M9Capture.end(suiteName, name, transcriptDs, block)\n'),
        ('''        if update then write(recorded)
        else
          val expected = RunTranscripts.blocksOf(
            if Files.exists(recorded) then Files.readString(recorded, UTF_8) else ""
          )
          expected.get(name) match
            case None                            => fail(s"$suiteName: no recorded transcript for '$name' in $recorded")
            case Some(e) if e.trim != block.trim =>
              val el = e.trim.linesIterator.toVector
              val al = block.trim.linesIterator.toVector
              val at = el.zip(al).indexWhere((a, b) => a != b) match
                case -1 => math.min(el.size, al.size)
                case i  => i
              fail(
                s"$suiteName: '$name' differs from its recorded transcript at line ${at + 1}:\\n" +
                  s"  recorded: ${el.lift(at).getOrElse("<end>")}\\n  actual:   ${al.lift(at).getOrElse("<end>")}\\n" +
                  s"(the whole record: $actual)"
              )
            case _ => ()
''', ''),
        ('  private val update = sys.env.get("HISTMERSION_UPDATE_ORACLE").contains("1")\n', ''),
        ('  private def recorded = Path.of(s"modules/server/src/test/resources/oracle/automation/runs/$suiteName.txt")\n', ''),
    ],
    TEST + "domain/automation/agents/AgentEngineSuite.scala": [
        ('    if fail then throw java.net.ConnectException("scripted provider is down")\n',
         '    com.histmersion.server.agents.M9Capture.model(call)\n'
         '    if fail then\n'
         '      com.histmersion.server.agents.M9Capture.event("model-failure", "scripted provider is down")\n'
         '      throw java.net.ConnectException("scripted provider is down")\n'),
        ('    val script = ScriptedAgent.synchronous(scripts.dequeue()*)\n',
         '    val responses = scripts.dequeue()\n'
         '    com.histmersion.server.agents.M9Capture.script(responses)\n'
         '    val script = ScriptedAgent.synchronous(responses*)\n'),
        ('    steps += script.requests\n    res\n',
         '    steps += script.requests\n'
         '    com.histmersion.server.agents.M9Capture.traffic(script.requests)\n'
         '    com.histmersion.server.agents.M9Capture.result(call, res)\n    res\n'),
    ],
    TEST + "server/agents/AutomationOracleSuite.scala": [
        ('    val file = dir.resolve(name)\n',
         '    M9Capture.answer("AutomationOracleSuite", name, actual)\n    val file = dir.resolve(name)\n'),
        ('    check("agent-trees.txt", (head ++ lines).mkString("", "\\n", "\\n"))',
         '    M9Capture.beginTest("AutomationOracleSuite", "agent-trees.txt")\n'
         '    M9Capture.tree(out)\n'
         '    check("agent-trees.txt", (head ++ lines).mkString("", "\\n", "\\n"))'),
    ],
    TEST + "server/RegistrySnapshotSuite.scala": [
        ('    val file = dir.resolve(name)\n',
         '    agents.M9Capture.answer("RegistrySnapshotSuite", name, actual)\n    val file = dir.resolve(name)\n'),
    ],
    TEST + "server/ContractSnapshotSuite.scala": [
        ('    val file = dir.resolve(name)\n',
         '    agents.M9Capture.answer("ContractSnapshotSuite", name, actual)\n    val file = dir.resolve(name)\n'),
    ],
    TEST + "server/agents/FakeCli.scala": [
        ('    Fake(script, dir)\n\n  /** A fake that replays',
         '    M9Capture.fake(dir)\n    Fake(script, dir)\n\n  /** A fake that replays'),
        ('    Fake(script, dir)\n\n  /** How often',
         '    M9Capture.fake(dir)\n    Fake(script, dir)\n\n  /** How often'),
    ],
    TEST + "server/agents/AiTrafficSuite.scala": [
        ('class AiTrafficSuite extends munit.FunSuite:', 'class AiTrafficSuite extends munit.FunSuite with M9Fixture:'),
        ('    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)',
         '    private val captureHttp = M9Capture.recorder("http")\n'
         '    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)'),
        ('          if answer.delayMs > 0 then Thread.sleep(answer.delayMs)',
         '          captureHttp(Json.obj("method" -> Json.fromString(ex.getRequestMethod), '
         '"path" -> Json.fromString(ex.getRequestURI.toString), "headers" -> Json.fromValues(headers.map((k, v) => '
         'Json.arr(Json.fromString(k), Json.fromString(v)))), "body" -> Json.fromString(body), '
         '"status" -> Json.fromInt(answer.status), "response" -> Json.fromString(answer.body)))\n'
         '          if answer.delayMs > 0 then Thread.sleep(answer.delayMs)'),
    ],
    TEST + "server/agents/CliClientsSuite.scala": [
        ('class CliClientsSuite extends munit.FunSuite:', 'class CliClientsSuite extends munit.FunSuite with M9Fixture:'),
    ],
    TEST + "server/agents/ClaudeCodeSuite.scala": [
        ('class ClaudeCodeSuite extends munit.FunSuite:', 'class ClaudeCodeSuite extends munit.FunSuite with M9Fixture:'),
    ],
    TEST + "server/agents/CliProcessSuite.scala": [
        ('class CliProcessSuite extends munit.FunSuite:', 'class CliProcessSuite extends munit.FunSuite with M9Fixture:'),
        ('    (f, dir)\n', '    M9Capture.fake(dir)\n    (f, dir)\n'),
    ],
}


def transform(source, edits):
    for before, after in edits:
        if source.count(before) != 1:
            raise ValueError(f"capture instrumentation site is not unique: {before!r}")
        source = source.replace(before, after, 1)
    return source


def run(tree, check):
    tree = tree.resolve()
    if not tree.is_relative_to(ROOT / "target"):
        raise ValueError("instrumentation is confined to a disposable master checkout under target")
    revision = subprocess.check_output(["git", "-C", str(tree), "rev-parse", "HEAD"], text=True).strip()
    if revision != PIN:
        raise ValueError("M9 capture must use the pinned current master")
    for name, edits in EDITS.items():
        original = subprocess.check_output(["git", "-C", str(tree), "show", f"HEAD:{name}"], text=True)
        expected = transform(original, edits)
        path = tree / name
        if check:
            if path.read_text() != expected:
                raise ValueError(f"instrumentation differs: {name}")
        else:
            previous = path.read_text()
            if previous not in (original, expected):
                raise ValueError(f"refusing to overwrite other fixture changes: {name}")
            path.write_text(expected)
    for helper in sorted((ROOT / "scripts/dev/m9").glob("*.scala")):
        destination = tree / TEST / "server/agents" / helper.name
        if check:
            if destination.read_bytes() != helper.read_bytes():
                raise ValueError(f"capture helper differs: {helper.name}")
        else:
            destination.write_bytes(helper.read_bytes())
    print(f"M9 capture: {len(EDITS)} exact fixture edits; transcript comparisons deferred to the per-test report")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--tree", type=Path, required=True)
    parser.add_argument("--check", action="store_true")
    arguments = parser.parse_args()
    run(arguments.tree, arguments.check)
