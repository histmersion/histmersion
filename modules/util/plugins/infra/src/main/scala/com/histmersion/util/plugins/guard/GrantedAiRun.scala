package com.histmersion
package util.plugins.guard

import domain.kernel.problem.Problems
import kernel.Newtype
import plugin.api.{AiFailure, AiRun, Plugin, Settings}
import util.plugins.Grants
import util.process.{Argument, Processes as Launcher, ProcessProblem, Run, Service, Streamed, Tool}
import util.storage.{Content, Directory, Files, Key, Location, Root}

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration

final class GrantedAiRun private (
    grants: Grants,
    settings: Settings,
    launcher: Launcher,
    scratch: Files^,
    trees: Files^,
    home: Root,
    bounds: GrantedAiRun.Bounds,
    homes: HeldHomes,
    progress: GrantedAiRun.Progress
) extends AiRun:
  def write(file: AiRun.File, content: AiRun.Content): Either[AiFailure, Unit] =
    GrantedAiRun
      .named(file)
      .flatMap(key => scratch.write(key, Content.utf8(content.plain)).left.map(_ => GrantedAiRun.unwritten(file)))

  def read(file: AiRun.File): Either[AiFailure, AiRun.Content] =
    GrantedAiRun
      .named(file)
      .flatMap(key => scratch.read(key).left.map(_ => GrantedAiRun.unwritten(file)))
      .map(content => AiRun.Content.of(content.text))

  def exists(path: AiRun.Path): Boolean = path match
    case AiRun.Path.Scratch(file)    => GrantedAiRun.named(file).exists(scratch.exists)
    case AiRun.Path.Work             => true
    case AiRun.Path.Generated(below) => GrantedAiRun.below(below).exists(key => trees.exists(key))
    case AiRun.Path.Setting(key)     =>
      folder(key).exists(root => Files.existing(Location.AgentHomes, root).isRight)

  def launch(launch: AiRun.Launch): Either[AiFailure, AiRun.Ran] =
    ran(launch, Streamed.Closing.AfterInput, Streamed.Watch.none[Unit])

  def converse(launch: AiRun.Launch, answered: AiRun.Ran.Line -> Boolean): Either[AiFailure, AiRun.Ran] =
    val watch: Streamed.Watch[Unit] =
      (line: Streamed.Line) => Option.when(answered(AiRun.Ran.Line.lift.rewrapped(line)))(())
    ran(launch, Streamed.Closing.AtEnd, watch).map { whole =>
      val (before, from) = whole.lines.span(line => !answered(line))
      AiRun.Ran(before ++ from.take(1), whole.exit, whole.diagnostics, whole.drained)
    }

  private def ran(
      launch: AiRun.Launch,
      closing: Streamed.Closing,
      watch: Streamed.Watch[Unit]^
  ): Either[AiFailure, AiRun.Ran] =
    val command = launch.command
    for
      _ <- grants.launches(command) match
        case Grants.Lent.Granted  => Right(())
        case Grants.Lent.Withheld => Left(AiFailure.UngrantedCommand(command))
      program <- configured(command).toRight(AiFailure.Unset(command))
      arguments <- rendered(launch.arguments)
      changes <- changed(launch.changes)
      time <- Run.Time
        .from(Duration.ofSeconds(Math.max(1L, launch.timeout.plain)))
        .left
        .map(_ => AiFailure.Unusable(command, AiFailure.Reason("its timeout is not a number of seconds")))
      streamed = Streamed.Launch(
        Tool.lift.carried(program),
        arguments,
        changes,
        Streamed.Input.lift.rewrapped(launch.input),
        closing,
        Streamed.Limits(
          time,
          output = bounds.output,
          diagnostics = bounds.diagnostics,
          drain = bounds.drain,
          grace = bounds.grace
        )
      )
      ran <- homes
        .during(places(launch))(
          scratch.directory(GrantedAiRun.work)(
            launcher.streamed(
              streamed,
              summon[Directory],
              new Streamed.Watch[Unit]:
                override def progress(): Unit = GrantedAiRun.this.progress.beat()
                def seen(line: Streamed.Line): Option[Unit] = watch.seen(line)
            )
          )
        )
        .flatten
        .left
        .map(problems => GrantedAiRun.failure(command, program, launch.timeout, problems))
    yield AiRun.Ran(
      ran.lines.map(AiRun.Ran.Line.lift.rewrapped(_)),
      AiRun.Ran.Exit.lift.rewrapped(ran.exit),
      AiRun.Ran.Diagnostics.lift.rewrapped(ran.diagnostics),
      ran.drained match
        case Streamed.Drained.Completely => AiRun.Ran.Drained.Completely
        case Streamed.Drained.Abandoned  => AiRun.Ran.Drained.Abandoned
    )

  private def places(launch: AiRun.Launch): Vector[Root] =
    (launch.arguments ++ launch.changes.collect { case AiRun.Change.Put(_, value) => value })
      .collect { case AiRun.Argument.At(path) => path }
      .flatMap(path => place(path).toOption)

  private def configured(key: Settings.Key): Option[GrantedAiRun.Text] =
    settings.text(key).toOption.flatten.map(_.plain.trim).filter(_.nonEmpty).map(GrantedAiRun.Text.of)

  private def folder(key: Settings.Key): Option[Root] = configured(key).map(expanded)

  private def expanded(text: GrantedAiRun.Text): Root =
    GrantedAiRun.Text.below(text) match
      case GrantedAiRun.Below.Home          => home
      case GrantedAiRun.Below.Under(nested) =>
        Key.lift.parsed(nested).toOption.fold(home)(below => home / below)
      case GrantedAiRun.Below.Elsewhere => Root.lift.carried(text)

  private def place(path: AiRun.Path): Either[AiFailure, Root] = path match
    case AiRun.Path.Scratch(file)    => GrantedAiRun.named(file).map(scratch.path)
    case AiRun.Path.Work             => Right(scratch.path(GrantedAiRun.work))
    case AiRun.Path.Generated(below) =>
      GrantedAiRun
        .below(below)
        .map(trees.path)
    case AiRun.Path.Setting(key) => folder(key).toRight(AiFailure.Unset(key))

  private def rendered(arguments: Vector[AiRun.Argument]): Either[AiFailure, Vector[Argument]] =
    arguments.foldLeft(Right(Vector.empty): Either[AiFailure, Vector[Argument]])((before, argument) =>
      before.flatMap(done => text(argument).map(done :+ _))
    )

  private def text(argument: AiRun.Argument): Either[AiFailure, Argument] = argument match
    case AiRun.Argument.Text(value) => Right(Argument.lift.rewrapped(value))
    case AiRun.Argument.At(path)    => place(path).map(Argument.lift.rewrapped(_))

  private def changed(changes: Vector[AiRun.Change]): Either[AiFailure, Vector[Streamed.Change]] =
    val kept: Vector[Streamed.Change] =
      bounds.inherited.map(variable => Streamed.Change.Keep(Service.Name.lift.rewrapped(variable)))
    changes.foldLeft(Right(kept): Either[AiFailure, Vector[Streamed.Change]])((before, change) =>
      before.flatMap(done =>
        change match
          case AiRun.Change.Remove(name)     => Right(done :+ Streamed.Change.Remove(Service.Name.lift.rewrapped(name)))
          case AiRun.Change.Put(name, value) =>
            text(value).map(rendered =>
              done :+ Streamed.Change.Put(Service.Name.lift.rewrapped(name), Service.Value.lift.rewrapped(rendered))
            )
      )
    )

object GrantedAiRun:
  trait Progress:
    def beat(): Unit

  object Progress:
    def silent: Progress = new Progress:
      def beat(): Unit = ()

  final case class Bounds(
      output: Run.Output,
      diagnostics: Run.Output,
      drain: Run.Grace,
      grace: Run.Grace,
      inherited: Vector[Run.Variable]
  )

  def lent[A](
      grants: Grants,
      settings: Settings,
      launcher: Launcher,
      trees: Files^,
      home: Root,
      bounds: Bounds,
      homes: HeldHomes,
      progress: Progress = Progress.silent
  )(use: AiRun^ => A): Either[Problems, A] =
    Files
      .temporary(Location.Scratch) {
        val scratch = summon[Files]
        scratch
          .folder(work)
          .map(_ =>
            use(
              GrantedAiRun(grants, settings, launcher, scratch = scratch, trees = trees, home, bounds, homes, progress)
            )
          )
      }
      .flatten

  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)
    def below(text: T): Below =
      val raw = unwrap(text)
      if raw == "~" then Below.Home
      else if raw.startsWith("~/") then Below.Under(carry(raw.drop(2)))
      else Below.Elsewhere
    def shown(text: T): String = unwrap(text)

  private enum Below:
    case Home
    case Under(nested: Text)
    case Elsewhere

  private def work: Key = Key("work")

  private def named(file: AiRun.File): Either[AiFailure, Key] =
    Key.lift.parsed(file).toOption.filter(_.segments.size == 1).toRight(unwritten(file))

  private def below(path: AiRun.Path.Below): Either[AiFailure, Key] =
    Key.lift.parsed(path).left.map(_ => missing(AiRun.Path.Generated(path)))

  private def unwritten(file: AiRun.File): AiFailure =
    AiFailure.Unusable(Settings.Key("scratch"), AiFailure.Reason.of(s"no scratch file ${file.plain}"))

  private def missing(path: AiRun.Path): AiFailure =
    val _ = path
    AiFailure.Unusable(Settings.Key("generated"), AiFailure.Reason("no generated runtime trees"))

  private def failure(
      command: Settings.Key,
      program: Text,
      timeout: Plugin.Failure.Seconds,
      problems: Problems
  ): AiFailure =
    problems.head match
      case ProcessProblem.TimedOut(_, _)   => AiFailure.Overran(command, timeout)
      case ProcessProblem.NotStarted(_, _) =>
        AiFailure.Unlaunched(command, AiFailure.Reason.of(s"'${Text.shown(program)}' could not be started"))
      case ProcessProblem.OutputTooLarge(_, _) =>
        AiFailure.Unlaunched(command, AiFailure.Reason("it wrote more output than the host reads"))
      case _ => AiFailure.Unlaunched(command, AiFailure.Reason("it failed"))
