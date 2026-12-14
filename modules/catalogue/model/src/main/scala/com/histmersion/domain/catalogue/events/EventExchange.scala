package com.histmersion
package domain.catalogue.events

import domain.catalogue.places.CatalogueState
import domain.kernel.database.ReadTx
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.data.exchange.{Bundle, Carried, Kind}
import util.identity.Record
import util.nonempty.NonEmptyVector

import java.util.concurrent.atomic.AtomicReference

trait EventExchange:
  def uid(id: Event.Id)(using ReadTx): Either[Problems, Option[Id[Record]]]
  def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[EventExchange.Recorded]]

object EventExchange:
  final case class Recorded(
      event: Event,
      mark: Carried.Mark,
      parentUid: Option[Id[Record]],
      datings: Vector[Event.Dating],
      edges: Vector[(Event.Edge, Id[Record])],
      participants: Vector[Event.Participant]
  )

  trait Repository extends EventExchange

  def apply(repository: Repository): EventExchange = new EventExchange:
    def uid(id: Event.Id)(using ReadTx): Either[Problems, Option[Id[Record]]] = repository.uid(id)
    def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Recorded]] = repository.records(scope, after, size)

  final class InMemory(state: AtomicReference[CatalogueState]) extends EventExchange:
    def uid(id: Event.Id)(using ReadTx): Either[Problems, Option[Id[Record]]] = Right(state.get().eventUids.get(id))
    def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Recorded]] =
      val current = state.get()
      if current.events.keys.exists(id => !current.eventMarks.contains(id)) then
        Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Event.entry, Bundle.File.Lines(1))))
      else
        val selected = current.events.values.toVector
          .flatMap { event =>
            current.eventMarks
              .get(event.id)
              .filter(mark =>
                after.forall(_.precedes(mark.uid)) && Bundle.Time.newer(mark, mark.updated, scope.since).nonEmpty
              )
              .map { mark =>
                Recorded(
                  event,
                  mark,
                  event.parentId.flatMap(current.eventUids.get),
                  current.eventDatings
                    .filter(_.eventId == event.id)
                    .sortBy(dating => Bundle.Cursor.lift.carried(dating.citekey))(using Bundle.Cursor.codepoint),
                  current.eventEdges
                    .filter(_.srcId == event.id)
                    .flatMap(edge => current.eventUids.get(edge.dstId).map(edge -> _))
                    .sortWith { (a, b) =>
                      if a._2 != b._2 then a._2.precedes(b._2)
                      else
                        Bundle.Cursor.codepoint
                          .lt(Bundle.Cursor.lift.carried(a._1.kind), Bundle.Cursor.lift.carried(b._1.kind))
                    },
                  current.eventParticipants
                    .filter(_.eventId == event.id)
                    .sortBy(value => (Bundle.Cursor.lift.carried(value.actor), Bundle.Cursor.lift.carried(value.role)))(
                      using Ordering.Tuple2(using Bundle.Cursor.codepoint, Bundle.Cursor.codepoint)
                    )
                )
              }
          }
          .sortWith((a, b) => a.mark.uid.precedes(b.mark.uid))
        Right(Bundle.PageSize.first(size, selected))
