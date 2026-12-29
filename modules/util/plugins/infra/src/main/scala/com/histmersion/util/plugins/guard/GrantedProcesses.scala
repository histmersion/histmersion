package com.histmersion
package util.plugins.guard

import domain.kernel.problem.Problems
import kernel.{Newtype, Secret}
import plugin.api.{Credential, Plugin, Processes, Settings}
import util.plugins.{Grants, Keyring}
import util.process.{Argument, Processes as Launcher, ProcessProblem, ProcessSession, Run, Service, Streamed, Tool}
import util.storage.{Directory, Files, Key, Location}

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration

final class GrantedProcesses(
    grants: Grants,
    launcher: Launcher,
    settings: Settings,
    keyring: Keyring,
    launches: Option[GrantedProcesses.Bounds]
) extends Processes:
  def run(tool: Processes.Tool, arguments: Vector[Processes.Argument]): Either[Plugin.Failure, Processes.Ran] =
    grants.runs(tool) match
      case Grants.Lent.Withheld => Left(GrantedProcesses.ungranted)
      case Grants.Lent.Granted  =>
        launcher
          .session(Tool.lift.rewrapped(tool))(summon[ProcessSession].run(arguments.map(Argument.lift.rewrapped(_))))
          .left
          .map(GrantedProcesses.failure)
          .map(ran =>
            Processes.Ran(Processes.Ran.Exit.lift.rewrapped(ran.exit), Processes.Ran.Output.of(ran.output.toBytes))
          )

  def launch(launch: Processes.Launch): Either[Plugin.Failure, Processes.Launched] =
    for
      bounds <- launches.toRight(GrantedProcesses.ungranted)
      _ <- grants.launches(launch.command) match
        case Grants.Lent.Granted  => Right(())
        case Grants.Lent.Withheld => Left(GrantedProcesses.ungranted)
      program <- settings
        .text(launch.command)
        .toOption
        .flatten
        .map(_.plain.trim)
        .filter(_.nonEmpty)
        .map(GrantedProcesses.Program.of)
        .toRight(GrantedProcesses.ungranted)
      hiddenLines <- revealed(launch.input.collect { case Processes.Part.Hidden(credential) => credential.setting })
      hiddenEntries <- launch.environment.foldLeft(
        Right(Vector.empty): Either[Plugin.Failure, Vector[(Service.Name, Secret[Service.Value])]]
      )((before, entry) =>
        before.flatMap(done =>
          entry._2 match
            case Processes.Part.Text(_)            => Right(done)
            case Processes.Part.Hidden(credential) =>
              keyring
                .credential(credential.setting)
                .map(secret =>
                  done :+ (Service.Name.lift.rewrapped(entry._1) -> secret.map(Service.Value.lift.rewrapped(_)))
                )
                .toRight(GrantedProcesses.unresolved(credential.setting))
        )
      )
      time <- Run.Time
        .from(Duration.ofSeconds(Math.max(1L, Math.min(launch.timeout.plain, bounds.time.period.toSeconds))))
        .left
        .map(_ => Plugin.Failure.Invalid(Plugin.Failure.Field("timeout")))
      ran <- Files
        .temporary(Location.Scratch)(
          summon[Files]
            .folder(GrantedProcesses.work)
            .flatMap(_ =>
              summon[Files].directory(GrantedProcesses.work)(
                launcher.streamed(
                  Streamed.Launch(
                    Tool.lift.carried(program),
                    launch.arguments.map(Argument.lift.rewrapped(_)),
                    launch.environment.collect { case (name, Processes.Part.Text(value)) =>
                      Streamed.Change.Put(Service.Name.lift.rewrapped(name), Service.Value.lift.rewrapped(value))
                    },
                    Streamed.Input.lift.carried(
                      GrantedProcesses.Program.of(
                        launch.input.collect { case Processes.Part.Text(value) => value.plain + "\n" }.mkString
                      )
                    ),
                    Streamed.Closing.AfterInput,
                    Streamed.Limits(
                      time,
                      output = bounds.output,
                      diagnostics = bounds.diagnostics,
                      drain = bounds.drain,
                      grace = bounds.grace
                    ),
                    Streamed.Hidden(hiddenLines, hiddenEntries)
                  ),
                  summon[Directory],
                  Streamed.Watch.none[Unit]
                )
              )
            )
            .flatten
        )
        .flatten
        .left
        .map(GrantedProcesses.failure)
    yield Processes.Launched(
      ran.lines.map(Processes.Launched.Line.lift.rewrapped(_)),
      Processes.Ran.Exit.lift.rewrapped(ran.exit),
      Processes.Launched.Diagnostics.lift.rewrapped(ran.diagnostics)
    )

  private def revealed(
      settings: Vector[Credential.Setting]
  ): Either[Plugin.Failure, Vector[Secret[Streamed.Input]]] =
    settings.foldLeft(Right(Vector.empty): Either[Plugin.Failure, Vector[Secret[Streamed.Input]]])((before, setting) =>
      before.flatMap(done =>
        keyring
          .credential(setting)
          .map(secret => done :+ secret.map(Streamed.Input.lift.rewrapped(_)))
          .toRight(GrantedProcesses.unresolved(setting))
      )
    )

object GrantedProcesses:
  final case class Bounds(
      time: Run.Time,
      output: Run.Output,
      diagnostics: Run.Output,
      drain: Run.Grace,
      grace: Run.Grace
  )

  private object Program extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)

  private def work: Key = Key("work")

  private def ungranted: Plugin.Failure = Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted)

  private def unresolved(setting: Credential.Setting): Plugin.Failure =
    Plugin.Failure.Invalid(Plugin.Failure.Field.lift.rewrapped(setting))

  private def failure(problems: Problems): Plugin.Failure =
    problems.head match
      case ProcessProblem.Unbounded(_)         => ungranted
      case ProcessProblem.OutputTooLarge(_, _) => Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)
      case ProcessProblem.NotStarted(_, _) | ProcessProblem.TimedOut(_, _) => Plugin.Failure.Unreachable
      case _                                                               => Plugin.Failure.Unreachable
