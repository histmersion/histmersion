package com.histmersion
package util.data.cluster

import domain.kernel.capability.Io
import domain.kernel.problem.{Problem, Problems}
import kernel.Newtype
import kernel.boundary.db.JdbcSource
import util.database.{DatabaseSettings, Provisioning}
import util.nonempty.NonEmptyVector
import util.process.{Argument, ExitCode, Processes, ProcessSession, Ran, Run, Service, Tool}
import util.runtime.Shutdown
import util.storage.{Content, Files, Key, Location, Root, StorageProblem}

import io.github.iltotore.iron.constraint.any.Pure

import java.util.concurrent.atomic.AtomicBoolean

import scala.caps.SharedCapability

trait Supervisor extends SharedCapability:
  def supervised[A](work: => A): Either[Problems, A]

object Supervisor:
  def none: Supervisor = Dormant()

  final private class Dormant extends Supervisor:
    def supervised[A](work: => A): Either[Problems, A] = Right(work)

  final case class Layout(bin: Root, proj: Root, cluster: Root, logs: Root) derives CanEqual

  object Layout:
    def bundled(home: Root, data: Root): Layout = Layout(
      bin = home / Key("pg/bin"),
      proj = home / Key("pg/share/proj"),
      cluster = data / Key("pg"),
      logs = data / Key("logs")
    )

  trait Reporter extends Io:
    def record(event: Event): Unit

  enum Event:
    case Initialised(cluster: Root)
    case Started(port: Cluster.Port, options: Cluster.Text)
    case Adopted(port: Cluster.Port)
    case Provisioned(outcome: Provisioning.Outcome)
    case Stopped(stop: Cluster.Stop)
    case StopFailed(stop: Cluster.Stop, exit: ExitCode)
    case StopProblems(problems: Problems)

  def apply(
      layout: Layout,
      settings: Cluster.Settings,
      database: DatabaseSettings,
      platform: Cluster.Platform,
      report: Reporter
  ): Supervisor =
    Implementation(layout, settings, database, platform, report)

  def chosen(
      layout: Layout,
      settings: Cluster.Settings,
      database: DatabaseSettings,
      platform: Cluster.Platform,
      report: Reporter
  ): Supervisor =
    Cluster.supervision(database.url, settings.port) match
      case Cluster.Supervision.Supervised => Supervisor(layout, settings, database, platform, report)
      case Cluster.Supervision.External   => none

  def memory(platform: Cluster.Platform, limits: Run.Limits): Option[Tuning.Memory] = platform match
    case Cluster.Platform.MacOs =>
      val sysctl = Tool("/usr/sbin/sysctl")
      Processes
        .launching(Map(sysctl -> limits))
        .session(sysctl)(summon[ProcessSession].run(Vector(Argument("-n"), Argument("hw.memsize"))))
        .toOption
        .flatMap(ran => Tuning.Memory.counted(Cluster.Text.of(ran.output.text)))
    case Cluster.Platform.Linux =>
      Files
        .existing(Location.SystemMemory, Root("/proc"))
        .flatMap(_.read(Key("meminfo")))
        .toOption
        .flatMap(content => Tuning.Memory.listed(Cluster.Text.of(content.text)))

  private enum Credential derives CanEqual:
    case Login, Password

  private type Line = Line.T
  private object Line extends Newtype[String, Pure]:
    def content(line: Line): Content = Content.utf8(unwrap(line))

  final private class Implementation(
      layout: Layout,
      settings: Cluster.Settings,
      database: DatabaseSettings,
      platform: Cluster.Platform,
      report: Reporter
  ) extends Supervisor:
    private val pgCtl = Tool.lift.carried(layout.bin / Key("pg_ctl"))
    private val initdb = Tool.lift.carried(layout.bin / Key("initdb"))
    private val pgIsReady = Tool.lift.carried(layout.bin / Key("pg_isready"))
    private val processes =
      Processes.launching(Map(pgCtl -> settings.tools, initdb -> settings.tools, pgIsReady -> settings.tools))
    private val environment = Map(Service.Name("PROJ_DATA") -> Service.Value.lift.carried(layout.proj))
    private val cluster = Argument.lift.carried(layout.cluster)
    private val log = Key("postgres.log")

    def supervised[A](work: => A): Either[Problems, A] =
      val starting = AtomicBoolean(false)
      planned().flatMap { steps =>
        Shutdown.releasing(if starting.get() then stopped(Cluster.Stop.Fast)) {
          executed(steps, starting)
            .flatMap(_ => Provisioning(database).ensured())
            .map { outcome =>
              report.record(Event.Provisioned(outcome))
              work
            }
        }
      }

    private def planned(): Either[Problems, Vector[Cluster.Step]] =
      for
        tools <- Files.existing(Location.PostgresTools, layout.bin)
        _ <- Either.cond(tools.executable(Key("pg_ctl")), (), NonEmptyVector.one(Cluster.Refused.NoBundledPostgres))
        bundled <- bundledMajor()
        contents <- contents()
        server <- server(contents)
        listener <- listener()
        steps <- Cluster
          .plan(Cluster.Facts(contents, server, listener), bundled, settings.port)
          .left
          .map(NonEmptyVector.one(_))
      yield steps

    private def bundledMajor(): Either[Problems, Cluster.Major] =
      run(pgCtl, Vector(Argument("--version"))).flatMap(ran =>
        Cluster.Major
          .reported(Cluster.Text.of(ran.output.text))
          .toRight(NonEmptyVector.one(Cluster.Refused.UnknownBundledVersion))
      )

    private def contents(): Either[Problems, Cluster.Contents] =
      Files.existing(Location.DatabaseCluster, layout.cluster) match
        case Left(problems) if problems.toVector.forall(absent) => Right(Cluster.Contents.Absent)
        case Left(problems)                                     => Left(problems)
        case Right(files) if files.exists(Key("PG_VERSION"))    =>
          files
            .read(Key("PG_VERSION"))
            .map(content =>
              Cluster.Major
                .written(Cluster.Text.of(content.text))
                .fold(Cluster.Contents.Foreign)(Cluster.Contents.Initialised(_))
            )
        case Right(files) =>
          files.list(Key.Root).map(found => if found.isEmpty then Cluster.Contents.Absent else Cluster.Contents.Foreign)

    private def absent(problem: Problem): Boolean = problem match
      case StorageProblem.Absent(_, _) => true
      case _                           => false

    private def server(contents: Cluster.Contents): Either[Problems, Cluster.Server] = contents match
      case Cluster.Contents.Initialised(_) =>
        run(pgCtl, Vector(Argument("-D"), cluster, Argument("status"))).flatMap { ran =>
          if ran.exit == ExitCode.Success then
            Files
              .existing(Location.DatabaseCluster, layout.cluster)
              .flatMap(_.read(Key("postmaster.pid")))
              .map(content => Cluster.Server.Running(Cluster.listening(Cluster.Text.of(content.text))))
          else Right(Cluster.Server.Stopped)
        }
      case Cluster.Contents.Absent | Cluster.Contents.Foreign => Right(Cluster.Server.Stopped)

    private def listener(): Either[Problems, Cluster.Listener] =
      run(
        pgIsReady,
        Vector(Argument("-q"), Argument("-h"), Argument("127.0.0.1"), Argument("-p"), port)
      ).map(ran => Cluster.Listener.answered(ran.exit))

    private def port: Argument = Argument.lift.carried(settings.port.number)

    private def executed(steps: Vector[Cluster.Step], starting: AtomicBoolean): Either[Problems, Unit] =
      steps.foldLeft[Either[Problems, Unit]](Right(())) { (before, step) =>
        before.flatMap(_ => executed(step, starting))
      }

    private def executed(step: Cluster.Step, starting: AtomicBoolean): Either[Problems, Unit] = step match
      case Cluster.Step.Initialise => initialised()
      case Cluster.Step.Start      =>
        starting.set(true)
        started()
      case Cluster.Step.Adopt =>
        starting.set(true)
        report.record(Event.Adopted(settings.port))
        Right(())

    private def initialised(): Either[Problems, Unit] =
      val password = JdbcSource
        .environment[Credential, Line, DatabaseSettings.Login, DatabaseSettings.Password](
          userKey = Credential.Login,
          passwordKey = Credential.Password,
          login = database.login,
          password = database.password
        )
        .get(Credential.Password)
      for
        _ <- Files.mount(Location.DataDirectory, layout.cluster.parent)
        ran <- Files
          .temporary(Location.Scratch) {
            val scratch = summon[Files]
            scratch
              .write(Key("password"), password.fold(Content.utf8(""))(Line.content))
              .flatMap(_ =>
                run(
                  initdb,
                  Vector(
                    Argument("-D"),
                    cluster,
                    Argument("-U"),
                    Argument.lift.carried(database.login),
                    Argument("--auth=scram-sha-256"),
                    Argument("--pwfile"),
                    Argument.lift.carried(scratch.path(Key("password"))),
                    Argument("-E"),
                    Argument("UTF8"),
                    Argument("--locale=C")
                  )
                )
              )
          }
          .flatten
        _ <- Either.cond(
          ran.exit == ExitCode.Success,
          report.record(Event.Initialised(layout.cluster)),
          NonEmptyVector.one(Cluster.Refused.InitialisationFailed(ran.exit))
        )
      yield ()

    private def started(): Either[Problems, Unit] =
      val options =
        Cluster.options(settings.port, settings.tuning.settings(Supervisor.memory(platform, settings.tools)))
      for
        logs <- Files.mount(Location.Logs, layout.logs)
        ran <- run(
          pgCtl,
          Vector(
            Argument("-D"),
            cluster,
            Argument("-l"),
            Argument.lift.carried(logs.path(log)),
            Argument("-w"),
            Argument("-t"),
            Argument.lift.carried(settings.start.number),
            Argument("-o"),
            Argument.lift.carried(options),
            Argument("start")
          )
        )
        _ <- Either.cond(
          ran.exit == ExitCode.Success,
          report.record(Event.Started(settings.port, options)),
          NonEmptyVector.one(Cluster.Refused.StartFailed(ran.exit, logged(logs)))
        )
      yield ()

    private def logged(logs: Files^): Cluster.Text =
      logs
        .stat(log)
        .flatMap {
          case None       => Right(Cluster.Text.of(""))
          case Some(stat) =>
            val (start, length) = Cluster.Bytes.last(Cluster.Bytes.lift.carried(stat.size), settings.logTail.window)
            logs
              .readRange(log, Files.Offset.lift.carried(start), Files.Count.lift.carried(length))
              .map(content => Cluster.Lines.last(Cluster.Text.of(content.text), settings.logTail.lines))
        }
        .fold(problems => Cluster.Text.of(problems.toString), identity)

    private def stopped(stop: Cluster.Stop): Unit =
      val mode = stop match
        case Cluster.Stop.Fast      => Argument("fast")
        case Cluster.Stop.Immediate => Argument("immediate")
      run(
        pgCtl,
        Vector(
          Argument("-D"),
          cluster,
          Argument("-m"),
          mode,
          Argument("-w"),
          Argument("-t"),
          Argument.lift.carried(settings.stop.number),
          Argument("stop")
        )
      ) match
        case Left(problems) =>
          report.record(Event.StopProblems(problems))
          Cluster.Stop.after(stop, ExitCode(1)).foreach(stopped)
        case Right(ran) =>
          if ran.exit == ExitCode.Success then report.record(Event.Stopped(stop))
          else report.record(Event.StopFailed(stop, ran.exit))
          Cluster.Stop.after(stop, ran.exit).foreach(stopped)

    private def run(tool: Tool, arguments: Vector[Argument]): Either[Problems, Ran] =
      processes.session(tool)(summon[ProcessSession].run(arguments, environment))
