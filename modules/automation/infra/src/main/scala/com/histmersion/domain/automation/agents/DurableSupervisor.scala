package com.histmersion
package domain.automation.agents

import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import util.database.SharedState
import util.nonempty.NonEmptyVector
import util.runtime.{Live, Scope, Serial, Signal, Wakeup}

final class DurableSupervisor(
    engine: Engine^,
    leases: LeaseService,
    owners: RunSupervisor.Owners,
    settings: Live[RunSupervisor.Settings],
    tokens: RunToken.Revocation,
    reporter: DurableWorker.Reporter
)(using Creator)
    extends RunSupervisor:
  import DurableSupervisor.*

  private val phase = SharedState(Phase.Dormant)
  private val held = SharedState(Option.empty[Lease])
  private val commands: SharedState[Vector[Command]] = SharedState(Vector.empty)
  private val wakeup = Wakeup()
  private val ready = Signal[Unit]()
  private val lifecycle = Serial()
  private val mailbox = Serial()

  def lease: Option[Lease] = if phase.get() == Phase.Running then held.get() else None

  def awaken(): Unit = wakeup.signal()

  def start()(using Scope): Either[Problems, Unit] = lifecycle {
    if !phase.compareAndSet(before = Phase.Dormant, after = Phase.Starting) then
      refused(RunSupervisor.Refused.AlreadyStarted)
    else
      val _ = Scope.fork(background())
      ready.await(settings.current.patience).toRight(NonEmptyVector.one(RunSupervisor.Refused.TimedOut))
  }

  def close(): Either[Problems, Unit] = phase.get() match
    case Phase.Closed  => Right(())
    case Phase.Dormant =>
      if phase.compareAndSet(before = Phase.Dormant, after = Phase.Closed) then Right(()) else close()
    case Phase.Starting | Phase.Running | Phase.Paused => request(Action.Close)

  def quiesced[A](work: => Either[Problems, A]): Either[Problems, A] = lifecycle {
    if phase.get() == Phase.Dormant then work
    else
      request(Action.Pause).flatMap { _ =>
        var resumed: Either[Problems, Unit] = Right(())
        val result = try work
        finally
          resumed = request(Action.Resume)
          resumed.left.foreach(reporter.report)
        resumed.flatMap(_ => result)
      }
  }

  private def request(action: Action): Either[Problems, Unit] =
    val queued = mailbox {
      if phase.get() == Phase.Closed then refused(RunSupervisor.Refused.Stopped)
      else
        val reply = Signal[Either[Problems, Unit]]()
        val _ = commands.updateAndGet(_ :+ Command(action, reply))
        wakeup.signal()
        Right(reply)
    }
    queued.flatMap(reply => reply.await(settings.current.patience).getOrElse(refused(RunSupervisor.Refused.TimedOut)))

  private def background(): Unit = Scope.supervisedWith(this) {
    val ttl = new Live[Lease.Ttl]:
      def current: Lease.Ttl = settings.current.ttl
    val grace = new Live[Lease.Keeper.Grace]:
      def current: Lease.Keeper.Grace = settings.current.grace
    val width = new Live[Engine.Width]:
      def current: Engine.Width = settings.current.width
    val worker = DurableWorker(engine, summon[Scope], held, tokens, reporter, grace, width)
    val keeper = Lease.Keeper(leases, owners.fresh, ttl, grace, worker, SharedState(None))
    phase.set(Phase.Running)
    try
      if settings.current.enabled == RunSupervisor.Enabled.On then
        RunSupervisor.contained(keeper.poll()).left.foreach(reporter.report)
      ready.complete(())
      var running = true
      while running do
        running = handled(keeper)
        if running then
          if phase.get() == Phase.Running then
            if settings.current.enabled == RunSupervisor.Enabled.On then
              RunSupervisor.contained(keeper.poll()).left.foreach(reporter.report)
              RunSupervisor.contained(Right(worker.tick())).left.foreach(reporter.report)
            else RunSupervisor.contained(keeper.close()).left.foreach(reporter.report)
          wakeup.await(settings.current.every)
    finally
      val _ = keeper.close().left.foreach(reporter.report)
      mailbox {
        phase.set(Phase.Closed)
        commands
          .getAndSet(Vector.empty)
          .foreach(command => command.reply.complete(refused(RunSupervisor.Refused.Stopped)))
      }
  }

  private def handled(keeper: Lease.Keeper^): Boolean =
    var running = true
    commands.getAndSet(Vector.empty).foreach { command =>
      if !running then command.reply.complete(refused(RunSupervisor.Refused.Stopped))
      else
        command.action match
          case Action.Pause =>
            phase.set(Phase.Paused)
            val result = keeper.close()
            result.left.foreach(reporter.report)
            command.reply.complete(result)
          case Action.Resume =>
            val result =
              if settings.current.enabled == RunSupervisor.Enabled.On then keeper.restored(owners.fresh).map(_ => ())
              else Right(())
            if result.isRight then phase.set(Phase.Running)
            result.left.foreach(reporter.report)
            command.reply.complete(result)
          case Action.Close =>
            phase.set(Phase.Paused)
            val result = keeper.close()
            result.left.foreach(reporter.report)
            command.reply.complete(result)
            running = result.isLeft
    }
    running

  private def refused[A](problem: RunSupervisor.Refused): Either[Problems, A] = Left(NonEmptyVector.one(problem))

object DurableSupervisor:
  private enum Phase derives CanEqual:
    case Dormant, Starting, Running, Paused, Closed

  private enum Action derives CanEqual:
    case Pause, Resume, Close

  final private case class Command(action: Action, reply: Signal[Either[Problems, Unit]])
