package com.histmersion
package util.data.backup

import api.data.backup.Backup as WireBackup
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import operations.registry.Answers
import util.nonempty.NonEmptyVector
import util.runtime.{Live, Response}

import io.scalaland.chimney.dsl.*

import java.time.{Clock, Duration}

import scala.caps.SharedCapability

final class BackupControllers(
    service: BackupService,
    activity: Backup.Activity,
    settings: Live[Backup.Settings],
    clock: Clock,
    answers: Answers
) extends SharedCapability:
  import BackupControllers.info

  def create()(using Granted.SettingsWrite): Either[Problems, WireBackup.Status] =
    val current = settings.current
    activity.start(Backup.Time.now(clock), current.keep, current.waitForRequest).map(statusOf)

  def status()(using Granted.SettingsRead): Either[Problems, WireBackup.Status] =
    activity.status().map(statusOf).toRight(NonEmptyVector.one(BackupControllers.Problem.NoBackup))

  def list()(using Granted.SettingsRead): Either[Problems, Vector[WireBackup.Info]] =
    service.list().map(_.map(info))

  def metadata(file: WireBackup.File)(using Granted.SettingsRead): Either[Problems, WireBackup.Info] =
    for
      parsed <- parsed(file)
      known <- service.list()
      found <- known.find(_.file == parsed).toRight(NonEmptyVector.one(Backup.Refused.Missing(parsed)))
    yield info(found)

  def stream(file: WireBackup.File, response: Response^)(using Granted.SettingsRead): Either[Problems, Unit] =
    parsed(file).flatMap { parsed =>
      service.download(parsed).flatMap { source =>
        var result: Either[Problems, Unit] = Right(())
        var ended = false
        while !ended && result.isRight do
          source.next() match
            case Left(problems)     => result = Left(problems)
            case Right(None)        => ended = true
            case Right(Some(bytes)) => result = response.write(bytes)
        result
      }
    }

  private def parsed(file: WireBackup.File): Either[Problems, Backup.File] =
    Backup.File.from(Backup.Raw.lift.carried(file)).left.map(_ => NonEmptyVector.one(Backup.Refused.InvalidFile))

  private def statusOf(current: Backup.Status): WireBackup.Status = current match
    case Backup.Status.Running(file, since) =>
      WireBackup.Status(
        WireBackup.File.lift.carried(file),
        WireBackup.State.Running,
        WireBackup.Elapsed.lift.carried(
          Backup.Elapsed.of(Duration.between(Backup.Time.instant(since), clock.instant()))
        ),
        None,
        None,
        None,
        Vector.empty
      )
    case Backup.Status.Done(result) =>
      WireBackup.Status(
        WireBackup.File.lift.carried(result.file),
        WireBackup.State.Done,
        WireBackup.Elapsed.lift.carried(result.duration),
        Some(WireBackup.Bytes.lift.carried(result.bytes)),
        Some(WireBackup.Digest.lift.carried(result.sha256)),
        NonEmptyVector.from(result.pruningProblems.flatMap(_.toVector)).map(_.map(answers.wire)),
        pruned = result.pruned.map(WireBackup.File.lift.carried(_))
      )
    case Backup.Status.Failed(file, duration, problems) =>
      WireBackup.Status(
        WireBackup.File.lift.carried(file),
        WireBackup.State.Failed,
        WireBackup.Elapsed.lift.carried(duration),
        None,
        None,
        problems = Some(problems.map(answers.wire)),
        pruned = Vector.empty
      )

object BackupControllers:
  private def info(found: Backup.Info): WireBackup.Info = found.transformInto[WireBackup.Info]

  enum Problem extends KernelProblem derives CanEqual:
    case NoBackup
    def outcome: Outcome = Outcome.NotFound
