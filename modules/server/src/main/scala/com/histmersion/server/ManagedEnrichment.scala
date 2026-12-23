package com.histmersion
package server

import domain.automation.managers.{Manager, ManagerService, Steering, Supervisor}
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.managers.EnrichKind
import domain.library.workflows.AutoEnrichment
import util.nonempty.NonEmptyVector

final class ManagedEnrichment(managers: ManagerService, kinds: Vector[ManagerKindDefinition])
    extends AutoEnrichment.Dispatch:
  def ready(): Either[Problems, Unit] =
    if kinds.exists(_.kind == EnrichKind.kind) then Right(())
    else Left(NonEmptyVector.one(Steering.Refused.UnknownKind(EnrichKind.kind)))

  def start(citekey: Citekey, creator: Creator)(using Granted.LibraryWrite): Either[Problems, AutoEnrichment.Queued] =
    given Creator = creator
    for
      ensured <- Supervisor.ensured(managers, kinds)
      manager <- ensured
        .find(_.id == EnrichKind.manager)
        .toRight(NonEmptyVector.one(Steering.Refused.UnknownKind(EnrichKind.kind)))
      item <- managers.add(EnrichKind.ingested(citekey))
      _ <- managers.appended(
        Manager.Event.Written(
          manager.id,
          Some(item.id),
          None,
          Manager.Event.Kind.Evaluated,
          Manager.Event.Text("enqueued by an ingest")
        )
      )
    yield AutoEnrichment.Queued.Item(item.id, manager.state)
