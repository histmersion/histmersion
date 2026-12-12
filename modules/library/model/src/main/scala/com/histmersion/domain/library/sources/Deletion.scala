package com.histmersion.domain.library.sources

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.grant.Granted
import scala.caps.SharedCapability
import hearth.kindlings.optics.syntax.*
import com.histmersion.domain.library.ingest.Originals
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
    report: Deletion.Report,
    files: Vector[Originals.File] = Vector.empty,
    filesFailed: Vector[Originals.Failed] = Vector.empty,
    sharing: Deletion.Sharing = Deletion.Sharing.Unshared
):
  def refusal: Option[Problems] =
    NonEmptyVector.from(
      report.blockers
        .groupBy(_.kind)
        .toVector
        .sortBy((kind: Deletion.Kind, _: Vector[Deletion.Blocker]) => kind.ordinal)
        .map((kind: Deletion.Kind, found: Vector[Deletion.Blocker]) =>
          Deletion.Problem.Referenced(source.citekey, kind, Deletion.Rows.of(found.size))
        )
    )

object Deletion:
  enum Sharing derives CanEqual:
    case Unshared, Shared

  final case class Expected(source: Source, aliases: Set[Citekey]):
    private[sources] def checked(current: Source, formers: Set[Citekey]): Either[Problems, Unit] =
      if current.citekey == source.citekey && current.updated == source.updated && current.sha256 == source.sha256 && formers == aliases
      then Right(())
      else Left(NonEmptyVector.one(Patch.Problem.Stale(source.citekey, source.updated)))

  trait Service extends SharedCapability:
    def delete(citekey: Citekey, mode: Mode, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Deletion]

  object Service:
    def apply(sources: SourceService, originals: Originals): Service = Implementation(sources, originals)

    final private class Implementation(sources: SourceService, originals: Originals) extends Service:
      def delete(citekey: Citekey, mode: Mode, creator: Creator)(using
          Granted.LibraryWrite
      ): Either[Problems, Deletion] =
        deleting(sources, originals, citekey, mode, creator)

    final class InMemory(sources: SourceService, originals: Originals) extends Service:
      def delete(citekey: Citekey, mode: Mode, creator: Creator)(using
          Granted.LibraryWrite
      ): Either[Problems, Deletion] =
        deleting(sources, originals, citekey, mode, creator)

    private def deleting(sources: SourceService, originals: Originals, citekey: Citekey, mode: Mode, creator: Creator)(
        using Granted.LibraryWrite
    ): Either[Problems, Deletion] =
      for
        source <- sources.get(citekey)
        aliases <- sources.aliases.map(_.collect {
          case alias if alias.current == source.citekey => alias.former
        }.toSet)
        holders <- source.sha256.fold[Either[Problems, Vector[Citekey]]](Right(Vector.empty))(sources.holders)
        files <- originals.files(
          source.sha256.filterNot(_ => holders.exists(_ != source.citekey)),
          source.citekey +: aliases.toVector.sorted
        )
        done <- sources.delete(citekey, mode, creator, Some(Expected(source, aliases)))
      yield
        val kept = if done.sharing == Sharing.Shared then files.filterNot(_.area == Originals.Area.Original) else files
        val planned = done.modify(_.files).setTo(kept)
        mode match
          case Mode.DryRun => planned
          case Mode.Apply  => planned.modify(_.filesFailed).setTo(originals.remove(kept))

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
  object Id extends Newtype[String, Pure]:
    private[library] def lifted(raw: String): Id = carry(raw)

  type Title = Title.T
  object Title extends Newtype[String, Pure]:
    private[library] def lifted(raw: String): Title = carry(raw)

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
