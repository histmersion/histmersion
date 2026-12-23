package com.histmersion
package domain.automation.autopilot

import domain.automation.agents.RunService
import domain.automation.approvals.ApprovalService
import domain.automation.managers.{Manager, ManagerService}
import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problems}
import kernel.Newtype
import util.jobs.RunJobs

import io.github.iltotore.iron.constraint.any.Pure

import java.util.UUID

import scala.util.Try

final class ApprovalOwners(runs: RunService, managers: ManagerService) extends CheckedDecisions.Owners:
  def of(record: ApprovalService.Record): Either[Problems, Option[CheckedDecisions.Owner]] =
    record.proposed.run.flatMap(ApprovalOwners.Words.row) match
      case None     => Right(None)
      case Some(id) => ApprovalOwners.present(runs.found(id)).flatMap(_.fold(Right(None))(owned))

  private def owned(found: RunService.Record): Either[Problems, Option[CheckedDecisions.Owner]] =
    val specification = found.row.specification
    specification.manager.map(Manager.Id.lift.rewrapped(_)) match
      case None          => Right(None)
      case Some(manager) =>
        ApprovalOwners
          .present(managers.found(manager))
          .map(
            _.map(owner =>
              CheckedDecisions.Owner(
                manager = owner.id,
                item = specification.managerItem.map(Manager.Item.Id.lift.rewrapped(_)),
                run = Some(found.row.id),
                mode = owner.config.autoApprove.map(ApprovalOwners.Flags.mode)
              )
            )
          )

object ApprovalOwners:
  private def present[A](found: Either[Problems, A]): Either[Problems, Option[A]] = found match
    case Right(value)                                                              => Right(Some(value))
    case Left(problems) if problems.toVector.forall(_.outcome == Outcome.NotFound) => Right(None)
    case Left(problems)                                                            => Left(problems)

  private object Words extends Newtype[String, Pure]:
    private[ApprovalOwners] def row[A](run: A)(using source: Newtype.Lift[A, String, Pure]): Option[Id[RunJobs.Row]] =
      Try(UUID.fromString(unwrap(lift.carried(run)))).toOption.map(Id.of[RunJobs.Row])

  private object Flags extends Newtype[Boolean, Pure]:
    private[ApprovalOwners] def mode(flag: Manager.Config.Flag): AutoDecisions.Mode =
      if unwrap(lift.carried(flag)) then AutoDecisions.Mode.Automatic else AutoDecisions.Mode.Manual
