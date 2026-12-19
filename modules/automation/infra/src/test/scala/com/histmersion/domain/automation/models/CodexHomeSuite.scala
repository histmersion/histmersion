package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems
import kernel.Newtype
import util.nonempty.NonEmptyVector
import util.plugins.guard.HeldHomes
import util.process.{Argument, ExitCode, Processes, ProcessProblem, Ran, Run, Tool}
import util.runtime.Live
import util.storage.{Content, Files, Key, Location, Root}

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

final class CodexHomeSuite extends FunSuite:
  import CodexHomeSuite.*

  test("a pass deletes old transcripts and their empty folders, vacuums the SQLite files, keeps the login"):
    val home = Home.named(Key("pass"))
    val ran = AtomicReference(Vector.empty[(Tool, Vector[Argument])])
    val pass = home.codex(policy(), scripted(ran, Right(Ran(ExitCode.Success, Content.utf8(""))))).retain(moment)
    pass match
      case CodexRetention.Pass.Done(deleted, vacuumed, failures) =>
        assertEquals(deleted.map(_.key).sorted, Vector(home.old, home.older).sorted)
        assertEquals(CodexRetention.Bytes.total(deleted.map(_.size)), CodexRetention.Bytes(200L))
        assertEquals(vacuumed.map(_.file), Vector(Key("state_5.sqlite"), Key("thread_history_1.sqlite")))
        assertEquals(failures, Vector.empty)
      case CodexRetention.Pass.Skipped(why) => fail(why.toString)
    assert(!home.files.exists(Key("sessions/2026/08")), "the emptied month folder is gone")
    assert(home.files.exists(Key("sessions/2026/10/22/rollout-new.jsonl")))
    assert(home.files.exists(Key("archived_sessions")), "the transcript folders themselves stay")
    assertEquals(home.files.read(Key("auth.json")).map(_.text), Right("""{"tokens":"secret"}"""))
    assert(home.files.exists(Key("extractor.config.toml")))
    assertEquals(
      ran.get(),
      Vector(
        Tool("sqlite3") -> Vector(Argument.lift.rewrapped(home.files.path(Key("state_5.sqlite"))), Argument("VACUUM;")),
        Tool("sqlite3") ->
          Vector(Argument.lift.rewrapped(home.files.path(Key("thread_history_1.sqlite"))), Argument("VACUUM;"))
      )
    )
    assert(Text.words(pass.summary).startsWith("2 transcripts deleted"), pass.summary)

  test("while a run holds the home the pass does nothing; afterwards it runs"):
    val home = Home.named(Key("held"))
    val codex =
      home.codex(policy(), scripted(AtomicReference(Vector.empty), Right(Ran(ExitCode.Success, Content.utf8("")))))
    val busy = codex.store.shared(codex.retain(moment))
    assertEquals(busy, CodexRetention.Pass.Skipped(CodexRetention.Skip.Busy))
    assert(Text.words(busy.summary).contains("using the home"), busy.summary)
    assert(home.files.exists(home.old))
    codex.retain(moment) match
      case CodexRetention.Pass.Done(deleted, _, _) => assertEquals(deleted.size, 2)
      case CodexRetention.Pass.Skipped(why)        => fail(why.toString)

  test("keep-sessions-days 0 and vacuum off change nothing; a failing vacuum is reported, not thrown"):
    val home = Home.named(Key("off"))
    val ran = AtomicReference(Vector.empty[(Tool, Vector[Argument])])
    val off = home
      .codex(
        policy(days = CodexRetention.Days(0), vacuum = CodexRetention.Vacuum.Off),
        scripted(ran, Right(Ran(ExitCode.Success, Content.utf8(""))))
      )
      .retain(moment)
    assertEquals(off, CodexRetention.Pass.Done(Vector.empty, Vector.empty, Vector.empty))
    assertEquals(ran.get(), Vector.empty)
    val missing: Either[Problems, Ran] = Left(NonEmptyVector.one(ProcessProblem.Unbounded(Tool("sqlite3"))))
    home.codex(policy(days = CodexRetention.Days(0)), scripted(ran, missing)).retain(moment) match
      case CodexRetention.Pass.Done(_, _, failures) => assertEquals(failures.size, 2, failures)
      case CodexRetention.Pass.Skipped(why)         => fail(why.toString)
    val absent = CodexHome(
      HeldHomes.Home(Location.CodexSessions, home.root / Key("missing")),
      Live.fixed(policy()),
      scripted(ran, missing),
      Clock.fixed(now, ZoneOffset.UTC),
      _ => ()
    ).retain(moment)
    assert(Text.words(absent.summary).contains("no Codex home"), absent.summary)

  test("after a step a pass runs once it is due, and a skipped pass is tried again after the next step"):
    val home = Home.named(Key("due"))
    val reported = AtomicReference(Vector.empty[CodexRetention.Pass])
    val codex = CodexHome(
      HeldHomes.Home(Location.CodexSessions, home.root),
      Live.fixed(policy()),
      scripted(AtomicReference(Vector.empty), Right(Ran(ExitCode.Success, Content.utf8("")))),
      Clock.fixed(now, ZoneOffset.UTC),
      pass => { val _ = reported.updateAndGet(_ :+ pass) }
    )
    codex.store.shared(codex.afterStep())
    codex.afterStep()
    codex.afterStep()
    assertEquals(
      reported.get().map {
        case CodexRetention.Pass.Skipped(why)        => why.words
        case CodexRetention.Pass.Done(deleted, _, _) => s"${deleted.size} deleted"
      },
      Vector("a Codex run is using the home", "2 deleted")
    )

object CodexHomeSuite:
  def now: Instant = Instant.parse("2026-10-23T12:00:00Z")

  def moment: CodexRetention.Moment = CodexRetention.Moment.of(now)

  private object Text extends Newtype[String, Pure]:
    def words(summary: CodexRetention.Summary): String = unwrap(lift.carried(summary))

  def policy(
      days: CodexRetention.Days = CodexRetention.Days(14),
      vacuum: CodexRetention.Vacuum = CodexRetention.Vacuum.On
  ): CodexRetention =
    CodexRetention(
      days,
      vacuum,
      CodexRetention.Hours(24),
      Tool("sqlite3"),
      Run.Limits(Run.Time(600000L), Run.Output(4096), Run.Grace(250L))
    )

  def scripted(
      seen: AtomicReference[Vector[(Tool, Vector[Argument])]],
      answer: Either[Problems, Ran]
  ): CodexHome.Launcher = new CodexHome.Launcher:
    def launching(limits: Map[Tool, Run.Limits]): Processes =
      Processes.scripted { (tool, arguments) =>
        val _ = seen.updateAndGet(_ :+ (tool -> arguments))
        answer
      }

  final case class Home(files: Files^):
    def root: Root = files.path(Key.Root)
    def old: Key = Key("sessions/2026/08/01/rollout-old.jsonl")
    def older: Key = Key("archived_sessions/rollout-older.jsonl")

    def codex(retention: CodexRetention, launcher: CodexHome.Launcher): CodexHome =
      CodexHome(
        HeldHomes.Home(Location.CodexSessions, root),
        Live.fixed(retention),
        launcher,
        Clock.fixed(now, ZoneOffset.UTC),
        _ => ()
      )

    def file(key: Key, daysOld: Long, body: String): Unit =
      files
        .write(key, Content.utf8(body))
        .flatMap(_ => files.touch(key, now.minus(Duration.ofDays(daysOld))))
        .fold(problems => throw IllegalStateException(problems.toString), identity)

  object Home:
    def named(name: Key): Home^ =
      val base = Files
        .mount(Location.Scratch, Root("target/codex-home"))
        .fold(problems => throw IllegalStateException(problems.toString), identity)
      val _ = base.delete(name)
      val home = Files
        .mount(Location.CodexSessions, base.path(name))
        .fold(problems => throw IllegalStateException(problems.toString), Home(_))
      home.file(home.old, 60, "x" * 100)
      home.file(Key("sessions/2026/10/22/rollout-new.jsonl"), 1, "x" * 100)
      home.file(home.older, 90, "x" * 100)
      home.file(Key("auth.json"), 400, """{"tokens":"secret"}""")
      home.file(Key("extractor.config.toml"), 400, "x" * 100)
      home.file(Key("state_5.sqlite"), 400, "x" * 100)
      home.file(Key("thread_history_1.sqlite"), 400, "x" * 100)
      home
