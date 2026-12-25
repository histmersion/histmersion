package com.histmersion
package server

import domain.automation.autopilot.AutoDecisions
import domain.automation.managers.Manager
import domain.automation.workflows.Housework
import domain.kernel.creator.Creator
import domain.kernel.principal.{Principal, SystemRole}
import domain.kernel.problem.Problems
import domain.library.managers.WatchBacklog
import operations.grant.{Authorizer, Grant}

import java.time.Clock
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

import scala.caps.SharedCapability

final class BacklogDrains extends Housework:
  private val waiting = LinkedBlockingQueue[BacklogDrains.Wake]()
  private val pending = AtomicBoolean(false)

  def name: Housework.Name = Housework.Name("ingest-backlog")
  def cadence: Housework.Cadence = Housework.Cadence.EachTick

  def due(facts: Housework.Facts): Housework.Due =
    if facts.drainage != AutoDecisions.Drainage.Working then Housework.Due.Later
    else if pending.get() then Housework.Due.Waits(Housework.Note("the ingest backlog's drain is still running"))
    else Housework.Due.Now

  def run(facts: Housework.Facts): Either[Problems, Housework.Done] =
    if pending.compareAndSet(false, true) then
      val _ = waiting.add(BacklogDrains.Wake.Drain)
      Right(Housework.Done.Enqueued(Housework.Note("ingest backlog drain started")))
    else Right(Housework.Done.Written(Housework.Note("the ingest backlog's drain is still running")))

  def serve(work: BacklogDrains.Work^): Unit =
    while true do next(work)

  def next(work: BacklogDrains.Work^): Unit =
    val _ = waiting.take()
    try work.drained()
    finally pending.set(false)

object BacklogDrains:
  enum Wake derives CanEqual:
    case Drain

  trait Work extends SharedCapability:
    def drained(): Unit

  trait Failures extends SharedCapability:
    def failed(problems: Problems): Unit

  final class Drains(
      backlog: WatchBacklog,
      legal: WatchBacklog.Legal,
      authorizer: Authorizer,
      clock: Clock,
      failures: Failures
  ) extends Work:
    def drained(): Unit =
      authorizer
        .lend(Grant.LibraryWrite, Principal.System(SystemRole.LibraryHousework)) {
          backlog.drain(Manager.Time.at(clock), legal)(using creator)
        }
        .flatten
        .left
        .foreach(failures.failed)

  def creator: Creator = Creator.Automated(
    Creator.Part.Known(Creator.Plugin("library")),
    Creator.Part.Known(Creator.Workflow("ingest-backlog")),
    Creator.Part.Known(Creator.Agent.Code),
    Creator.Part.Known(Creator.Surface.Internal)
  )
