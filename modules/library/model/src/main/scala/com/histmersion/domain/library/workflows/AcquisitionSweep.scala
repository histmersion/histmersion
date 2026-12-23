package com.histmersion
package domain.library.workflows

import domain.automation.agents.{AgentDefinition, AgentRole, Checkpoint, RunOptions, RunProgram, RunService, RunSteps}
import domain.automation.models.ModelStep
import domain.automation.subjects.Goal
import domain.automation.workflows.WorkflowDefinition
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem, Problems}
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.acquisition.{
  AcquisitionIssue,
  Assessment,
  Candidate,
  Fetching,
  Scholarly,
  Sweeping,
  Work,
  Worklist
}
import domain.library.ingest.Ingest
import kernel.Newtype
import util.jobs.{Job, RunJobs}

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration

import scala.caps.SharedCapability

final class AcquisitionSweep(
    owner: AcquisitionSweep.Owner,
    upstream: AcquisitionSweep.Upstream,
    planner: AcquisitionSweep.Planner,
    ingester: AcquisitionSweep.Ingester,
    codecs: AcquisitionSweep.Codecs,
    options: RunOptions.Reader
) extends RunProgram:
  def pipeline: RunJobs.Pipeline = RunJobs.Pipeline.lift.carried(AcquisitionSweep.definition.id)
  def version: RunJobs.Version = RunJobs.Version.lift.carried(AcquisitionSweep.definition.version)

  def run(record: RunService.Record, steps: RunSteps, models: RunProgram.Models^)(using
      Creator
  ): Either[RunSteps.Halt, Unit] =
    val base = AcquisitionSweep.creator
    for
      parameters <- options.read(record.row.params).left.map(RunSteps.Halt.Fail(_))
      discovered <- steps.fetched(Checkpoint.Name("discover"), codecs.discovered)(_ =>
        owner.load(record).flatMap(loaded => upstream.discover(record, loaded).map(AcquisitionSweep.Read(loaded, _)))
      )((read, writes) => owner.discover(record, read, writes, steps.observations)(using base))
      _ <-
        if discovered.offered.isEmpty then
          steps
            .code(Checkpoint.Name("close"), codecs.closed)(writes =>
              owner.close(
                record,
                discovered,
                AcquisitionSweep.Checked(Vector.empty, Vector.empty),
                AcquisitionSweep.Tried.none,
                AcquisitionSweep.Parked.none,
                AcquisitionSweep.Count(0),
                writes,
                steps.observations
              )(using base)
            )
            .map(_ => ())
        else
          for
            ranked <- steps.restored(Checkpoint.Name("rank"), codecs.ranked)(planner.rank(record, discovered, models))
            _ <- ranked.warnings.foldLeft[Either[RunSteps.Halt, Unit]](Right(()))((before, warning) =>
              before.flatMap(_ =>
                steps.observations.warning(RunJobs.Warning.lift.carried(warning)).left.map(RunSteps.Halt.Fail(_))
              )
            )
            _ <-
              if discovered.stored.isEmpty then Right(AcquisitionSweep.Count(0))
              else
                steps.code(Checkpoint.Name("seen"), codecs.count)(writes =>
                  owner.seen(record, discovered, ranked, writes)(using base)
                )
            attribution <- steps
              .answered(
                Checkpoint.Name("rank"),
                AgentDefinition.AcquisitionRanker.name,
                Creator.Plugin("library"),
                Creator.Workflow("acquisition-sweep")
              )
              .left
              .map(RunSteps.Halt.Fail(_))
            allowance = AcquisitionSweep.Allowance.of(parameters.autoIngest)
            tried <-
              if allowance.positive then
                ingester.ingest(record, discovered.loaded, ranked.picks, allowance, steps)(using attribution)
              else Right(AcquisitionSweep.Tried.none)
            routing =
              if owner.parking == AcquisitionSweep.Routing.Backlog && record.row.specification.manager.nonEmpty &&
                parameters.oaBacklog.contains(RunOptions.Switch.On)
              then AcquisitionSweep.Routing.Backlog
              else AcquisitionSweep.Routing.Queue
            parked <-
              if routing == AcquisitionSweep.Routing.Backlog then
                steps.code(Checkpoint.Name("backlog"), codecs.parked)(writes =>
                  owner.backlog(record, discovered.loaded, tried.waiting(ranked.picks), writes, steps.observations)(
                    using attribution
                  )
                )
              else Right(AcquisitionSweep.Parked.none)
            queued <- steps.code(Checkpoint.Name("queue"), codecs.count)(writes =>
              owner.queue(
                record,
                discovered.loaded,
                tried.queued(ranked.picks, routing),
                writes,
                steps.observations
              )(using attribution)
            )
            _ <- steps.code(Checkpoint.Name("close"), codecs.closed)(writes =>
              owner.close(record, discovered, ranked, tried, parked, queued, writes, steps.observations)(using
                attribution
              )
            )
          yield ()
    yield ()

object AcquisitionSweep:
  final case class Settings(bounds: Bounds, perQuery: Scholarly.Limit, steps: ModelStep.Limits, limit: Duration)

  enum Refused extends Problem derives CanEqual:
    case BacklogUnavailable, CandidateLimit
    case NoLegalCopy(doi: Work.Doi)
    def outcome: Outcome = this match
      case BacklogUnavailable => Outcome.Unavailable
      case CandidateLimit     => Outcome.Usage
      case NoLegalCopy(_)     => Outcome.NotFound

  trait Backlog:
    def known(run: RunService.Record)(using Granted.LibraryWrite): Either[Problems, Set[Work.Doi]]
    def park(run: RunService.Record, pick: Picked)(using
        Creator,
        Granted.LibraryWrite
    ): Either[Problems, Backlog.Placement]
  trait Ingests:
    def ingested(run: RunService.Record, source: Ingested)(using Creator, Granted.LibraryWrite): Either[Problems, Unit]
  object Backlog:
    enum Placement derives CanEqual:
      case Waiting, Known

  def definition: WorkflowDefinition = Definition()
  final private class Definition extends WorkflowDefinition:
    def id: WorkflowDefinition.Id = WorkflowDefinition.Id("acquisition-sweep")
    def version: WorkflowDefinition.Version = WorkflowDefinition.Version(1)
    def target: WorkflowDefinition.Target = WorkflowDefinition.Target.Goal
    def roles: Vector[AgentRole] = Vector(AgentRole.Planner)
    def definitions: Vector[AgentDefinition[?]] = Vector(AgentDefinition.AcquisitionRanker)
    def description: WorkflowDefinition.Description = WorkflowDefinition.Description(
      "search a goal's queries for new works, rank them against the goal and queue the picks for acquisition; an opted-in watcher may ingest legal open-access copies within its allowance"
    )

  def creator: Creator = Creator.Automated(
    plugin = Creator.Part.Known(Creator.Plugin("library")),
    workflow = Creator.Part.Known(Creator.Workflow("acquisition-sweep")),
    agent = Creator.Part.Known(Creator.Agent.Code),
    surface = Creator.Part.Known(Creator.Surface.Internal)
  )

  final case class Loaded(title: Goal.Title, notes: Option[Text], queries: Vector[Text]) derives CanEqual
  enum Search:
    case Stored(prepared: Sweeping.Prepared)
    case Live(found: Vector[Found], warnings: Vector[Text])
  final case class Read(loaded: Loaded, search: Search)
  final case class Stored(doi: Work.Doi, id: Candidate.Id) derives CanEqual
  final case class Discovery(loaded: Loaded, offered: Vector[Offered], skipped: Vector[Skipped], stored: Vector[Stored])
      derives CanEqual

  type Allowance = Allowance.T
  object Allowance extends Newtype[Int, Pure]:
    enum Capacity derives CanEqual:
      case More, Full
    def of(asked: Option[RunOptions.Count]): Allowance = asked.fold(carry(0))(lift.carried(_))
    extension (allowance: Allowance)
      private[AcquisitionSweep] def positive: Boolean = unwrap(allowance) > 0
      def remaining[A](finished: Vector[A]): Capacity =
        if finished.size < unwrap(allowance) then Capacity.More else Capacity.Full

  final case class Ingested(doi: Work.Doi, source: Ingested.Source) derives CanEqual
  object Ingested:
    enum Source derives CanEqual:
      case Stored(citekey: Citekey)
      case Projected
  final case class Prepared(
      citekey: Citekey,
      work: Work,
      file: Fetching.Copy,
      original: Ingest.Queue.Prepared,
      references: Vector[Citekey],
      assessment: Option[Assessment]
  )
  final case class Published(ingested: Ingested, job: Option[Id[Job]], warnings: Vector[RunJobs.Warning])
  final private[library] case class Ingesting(tried: Tried, job: Option[Id[Job]]) derives CanEqual

  trait Legal extends SharedCapability:
    def prepare(run: RunService.Record, pick: Picked)(using Creator): Either[Problems, Prepared]
    def activate(run: RunService.Record, job: Id[Job]): Either[Problems, Unit]
  enum Failure derives CanEqual:
    case NoCopy, Other
  enum Routing derives CanEqual:
    case Queue, Backlog
  final case class Failed(doi: Work.Doi, why: AcquisitionIssue, failure: Failure) derives CanEqual
  final case class Tried(ingested: Vector[Ingested], failed: Vector[Failed]) derives CanEqual:
    private def remaining(picks: Vector[Picked]): Vector[Picked] =
      picks.filterNot(pick => ingested.exists(_.doi == pick.candidate.doi))
    def waiting(picks: Vector[Picked]): Vector[Picked] = remaining(picks).filter(pick =>
      pick.candidate.access == Candidate.OpenAccess.Open && !failed.exists(row =>
        row.doi == pick.candidate.doi && row.failure == Failure.NoCopy
      )
    )
    def queued(picks: Vector[Picked], routing: Routing): Vector[Picked] =
      if routing == Routing.Queue then remaining(picks)
      else
        remaining(picks).filter(pick =>
          pick.candidate.access == Candidate.OpenAccess.Closed || failed.exists(row =>
            row.doi == pick.candidate.doi && row.failure == Failure.NoCopy
          )
        )
  object Tried:
    def none: Tried = Tried(Vector.empty, Vector.empty)
  final case class Parked(waiting: Count, known: Count) derives CanEqual
  object Parked:
    def none: Parked = Parked(waiting = Count(0), known = Count(0))

  trait Upstream extends SharedCapability:
    def discover(run: RunService.Record, loaded: Loaded): Either[Problems, Search]
  trait Planner extends SharedCapability:
    def rank(run: RunService.Record, discovered: Discovery, models: RunProgram.Models^): Either[RunSteps.Halt, Checked]
  trait Ingester extends SharedCapability:
    def ingest(run: RunService.Record, loaded: Loaded, picks: Vector[Picked], allowance: Allowance, steps: RunSteps)(
        using Creator
    ): Either[RunSteps.Halt, Tried]
  trait Owner:
    def parking: Routing
    def ingest(run: RunService.Record, pick: Picked, prepared: Prepared)(using Creator): Either[Problems, Published]
    def load(run: RunService.Record): Either[Problems, Loaded]
    def discover(run: RunService.Record, read: Read, writes: RunSteps.Writes, observations: RunSteps.Observations)(using
        Creator
    ): Either[Problems, Discovery]
    def seen(run: RunService.Record, discovered: Discovery, ranked: Checked, writes: RunSteps.Writes)(using
        Creator
    ): Either[Problems, Count]
    def backlog(
        run: RunService.Record,
        loaded: Loaded,
        picks: Vector[Picked],
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using Creator): Either[Problems, Parked]
    def queue(
        run: RunService.Record,
        loaded: Loaded,
        picks: Vector[Picked],
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using Creator): Either[Problems, Count]
    def close(
        run: RunService.Record,
        discovered: Discovery,
        ranked: Checked,
        tried: Tried,
        parked: Parked,
        queued: Count,
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using Creator): Either[Problems, RunJobs.Progress]
  trait Codecs:
    private[library] def ingesting: RunSteps.Codec[Ingesting]
    def ranking: RunSteps.Codec[Ranking]
    def discovered: RunSteps.Codec[Discovery]
    def ranked: RunSteps.Codec[Checked]
    def ingested: RunSteps.Codec[Vector[Ingested]]
    def tried: RunSteps.Codec[Tried]
    def count: RunSteps.Codec[Count]
    def parked: RunSteps.Codec[Parked]
    def closed: RunSteps.Codec[RunJobs.Progress]

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private def text[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))
    private[AcquisitionSweep] def trimmed(value: Text): Text = carry(unwrap(value).trim)
    private[AcquisitionSweep] def warning(doi: Text): Text =
      carry(s"rank: dropped — DOI ${unwrap(doi)} is not a listed candidate")
    private[AcquisitionSweep] def feedback(warnings: Vector[Text]): RunSteps.Feedback =
      RunSteps.Feedback.lift.carried(carry(warnings.map(unwrap).mkString("; ")))
    private[AcquisitionSweep] def shortened(summary: Work.Abstract, maximum: Limit): Text =
      carry(unwrap(lift.carried(summary)).take(Limit.count(maximum)))
    private[AcquisitionSweep] def acquire(value: Offered, goal: Goal.Slug, why: Text): Worklist.Text =
      val who =
        value.authors.headOption.map(author => s"${text(author)}${if value.authors.size > 1 then " et al." else ""}")
      val head = (who.toVector ++ value.year.map(year => s"(${year.rawValue.toString})")).mkString(" ")
      val access = if value.access == Candidate.OpenAccess.Open then " (open access)" else ""
      val reason = Option.when(unwrap(why).nonEmpty)(s": ${unwrap(why)}")
      Worklist.Text.lift.carried(
        carry(
          (Vector(
            s"${if head.isEmpty then "" else s"$head. "}${text(value.title)}. https://doi.org/${text(value.doi)}$access — for goal ${text(goal)}"
          ) ++ reason).mkString
        )
      )

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    private[AcquisitionSweep] def count(limit: Limit): Int = unwrap(limit).max(0)
    def first[A](limit: Limit, values: Vector[A]): Vector[A] = values.take(count(limit))

  final case class Bounds(candidates: Limit, authors: Limit, abstractChars: Limit)
  final case class Found(query: Text, work: Work)
  final case class Offered(
      doi: Work.Doi,
      title: Work.Title,
      year: Option[Year],
      authors: Vector[Work.Author],
      venue: Option[Work.Venue],
      access: Candidate.OpenAccess,
      query: Text,
      summary: Option[Text]
  ) derives CanEqual
  enum LeftOut derives CanEqual:
    case NoDoi, Retracted, InCorpus, AlreadyQueued, OverLimit, Known
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of[A](values: Vector[A]): Count = carry(values.size)
    def total(values: Vector[Count]): Count = carry(values.map(unwrap).sum)
  final case class Skipped(reason: LeftOut, count: Count) derives CanEqual
  final case class Discovered(offered: Vector[Offered], skipped: Vector[Skipped]) derives CanEqual

  def discover(found: Vector[Found], corpus: Set[Work.Doi], queued: Set[Work.Doi], bounds: Bounds): Discovered =
    val classified = found.map { row =>
      row.work.candidateDoi match
        case None                                                    => Left(LeftOut.NoDoi)
        case Some(_) if row.work.standing == Work.Standing.Retracted => Left(LeftOut.Retracted)
        case Some(doi) if corpus.contains(doi)                       => Left(LeftOut.InCorpus)
        case Some(doi) if queued.contains(doi)                       => Left(LeftOut.AlreadyQueued)
        case Some(doi)                                               =>
          Right(
            Offered(
              doi,
              row.work.title.getOrElse(Work.Title.lift.carried(doi)),
              row.work.year,
              Limit.first(bounds.authors, row.work.authors),
              row.work.venue,
              if row.work.access == Work.Access.Open then Candidate.OpenAccess.Open else Candidate.OpenAccess.Closed,
              row.query,
              row.work.summary.map(Text.shortened(_, bounds.abstractChars))
            )
          )
    }
    val unique = classified.flatMap(_.toOption).distinctBy(_.doi)
    val kept = Limit.first(bounds.candidates, unique)
    val reasons = classified.flatMap(_.left.toOption) ++ unique.drop(kept.size).map(_ => LeftOut.OverLimit)
    Discovered(
      kept,
      LeftOut.values.toVector.flatMap { reason =>
        val rows = reasons.filter(_ == reason)
        Option.when(rows.nonEmpty)(Skipped(reason, Count.of(rows)))
      }
    )

  final case class Pick(doi: Text, why: Text) derives CanEqual
  final case class Ranking(picks: Vector[Pick]) derives CanEqual
  final case class Picked(candidate: Offered, why: Text) derives CanEqual:
    def acquire(goal: Goal.Slug): Worklist.Text = Text.acquire(candidate, goal, why)
  final case class Checked(picks: Vector[Picked], warnings: Vector[Text]) derives CanEqual

  def check(answer: Ranking, offered: Vector[Offered], round: RunSteps.Round): Either[RunSteps.Feedback, Checked] =
    val parsed = answer.picks.map(pick =>
      pick -> Work.Doi.parsed(Work.Written.lift.carried(pick.doi)).flatMap(doi => offered.find(_.doi == doi))
    )
    val warnings = parsed.collect { case (pick, None) => Text.warning(pick.doi) }
    if warnings.nonEmpty && round == RunSteps.Round.More then Left(Text.feedback(warnings))
    else
      Right(
        Checked(
          parsed
            .collect { case (pick, Some(candidate)) => Picked(candidate, Text.trimmed(pick.why)) }
            .distinctBy(_.candidate.doi),
          warnings
        )
      )
