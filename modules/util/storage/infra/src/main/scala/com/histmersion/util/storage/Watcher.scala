package com.histmersion.util.storage

import com.histmersion.util.runtime.Scope
import java.time.Duration
import java.util.concurrent.atomic.AtomicReference
import scala.caps.SharedCapability

final class Watcher(files: Files, key: Key) extends SharedCapability:
  import Watcher.*

  def seen: Option[Seen] =
    if !files.exists(key) then Some(Seen.Missing)
    else files.read(key).toOption.map(Seen.Holding(_))

  def watch(period: Duration)(changed: () => Unit)(using Scope): Unit =
    val state = AtomicReference(started(seen.getOrElse(Seen.Missing)))
    Scope.every(period) {
      seen.foreach { now =>
        val (next, outcome) = step(state.get(), now)
        state.set(next)
        if outcome == Step.Changed then changed()
      }
    }

object Watcher:
  enum Seen:
    case Missing
    case Holding(content: Content)

  object Seen:
    extension (one: Seen)
      def same(other: Seen): Boolean = (one, other) match
        case (Missing, Missing)                => true
        case (Holding(first), Holding(second)) => first.sameAs(second)
        case _                                 => false

  final case class State(settled: Seen, pending: Option[Seen])

  enum Step derives CanEqual:
    case Quiet, Changed

  def started(now: Seen): State = State(settled = now, pending = None)

  def step(state: State, now: Seen): (State, Step) =
    if now.same(state.settled) then (State(state.settled, None), Step.Quiet)
    else if state.pending.exists(_.same(now)) then (State(now, None), Step.Changed)
    else (State(state.settled, Some(now)), Step.Quiet)
