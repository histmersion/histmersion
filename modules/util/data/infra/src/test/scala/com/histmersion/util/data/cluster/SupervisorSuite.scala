package com.histmersion
package util.data.cluster

import domain.kernel.problem.Problems
import kernel.Secret
import util.database.{Database, DatabaseSettings, Instance, Provisioning, Statement}
import util.nonempty.NonEmptyVector
import util.process.{Argument, ExitCode, Processes, ProcessSession, Ran, Run, Tool}
import util.storage.{Content, Files, Key, Location, Root}

import munit.FunSuite

import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

import scala.concurrent.duration.FiniteDuration
import scala.util.Random

final class SupervisorSuite extends FunSuite:
  private val limits = Run.Limits(Run.Time(120000L), Run.Output(65536), Run.Grace(5000L))
  private val bundled = Cluster.Major(18)
  private val belowEveryEphemeralRange = 30000 until 32768

  override def munitTimeout: FiniteDuration = FiniteDuration(10, TimeUnit.MINUTES)

  private def text(said: String): Cluster.Text = Cluster.Text.of(said)

  private def ran(tool: Tool, arguments: Vector[Argument]): Either[Problems, Ran] =
    Processes.launching(Map(tool -> limits)).session(tool)(summon[ProcessSession].run(arguments))

  private lazy val bin: Root =
    ran(Tool("pg_config"), Vector(Argument("--bindir")))
      .map(found => Root.lift.carried(text(found.output.text.trim)))
      .fold(
        problems =>
          fail(
            s"no PostgreSQL binaries: pg_config is not on PATH (the test cluster's bin directory); ${problems.toString}"
          ),
        identity
      )

  private def silent(port: Cluster.Port): Boolean =
    ran(
      Tool.lift.carried(bin / Key("pg_isready")),
      Vector(Argument("-q"), Argument("-h"), Argument("127.0.0.1"), Argument("-p"), Argument.lift.carried(port.number))
    ).exists(found => Cluster.Listener.answered(found.exit) == Cluster.Listener.Silent)

  private def freePort(): Cluster.Port =
    Iterator
      .continually(Random.between(belowEveryEphemeralRange.start, belowEveryEphemeralRange.end))
      .map(number => Cluster.Port.read(text(number.toString)).getOrElse(fail(s"no port $number")))
      .find(silent)
      .getOrElse(fail("no silent port"))

  private def settings(port: Cluster.Port): Cluster.Settings =
    Cluster.Settings(
      port = port,
      start = Cluster.Seconds(60),
      stop = Cluster.Seconds(30),
      tuning = Tuning(
        sharedBuffers = Tuning.Size.Exactly(Tuning.Bytes.of(32, Tuning.Scale.Megabytes).getOrElse(fail("no size"))),
        effectiveCacheSize = Tuning.Size.Auto,
        workMem = Tuning.Size.Unset,
        maintenanceWorkMem = Tuning.Size.Unset,
        maxConnections = Tuning.Connections(20)
      ),
      tools = limits,
      logTail = Cluster.Tail(window = Cluster.Bytes(4096L), lines = Cluster.Lines(5))
    )

  private def database(port: Cluster.Port): DatabaseSettings =
    DatabaseSettings(
      url = DatabaseSettings.Url.lift.carried(text(s"jdbc:postgresql://127.0.0.1:${port.toString}/supervised_test")),
      login = DatabaseSettings.Login("histmersion"),
      password = Secret(DatabaseSettings.Password("supervised-secret")),
      poolSize = DatabaseSettings.PoolSize(4),
      instance = Instance.Key(Instance.Key.Space(4243), Instance.Key.Server(1)),
      lockCheck = DatabaseSettings.LockCheck(30),
      query = DatabaseSettings.Query(
        login = DatabaseSettings.Login("histmersion_query"),
        password = Secret(DatabaseSettings.Password("histmersion_query")),
        limits = Statement.Limits(Statement.Timeout(2000), Statement.Rows(50), Statement.CellChars(200))
      )
    )

  final private class Recorded extends Supervisor.Reporter:
    private val seen: AtomicReference[Vector[Supervisor.Event]] = AtomicReference(Vector.empty)
    def record(event: Supervisor.Event): Unit =
      val _ = seen.updateAndGet(_ :+ event)
    def events: Vector[Supervisor.Event] = seen.get()

  private def layout(base: Root): Supervisor.Layout =
    Supervisor.Layout(
      bin = bin,
      proj = bin.parent / Key("share/proj"),
      cluster = base / Key("pg"),
      logs = base / Key("logs")
    )

  private def platform: Cluster.Platform =
    if Supervisor.memory(Cluster.Platform.MacOs, limits).isDefined then Cluster.Platform.MacOs
    else Cluster.Platform.Linux

  private def status(base: Root): ExitCode =
    ran(
      Tool.lift.carried(bin / Key("pg_ctl")),
      Vector(Argument("-D"), Argument.lift.carried(base / Key("pg")), Argument("status"))
    ).fold(problems => fail(problems.toString), _.exit)

  private def scratch[A](work: (Files^, Root) => A): A =
    Files
      .temporary(Location.Scratch)(work(summon[Files], summon[Files].path(Key.Root)))
      .fold(problems => fail(problems.toString), identity)

  test("the machine's memory is known on this platform"):
    assert(Supervisor.memory(platform, limits).isDefined)

  test("a fresh data directory is initialised, started, provisioned, migrated and stopped; a second start reuses it"):
    scratch { (_, base) =>
      val port = freePort()
      val first = Recorded()
      val supervisor = Supervisor(layout(base), settings(port), database(port), platform, first)
      val migrated = supervisor.supervised {
        assertEquals(status(base), ExitCode.Success)
        Database.open(database(port), Instance.Holder("supervisor-suite"))(_.migrate())
      }
      assert(migrated.flatMap(identity).flatMap(identity).isRight, migrated.toString)
      first.events match
        case Vector(
              Supervisor.Event.Initialised(_),
              Supervisor.Event.Started(started, options),
              Supervisor.Event.Provisioned(Provisioning.Outcome.Created),
              Supervisor.Event.Stopped(Cluster.Stop.Fast)
            ) =>
          assertEquals(started, port)
          assert(Cluster.Text.said(options).contains("-c shared_buffers=32MB"), options.toString)
          assert(Cluster.Text.said(options).contains("-c effective_cache_size="), options.toString)
        case other => fail(other.toString)
      assertEquals(status(base), ExitCode(3))

      val second = Recorded()
      val again = Supervisor(layout(base), settings(port), database(port), platform, second).supervised(())
      assertEquals(again, Right(()))
      assertEquals(
        second.events.collect {
          case Supervisor.Event.Initialised(_)  => "initialised"
          case Supervisor.Event.Started(_, _)   => "started"
          case Supervisor.Event.Provisioned(at) => at.toString
          case Supervisor.Event.Stopped(stop)   => stop.toString
        },
        Vector("started", "Present", "Fast")
      )
      assertEquals(status(base), ExitCode(3))
    }

  test("a cluster that does not start is refused with the tail of its server log"):
    scratch { (files, base) =>
      val port = freePort()
      assertEquals(
        Supervisor(layout(base), settings(port), database(port), platform, Recorded()).supervised(()),
        Right(())
      )
      assert(files.append(Key("pg/postgresql.conf"), Content.utf8("\nnot a setting\n")).isRight)
      Supervisor(layout(base), settings(port), database(port), platform, Recorded())
        .supervised(())
        .left
        .map(_.toVector) match
        case Left(Vector(Cluster.Refused.StartFailed(exit, log))) =>
          assertNotEquals(exit, ExitCode.Success)
          val said = Cluster.Text.said(log)
          assert(said.contains("postgresql.conf") && said.contains("contains errors"), said)
          assert(said.linesIterator.size <= 5, said)
        case other => fail(other.toString)
      assertEquals(status(base), ExitCode(3))
    }

  test(
    "while it runs: another data directory on its port and its own on another port are refused; " +
      "a second supervisor adopts it and stops it, and the first escalates to an immediate stop"
  ):
    scratch { (_, base) =>
      scratch { (_, elsewhere) =>
        val port = freePort()
        val first = Recorded()
        val outcome = Supervisor(layout(base), settings(port), database(port), platform, first).supervised {
          val intruder = Recorded()
          assertEquals(
            Supervisor(layout(elsewhere), settings(port), database(port), platform, intruder).supervised(()),
            Left(NonEmptyVector.one(Cluster.Refused.PortTakenByAnotherServer(port)))
          )
          assertEquals(intruder.events, Vector.empty)
          val other = freePort()
          assertEquals(
            Supervisor(layout(base), settings(other), database(other), platform, Recorded()).supervised(()),
            Left(NonEmptyVector.one(Cluster.Refused.RunningOnAnotherPort(Some(port), other)))
          )
          assertEquals(status(base), ExitCode.Success)
          val adopter = Recorded()
          assertEquals(
            Supervisor(layout(base), settings(port), database(port), platform, adopter).supervised(()),
            Right(())
          )
          assertEquals(
            adopter.events,
            Vector(
              Supervisor.Event.Adopted(port),
              Supervisor.Event.Provisioned(Provisioning.Outcome.Present),
              Supervisor.Event.Stopped(Cluster.Stop.Fast)
            )
          )
          assertEquals(status(base), ExitCode(3))
        }
        assertEquals(outcome, Right(()))
        first.events.takeRight(2) match
          case Vector(
                Supervisor.Event.StopFailed(Cluster.Stop.Fast, _),
                Supervisor.Event.StopFailed(Cluster.Stop.Immediate, _)
              ) =>
            ()
          case other => fail(other.toString)
      }
    }

  test("a data directory of another major version or one that is no cluster is refused before anything starts"):
    scratch { (files, base) =>
      val port = freePort()
      assert(files.write(Key("pg/PG_VERSION"), Content.utf8("17\n")).isRight)
      val older = Recorded()
      assertEquals(
        Supervisor(layout(base), settings(port), database(port), platform, older).supervised(()),
        Left(NonEmptyVector.one(Cluster.Refused.IncompatibleMajor(found = Cluster.Major(17), bundled = bundled)))
      )
      assertEquals(older.events, Vector.empty)
      assert(files.delete(Key("pg/PG_VERSION")).isRight)
      assert(files.write(Key("pg/notes.txt"), Content.utf8("mine")).isRight)
      assertEquals(
        Supervisor(layout(base), settings(port), database(port), platform, Recorded()).supervised(()),
        Left(NonEmptyVector.one(Cluster.Refused.NotAClusterDirectory))
      )
      assert(silent(port))
    }

  test("a bin directory without pg_ctl is refused as no bundled PostgreSQL"):
    scratch { (_, base) =>
      val port = freePort()
      val missing = Supervisor.Layout(bin = base, proj = base, cluster = base / Key("pg"), logs = base / Key("logs"))
      assertEquals(
        Supervisor(missing, settings(port), database(port), platform, Recorded()).supervised(()),
        Left(NonEmptyVector.one(Cluster.Refused.NoBundledPostgres))
      )
    }

  test("an external database is never supervised"):
    val port = freePort()
    val external = Cluster.Port.read(text("55473")).getOrElse(fail("no port"))
    scratch { (_, base) =>
      val chosen = Supervisor.chosen(layout(base), settings(port), database(external), platform, Recorded())
      assertEquals(chosen.supervised(42), Right(42))
      assertEquals(status(base), ExitCode(4))
    }
