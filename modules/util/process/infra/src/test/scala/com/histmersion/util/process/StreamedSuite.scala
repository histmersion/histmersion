package com.histmersion
package util.process

import domain.kernel.problem.Problems
import kernel.Newtype
import util.runtime.Scope
import util.storage.{Directory, Files, Key, Location, Root}

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicInteger

import scala.concurrent.duration.Duration
import scala.util.Try

final class StreamedSuite extends FunSuite:
  override val munitTimeout: Duration = Duration(90, "s")

  private val short: Run.Time = Run.Time(2000L)
  private val roomy: Run.Time = Run.Time(60000L)

  private def limits(time: Run.Time): Streamed.Limits =
    Streamed.Limits(
      time = time,
      output = Run.Output(1048576),
      diagnostics = Run.Output(4000),
      drain = Run.Grace(2000L),
      grace = Run.Grace(2000L)
    )

  private def launch(script: String, time: Run.Time): Streamed.Launch =
    Streamed.Launch(
      Tool("/bin/sh"),
      Vector(Argument("-c"), Argument.lift.carried(Script(script))),
      Vector.empty,
      Streamed.Input(""),
      Streamed.Closing.AfterInput,
      limits(time)
    )

  private def fed(launched: Streamed.Launch, input: String): Streamed.Launch =
    Streamed.Launch(
      launched.tool,
      launched.arguments,
      launched.changes,
      Streamed.Input.lift.carried(Script(input)),
      launched.closing,
      launched.limits
    )

  private object Script extends Newtype[String, Pure]:
    def apply(text: String): T = carry(text)

  private def scratch: Files = Files.mount(Location.Scratch, Root("target/streamed")).getOrElse(fail("no root"))

  private def inScratch[A](work: Directory^ ?=> A): A =
    scratch.temporary {
      summon[Files].directory(Key.Root)(work)
    } match
      case Right(Right(answer)) => answer
      case other                => fail("no scratch directory", clues(other))

  private def streamed[S](launched: Streamed.Launch, watch: Streamed.Watch[S]^)(using
      Directory^
  ): Either[Problems, Streamed[S]] =
    Processes.launching(Map.empty).streamed(launched, summon[Directory], watch)

  private def pidIn(key: Key): Long =
    scratch
      .read(key)
      .toOption
      .map(_.text.trim)
      .filter(_.nonEmpty)
      .map(_.toLong)
      .getOrElse(fail(s"no pid in $key"))

  private def dead(pid: Long): Boolean =
    ProcessHandle
      .of(pid)
      .map(handle => Try(handle.onExit().get(5L, TimeUnit.SECONDS)).isSuccess || !handle.isAlive)
      .orElse(true)

  private def timed[A](work: => A): (A, Long) =
    val started = System.nanoTime()
    val answer = work
    (answer, (System.nanoTime() - started) / 1000000L)

  private def timedOut[S](answer: Either[Problems, Streamed[S]]): Boolean =
    answer.left.exists(_.head match
      case ProcessProblem.TimedOut(_, _) => true
      case _                             => false)

  test("a program that reads its input and answers: its lines, its exit, each line seen as it arrives"):
    inScratch {
      val seen = AtomicInteger()
      val watch: Streamed.Watch[String] = (_: Streamed.Line) =>
        val _ = seen.incrementAndGet()
        None
      val answer = streamed(fed(launch("cat; echo done; echo oops >&2; exit 3", roomy), input = "a\nb\n"), watch)
      assertEquals(answer.map(_.lines), Right(Vector("a", "b", "done").map(Streamed.Line.of)))
      assertEquals(answer.map(_.exit), Right(ExitCode.of(3)))
      assertEquals(answer.map(_.diagnostics), Right(Streamed.Diagnostics.of("oops")))
      assertEquals(answer.map(_.drained), Right(Streamed.Drained.Completely))
      assertEquals(seen.get, 3)
    }

  test("the environment's changes are applied over the server's own"):
    inScratch {
      val changes = Vector(
        Streamed.Change.Put(Service.Name("STREAMED_PUT"), Service.Value("put")),
        Streamed.Change.Remove(Service.Name("HOME"))
      )
      val launched = launch("echo \"$STREAMED_PUT ${HOME-unset}\"", roomy)
      val answer = streamed(
        Streamed.Launch(
          launched.tool,
          launched.arguments,
          changes,
          launched.input,
          launched.closing,
          launched.limits
        ),
        Streamed.Watch.none[String]
      )
      assertEquals(answer.map(_.lines), Right(Vector(Streamed.Line.of("put unset"))))
    }

  test("a program sees only the passed names of the server's environment, the kept ones and its own puts"):
    inScratch {
      val launched = launch("env | cut -d= -f1 | sort -u", roomy)
      val answer = streamed(
        Streamed.Launch(
          launched.tool,
          launched.arguments,
          Vector(
            Streamed.Change.Keep(Service.Name("STREAMED_KEPT_BUT_ABSENT")),
            Streamed.Change.Put(Service.Name("STREAMED_PUT"), Service.Value("put"))
          ),
          launched.input,
          launched.closing,
          launched.limits
        ),
        Streamed.Watch.none[String]
      )
      val shell = Set("PWD", "OLDPWD", "SHLVL", "_")
      val allowed = Service.Name.passed.map(name => Streamed.Line.of(name.text)).toSet ++
        (shell + "STREAMED_PUT").map(Streamed.Line.of)
      val seen = answer.map(_.lines).getOrElse(fail("the program did not run"))
      assert(seen.contains(Streamed.Line.of("STREAMED_PUT")), seen.toString)
      assert(seen.forall(allowed.contains), seen.filterNot(allowed.contains).toString)
    }

  test("only stdout reports progress; bounded stderr, split Unicode included, is kept but is no sign of life"):
    inScratch {
      val progressed = AtomicInteger()
      val watch = new Streamed.Watch[Unit]:
        def seen(line: Streamed.Line): Option[Unit] =
          val _ = line
          None
        override def progress(): Unit =
          val _ = progressed.incrementAndGet()
      val original =
        launch("echo out; i=0; while [ $i -lt 5000 ]; do printf 'é' >&2; i=$((i + 1)); done; printf END >&2", roomy)
      val bounded = Streamed.Launch(
        original.tool,
        original.arguments,
        original.changes,
        original.input,
        original.closing,
        Streamed.Limits(
          roomy,
          output = Run.Output(1048576),
          diagnostics = Run.Output(17),
          drain = Run.Grace(2000L),
          grace = Run.Grace(2000L)
        )
      )
      val answer = streamed(bounded, watch)
      assertEquals(answer.map(_.lines), Right(Vector(Streamed.Line.of("out"))))
      assertEquals(answer.map(_.diagnostics), Right(Streamed.Diagnostics.of("é" * 14 + "END")))
      assertEquals(progressed.get(), 1)
    }

  test("a missing program fails at start"):
    inScratch {
      val launched = launch("", roomy)
      val answer = streamed(
        Streamed.Launch(
          Tool("histmersion-no-such-cli"),
          Vector.empty,
          Vector.empty,
          launched.input,
          launched.closing,
          launched.limits
        ),
        Streamed.Watch.none[String]
      )
      assert(
        answer.left.exists(_.head match
          case ProcessProblem.NotStarted(tool, _) => tool == Tool("histmersion-no-such-cli")
          case _                                  => false),
        answer
      )
    }

  test("stdout activity reaches the observer while the process remains blocked"):
    val running = StreamedSuite.Running(launch("echo active; sleep 300", roomy))
    val active = Scope.supervisedWith(running) {
      val _ = Scope.fork(running.run())
      running.activity(10L)
    }
    assert(active, "stdout progress was buffered until process exit")

  test("a program that only writes to stderr gives no sign of life, so a watchdog can see it stalled"):
    val running = StreamedSuite.Running(launch("printf retrying >&2; printf again >&2; sleep 300", roomy))
    val active = Scope.supervisedWith(running) {
      val _ = Scope.fork(running.run())
      running.activity(2L)
    }
    assert(!active, "stderr counted as progress")

  test("a program that never reads a 200 KB input is killed at its time"):
    inScratch {
      val (answer, millis) =
        timed(
          streamed(
            fed(launch("echo $$ > ../pid-unread; sleep 300", short), input = "x" * 200000),
            Streamed.Watch.none[String]
          )
        )
      assert(timedOut(answer), answer)
      assert(millis < 12000L, s"took $millis ms")
      assert(dead(pidIn(Key("pid-unread"))), "the program is still alive")
    }

  test("a program past its time is killed with its children"):
    inScratch {
      val (answer, millis) =
        timed(
          streamed(
            fed(launch("sleep 300 & echo $! > ../pid-overran; cat > /dev/null; sleep 300", short), input = "hi"),
            Streamed.Watch.none[String]
          )
        )
      assert(timedOut(answer), answer)
      assert(millis < 12000L, s"took $millis ms")
      assert(dead(pidIn(Key("pid-overran"))), "the child is still alive")
    }

  test("a grandchild holding the output after the program exited does not hold the caller; it is killed"):
    inScratch {
      val (answer, millis) =
        timed(
          streamed(
            launch("sleep 300 & echo $! > ../pid-holding; echo answer; exit 0", roomy),
            Streamed.Watch.none[String]
          )
        )
      assertEquals(answer.map(_.lines), Right(Vector(Streamed.Line.of("answer"))))
      assertEquals(answer.map(_.exit), Right(ExitCode.of(0)))
      assert(answer.isRight, "the program's answer was refused")
      assert(millis < 2000L + 8000L, s"took $millis ms")
      assert(dead(pidIn(Key("pid-holding"))), "the grandchild is still alive")
    }

  test("a line the watch stops on ends the program and its children, and says why"):
    inScratch {
      val watch: Streamed.Watch[String] =
        (line: Streamed.Line) => Option.when(line == Streamed.Line.of("limit"))("below the floor")
      val (answer, millis) =
        timed(streamed(launch("sleep 300 & echo $! > ../pid-stopped; echo limit; sleep 300", roomy), watch))
      assertEquals(answer.map(_.stopped), Right(Some("below the floor")))
      assert(millis < 12000L, s"took $millis ms")
      assert(dead(pidIn(Key("pid-stopped"))), "the child is still alive")
    }

  test("an input held to the end stays open until the answer, then the program is stopped and its input closed"):
    inScratch {
      val script =
        "exec bash -c 'read first; waited=$SECONDS; if read -t 3 rest; then echo more; elif [ $((SECONDS - waited)) -ge 2 ]; then echo open; else echo eof; fi; echo answer; sleep 300'"
      val plain = fed(launch(script, roomy), input = "request\n")
      val held = Streamed.Launch(
        plain.tool,
        plain.arguments,
        plain.changes,
        plain.input,
        Streamed.Closing.AtEnd,
        plain.limits
      )
      val watch: Streamed.Watch[String] =
        (line: Streamed.Line) => Option.when(line == Streamed.Line.of("answer"))("answered")
      val (answer, millis) = timed(streamed(held, watch))
      assertEquals(answer.map(_.lines), Right(Vector(Streamed.Line.of("open"), Streamed.Line.of("answer"))))
      assertEquals(answer.map(_.stopped), Right(Some("answered")))
      assert(millis < 12000L, s"took $millis ms")
      val closed = streamed(plain, watch)
      assertEquals(closed.map(_.lines.headOption), Right(Some(Streamed.Line.of("eof"))))
    }

  test("an input held to the end is closed when the program overruns its time"):
    inScratch {
      val plain = fed(launch("read first; sleep 300", short), input = "request\n")
      val held = Streamed.Launch(
        plain.tool,
        plain.arguments,
        plain.changes,
        plain.input,
        Streamed.Closing.AtEnd,
        plain.limits
      )
      val (answer, millis) = timed(streamed(held, Streamed.Watch.none[String]))
      assert(timedOut(answer), answer)
      assert(millis < 12000L, s"took $millis ms")
    }

  test("output past its bound stops the program"):
    inScratch {
      val small = launch("yes", roomy)
      val bounded = Streamed.Launch(
        small.tool,
        small.arguments,
        small.changes,
        small.input,
        small.closing,
        Streamed.Limits(roomy, Run.Output(100), Run.Output(100), Run.Grace(1000L), Run.Grace(1000L))
      )
      assertEquals(
        streamed(bounded, Streamed.Watch.none[String]).left.map(_.head),
        Left(ProcessProblem.OutputTooLarge(Tool("/bin/sh"), Run.Output(100)))
      )
    }

  test("a caller interrupted mid-run kills the tree"):
    val running =
      StreamedSuite.Running(launch("sleep 300 & echo $! > ../pid-cancelled; echo started; sleep 300", roomy))
    val (began, millis) = timed(Scope.supervisedWith(running) {
      val _ = Scope.fork(running.run())
      running.began()
    })
    assert(began, "the program did not start")
    assert(millis < 20000L, s"the call took $millis ms to return")
    assert(dead(pidIn(Key("pid-cancelled"))), "the child is still alive")

  test("a caller interrupted at the program's first sign of life kills the tree and returns at once, every time"):
    (1 to 50).foreach { attempt =>
      val key = Key.lift.parsed(Script(s"pid-raced-$attempt")).getOrElse(fail("no key"))
      val running =
        StreamedSuite.Running(launch(s"echo started; sleep 30 & echo $$! > ../pid-raced-$attempt; sleep 30", roomy))
      val (active, millis) = timed(Scope.supervisedWith(running) {
        val _ = Scope.fork(running.run())
        running.activity(10L)
      })
      assert(active, s"attempt $attempt gave no sign of life")
      assert(millis < 10000L, s"attempt $attempt took $millis ms")
      scratch.read(key).toOption.map(_.text.trim).filter(_.nonEmpty).foreach { pid =>
        assert(dead(pid.toLong), s"attempt $attempt left its child alive")
      }
    }

object StreamedSuite:
  final class Running(launched: Streamed.Launch) extends Streamed.Watch[String]:
    private val started = CountDownLatch(1)
    private val progressed = CountDownLatch(1)

    override def progress(): Unit = progressed.countDown()

    def activity(seconds: Long): Boolean = progressed.await(seconds, TimeUnit.SECONDS)

    def seen(line: Streamed.Line): Option[String] =
      if line == Streamed.Line.of("started") then started.countDown()
      None

    def began(): Boolean = started.await(10L, TimeUnit.SECONDS)

    def run(): Unit =
      Files.mount(Location.Scratch, Root("target/streamed")).foreach { files =>
        val _ = files.temporary {
          summon[Files].directory(Key.Root)(Processes.launching(Map.empty).streamed(launched, summon[Directory], this))
        }
      }
