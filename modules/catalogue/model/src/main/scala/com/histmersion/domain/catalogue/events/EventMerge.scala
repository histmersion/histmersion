package com.histmersion
package domain.catalogue.events

import domain.catalogue.places.Place
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

object EventMerge:
  final case class Tolerance(km: EventService.Tolerance.Km, years: EventService.Tolerance.Years)

  final case class Stored(
      id: Event.Id,
      kind: Event.Kind,
      timeSpan: Event.TimeSpan,
      point: Option[Place.Point],
      wikidata: Option[Event.Wikidata],
      keys: Set[Event.CatalogueRecord.Key]
  )

  enum Rationale derives CanEqual:
    case Recorded(key: Event.CatalogueRecord.Key)
    case SameWikidata(item: Event.Wikidata)
    case SameKindTimePlace(kind: Event.Kind, as: Event.Id)
    case MergedInRun
    case MergedAcrossCatalogues
    case Fresh
    case Rederived

  enum Placement derives CanEqual:
    case Existing(id: Event.Id, why: Rationale)
    case New(id: Event.Id, why: Rationale)

    def eventId: Event.Id = this match
      case Existing(id, _) => id
      case New(id, _)      => id

  final private case class Fit(score: Fit.Score, years: Fit.Years, km: Fit.Km, id: Event.Id)

  private object Fit:
    type Score = Score.T
    object Score extends Newtype[Double, Pure]:
      private[events] def of(raw: Double): Score = carry(raw)
      private[events] def rawOf(value: Score): Double = unwrap(value)

    type Years = Years.T
    object Years extends Newtype[Double, Pure]:
      private[events] def of(raw: Double): Years = carry(raw)
      private[events] def rawOf(value: Years): Double = unwrap(value)

    type Km = Km.T
    object Km extends Newtype[Double, Pure]:
      private[events] def of(raw: Double): Km = carry(raw)
      private[events] def rawOf(value: Km): Double = unwrap(value)

    given Ordering[Fit] =
      Ordering.by((fit: Fit) =>
        (-Score.rawOf(fit.score), Years.rawOf(fit.years), Km.rawOf(fit.km), Event.Id.rawOf(fit.id))
      )

  final private case class Placed(order: Placed.Order, record: Event.CatalogueRecord, placement: Placement)

  private object Placed:
    type Order = Order.T
    object Order extends Newtype[Int, Pure]:
      private[events] def of(raw: Int): Order = carry(raw)
      given Ordering[Order] = Ordering.by(unwrap)

  private def astronomical(year: Long): Long = if year < 0L then year + 1L else year

  private def outerYears(span: Event.TimeSpan): Option[(Long, Long)] =
    span.outer.map((first, last) => (astronomical(first.rawValue), astronomical(last.rawValue)))

  private[events] def overlaps(
      one: Event.TimeSpan,
      other: Event.TimeSpan,
      years: EventService.Tolerance.Years
  ): Boolean =
    val margin = EventService.Tolerance.Years.rawOf(years)
    (outerYears(one), outerYears(other)) match
      case (Some((a0, a1)), Some((b0, b1))) => a0 - margin <= b1 + margin && b0 - margin <= a1 + margin
      case _                                => false

  private[events] def near(
      one: Option[Place.Point],
      other: Option[Place.Point],
      km: EventService.Tolerance.Km
  ): Boolean =
    (one, other) match
      case (Some(a), Some(b)) =>
        Event.FindingRef.Km.rawOf(Geodesy.distance(from = a, to = b)) <= EventService.Tolerance.Km.rawOf(km)
      case _ => false

  private def sameKind(one: Event.Kind, other: Event.Kind): Boolean =
    EventTaxonomy.canonical(one) == EventTaxonomy.canonical(other)

  private def fit(record: Event.CatalogueRecord, span: Event.TimeSpan, point: Option[Place.Point], id: Event.Id): Fit =
    val (score, years) = (outerYears(record.timeSpan), outerYears(span)) match
      case (Some((a0, a1)), Some((b0, b1))) =>
        val inter = (a1.min(b1) - a0.max(b0) + 1L).max(0L).toDouble
        val union = (a1.max(b1) - a0.min(b0) + 1L).toDouble
        (inter / union, math.abs((a0 + a1) / 2.0 - (b0 + b1) / 2.0))
      case _ => (0.0, Double.PositiveInfinity)
    val km = (record.point, point) match
      case (Some(a), Some(b)) => Event.FindingRef.Km.rawOf(Geodesy.distance(from = a, to = b))
      case _                  => Double.PositiveInfinity
    Fit(score = Fit.Score.of(score), years = Fit.Years.of(years), km = Fit.Km.of(km), id = id)

  def place(
      records: Vector[Event.CatalogueRecord],
      stored: Vector[Stored],
      tolerance: Tolerance
  ): Vector[(Event.CatalogueRecord, Placement)] =
    val byKey: Map[Event.CatalogueRecord.Key, Event.Id] =
      stored
        .flatMap(event => event.keys.toVector.map(_ -> event.id))
        .groupMap(_._1)(_._2)
        .view
        .mapValues(_.minBy(Event.Id.rawOf))
        .toMap
    val byWikidata: Map[Event.Wikidata, Vector[Stored]] =
      stored.flatMap(event => event.wikidata.map(_ -> event)).groupMap(_._1)(_._2)

    def ofStored(record: Event.CatalogueRecord)(event: Stored): Fit = fit(record, event.timeSpan, event.point, event.id)

    def storedMatch(record: Event.CatalogueRecord): Option[Placement] =
      byKey
        .get(record.key)
        .map(Placement.Existing(_, Rationale.Recorded(record.key)))
        .orElse(
          record.wikidata.flatMap { item =>
            byWikidata
              .get(item)
              .flatMap(_.minByOption(ofStored(record)))
              .map(event => Placement.Existing(event.id, Rationale.SameWikidata(item)))
          }
        )
        .orElse(
          stored
            .filter(event =>
              !event.keys.exists(_.provider == record.provider) && sameKind(one = event.kind, other = record.kind) &&
                overlaps(one = event.timeSpan, other = record.timeSpan, tolerance.years) &&
                near(one = event.point, other = record.point, tolerance.km)
            )
            .minByOption(ofStored(record))
            .map(event =>
              Placement.Existing(
                event.id,
                Rationale.SameKindTimePlace(EventTaxonomy.canonical(record.kind), event.id)
              )
            )
        )

    def runMatch(record: Event.CatalogueRecord, prior: Vector[Placed]): Option[Placement] =
      def pick(rule: Event.CatalogueRecord => Boolean): Option[Placement] =
        prior
          .filter(placed => rule(placed.record))
          .minByOption(placed => fit(record, placed.record.timeSpan, placed.record.point, placed.placement.eventId))
          .map(_.placement)
      pick(other => other.key == record.key)
        .orElse(pick(other => other.wikidata.isDefined && other.wikidata == record.wikidata))
        .orElse(
          pick(other =>
            other.provider != record.provider && other.group.isDefined && other.group == record.group &&
              sameKind(one = other.kind, other = record.kind) && overlaps(
                one = other.timeSpan,
                other = record.timeSpan,
                tolerance.years
              )
          )
        )
        .orElse(
          pick(other =>
            other.provider != record.provider && sameKind(one = other.kind, other = record.kind) &&
              overlaps(one = other.timeSpan, other = record.timeSpan, tolerance.years) &&
              near(one = other.point, other = record.point, tolerance.km)
          )
        )
        .map {
          case Placement.Existing(id, _) => Placement.Existing(id, Rationale.MergedInRun)
          case Placement.New(id, _)      => Placement.New(id, Rationale.MergedAcrossCatalogues)
        }

    val order = records.zipWithIndex.sortBy((record, index) =>
      (Event.Catalogue.rawOf(record.provider), Event.CatalogueRecord.ProviderId.rawOf(record.providerId), index)
    )

    @tailrec
    def loop(rest: List[(Event.CatalogueRecord, Int)], done: Vector[Placed]): Vector[Placed] =
      rest match
        case Nil                     => done
        case (record, index) :: tail =>
          val placement = storedMatch(record)
            .orElse(runMatch(record, done))
            .getOrElse(Placement.New(record.eventId, Rationale.Fresh))
          loop(tail, done :+ Placed(Placed.Order.of(index), record, placement))

    loop(order.toList, Vector.empty).sortBy(_.order).map(placed => placed.record -> placed.placement)
