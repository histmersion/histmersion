package com.histmersion
package server.data

import domain.kernel.database.Transactor
import util.data.registry.{DataService, OwnerPort, Registry}

import java.util.concurrent.atomic.AtomicReference

final class OwnerComposition[
    Automation <: OwnerPort.Component,
    Catalogue <: OwnerPort.Component,
    Media <: OwnerPort.Component,
    Library <: OwnerPort.Component,
    Research <: OwnerPort.Component,
    Personal <: OwnerPort.Component,
    Data <: OwnerPort.Component,
    Jobs <: OwnerPort.Component,
    Identity <: OwnerPort.Component,
    Log <: OwnerPort.Component,
    Database <: OwnerPort.Component
](
    val automation: Automation,
    val catalogue: Catalogue,
    val media: Media,
    val library: Library,
    val research: Research,
    val personal: Personal,
    val data: Data,
    val jobs: Jobs,
    val identity: Identity,
    val log: Log,
    val database: Database
):
  type Snapshot = (
      (automation.Snapshot, catalogue.Snapshot),
      (
          (media.Snapshot, library.Snapshot),
          (
              (research.Snapshot, personal.Snapshot),
              ((data.Snapshot, jobs.Snapshot), ((identity.Snapshot, log.Snapshot), database.Snapshot))
          )
      )
  )

  type Change = (
      (automation.Change, catalogue.Change),
      (
          (media.Change, library.Change),
          (
              (research.Change, personal.Change),
              ((data.Change, jobs.Change), ((identity.Change, log.Change), database.Change))
          )
      )
  )

  type State = (
      (automation.State, catalogue.State),
      (
          (media.State, library.State),
          ((research.State, personal.State), ((data.State, jobs.State), ((identity.State, log.State), database.State)))
      )
  )

  private def port: OwnerPort[Snapshot, Change, State] = OwnerPort.together(
    OwnerPort.together(automation.port, catalogue.port),
    OwnerPort.together(
      OwnerPort.together(media.port, library.port),
      OwnerPort.together(
        OwnerPort.together(research.port, personal.port),
        OwnerPort.together(
          OwnerPort.together(data.port, jobs.port),
          OwnerPort.together(OwnerPort.together(identity.port, log.port), database.port)
        )
      )
    )
  )

  def registered: Either[OwnerComposition.Conflict, OwnerPort.Registered[Snapshot, Change, State]] =
    for
      registry <- Contributions.registry.left.map(OwnerComposition.Conflict.Declarations(_))
      registered <- OwnerPort
        .registered(registry = registry, port = port)
        .left
        .map(OwnerComposition.Conflict.Adapters(_))
    yield registered

  def service(transactor: Transactor): Either[OwnerComposition.Conflict, DataService[Snapshot, Change]] =
    registered.map(DataService(transactor, _))

  def inMemory(
      state: AtomicReference[DataService.DataState[State]]
  ): Either[OwnerComposition.Conflict, DataService[Snapshot, Change]] =
    registered.map(DataService.InMemory(state, _))

object OwnerComposition:
  enum Conflict derives CanEqual:
    case Declarations(conflict: Registry.Conflict)
    case Adapters(conflict: OwnerPort.Conflict)
