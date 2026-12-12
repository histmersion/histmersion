package com.histmersion
package util.log

import domain.kernel.entity.IdSource

import scala.caps.SharedCapability

final class Tracing(recorder: Event.Recorder, ids: IdSource) extends SharedCapability:
  private val current = ThreadLocal.withInitial[Option[Tracing.Span]](() => None)

  def opened(label: Option[Trace.Label], actor: Event.Actor): Tracing.Span =
    Tracing.Span(trace = Trace.minted(ids, label), actor = actor)

  def span: Option[Tracing.Span] = current.get()

  def within[A](span: Tracing.Span)(work: => A): A =
    val before = current.get()
    current.set(Some(span))
    try work
    finally current.set(before)

  def record(subjects: Vector[Event.Subject], what: Event.What): Unit =
    span.foreach(found => recorder.record(found.trace, found.actor, subjects, what))

  def recorded(span: Tracing.Span, subjects: Vector[Event.Subject], what: Event.What): Unit =
    recorder.record(span.trace, span.actor, subjects, what)

object Tracing:
  final case class Span(trace: Trace, actor: Event.Actor) derives CanEqual
