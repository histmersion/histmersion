package com.histmersion
package domain.library.findings

import domain.catalogue.places.{FindingPlaces, Place}
import domain.kernel.creator.Creator
import domain.kernel.database.ReadTx
import domain.kernel.entity.Id
import domain.kernel.entity.Id as Entity
import domain.kernel.geo.LatLon
import domain.kernel.problem.Problems
import domain.kernel.time.Period
import domain.library.Citekey
import kernel.Newtype
import util.data.exchange.{Fingerprint, Span}
import util.identity.{Origin, Record}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.{Greater, Interval}

import java.time.Instant
import java.time.temporal.ChronoUnit

import scala.annotation.tailrec
import scala.math.{atan2, cos, pow, sin, sqrt, toRadians}

final case class Finding(
    id: Finding.Id,
    uid: Id[Record],
    citekey: Citekey,
    claim: Finding.Claim,
    region: Option[Finding.Region],
    point: Option[LatLon],
    period: Option[Period],
    periodName: Option[Finding.PeriodName],
    tags: Vector[Finding.Tag],
    confidence: Option[Finding.Confidence],
    significance: Option[Finding.Significance],
    creator: Creator,
    created: Option[Finding.Time],
    updated: Finding.Time,
    origin: Id[Origin]
):
  def placement: FindingPlaces.Finding = FindingPlaces.Finding(
    id = FindingPlaces.Finding.Id.lift.carried(id),
    name = region.map(Place.Name.Value.lift.carried(_)),
    period = period.map(span => Place.Period(start = Some(span.start), end = Some(span.end))),
    point = point.map(at =>
      Place.Point(lat = Place.Lat.lift.carried(at.latitude), lon = Place.Lon.lift.carried(at.longitude))
    )
  )

  def samePlace(other: Finding, within: Finding.Kilometres): Finding.Threshold =
    val points = point
      .zip(other.point)
      .map((a, b) => Finding.Kilometres.between(left = a, right = b).within(within) == Finding.Threshold.Met)
    val regions = region
      .map(Fingerprint.Text.lift.carried(_))
      .flatMap(Fingerprint.Text.present)
      .zip(other.region.map(Fingerprint.Text.lift.carried(_)).flatMap(Fingerprint.Text.present))
      .map((a, b) => Fingerprint.of(a) == Fingerprint.of(b))
    if points.orElse(regions).forall(identity) || points.contains(true) || regions.contains(true) then
      Finding.Threshold.Met
    else Finding.Threshold.Missed

  def folded(right: Finding): Finding =
    val span = period
      .zip(right.period)
      .map { (a, b) =>
        if b.end.signed - b.start.signed < a.end.signed - a.start.signed then b else a
      }
      .orElse(period)
      .orElse(right.period)
    val cautious = confidence
      .zip(right.confidence)
      .map { (a, b) =>
        if b.ordinal > a.ordinal then b else a
      }
      .orElse(confidence)
      .orElse(right.confidence)
    this
      .modify(_.region)
      .setTo(
        region
          .map(Fingerprint.Text.lift.carried(_))
          .flatMap(Fingerprint.Text.present)
          .orElse(right.region.map(Fingerprint.Text.lift.carried(_)).flatMap(Fingerprint.Text.present))
          .map(Finding.Region.lift.carried(_))
      )
      .modify(_.point)
      .setTo(point.orElse(right.point))
      .modify(_.period)
      .setTo(span)
      .modify(_.periodName)
      .setTo(if span == period then periodName.orElse(right.periodName) else right.periodName.orElse(periodName))
      .modify(_.tags)
      .setTo(
        Fingerprint.Text
          .tags(
            left = tags.map(Fingerprint.Text.lift.carried(_)),
            right = right.tags.map(Fingerprint.Text.lift.carried(_))
          )
          .map(Finding.Tag.lift.carried(_))
      )
      .modify(_.confidence)
      .setTo(cautious)
      .modify(_.significance)
      .setTo(significance.orElse(right.significance))

object Finding:
  enum Threshold derives CanEqual:
    case Met, Missed

  enum Match:
    case Same(right: Finding, left: Finding)
    case Near(right: Finding, left: Finding, jaccard: Similarity)
    case Unmatched(right: Finding)

  type Similarity = Similarity.T
  object Similarity extends Newtype[Double, Interval.Closed[0.0, 1.0]]:
    def of(left: Set[Fingerprint.Text], right: Set[Fingerprint.Text]): Similarity =
      val union = left.union(right)
      refine(if union.isEmpty then 1.0 else left.intersect(right).size.toDouble / union.size.toDouble)
        .fold(refusal => throw IllegalStateException(refusal.toString), identity)
    extension (value: Similarity)
      def atLeast(limit: Similarity): Threshold =
        if unwrap(value) >= unwrap(limit) then Threshold.Met else Threshold.Missed
    def descending: Ordering[Similarity] = Ordering.by[Similarity, Double](unwrap).reverse

  type Kilometres = Kilometres.T
  object Kilometres extends Newtype[Double, Pure]:
    def between(left: LatLon, right: LatLon): Kilometres =
      val a = toRadians(unwrap(lift.carried(left.latitude)))
      val b = toRadians(unwrap(lift.carried(right.latitude)))
      val longitude = toRadians(unwrap(lift.carried(right.longitude)) - unwrap(lift.carried(left.longitude)))
      val square =
        pow(sin((b - a) / 2.0), 2.0) + cos(a) * cos(b) * pow(sin(longitude / 2.0), 2.0)
      val bounded = square.max(0.0).min(1.0)
      carry(6371.0 * 2.0 * atan2(sqrt(bounded), sqrt(1.0 - bounded)))
    extension (value: Kilometres)
      def within(limit: Kilometres): Threshold =
        if unwrap(value) <= unwrap(limit) then Threshold.Met else Threshold.Missed

  def matches(
      left: Vector[Finding],
      right: Vector[Finding],
      within: Kilometres,
      near: Fingerprint.Similarity
  ): Vector[Match] =
    def ordered(values: Vector[Finding]): Vector[Finding] = values.sortWith { (a, b) =>
      val label = summon[Ordering[Id]].compare(a.id, b.id)
      label < 0 || (label == 0 && a.uid.precedes(b.uid))
    }
    val locals = ordered(left)
    val incoming = ordered(right)
    def words(finding: Finding): Set[Fingerprint.Text] =
      Fingerprint.Text.significant(Fingerprint.Text.lift.carried(finding.claim))
    def overlap(a: Finding, b: Finding): Boolean =
      a.period.zip(b.period).forall((x, y) => Span.of(x).overlaps(Span.of(y)) == Span.Overlap.Yes)
    @tailrec def pairSame(
        rest: List[Finding],
        found: Map[Entity[Record], Finding],
        taken: Set[Entity[Record]]
    ): (Map[Entity[Record], Finding], Set[Entity[Record]]) = rest match
      case Nil             => (found, taken)
      case offered :: tail =>
        locals.find(kept =>
          !taken(kept.uid) && words(offered).nonEmpty && words(kept) == words(offered) &&
            overlap(a = kept, b = offered) && kept.samePlace(offered, within) == Threshold.Met
        ) match
          case Some(kept) => pairSame(tail, found.updated(offered.uid, kept), taken + kept.uid)
          case None       => pairSame(tail, found, taken)
    val same = pairSame(incoming.toList, Map.empty, Set.empty)
    @tailrec def pairNear(
        rest: List[Finding],
        found: Map[Entity[Record], (Finding, Similarity)],
        taken: Set[Entity[Record]]
    ): Map[Entity[Record], (Finding, Similarity)] = rest match
      case Nil             => found
      case offered :: tail =>
        val selected = locals
          .filterNot(value => taken(value.uid))
          .filter(kept => kept.period.nonEmpty && offered.period.nonEmpty && overlap(a = kept, b = offered))
          .map(kept => kept -> Similarity.of(left = words(kept), right = words(offered)))
          .filter((_, score) =>
            summon[Ordering[Fingerprint.Similarity]].gteq(Fingerprint.Similarity.lift.carried(score), near)
          )
          .sortBy((kept, score) => (score, kept.id))(using
            Ordering.Tuple2(using Similarity.descending, summon[Ordering[Id]])
          )
          .headOption
        selected match
          case Some((kept, score)) => pairNear(tail, found.updated(offered.uid, (kept, score)), taken + kept.uid)
          case None                => pairNear(tail, found, taken)
    val close = pairNear(incoming.filterNot(value => same._1.contains(value.uid)).toList, Map.empty, same._2)
    incoming.map(offered =>
      same._1
        .get(offered.uid)
        .map(kept => Match.Same(right = offered, left = kept))
        .orElse(
          close.get(offered.uid).map((kept, score) => Match.Near(right = offered, left = kept, jaccard = score))
        )
        .getOrElse(Match.Unmatched(offered))
    )

  type Id = Id.T
  object Id extends Newtype[String, Pure]:
    private[findings] def at(citekey: Citekey, ordinal: Int): Id = carry(s"$citekey#$ordinal")

    def prefix(citekey: Citekey): Prefix = Prefix.of(citekey)

    private[findings] def ordinal(id: Id): Option[Int] =
      val text = unwrap(id)
      Some(text.lastIndexOf('#')).filter(_ >= 0).flatMap(at => text.drop(at + 1).toIntOption).filter(_ >= 0)

    def numbered(findings: Vector[Finding]): Vector[Finding] =
      findings.sortBy(finding => (ordinal(finding.id).getOrElse(Int.MaxValue), unwrap(finding.id)))

    def source(id: Id): Option[Citekey] =
      val text = unwrap(id)
      Option.when(text.contains('#'))(text.takeWhile(_ != '#')).flatMap(Citekey.from)

    def following(citekey: Citekey, taken: Set[Id], count: Count): Vector[Id] =
      val prefix = s"$citekey#"
      val greatest = taken.toVector
        .map(unwrap)
        .filter(_.startsWith(prefix))
        .map(_.drop(prefix.length))
        .filter(value => value.nonEmpty && value.forall(character => character >= '0' && character <= '9'))
        .map(BigInt(_))
        .maxOption
        .getOrElse(BigInt(0))
      Vector.tabulate(Count.number(count))(index => carry(prefix + (greatest + index + 1).toString))

    extension (id: Id)
      private[library] def precedes(other: Id): Boolean =
        val a = unwrap(id)
        val b = unwrap(other)
        var i = 0
        var j = 0
        var compared = 0
        while i < a.length && j < b.length && compared == 0 do
          val x = a.codePointAt(i)
          val y = b.codePointAt(j)
          compared = Integer.compare(x, y)
          i += Character.charCount(x)
          j += Character.charCount(y)
        compared < 0 || (compared == 0 && i == a.length && j < b.length)

      def renamed(from: Citekey, to: Citekey): Option[Id] =
        val prefix = s"$from#"
        Option.when(unwrap(id).startsWith(prefix))(carry(s"$to#${unwrap(id).drop(prefix.length)}"))

  type Count = Count.T
  object Count extends Newtype[Int, Greater[-1]]:
    private[findings] def number(count: Count): Int = unwrap(count)

  type Prefix = Prefix.T
  object Prefix extends Newtype[String, Pure]:
    private[findings] def of(citekey: Citekey): Prefix = carry(s"$citekey#")

  final case class Input(
      claim: Claim,
      region: Option[Region],
      point: Option[LatLon],
      period: Option[Period],
      periodName: Option[PeriodName],
      tags: Vector[Tag],
      confidence: Option[Confidence],
      significance: Option[Significance]
  )

  final case class Made(creator: Creator, at: Time, origin: Entity[Origin])

  final case class Numbered(id: Id, input: Input):
    def over(stored: Finding, at: Time): Finding =
      stored
        .modify(_.claim)
        .setTo(input.claim)
        .modify(_.region)
        .setTo(input.region)
        .modify(_.point)
        .setTo(input.point)
        .modify(_.period)
        .setTo(input.period)
        .modify(_.periodName)
        .setTo(input.periodName)
        .modify(_.tags)
        .setTo(input.tags)
        .modify(_.confidence)
        .setTo(input.confidence)
        .modify(_.significance)
        .setTo(input.significance)
        .modify(_.updated)
        .setTo(at)

    def fresh(citekey: Citekey, uid: Entity[Record], made: Made): Finding =
      Finding(
        id = id,
        uid = uid,
        citekey = citekey,
        claim = input.claim,
        region = input.region,
        point = input.point,
        period = input.period,
        periodName = input.periodName,
        tags = input.tags,
        confidence = input.confidence,
        significance = input.significance,
        creator = made.creator,
        created = Some(made.at),
        updated = made.at,
        origin = made.origin
      )

  object Numbered:
    def of(citekey: Citekey, inputs: Vector[Input]): Vector[Numbered] =
      inputs.zipWithIndex.map((input, ordinal) => Numbered(Id.at(citekey, ordinal), input))

    def added(citekey: Citekey, taken: Set[Id], inputs: Vector[Input]): Vector[Numbered] =
      @tailrec def free(ordinal: Int): Int =
        if taken.contains(Id.at(citekey, ordinal)) then free(ordinal + 1) else ordinal
      @tailrec def loop(rest: List[Input], from: Int, done: Vector[Numbered]): Vector[Numbered] = rest match
        case input :: more =>
          val ordinal = free(from)
          loop(more, ordinal + 1, done :+ Numbered(Id.at(citekey, ordinal), input))
        case Nil => done
      loop(inputs.toList, 0, Vector.empty)

  final case class Replaced(kept: Vector[Finding], written: Vector[Numbered]):
    def unstored(stored: Vector[Finding]): Vector[Numbered] =
      val ids = stored.map(_.id).toSet
      written.filterNot(numbered => ids.contains(numbered.id))

    def settled(citekey: Citekey, stored: Vector[Finding], made: Made, uids: Vector[Entity[Record]]): Vector[Finding] =
      val byId = stored.map(finding => finding.id -> finding).toMap
      val fresh = unstored(stored).map(_.id).zip(uids).toMap
      kept ++ written.flatMap(numbered =>
        byId
          .get(numbered.id)
          .map(numbered.over(_, made.at))
          .orElse(fresh.get(numbered.id).map(numbered.fresh(citekey, _, made)))
      )

  object Replaced:
    def all(citekey: Citekey, inputs: Vector[Input]): Replaced =
      Replaced(kept = Vector.empty, written = Numbered.of(citekey, inputs))

    def identified(
        citekey: Citekey,
        inputs: Vector[Input],
        ids: Vector[Option[Id]],
        stored: Vector[Finding]
    ): Replaced =
      val asked = inputs.zipWithIndex.map((input, at) => ids.lift(at).flatten.flatMap(Id.ordinal) -> input)
      if asked.forall(_._1.isEmpty) then all(citekey, inputs)
      else
        val highest = (stored.flatMap(finding => Id.ordinal(finding.id)) ++ asked.flatMap(_._1)).maxOption.getOrElse(-1)
        @tailrec def loop(
            rest: List[(Option[Int], Input)],
            used: Set[Int],
            next: Int,
            done: Vector[Numbered]
        ): Vector[Numbered] =
          rest match
            case (Some(ordinal), input) :: more if !used.contains(ordinal) =>
              loop(more, used + ordinal, next, done :+ Numbered(Id.at(citekey, ordinal), input))
            case (_, input) :: more => loop(more, used + next, next + 1, done :+ Numbered(Id.at(citekey, next), input))
            case Nil                => done
        Replaced(kept = Vector.empty, written = loop(asked.toList, Set.empty, highest + 1, Vector.empty))

  type Claim = Claim.T
  object Claim extends Newtype[String, Pure]

  type Region = Region.T
  object Region extends Newtype[String, Pure]

  type PeriodName = PeriodName.T
  object PeriodName extends Newtype[String, Pure]

  type Tag = Tag.T
  object Tag extends Newtype[String, Pure]

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    extension (time: Time) def toTheSecond: Time = carry(unwrap(time).truncatedTo(ChronoUnit.SECONDS))

  enum Confidence derives CanEqual:
    case High, Medium, Low, Contested

  enum Significance derives CanEqual:
    case Mention, Discussion, Analysis, PrimaryTopic

  trait Repository:
    def ofSource(citekey: Citekey)(using ReadTx): Either[Problems, Vector[Finding]]
    def forIds(ids: Vector[Id])(using ReadTx): Either[Problems, Vector[Finding]]
