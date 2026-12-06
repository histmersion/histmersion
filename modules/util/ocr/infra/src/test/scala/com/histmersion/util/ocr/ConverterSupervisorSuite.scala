package com.histmersion.util.ocr

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.process.{
  Argument,
  ExitCode,
  Processes,
  ProcessProblem,
  ProcessSession,
  Ran,
  Run,
  Service,
  Tool
}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.http.Url
import com.histmersion.util.runtime.Scope
import com.histmersion.util.storage.{Content, Files, Key, Location, Root}
import java.time.Duration
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicInteger
import munit.FunSuite

final class ConverterSupervisorSuite extends FunSuite:
  test("the supervisor restarts an exited converter, appends each output and probes health in its scope"):
    val starts = AtomicInteger(0)
    val restarted = CountDownLatch(2)
    val healthy = CountDownLatch(1)
    val logs = Files.inMemory(Location.Logs)
    val working: Files =
      Files.mount(Location.Scratch, Root("target/converter-supervisor")).getOrElse(fail("no working root"))
    val processes = Processes.scripted { (_, _) =>
      val count = starts.incrementAndGet()
      Right(Ran(ExitCode(3), Content.utf8(s"launch ${count.toString}\n")))
    }
    val launch =
      Service.Launch(Tool("converter"), Vector.empty[Argument], Map.empty, Run.Grace(1000L), Run.Output(8192))
    val probe = new ConverterSupervisor.Probe:
      def health: Either[Problems, Unit] = Right(())
    val reporter = new ConverterSupervisor.Reporter:
      def record(event: ConverterSupervisor.Event): Unit = event match
        case ConverterSupervisor.Event.Started          => restarted.countDown()
        case ConverterSupervisor.Event.Health(Right(_)) => healthy.countDown()
        case _                                          => ()
    val supervisor = ConverterSupervisor(
      processes,
      launch,
      logs = logs,
      probe,
      reporter,
      Duration.ofMillis(20),
      working = working
    )
    Scope.supervisedWith(supervisor) {
      supervisor.start()
      assert(restarted.await(5L, TimeUnit.SECONDS))
      assert(healthy.await(1L, TimeUnit.SECONDS))
    }
    assertEquals(starts.get(), 2)
    assertEquals(logs.read(Key("converter.log")).map(_.text), Right("launch 1\nlaunch 2\n"))

  test("health and log failures remain observable while an exited converter is restarted"):
    val attempts = AtomicInteger(0)
    val failedHealth = CountDownLatch(1)
    val failedLog = CountDownLatch(1)
    val restarted = CountDownLatch(2)
    val logs = Files.inMemory(Location.Logs)
    assertEquals(logs.write(Key("converter.log/child"), Content.utf8("fixture")), Right(()))
    val working: Files = Files.mount(Location.Scratch, Root("target/converter-retry")).getOrElse(fail("no root"))
    val problem = NonEmptyVector.one(ProcessProblem.Unbounded(Tool("converter")))
    val processes = Processes.scripted { (_, _) =>
      val _ = attempts.incrementAndGet()
      Right(Ran(ExitCode(1), Content.utf8("output")))
    }
    val supervisor = ConverterSupervisor(
      processes,
      Service.Launch(Tool("converter"), Vector.empty, Map.empty, Run.Grace(1000L), Run.Output(8192)),
      logs = logs,
      new ConverterSupervisor.Probe:
        def health: Either[Problems, Unit] = Left(problem)
      ,
      new ConverterSupervisor.Reporter:
        def record(event: ConverterSupervisor.Event): Unit = event match
          case ConverterSupervisor.Event.Started         => restarted.countDown()
          case ConverterSupervisor.Event.LogFailed(_)    => failedLog.countDown()
          case ConverterSupervisor.Event.Health(Left(_)) => failedHealth.countDown()
          case _                                         => ()
      ,
      Duration.ofMillis(20),
      working = working
    )
    Scope.supervisedWith(supervisor) {
      supervisor.start()
      assert(restarted.await(5L, TimeUnit.SECONDS))
      assert(failedHealth.await(1L, TimeUnit.SECONDS))
      assert(failedLog.await(1L, TimeUnit.SECONDS))
    }
    assertEquals(attempts.get(), 2)

  test("a missing bundled Python reports unavailable OCR without starting or probing"):
    val events = AtomicInteger(0)
    val processes = Processes.scripted((_, _) => fail("no process may be launched"))
    val supervisor: ConverterSupervisor = ConverterSupervisor
      .create(
        ConverterRuntime(
          home = Root("target/converter-missing/home"),
          data = Root("target/converter-missing/data"),
          Argument("18173"),
          Url("http://127.0.0.1:18173"),
          Run.Output(8192),
          Run.Grace(10000L)
        ),
        processes,
        new ConverterSupervisor.Probe:
          def health: Either[Problems, Unit] = fail("no health probe without a converter")
        ,
        new ConverterSupervisor.Reporter:
          def record(event: ConverterSupervisor.Event): Unit = event match
            case ConverterSupervisor.Event.Missing => { val _ = events.incrementAndGet() }
            case _                                 => fail("only the missing converter is reported")
        ,
        Duration.ofMillis(20)
      )
      .getOrElse(fail("no supervisor"))
    Scope.supervisedWith(supervisor)(supervisor.start())
    assertEquals(events.get(), 1)

  test("a refused launch ends supervision without retrying, as master's launcher does"):
    val attempts = AtomicInteger(0)
    val refused = CountDownLatch(1)
    val logs = Files.inMemory(Location.Logs)
    val working: Files = Files.mount(Location.Scratch, Root("target/converter-refused")).getOrElse(fail("no root"))
    val problem = NonEmptyVector.one(ProcessProblem.Unbounded(Tool("converter")))
    val supervisor = ConverterSupervisor(
      Processes.scripted { (_, _) =>
        val _ = attempts.incrementAndGet()
        Left(problem)
      },
      Service.Launch(Tool("converter"), Vector.empty, Map.empty, Run.Grace(1000L), Run.Output(8192)),
      logs = logs,
      new ConverterSupervisor.Probe:
        def health: Either[Problems, Unit] = Right(())
      ,
      new ConverterSupervisor.Reporter:
        def record(event: ConverterSupervisor.Event): Unit = event match
          case ConverterSupervisor.Event.NotStarted(_) => refused.countDown()
          case _                                       => ()
      ,
      Duration.ofMillis(20),
      working = working
    )
    Scope.supervisedWith(supervisor) {
      supervisor.start()
      assert(refused.await(1L, TimeUnit.SECONDS))
      Scope.sleep(Duration.ofMillis(1200L))
    }
    assertEquals(attempts.get(), 1)

  test("the bundled launcher uses its granted cwd, offline environment, arguments and appended logs"):
    val bundle: Files = Files.mount(Location.Scratch, Root("target/converter-bundle")).getOrElse(fail("no root"))
    val result = bundle.temporary {
      val files = summon[Files]
      val python = Key("converter/python/bin/python3")
      val script = Content.utf8("""#!/bin/sh
printf 'args=%s\n' "$*"
printf 'offline=%s port=%s models=%s\n' "$HF_HUB_OFFLINE" "$HISTMERSION_CONVERTER_PORT" "$DOCLING_ARTIFACTS_PATH"
cat marker
""")
      assertEquals(files.write(python, script), Right(()))
      assertEquals(files.write(Key("converter/marker"), Content.utf8("granted\n")), Right(()))
      val processes = Processes.launching(
        Map(Tool("chmod") -> Run.Limits(Run.Time(5000L), Run.Output(8192), Run.Grace(1000L)))
      )
      val changed = processes.session(Tool("chmod")) {
        summon[ProcessSession].run(
          Vector(Argument("+x"), Argument.lift.carried(files.path(python)))
        )
      }
      assertEquals(changed.map(_.exit), Right(ExitCode(0)))
      val exited = CountDownLatch(2)
      val supervisor: ConverterSupervisor = ConverterSupervisor
        .create(
          ConverterRuntime(
            home = files.path(Key.Root),
            data = files.path(Key("data")),
            Argument("18173"),
            Url("http://127.0.0.1:18173"),
            Run.Output(8192),
            Run.Grace(10000L)
          ),
          processes,
          new ConverterSupervisor.Probe:
            def health: Either[Problems, Unit] = Right(())
          ,
          new ConverterSupervisor.Reporter:
            def record(event: ConverterSupervisor.Event): Unit = event match
              case ConverterSupervisor.Event.Exited(_) => exited.countDown()
              case _                                   => ()
          ,
          Duration.ofSeconds(30)
        )
        .getOrElse(fail("no bundle supervisor"))
      Scope.supervisedWith(supervisor) {
        supervisor.start()
        assert(exited.await(5L, TimeUnit.SECONDS))
      }
      val log = files.read(Key("data/logs/converter.log")).map(_.text).getOrElse(fail("no converter log"))
      assertEquals(log.linesIterator.count(_ == "args=-m uvicorn app:app --host 127.0.0.1 --port 18173"), 2)
      assertEquals(log.linesIterator.count(_.startsWith("offline=1 port=18173 models=")), 2)
      assertEquals(log.linesIterator.count(_.endsWith("/converter/models")), 2)
      assertEquals(log.linesIterator.count(_ == "granted"), 2)
    }
    assertEquals(result, Right(()))
