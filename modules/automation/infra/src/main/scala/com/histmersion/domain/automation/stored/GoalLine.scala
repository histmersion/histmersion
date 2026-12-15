package com.histmersion
package domain.automation.stored

import domain.automation.goals.StoredGoal
import domain.automation.subjects.{Goal, OpenWork, Subject}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.{Bundle, Carried, Kind, Span}
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import java.time.{Instant, ZoneOffset}
import java.time.format.DateTimeFormatter
import java.util.Locale

import scala.util.Try

final case class GoalLine(
    uid: Id[Record],
    origin: Id[Origin],
    slug: Goal.Slug,
    title: Goal.Title,
    status: Goal.Status.Wire,
    notes: Option[StoredGoal.Notes],
    tags: Vector[StoredGoal.Tag],
    regions: Vector[StoredGoal.Region],
    period: Option[GoalLine.Range],
    parentUid: Option[Id[Record]],
    createdAt: GoalLine.CreatedAt,
    updatedAt: Bundle.Time,
    plan: Option[WorkProposal.Plan],
    planApprovedAt: Option[Bundle.Time],
    budgetUsd: Option[StoredGoal.Budget],
    links: Option[Vector[GoalLine.Link]],
    schedules: Option[Vector[GoalLine.Schedule]],
    rev: Option[Bundle.Digest],
    creator: Option[StoredCreator]
) derives KindlingsJsonValueCodec:
  def model(line: Bundle.File.Lines): Either[Problems, StoredGoal] =
    val invalid = NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Goal.entry, line))
    for
      status <- Goal.Status.read(status).toRight(invalid)
      by <- creator.fold(Some(Creator.unrecorded))(_.creator).toRight(invalid)
      created <- createdAt.time.toRight(invalid)
      span <- period match
        case None        => Right(None)
        case Some(value) => Span.from(start = value.start, end = value.end).map(Some(_))
      links <-
        val parsed = this.links.toVector.flatten.map(link =>
          Goal.Link.Kind.read(link.kind).map(StoredGoal.Link(_, link.ref, link.note, link.createdAt))
        )
        Either.cond(parsed.forall(_.nonEmpty), parsed.flatten, invalid)
    yield StoredGoal(
      Goal(slug, title, status),
      Carried.Mark(uid, origin, updatedAt, by),
      created,
      notes,
      tags,
      regions,
      span,
      parentUid,
      plan.map(_.transformInto[OpenWork.Plan]),
      planApprovedAt,
      budgetUsd,
      links,
      schedules.toVector.flatten.map(_.transformInto[StoredGoal.Schedule])
    )

object GoalLine:
  type CreatedAt = CreatedAt.T
  object CreatedAt extends Newtype[String, Pure]:
    extension (value: CreatedAt)
      def time: Option[Bundle.Time] = Try(Instant.parse(unwrap(value))).toOption.map(Moment.time)
    def of(value: Bundle.Time): CreatedAt = carry(Moment.written(value))

  private object Moment extends Newtype[Instant, Pure]:
    def time(value: Instant): Bundle.Time = Bundle.Time.lift.carried(carry(value))
    def written(value: Bundle.Time): String = DateTimeFormatter
      .ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSS'Z'", Locale.ROOT)
      .withZone(ZoneOffset.UTC)
      .format(unwrap(lift.carried(value)))

  final case class Range(start: Option[Year], end: Option[Year]) derives KindlingsJsonValueCodec
  final case class Link(
      kind: Goal.Link.Kind.Wire,
      ref: Subject,
      refUid: Option[Id[Record]],
      note: Option[StoredGoal.Notes],
      createdAt: Bundle.Time
  ) derives KindlingsJsonValueCodec
  final case class Schedule(
      kind: StoredGoal.ScheduleKind,
      cron: StoredGoal.Cron,
      enabled: StoredGoal.Enabled,
      budgetUsd: Option[StoredGoal.Budget]
  ) derives KindlingsJsonValueCodec
  final case class Alias(alias: Goal.Slug, goalUid: Id[Record], createdAt: Bundle.Time) derives KindlingsJsonValueCodec

  def alias(value: StoredGoal.Alias): Alias = value.transformInto[Alias]

  def of(value: StoredGoal, links: Vector[Link]): GoalLine = value
    .into[GoalLine]
    .withFieldComputed(_.uid, _.mark.uid)
    .withFieldComputed(_.origin, _.mark.origin)
    .withFieldComputed(_.slug, _.goal.slug)
    .withFieldComputed(_.title, _.goal.title)
    .withFieldComputed(_.status, _.goal.status.wire)
    .withFieldComputed(_.updatedAt, _.mark.updated)
    .withFieldComputed(_.createdAt, row => CreatedAt.of(row.createdAt))
    .withFieldComputed(_.period, _.period.map(span => Range(start = span.start, end = span.end)))
    .withFieldComputed(_.plan, _.plan.map(_.transformInto[WorkProposal.Plan]))
    .withFieldConst(_.links, Option.when(links.nonEmpty)(links))
    .withFieldComputed(
      _.schedules,
      row => Option.when(row.schedules.nonEmpty)(row.schedules.map(_.transformInto[Schedule]))
    )
    .withFieldConst(_.rev, None)
    .withFieldComputed(_.creator, row => Some(StoredCreator.of(row.mark.creator)))
    .transform
