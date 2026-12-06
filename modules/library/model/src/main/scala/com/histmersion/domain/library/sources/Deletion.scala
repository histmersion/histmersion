package com.histmersion.domain.library.sources

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.citations.Edge
import com.histmersion.kernel.Newtype
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.any.Pure

final case class Deletion(
    source: Source,
    mode: Deletion.Mode,
    aliases: Vector[Citekey],
    edgesIn: Vector[Edge],
    report: Deletion.Report
):
  def refusal: Option[Problems] =
    NonEmptyVector.from(
      report.blockers
        .groupBy(_.kind)
        .toVector
        .sortBy((kind, _) => kind.ordinal)
        .map((kind, found) => Deletion.Problem.Referenced(source.citekey, kind, Deletion.Rows.of(found.size)))
    )

object Deletion:
  enum Mode derives CanEqual:
    case DryRun, Apply

  enum Part derives CanEqual:
    case Findings, FindingPlaces, EdgesOut, ParkedOut, EdgesIn, Chunks, Assets, AssetLinks, AssetLinksTo, Attestations,
      AttestationsOf, Assessments, Aliases, Identifiers, EventDatings, GoalLinks, CoverageReasons

  type Rows = Rows.T
  object Rows extends Newtype[Int, Pure]:
    private[library] def of(rows: Int): Rows = carry(rows)

  final case class Count(part: Part, rows: Rows)

  object Count:
    def present(counted: Vector[Count]): Vector[Count] = counted.filterNot(_.rows == Rows(0))

  enum Kind derives CanEqual:
    case Article, Event, EventEdge, EventParticipant, Job

  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type Title = Title.T
  object Title extends Newtype[String, Pure]

  final case class Blocker(kind: Kind, id: Id, title: Option[Title])

  type Coverage = Coverage.T
  object Coverage extends Newtype[String, Pure]

  type Mention = Mention.T
  object Mention extends Newtype[Int, Pure]

  final case class Report(
      blockers: Vector[Blocker],
      counts: Vector[Count],
      coverage: Vector[Coverage],
      mentions: Vector[Mention]
  ):
    def and(other: Report): Report =
      Report(
        blockers = (blockers ++ other.blockers).sortBy(_.kind.ordinal),
        counts = (counts ++ other.counts).sortBy(_.part.ordinal),
        coverage = coverage ++ other.coverage,
        mentions = mentions ++ other.mentions
      )

  object Report:
    def none: Report =
      Report(blockers = Vector.empty, counts = Vector.empty, coverage = Vector.empty, mentions = Vector.empty)

    def counted(counts: Vector[Count]): Report =
      none.and(Report(Vector.empty, Count.present(counts), Vector.empty, Vector.empty))

  enum Problem extends KernelProblem derives CanEqual:
    case Referenced(citekey: Citekey, by: Kind, count: Rows)

    def outcome: Outcome = this match
      case Referenced(_, _, _) => Outcome.Conflict
