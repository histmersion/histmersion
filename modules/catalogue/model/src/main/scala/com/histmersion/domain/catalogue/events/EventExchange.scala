package com.histmersion
package domain.catalogue.events

import domain.catalogue.places.CatalogueState
import domain.catalogue.places.Place
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.data.exchange.{Bundle, Carried, Fingerprint, Kind}
import util.database.SharedState
import util.identity.Record
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import scala.annotation.tailrec

trait EventExchange:
  def removed(uid: Id[Record])(using WriteTx): Either[Problems, Unit]
  def imported(values: Vector[EventExchange.Recorded], at: Bundle.Time)(using WriteTx): Either[Problems, Unit]
  def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], Event.Id]]
  def uid(id: Event.Id)(using ReadTx): Either[Problems, Option[Id[Record]]]
  def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[EventExchange.Recorded]]

object EventExchange:
  enum Match derives CanEqual:
    case Same, Different

  enum Choice derives CanEqual:
    case Local, Incoming

  final case class Recorded(
      event: Event,
      mark: Carried.Mark,
      parentUid: Option[Id[Record]],
      datings: Vector[Event.Dating],
      edges: Vector[(Event.Edge, Id[Record])],
      participants: Vector[Event.Participant]
  ):
    def equivalent(other: Recorded, geometry: Place.Geometry.Equality): Either[Problems, Match] =
      geometry
        .same(
          one = event.geometry.map(Place.Geometry.lift.carried(_)),
          other = other.event.geometry.map(Place.Geometry.lift.carried(_))
        )
        .map { same =>
          if event.timeSpan == other.event.timeSpan && same && event.placeId == other.event.placeId then Match.Same
          else Match.Different
        }

    def matches(other: Recorded, geometry: Place.Geometry.Equality): Either[Problems, Match] =
      val label = Fingerprint.of(Fingerprint.Text.lift.carried(event.label))
      val left = event.timeSpan
      val right = other.event.timeSpan
      val overlap = left.notBefore
        .orElse(left.beginBy)
        .zip(right.notAfter.orElse(right.endFrom))
        .forall((start, end) => !start.follows(end)) &&
        right.notBefore
          .orElse(right.beginBy)
          .zip(left.notAfter.orElse(left.endFrom))
          .forall((start, end) => !start.follows(end))
      val place = (event.placeId, other.event.placeId, event.geometry, other.event.geometry) match
        case (Some(a), Some(b), _, _) => Right(a == b)
        case (None, None, a, b)       =>
          geometry.same(one = a.map(Place.Geometry.lift.carried(_)), other = b.map(Place.Geometry.lift.carried(_)))
        case _ => Right(false)
      place.map { same =>
        if label.nonEmpty && label == Fingerprint.of(
            Fingerprint.Text.lift.carried(other.event.label)
          ) && overlap && same
        then Match.Same
        else Match.Different
      }

    def chosen(other: Recorded, choice: Choice): Recorded = choice match
      case Choice.Local    => this
      case Choice.Incoming => other.modify(_.mark).setTo(mark).modify(_.event.id).setTo(event.id).folded(this)

    def folded(other: Recorded): Recorded =
      val stated =
        if event.central.nonEmpty || event.plusMinus.nonEmpty || event.datingMethod.nonEmpty then event else other.event
      this
        .modify(_.event.description)
        .setTo(event.description.orElse(other.event.description))
        .modify(_.event.citekey)
        .setTo(event.citekey.orElse(other.event.citekey))
        .modify(_.event.parentId)
        .setTo(event.parentId.orElse(other.event.parentId))
        .modify(_.event.catalogue)
        .setTo(event.catalogue.orElse(other.event.catalogue))
        .modify(_.event.wikidata)
        .setTo(event.wikidata.orElse(other.event.wikidata))
        .modify(_.event.names)
        .setTo((event.names ++ other.event.names).distinct)
        .modify(_.event.central)
        .setTo(stated.central)
        .modify(_.event.plusMinus)
        .setTo(stated.plusMinus)
        .modify(_.event.datingMethod)
        .setTo(stated.datingMethod)
        .modify(_.parentUid)
        .setTo(parentUid.orElse(other.parentUid))
        .modify(_.datings)
        .setTo(
          (datings ++ other.datings.filterNot(value => datings.exists(_.citekey == value.citekey)))
            .map(_.modify(_.eventId).setTo(event.id))
            .sortBy(value => Bundle.Cursor.lift.carried(value.citekey))(using Bundle.Cursor.codepoint)
        )
        .modify(_.participants)
        .setTo(
          (participants ++ other.participants.filterNot(value =>
            participants.exists(kept => kept.actor == value.actor && kept.role == value.role)
          ))
            .map(_.modify(_.eventId).setTo(event.id))
            .sortBy(value => (Bundle.Cursor.lift.carried(value.actor), Bundle.Cursor.lift.carried(value.role)))(using
              Ordering.Tuple2(using Bundle.Cursor.codepoint, Bundle.Cursor.codepoint)
            )
        )
        .modify(_.edges)
        .setTo(
          (edges ++ other.edges
            .filterNot(value => edges.exists(kept => kept._2 == value._2 && kept._1.kind == value._1.kind)))
            .map((edge, uid) => edge.modify(_.srcId).setTo(event.id) -> uid)
            .sortBy((edge, uid) => (uid.toString, Bundle.Cursor.lift.carried(edge.kind)))(using
              Ordering.Tuple2(using Ordering.String, Bundle.Cursor.codepoint)
            )
        )

  trait Repository extends EventExchange

  def apply(repository: Repository): EventExchange = new EventExchange:
    def removed(uid: Id[Record])(using WriteTx): Either[Problems, Unit] = repository.removed(uid)
    def imported(values: Vector[Recorded], at: Bundle.Time)(using WriteTx): Either[Problems, Unit] =
      repository.imported(values, at)
    def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], Event.Id]] =
      repository.labels(uids)
    def uid(id: Event.Id)(using ReadTx): Either[Problems, Option[Id[Record]]] = repository.uid(id)
    def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Recorded]] = repository.records(scope, after, size)

  final class InMemory(state: SharedState[CatalogueState]) extends EventExchange:
    def removed(uid: Id[Record])(using WriteTx): Either[Problems, Unit] = state.joined {
      val _ = CatalogueState.updated(state) { current =>
        current.eventUids.find(_._2 == uid).fold(current)((id, _) => EventService.deleted(current, id))
      }
      Right(())
    }

    def imported(values: Vector[Recorded], at: Bundle.Time)(using WriteTx): Either[Problems, Unit] = state.joined {
      val _ = CatalogueState.updated(state) { stored =>
        @tailrec def followed(rest: List[Recorded], kept: CatalogueState): CatalogueState = rest match
          case Nil           => kept
          case value :: tail =>
            val moved = kept.eventUids.collectFirst {
              case (from, uid) if uid == value.mark.uid && from != value.event.id && kept.events.contains(from) => from
            }
            followed(
              tail,
              moved.fold(kept)(from =>
                EventService.renamed(kept, fromId = from, to = value.event.id, mark => mark, Some(at))
              )
            )
        val current = followed(values.toList, stored)
        val ids = values.map(_.event.id).toSet
        val uids = current.eventUids ++ values.map(value => value.event.id -> value.mark.uid)
        val labels = uids.map(_.swap)
        current
          .modify(_.events)
          .using(_ ++ values.map { value =>
            val previous = current.events.get(value.event.id)
            value.event.id -> value.event
              .modify(_.parentId)
              .setTo(value.parentUid.flatMap(labels.get))
              .modify(_.creator)
              .setTo(previous.flatMap(_.creator).orElse(Some(value.mark.creator)))
              .modify(_.createdAt)
              .setTo(previous.flatMap(_.createdAt).orElse(value.event.createdAt))
          })
          .modify(_.eventUids)
          .setTo(uids)
          .modify(_.eventMarks)
          .using(_ ++ values.map { value =>
            value.event.id -> current.eventMarks
              .get(value.event.id)
              .fold(value.mark)(previous => value.mark.modify(_.creator).setTo(previous.creator))
          })
          .modify(_.eventDatings)
          .using(_.filterNot(value => ids(value.eventId)) ++ values.flatMap(_.datings))
          .modify(_.eventEdges)
          .using(_.filterNot(value => ids(value.srcId)) ++ values.flatMap(_.edges).flatMap { (edge, uid) =>
            labels.get(uid).map(id => edge.modify(_.dstId).setTo(id))
          })
          .modify(_.eventParticipants)
          .using(_.filterNot(value => ids(value.eventId)) ++ values.flatMap(_.participants))
      }
      Right(())
    }

    def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], Event.Id]] =
      val current = state.get()
      Right(
        current.eventUids.toVector
          .filter((id, uid) => current.events.contains(id) && uids(uid))
          .map((id, uid) => uid -> id)
          .toMap
      )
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
