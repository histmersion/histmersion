package com.histmersion.plugins.calibre

import scala.language.experimental.captureChecking
import com.histmersion.domain.kernel.capability.Io
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.plugin.api.{Files as SpiFiles, Plugin, Registry, Settings}
import com.histmersion.plugin.testkit.{HttpMode, PluginHarness}
import com.histmersion.util.plugins.CopyLimit
import com.histmersion.util.plugins.guard.CollectionCall
import com.histmersion.util.process.{Argument, ExitCode, Processes, ProcessSession, Ran, Run, Tool}
import com.histmersion.util.storage.{Content, Files, Key, Location, Root}
import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

final class CraftedLibrary private (val directory: Settings.Text, loader: ClassLoader) extends Io:
  private val launched: Processes^ =
    Processes.launching(Map(Tool("sqlite3") -> Run.Limits(Run.Time(10000L), Run.Output(16777216), Run.Grace(250L))))
  private val storage: Files^ = Files
    .existing(Location.Scratch, Root.lift.rewrapped(directory))
    .fold(problems => throw IllegalStateException(problems.toString), identity)
  private val calls: AtomicReference[Vector[(Tool, Vector[Argument])]] = AtomicReference(Vector.empty)

  def called: Vector[(Tool, Vector[Argument])] = calls.get()

  def mark(name: SpiFiles.Path): Unit =
    val key = Key.lift.parsed(name).fold(problem => throw IllegalArgumentException(problem.toString), identity)
    require(storage.write(key, Content.utf8("fixture")).isRight)

  def entries: Vector[SpiFiles.Path] = storage
    .list(Key.Root)
    .fold(problems => throw IllegalStateException(problems.toString), _.map(SpiFiles.Path.lift.carried(_)))

  def removeDatabase(): Unit = require(storage.delete(Key("metadata.db")).isRight)

  def link(): Unit =
    val answer =
      CraftedLibrary.command(Vector(Argument("link"), Argument("--with-library"), Argument.lift.rewrapped(directory)))
    require(answer.exists(_.exit == ExitCode(0)), answer.toString)

  def sql(statement: String): Unit =
    val answer = launched.session(Tool("sqlite3"))(
      summon[ProcessSession].run(
        Vector(
          Argument.lift.rewrapped(Settings.Text.of(s"${directory.plain}/metadata.db")),
          Argument.lift.rewrapped(Settings.Text.of(statement))
        )
      )
    )
    require(answer.exists(_.exit == ExitCode(0)), answer.toString)

  def run[A](write: Boolean = false)(use: (PluginHarness, CollectionCall) => A): Either[Problems, A] =
    val recorded = calls
    val processes = Processes.scripted { (tool, arguments) =>
      val _ = recorded.updateAndGet(_ :+ (tool -> arguments))
      if tool == Tool("calibredb") then CraftedLibrary.command(arguments)
      else CraftedLibrary.launch(tool, arguments)
    }
    run(write, processes)(use)

  def run[A](write: Boolean, launcher: Processes^)(use: (PluginHarness, CollectionCall) => A): Either[Problems, A] =
    PluginHarness.run(
      Plugin.Info.Id("calibre"),
      PluginHarness.Block.lift
        .rewrapped(Settings.Text.of(s"library-path = \"${directory.plain}\"\nwrite-back = ${write.toString}")),
      HttpMode.offline,
      PluginHarness.Site(
        Map.empty,
        CraftedLibrary.clock,
        Duration.ofSeconds(30L),
        loader,
        PluginHarness.Host.none,
        CopyLimit(1048576L),
        processes = launcher
      )
    )(harness =>
      use(
        harness,
        harness
          .collection(Registry.Id("calibre"))
          .fold(problems => throw IllegalStateException(problems.toString), identity)
      )
    )

object CraftedLibrary:
  def clock: Clock = Clock.fixed(Instant.parse("2026-12-06T12:00:00Z"), ZoneOffset.UTC)

  def launch(tool: Tool, arguments: Vector[Argument]): Either[Problems, Ran] =
    val processes =
      Processes.launching(Map(Tool("sqlite3") -> Run.Limits(Run.Time(10000L), Run.Output(16777216), Run.Grace(250L))))
    processes.session(tool)(summon[ProcessSession].run(arguments))

  def command(arguments: Vector[Argument]): Either[Problems, Ran] =
    val python =
      Processes.launching(Map(Tool("python3") -> Run.Limits(Run.Time(5000L), Run.Output(1048576), Run.Grace(100L))))
    python.session(Tool("python3"))(
      summon[ProcessSession].run(
        Argument("src/test/resources/calibre/calibredb.py") +: arguments
      )
    )

  def create(loader: ClassLoader): CraftedLibrary^ =
    val answer = command(Vector(Argument("seed"), Argument("--with-library"), Argument("target/calibre-fixtures")))
    val ran = answer.fold(problems => throw IllegalStateException(problems.toString), identity)
    require(ran.exit == ExitCode(0), ran.output.text)
    CraftedLibrary(Settings.Text.of(ran.output.text.trim), loader)
