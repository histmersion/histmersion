package com.histmersion
package server

import domain.automation.agents.RunService
import domain.automation.managers.{Manager, ManagerService}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.workflows.AcquisitionSweep
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

final class ManagerIngests(managers: Option[ManagerService]) extends AcquisitionSweep.Ingests:
  def ingested(run: RunService.Record, source: AcquisitionSweep.Ingested)(using
      Creator,
      Granted.LibraryWrite
  ): Either[Problems, Unit] =
    (managers, run.row.specification.manager) match
      case (Some(service), Some(manager)) =>
        service
          .appended(
            Manager.Event.Written(
              Manager.Id.lift.rewrapped(manager),
              run.row.specification.managerItem.map(Manager.Item.Id.lift.rewrapped(_)),
              Some(run.row.id),
              Manager.Event.Kind.Ingested,
              ManagerIngests.Text.ingested(source)
            )
          )
          .map(_ => ())
      case (None, _) | (_, None) => Right(())

object ManagerIngests:
  private object Text extends Newtype[String, Pure]:
    def ingested(source: AcquisitionSweep.Ingested): Manager.Event.Text =
      Manager.Event.Text.lift.carried(carry(source.source match
        case AcquisitionSweep.Ingested.Source.Stored(citekey) =>
          s"ingested ${source.doi.shown} as ${citekey.shown} (legal open access)"
        case AcquisitionSweep.Ingested.Source.Projected => s"ingested ${source.doi.shown} (legal open access)"))
