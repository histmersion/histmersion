package com.histmersion
package domain.library.workflows

import domain.automation.agents.{AgentDefinition, AgentRole, Checkpoint, RunProgram, RunService, RunSteps}
import domain.automation.approvals.ApprovalService
import domain.automation.subjects.{Approval, Goal, OpenWork, Subject}
import domain.automation.workflows.WorkflowDefinition
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.acquisition.{Assessment, Discovery, Followup, Scholarly, Work, Worklist}
import kernel.Newtype
import util.database.Savepoints
import util.jobs.RunJobs

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

final class CurrencyCheck(owner: CurrencyCheck.Owner, upstream: CurrencyCheck.Upstream, codecs: CurrencyCheck.Codecs)
    extends RunProgram:
  def pipeline: RunJobs.Pipeline = RunJobs.Pipeline.lift.carried(CurrencyCheck.definition.id)
  def version: RunJobs.Version = RunJobs.Version.lift.carried(CurrencyCheck.definition.version)

  def run(record: RunService.Record, steps: RunSteps, models: RunProgram.Models^)(using
      Creator
  ): Either[RunSteps.Halt, Unit] =
    val _ = models
    val attribution = CurrencyCheck.creator
    val observations = steps.observations
    for
      targets <- steps.code(Checkpoint.Name("load"), codecs.targets)(_ => owner.targets(record))
      assessed <- steps.fetched(Checkpoint.Name("assess"), codecs.assessed)(_ =>
        Right(upstream.assess(record, targets))
      ) { (read, writes) =>
        owner.assessed(record, read, writes, observations)(using attribution)
      }
      followed <- steps.fetched(Checkpoint.Name("followups"), codecs.followed)(_ =>
        Right(upstream.followups(record, targets))
      ) { (read, writes) =>
        owner.followed(record, read, writes, observations)(using attribution)
      }
      _ <- steps.code(Checkpoint.Name("close"), codecs.closed) { writes =>
        owner.close(record, targets, assessed, followed, writes, observations)(using attribution)
      }
    yield ()

object CurrencyCheck:
  final case class Settings(sources: Limit, followups: Scholarly.Limit)

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    extension (limit: Limit) def first[A](items: Vector[A]): Vector[A] = items.take(unwrap(limit).max(0))

  def definition: WorkflowDefinition = Definition()

  final private class Definition extends WorkflowDefinition:
    def id: WorkflowDefinition.Id = WorkflowDefinition.Id("currency-check")
    def version: WorkflowDefinition.Version = WorkflowDefinition.Version(1)
    def target: WorkflowDefinition.Target = WorkflowDefinition.Target.Goal
    def roles: Vector[AgentRole] = Vector.empty
    def description: WorkflowDefinition.Description = WorkflowDefinition.Description(
      "assess and followups over a goal's sources (no model): retractions applied as assess does, disagreement edges to sources in the corpus proposed for approval, citing papers outside it queued for acquisition"
    )
    def definitions: Vector[AgentDefinition[?]] = Vector.empty

  def creator: Creator = Creator.Automated(
    plugin = Creator.Part.Known(Creator.Plugin("library")),
    workflow = Creator.Part.Known(Creator.Workflow("currency-check")),
    agent = Creator.Part.Known(Creator.Agent.Code),
    surface = Creator.Part.Known(Creator.Surface.Internal)
  )

  final case class Target(citekey: Citekey, doi: Option[Work.Doi]) derives CanEqual
  final case class Checked(target: Target, answer: Either[Problems, Assessment])
  final case class Citing(target: Target, answer: Either[Problems, Discovery.Followed])

  enum Action:
    case Propose(value: ApprovalService.SourceProposal)
    case Acquire(doi: Work.Doi, text: Worklist.Text)
    case Ignore

  object Action:
    def of(target: Citekey, goal: Goal.Slug, row: Followup.Proposed): Action =
      row.kind match
        case Followup.Kind.Confirms | Followup.Kind.Cites                                => Ignore
        case Followup.Kind.Refutes | Followup.Kind.Supersedes | Followup.Kind.Challenges =>
          row.citekey match
            case Some(citing) if citing == target => Ignore
            case Some(citing)                     =>
              val (from, kind, to) = row.kind match
                case Followup.Kind.Supersedes => (target, OpenWork.Text("superseded_by"), citing)
                case Followup.Kind.Refutes    => (citing, OpenWork.Text("refutes"), target)
                case Followup.Kind.Challenges | Followup.Kind.Confirms | Followup.Kind.Cites =>
                  (citing, OpenWork.Text("challenges"), target)
              Propose(
                ApprovalService.SourceProposal(
                  kind = Approval.Kind("edge"),
                  citekey = Subject.lift.carried(from),
                  status = None,
                  edgeKind = Some(kind),
                  target = Some(Subject.lift.carried(to)),
                  evidence = Some(Wording.evidence(row)),
                  quote = None
                )
              )
            case None =>
              row.followup.doi.fold[Action](Ignore)(doi => Acquire(doi, Wording.acquire(row, target, goal, doi)))

  private object Wording extends Newtype[String, Pure]:
    private def text[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))
    private def kind(row: Followup.Proposed): String = row.kind match
      case Followup.Kind.Refutes    => "refutes"
      case Followup.Kind.Supersedes => "supersedes"
      case Followup.Kind.Challenges => "challenges"
      case Followup.Kind.Confirms   => "confirms"
      case Followup.Kind.Cites      => "cites"
    def evidence(row: Followup.Proposed): OpenWork.Text =
      val intents = Option.when(row.followup.intents.nonEmpty)(
        s" (intents: ${row.followup.intents.map(text(_)).mkString(", ")})"
      )
      val context = row.followup.contexts.iterator
        .map(text(_).trim)
        .find(_.nonEmpty)
        .map(context => s"; context: ${context.take(400)}")
      OpenWork.Text.lift.carried(
        carry(
          (Vector(
            s"followups: the citing paper reads as '${kind(row)}'"
          ) ++ intents.toVector ++ context.toVector).mkString
        )
      )
    def acquire(row: Followup.Proposed, target: Citekey, goal: Goal.Slug, doi: Work.Doi): Worklist.Text =
      val title = (Vector(row.followup.title.fold("untitled")(text(_))) ++
        row.followup.year.map(year => s" (${year.rawValue.toString})")).mkString
      Worklist.Text.lift.carried(
        carry(
          s"$title. https://doi.org/${text(doi)} — " +
            s"${kind(row)} [[${text(target)}]] (currency check, goal ${text(goal)})"
        )
      )

  final case class Assessed(checked: Assessed.Checked, retracted: Vector[Citekey]) derives CanEqual
  object Assessed:
    type Checked = Checked.T
    object Checked extends Newtype[Int, Pure]:
      def counted(records: Vector[Assessment]): Checked = carry(records.size)

  final case class Followed(citing: Followed.Citing, proposed: Followed.Proposed, queued: Followed.Queued)
      derives CanEqual
  object Followed:
    final private[CurrencyCheck] case class Facts(
        papers: Vector[Followup.Proposed],
        proposed: Vector[Action.Propose],
        queued: Vector[Action.Acquire]
    )
    type Citing = Citing.T
    object Citing extends Newtype[Int, Pure]:
      def counted(rows: Vector[Followup.Proposed]): Citing = carry(rows.size)
    type Proposed = Proposed.T
    object Proposed extends Newtype[Int, Pure]:
      def counted(rows: Vector[Action.Propose]): Proposed = carry(rows.size)
    type Queued = Queued.T
    object Queued extends Newtype[Int, Pure]:
      def counted(rows: Vector[Action.Acquire]): Queued = carry(rows.size)

  trait Upstream extends SharedCapability:
    def assess(run: RunService.Record, targets: Vector[Target]): Vector[Checked]
    def followups(run: RunService.Record, targets: Vector[Target]): Vector[Citing]

  trait Sources:
    def targets(run: RunService.Record): Either[Problems, Vector[Target]]
    def assessed(run: RunService.Record, report: Assessment)(using Creator): Either[Problems, Assessment]
    def payload(report: Assessment): Checkpoint.Output

  trait Proposals:
    def known(run: RunService.Record, proposal: ApprovalService.SourceProposal): Either[Problems, Boolean]
    def propose(run: RunService.Record, proposal: ApprovalService.SourceProposal, observations: RunSteps.Observations)(
        using Creator
    ): Either[Problems, Boolean]
    def payload(proposal: ApprovalService.SourceProposal): Checkpoint.Output

  trait Acquisition:
    def queue(run: RunService.Record, doi: Work.Doi, text: Worklist.Text, writes: RunSteps.Writes)(using
        Creator
    ): Either[Problems, Boolean]

  trait Log:
    def append(run: RunService.Record, progress: RunJobs.Progress)(using Creator): Either[Problems, Unit]
    def payload(progress: RunJobs.Progress): Checkpoint.Output

  enum Phase derives CanEqual:
    case Assess, Followups, Propose, Acquire

  trait Messages:
    def failed(phase: Phase, target: Citekey, problems: Problems): RunJobs.Warning
    def retracted(target: Citekey, report: Assessment): RunJobs.Warning
    def closed(
        run: RunService.Record,
        targets: Vector[Target],
        assessed: Assessed,
        followed: Followed
    ): RunJobs.Progress

  trait Owner:
    def targets(run: RunService.Record): Either[Problems, Vector[Target]]
    def assessed(
        run: RunService.Record,
        read: Vector[Checked],
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using
        Creator
    ): Either[Problems, Assessed]
    def followed(
        run: RunService.Record,
        read: Vector[Citing],
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using
        Creator
    ): Either[Problems, Followed]
    def close(
        run: RunService.Record,
        targets: Vector[Target],
        assessed: Assessed,
        followed: Followed,
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using Creator): Either[Problems, RunJobs.Progress]

  object Owner:
    def apply(
        sources: Sources,
        proposals: Proposals,
        acquisition: Acquisition,
        log: Log,
        messages: Messages,
        savepoints: Savepoints
    ): Owner =
      Implementation(sources, proposals, acquisition, log, messages, savepoints)

    final private class Implementation(
        sources: Sources,
        proposals: Proposals,
        acquisition: Acquisition,
        log: Log,
        messages: Messages,
        savepoints: Savepoints
    ) extends Owner:
      def targets(run: RunService.Record): Either[Problems, Vector[Target]] = sources.targets(run)

      def assessed(
          run: RunService.Record,
          read: Vector[Checked],
          writes: RunSteps.Writes,
          observations: RunSteps.Observations
      )(using Creator): Either[Problems, Assessed] =
        read
          .foldLeft[Either[Problems, Vector[Assessment]]](Right(Vector.empty)) { (before, checked) =>
            before.flatMap { done =>
              checked.answer match
                case Left(problems) =>
                  observations.warning(messages.failed(Phase.Assess, checked.target.citekey, problems)).map(_ => done)
                case Right(report) =>
                  savepoints
                    .attempt(writes.write(sources.payload(report))(sources.assessed(run, report))(report))
                    .flatMap {
                      case Left(problems) =>
                        observations
                          .warning(messages.failed(Phase.Assess, checked.target.citekey, problems))
                          .map(_ => done)
                      case Right(published) =>
                        val warned = if report.verdict == Assessment.Verdict.Retracted then
                          observations.warning(messages.retracted(checked.target.citekey, report))
                        else Right(())
                        warned.map(_ => done :+ published)
                    }
            }
          }
          .map(reports =>
            Assessed(
              Assessed.Checked.counted(reports),
              reports.filter(_.verdict == Assessment.Verdict.Retracted).flatMap(_.citekey)
            )
          )

      def followed(
          run: RunService.Record,
          read: Vector[Citing],
          writes: RunSteps.Writes,
          observations: RunSteps.Observations
      )(using Creator): Either[Problems, Followed] =
        val goal = Goal.Slug.lift.carried(run.row.target)
        read
          .foldLeft[Either[Problems, Followed.Facts]](
            Right(Followed.Facts(Vector.empty, Vector.empty, Vector.empty))
          ) { (before, citing) =>
            before.flatMap { collected =>
              citing.answer match
                case Left(problems) =>
                  observations
                    .warning(messages.failed(Phase.Followups, citing.target.citekey, problems))
                    .map(_ => collected)
                case Right(report) =>
                  report.followups
                    .foldLeft[Either[Problems, Followed.Facts]](
                      Right(collected.modify(_.papers).using(_ ++ report.followups))
                    ) { (prior, row) =>
                      prior.flatMap { done =>
                        Action.of(citing.target.citekey, goal, row) match
                          case Action.Ignore                     => Right(done)
                          case action @ Action.Propose(proposal) =>
                            proposals.known(run, proposal).flatMap { found =>
                              val known = found || done.proposed.exists(_.value == proposal)
                              if known then Right(done)
                              else
                                savepoints
                                  .attempt(
                                    writes
                                      .write(proposals.payload(proposal))(
                                        proposals.propose(run, proposal, observations)
                                      )(simulated = true)
                                  )
                                  .flatMap {
                                    case Left(problems) =>
                                      observations
                                        .warning(messages.failed(Phase.Propose, citing.target.citekey, problems))
                                        .map(_ => done)
                                    case Right(changed) =>
                                      Right(if changed then done.modify(_.proposed).using(_ :+ action) else done)
                                  }
                            }
                          case action @ Action.Acquire(doi, text) =>
                            if done.queued.exists(_.doi == doi) then Right(done)
                            else
                              savepoints
                                .attempt(acquisition.queue(run, doi, text, writes))
                                .flatMap {
                                  case Left(problems) =>
                                    observations
                                      .warning(messages.failed(Phase.Acquire, citing.target.citekey, problems))
                                      .map(_ => done)
                                  case Right(changed) =>
                                    Right(if changed then done.modify(_.queued).using(_ :+ action) else done)
                                }
                      }
                    }
            }
          }
          .map(facts =>
            Followed(
              Followed.Citing.counted(facts.papers),
              Followed.Proposed.counted(facts.proposed),
              Followed.Queued.counted(facts.queued)
            )
          )

      def close(
          run: RunService.Record,
          targets: Vector[Target],
          assessed: Assessed,
          followed: Followed,
          writes: RunSteps.Writes,
          observations: RunSteps.Observations
      )(using Creator): Either[Problems, RunJobs.Progress] =
        val line = messages.closed(run, targets, assessed, followed)
        for
          _ <- writes.write(log.payload(line))(log.append(run, line))(())
          _ <- observations.finished(line, None)
        yield line

  trait Codecs:
    def targets: RunSteps.Codec[Vector[Target]]
    def assessed: RunSteps.Codec[Assessed]
    def followed: RunSteps.Codec[Followed]
    def closed: RunSteps.Codec[RunJobs.Progress]
