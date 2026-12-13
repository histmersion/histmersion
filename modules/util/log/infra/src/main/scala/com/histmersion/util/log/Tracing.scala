package com.histmersion
package util.log

import domain.kernel.entity.IdSource
import util.log.LogService.Event

final class Tracing(ids: IdSource):
  private val current = ThreadLocal.withInitial[Option[Tracing.Span]](() => None)

  def opened(label: Option[Trace.Label], actor: Event.Actor): Tracing.Span =
    Tracing.Span(trace = Trace.minted(ids, label), actor = actor)

  def span: Option[Tracing.Span] = current.get()

  def within[A](span: Tracing.Span)(work: => A): A =
    val before = current.get()
    current.set(Some(span))
    try work
    finally current.set(before)

object Tracing:
  final case class Span(trace: Trace, actor: Event.Actor) derives CanEqual:
    def record(recorder: Event.Recorder^, subjects: Vector[Event.Subject], what: Event.What): Unit =
      recorder.record(trace, actor, subjects, what)
