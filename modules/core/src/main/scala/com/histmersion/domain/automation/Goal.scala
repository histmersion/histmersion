package com.histmersion
package domain.automation

import com.histmersion.WireEnumValues
import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.string.Match
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.domain.{Creator, DeepTime}
import com.histmersion.util.problem.Problem

final case class Goal(
    slug: Goal.Slug,
    title: Goal.Title,
    status: Goal.Status.Wire,
    notes: Option[Goal.Notes],
    tags: List[Goal.Tags],
    regions: List[Goal.Regions],
    periodStart: Option[DeepTime.Year],
    periodEnd: Option[DeepTime.Year],
    parentSlug: Option[Goal.Slug],
    updatedAt: Option[Goal.UpdatedAt],
    creator: Option[Creator.Recorded],
    createdAt: Option[Creator.Recorded.At]
)

object Goal:

  type Title = Title.T
  object Title extends Newtype[String, Pure]
  type Notes = Notes.T
  object Notes extends Newtype[String, Pure]
  type Tags = Tags.T
  object Tags extends Newtype[String, Pure]
  type Regions = Regions.T
  object Regions extends Newtype[String, Pure]
  type UpdatedAt = UpdatedAt.T
  object UpdatedAt extends Newtype[String, Pure]

  private def bounded(
      slug: Slug,
      start: Option[DeepTime.Year],
      end: Option[DeepTime.Year]
  ): Either[Problem, (Option[DeepTime.Year], Option[DeepTime.Year])] =
    (start, end) match
      case (Some(a), Some(b)) if a > b =>
        Left(
          Problem.Invalid.Inverted(
            Problem.Invalid.Year.of(a),
            Problem.Invalid.Year.of(b),
            Vector(slug.field)
          )
        )
      case bounds => Right(bounds)

  final case class Put(
      title: Title,
      status: Status.Wire = Status.Wire.Default,
      notes: Option[Notes] = None,
      tags: List[Tags] = Nil,
      regions: List[Regions] = Nil,
      periodStart: Option[DeepTime.Year] = None,
      periodEnd: Option[DeepTime.Year] = None,
      parentSlug: Option[Slug] = None
  ):
    def period(slug: Slug): Either[Problem, (Option[DeepTime.Year], Option[DeepTime.Year])] =
      bounded(slug, periodStart, periodEnd)

  final case class Patch(
      title: Option[Title] = None,
      status: Option[Status.Wire] = None,
      notes: Option[Notes] = None,
      tags: Option[List[Tags]] = None,
      regions: Option[List[Regions]] = None,
      periodStart: Option[DeepTime.Year] = None,
      periodEnd: Option[DeepTime.Year] = None,
      parentSlug: Option[Slug] = None,
      budgetUsd: Option[Patch.BudgetUsd] = None
  ):
    def period(
        slug: Slug,
        stored: (Option[DeepTime.Year], Option[DeepTime.Year])
    ): Either[Problem, (Option[DeepTime.Year], Option[DeepTime.Year])] =
      if periodStart.isEmpty && periodEnd.isEmpty then Right(stored)
      else bounded(slug, periodStart.orElse(stored._1), periodEnd.orElse(stored._2))

  object Patch:
    type BudgetUsd = BudgetUsd.T
    object BudgetUsd extends Newtype[Double, Pure]

  final case class Listed(total: RowCount, goals: List[Goal], offset: Offset)

  final case class Linked(
      kind: LinkKind,
      ref: Linked.Ref,
      note: Option[Linked.Note],
      title: Option[Linked.Title],
      createdAt: Linked.CreatedAt,
      queue: Option[Linked.Queue]
  )

  object Linked:
    type Ref = Ref.T
    object Ref extends Newtype[String, Pure]
    type Note = Note.T
    object Note extends Newtype[String, Pure]
    type Title = Title.T
    object Title extends Newtype[String, Pure]
    type CreatedAt = CreatedAt.T
    object CreatedAt extends Newtype[String, Pure]
    type Queue = Queue.T
    object Queue extends Newtype[String, Pure]

  type Slug = Slug.T

  object Slug extends Newtype[String, Match["[a-z0-9][a-z0-9_.-]{0,120}"]]:
    def stored[W](wire: W)(using RefinedType.Mirror[W]): Slug = assume(s"$wire")

    extension (s: Slug)
      def trimmed: Slug = assume(s.value.trim)

      def field: Problem.Field = Problem.Field(s"goal '${s.value}'")

  type Uid = Uid.T

  object Uid extends Newtype[java.util.UUID, Pure]

  object Status:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]:
      def stored[W](wire: W)(using RefinedType.Mirror[W]): Wire = Wire(s"$wire")

      val Default: Wire = Wire(Planned)

    val Planned = "planned"
    val Seeding = "seeding"
    val Compiled = "compiled"
    val Reviewed = "reviewed"
    val Done = "done"
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    val all: List[Wire] = List(Wire(Planned), Wire(Seeding), Wire(Compiled), Wire(Reviewed), Wire(Done))

  enum LinkKind(val wire: LinkKind.Wire) derives CanEqual:
    case Source extends LinkKind(LinkKind.Wire("source"))
    case Article extends LinkKind(LinkKind.Wire("article"))
    case Query extends LinkKind(LinkKind.Wire("query"))
    case QueueItem extends LinkKind(LinkKind.Wire("queue-item"))

  object LinkKind:

    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def parse(s: Wire): Option[LinkKind] = values.find(_.wire == Wire((s).value.trim.toLowerCase))
    given WireEnumValues[LinkKind]:
      def all: Array[LinkKind] = values
      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def wire(e: LinkKind): WireEnumValues.Wire = WireEnumValues.Wire((e.wire).value)
      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def fromWire(s: WireEnumValues.Wire): Option[LinkKind] = parse(Wire((s).value))
