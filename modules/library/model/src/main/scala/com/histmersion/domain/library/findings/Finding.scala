package com.histmersion
package domain.library.findings

import domain.kernel.creator.Creator
import domain.kernel.database.ReadTx
import domain.kernel.entity.Id
import domain.kernel.entity.Id as Entity
import domain.kernel.geo.LatLon
import domain.kernel.problem.Problems
import domain.kernel.time.Period
import domain.library.Citekey
import kernel.Newtype
import util.identity.{Origin, Record}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Instant
import java.time.temporal.ChronoUnit

import scala.annotation.tailrec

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
)

object Finding:
  type Id = Id.T
  object Id extends Newtype[String, Pure]:
    private[findings] def at(citekey: Citekey, ordinal: Int): Id = carry(s"$citekey#$ordinal")

    def prefix(citekey: Citekey): Prefix = Prefix.of(citekey)

    def source(id: Id): Option[Citekey] =
      val text = unwrap(id)
      Option.when(text.contains('#'))(text.takeWhile(_ != '#')).flatMap(Citekey.from)

    extension (id: Id)
      def renamed(from: Citekey, to: Citekey): Option[Id] =
        val prefix = s"$from#"
        Option.when(unwrap(id).startsWith(prefix))(carry(s"$to#${unwrap(id).drop(prefix.length)}"))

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
