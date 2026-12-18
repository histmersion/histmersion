package com.histmersion
package domain.library.sources

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.library.Citekey
import domain.library.citations.Edge
import domain.library.ingest.Originals
import kernel.Newtype
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

final case class Deletion(
    source: Source,
    mode: Deletion.Mode,
    aliases: Vector[Citekey],
    edgesIn: Vector[Edge],
    report: Deletion.Report,
    files: Vector[Originals.File] = Vector.empty,
    filesFailed: Vector[Originals.Failed] = Vector.empty,
    sharing: Deletion.Sharing = Deletion.Sharing.Unshared,
    logEntry: Option[Deletion.LogEntry] = None
):
  def logLine: Deletion.LogLine = Deletion.LogLine.of(this)

  def planned(expected: Option[Deletion.Expected]): Deletion =
    val all = expected.fold(Vector.empty[Originals.File])(_.files)
    val kept = if sharing == Deletion.Sharing.Shared then all.filterNot(_.area == Originals.Area.Original) else all
    this.modify(_.files).setTo(kept)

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

  type LogEntry = LogEntry.T
  object LogEntry extends Newtype[Int, Pure]

  type LogLine = LogLine.T
  object LogLine extends Newtype[String, Pure]:
    private[sources] def of(deletion: Deletion): LogLine =
      val parts = deletion.report.counts
        .filter(_.rows != Rows(0))
        .map(count => s"${count.rows} ${count.part.logged}")
      val stored = deletion.files.size match
        case 0     => Vector.empty
        case 1     => Vector("1 stored original")
        case count => Vector(s"$count stored originals")
      val calibre = deletion.source.calibre.map(id => s"Calibre entry $id kept").toVector
      val all = parts ++ stored ++ calibre
      val named = s"deleted ${deletion.source.citekey} (${deletion.source.title})"
      carry(named + (if all.isEmpty then "" else ": " + all.mkString(", ")))

  final case class Expected(source: Source, aliases: Set[Citekey], files: Vector[Originals.File]):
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
        done <- sources.delete(citekey, mode, creator, Some(Expected(source, aliases, files)))
      yield mode match
        case Mode.DryRun => done
        case Mode.Apply  => done.modify(_.filesFailed).setTo(originals.remove(done.files))

  enum Mode derives CanEqual:
    case DryRun, Apply

  enum Part(val logged: Part.Logged) derives CanEqual:
    case Findings extends Part(Part.Logged("findings"))
    case FindingPlaces extends Part(Part.Logged("finding places"))
    case EdgesOut extends Part(Part.Logged("edges out"))
    case ParkedOut extends Part(Part.Logged("parked edges out"))
    case EdgesIn extends Part(Part.Logged("edges in (parked)"))
    case Chunks extends Part(Part.Logged("chunks"))
    case Assets extends Part(Part.Logged("assets"))
    case AssetLinks extends Part(Part.Logged("asset links"))
    case AssetLinksTo extends Part(Part.Logged("asset links to"))
    case Attestations extends Part(Part.Logged("attestations"))
    case AttestationsOf extends Part(Part.Logged("attestations of"))
    case Assessments extends Part(Part.Logged("assessments"))
    case Aliases extends Part(Part.Logged("aliases"))
    case Identifiers extends Part(Part.Logged("identifiers"))
    case EventDatings extends Part(Part.Logged("event datings"))
    case GoalLinks extends Part(Part.Logged("goal links"))
    case CoverageReasons extends Part(Part.Logged("coverage reasons"))

  object Part:
    type Logged = Logged.T
    object Logged extends Newtype[String, Pure]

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
