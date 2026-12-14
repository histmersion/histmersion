package com.histmersion
package domain.library.findings.exchange

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.geo.{Latitude, Longitude}
import domain.library.Citekey
import domain.library.findings.Finding as LibraryFinding
import kernel.Newtype
import util.data.exchange.{Bundle, Fingerprint, Span}
import util.identity.{Origin, Record}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec
import scala.math.{atan2, cos, sin, sqrt, toRadians}

final case class Finding(
    uid: Id[Record],
    origin: Id[Origin],
    sourceUid: Id[Record],
    id: LibraryFinding.Id,
    claim: LibraryFinding.Claim,
    region: Option[LibraryFinding.Region],
    lon: Option[Longitude],
    lat: Option[Latitude],
    period: Option[Span],
    periodName: Option[LibraryFinding.PeriodName],
    tags: Vector[LibraryFinding.Tag],
    confidence: Option[LibraryFinding.Confidence],
    significance: Option[LibraryFinding.Significance],
    updatedAt: Bundle.Time,
    creator: Creator
):
  def folded(incoming: Finding): Finding =
    val span = period.zip(incoming.period).map((a, b) => a.narrower(b)).orElse(period).orElse(incoming.period)
    val point = if lon.isDefined && lat.isDefined then (lon, lat) else (incoming.lon, incoming.lat)
    val sureness = confidence
      .zip(incoming.confidence)
      .map((a, b) => if a.ordinal > b.ordinal then a else b)
      .orElse(confidence)
      .orElse(incoming.confidence)
    this
      .modify(_.region)
      .setTo(region.flatMap(Finding.region).orElse(incoming.region.flatMap(Finding.region)))
      .modify(_.lon)
      .setTo(point._1)
      .modify(_.lat)
      .setTo(point._2)
      .modify(_.period)
      .setTo(span)
      .modify(_.periodName)
      .setTo(if span == period then periodName.orElse(incoming.periodName) else incoming.periodName.orElse(periodName))
      .modify(_.tags)
      .setTo(
        Fingerprint.Text
          .tags(
            left = tags.map(Fingerprint.Text.lift.carried(_)),
            right = incoming.tags.map(Fingerprint.Text.lift.carried(_))
          )
          .map(LibraryFinding.Tag.lift.carried(_))
      )
      .modify(_.confidence)
      .setTo(sureness)
      .modify(_.significance)
      .setTo(significance.orElse(incoming.significance))

  def renamed(from: Citekey, to: Citekey): Finding =
    id.renamed(from = from, to = to).fold(this)(next => this.modify(_.id).setTo(next))

object Finding:
  final case class Settings(withinKm: Km, nearAtLeast: Similarity)

  enum Match:
    case Same(incoming: Finding, local: Finding)
    case Near(incoming: Finding, local: Finding, similarity: Similarity)
    case Unmatched(incoming: Finding)

  type Km = Km.T
  object Km extends Newtype[Double, Pure]:
    private[Finding] def within(distance: Km, limit: Km): Boolean = unwrap(distance) <= unwrap(limit)
    private[Finding] def between(aLon: Longitude, aLat: Latitude, bLon: Longitude, bLat: Latitude): Km =
      val x: Km = lift.carried(aLon)
      val y: Km = lift.carried(aLat)
      val u: Km = lift.carried(bLon)
      val v: Km = lift.carried(bLat)
      val first = toRadians(unwrap(y))
      val last = toRadians(unwrap(v))
      val halfLat = sin((last - first) / 2.0)
      val halfLon = sin(toRadians(unwrap(u) - unwrap(x)) / 2.0)
      val square = (halfLat * halfLat + cos(first) * cos(last) * halfLon * halfLon).max(0.0).min(1.0)
      carry(6371.0 * 2.0 * atan2(sqrt(square), sqrt(1.0 - square)))

  type Similarity = Similarity.T
  object Similarity extends Newtype[Double, Pure]:
    private[Finding] def of(left: Set[Fingerprint.Text], right: Set[Fingerprint.Text]): Similarity =
      carry(if left.isEmpty && right.isEmpty then 1.0 else left.intersect(right).size.toDouble / left.union(right).size)
    private[Finding] def accepts(score: Similarity, limit: Similarity): Boolean = unwrap(score) >= unwrap(limit)
    private[Finding] def descending: Ordering[Similarity] = Ordering.by(value => -unwrap(value))

  private def region(value: LibraryFinding.Region): Option[LibraryFinding.Region] =
    Fingerprint.Text.present(Fingerprint.Text.lift.carried(value)).map(LibraryFinding.Region.lift.carried(_))

  private def words(finding: Finding): Set[Fingerprint.Text] =
    Fingerprint.Text.significant(Fingerprint.Text.lift.carried(finding.claim))

  private def overlap(left: Finding, right: Finding): Boolean =
    left.period.zip(right.period).forall((a, b) => a.overlaps(b) == Span.Overlap.Yes)

  private def samePlace(left: Finding, right: Finding, limit: Km): Boolean =
    val points = for
      x <- left.lon
      y <- left.lat
      u <- right.lon
      v <- right.lat
    yield Km.within(distance = Km.between(aLon = x, aLat = y, bLon = u, bLat = v), limit = limit)
    val regions = left.region
      .flatMap(region)
      .zip(right.region.flatMap(region))
      .map((a, b) =>
        Fingerprint.of(Fingerprint.Text.lift.carried(a)) == Fingerprint.of(Fingerprint.Text.lift.carried(b))
      )
    points.orElse(regions).forall(identity) || points.contains(true) || regions.contains(true)

  private def ordered(rows: Vector[Finding]): Vector[Finding] = rows.sortWith { (a, b) =>
    val rank = summon[Ordering[LibraryFinding.Id]].compare(a.id, b.id)
    rank < 0 || (rank == 0 && a.uid.precedes(b.uid))
  }

  def matches(local: Vector[Finding], incoming: Vector[Finding], settings: Settings): Vector[Match] =
    val left = ordered(local)
    val right = ordered(incoming)
    @tailrec def same(
        rest: List[Finding],
        taken: Set[Id[Record]],
        done: Map[Id[Record], Finding]
    ): Map[Id[Record], Finding] = rest match
      case Nil          => done
      case head :: tail =>
        left.find(candidate =>
          !taken(candidate.uid) && words(head).nonEmpty && words(head) == words(candidate) && overlap(
            left = candidate,
            right = head
          ) && samePlace(left = candidate, right = head, settings.withinKm)
        ) match
          case Some(found) => same(tail, taken + found.uid, done.updated(head.uid, found))
          case None        => same(tail, taken, done)
    val paired = same(right.toList, Set.empty, Map.empty)
    @tailrec def near(
        rest: List[Finding],
        taken: Set[Id[Record]],
        done: Map[Id[Record], (Finding, Similarity)]
    ): Map[Id[Record], (Finding, Similarity)] = rest match
      case Nil          => done
      case head :: tail =>
        val candidates = left
          .filterNot(candidate => taken(candidate.uid))
          .filter(candidate =>
            candidate.period.isDefined && head.period.isDefined && overlap(left = candidate, right = head)
          )
          .map(candidate => candidate -> Similarity.of(left = words(candidate), right = words(head)))
          .filter((_, score) => Similarity.accepts(score = score, limit = settings.nearAtLeast))
          .sortWith { (a, b) =>
            val score = Similarity.descending.compare(a._2, b._2)
            val label = summon[Ordering[LibraryFinding.Id]].compare(a._1.id, b._1.id)
            score < 0 || (score == 0 && (label < 0 || label == 0 && a._1.uid.precedes(b._1.uid)))
          }
        candidates.headOption match
          case Some((found, score)) => near(tail, taken + found.uid, done.updated(head.uid, found -> score))
          case None                 => near(tail, taken, done)
    val close = near(right.filterNot(row => paired.contains(row.uid)).toList, paired.values.map(_.uid).toSet, Map.empty)
    right.map(row =>
      paired
        .get(row.uid)
        .map(found => Match.Same(incoming = row, local = found))
        .orElse(close.get(row.uid).map((found, score) => Match.Near(incoming = row, local = found, score)))
        .getOrElse(Match.Unmatched(row))
    )
