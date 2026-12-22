package com.histmersion
package domain.library.workflows

import domain.automation.agents.{Checkpoint, RunService, RunSteps}
import domain.automation.approvals.{ApprovalService, DecisionPolicy, DecisionState}
import domain.automation.goals.{GoalRecordService, GoalService, StoredGoal}
import domain.automation.subjects.{AgentRun, Approval, Goal, OpenWork, Subject}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.{Problem, Problems}
import domain.library.Citekey
import domain.library.acquisition.{
  Assessment,
  Discovery,
  DiscoveryControllers,
  Sweeping,
  Work,
  Worklist,
  WorklistService
}
import domain.library.citations.Edge
import domain.library.sources.{Source, SourceService}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import operations.registry.Answers
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock
import java.util.Locale

final class CurrencyServices(
    goals: GoalService,
    goalRecords: GoalRecordService,
    sources: SourceService,
    publication: Assessment.Publication,
    articles: Sweeping.Articles,
    worklist: WorklistService,
    queues: QueueService,
    approvals: ApprovalService,
    proposals: ApprovalService.Proposals,
    settlement: ApprovalService.Effects,
    policy: Live[DecisionPolicy],
    authorizer: Authorizer,
    answers: Answers,
    settings: Live[CurrencyCheck.Settings],
    clock: Clock
) extends CurrencyCheck.Sources,
      CurrencyCheck.Proposals,
      CurrencyCheck.Acquisition,
      CurrencyCheck.Log,
      CurrencyCheck.Messages:
  import CurrencyServices.*

  def targets(run: RunService.Record): Either[Problems, Vector[CurrencyCheck.Target]] = writing(run) {
    for
      state <- goals.snapshot
      goal <- GoalRecordService.located(state, goalOf(run))
      cited <- goal.links
        .filter(_.kind == Goal.Link.Kind.Article)
        .foldLeft[Either[Problems, Vector[Citekey]]](Right(Vector.empty)) { (before, link) =>
          for held <- before; next <- articles.cited(link.ref) yield held ++ next
        }
      direct = goal.links
        .filter(_.kind == Goal.Link.Kind.Source)
        .flatMap(link => Citekey.lift.parsed(link.ref).toOption)
      selected = settings.current.sources.first((direct ++ cited).distinct)
      targets <- CurrencyServices.loaded(selected, sources.get)
    yield targets
  }

  def assessed(run: RunService.Record, report: Assessment)(using creator: Creator): Either[Problems, Assessment] =
    writing(run)(publication.settle(report, Discovery.Mode.Apply, Assessment.Force.Respect, creator))

  def payload(report: Assessment): Checkpoint.Output = Text.output(writeToString(DiscoveryControllers.assessed(report)))

  def known(run: RunService.Record, proposal: ApprovalService.SourceProposal): Either[Problems, Boolean] = writing(run) {
    for
      prior <- approvals.snapshot
      from <- Citekey.lift
        .parsed(proposal.citekey)
        .left
        .map(_ => NonEmptyVector.one(ApprovalService.Refused.Unsupported(proposal.kind)))
      edges <- sources.edges(from)
    yield prior.exists(record =>
      proposals.read(record).toOption.exists {
        case ApprovalService.Content.Source(value) =>
          value.kind == proposal.kind && value.citekey == proposal.citekey && value.status == proposal.status &&
          value.edgeKind == proposal.edgeKind && value.target == proposal.target
        case ApprovalService.Content.Plan(_) | ApprovalService.Content.Subject(_) => false
      }
    ) || edges.outgoing.exists(edge =>
      proposal.target.contains(Subject.lift.carried(edge.to)) && proposal.edgeKind.contains(Text.edge(edge.kind))
    )
  }

  def propose(run: RunService.Record, proposal: ApprovalService.SourceProposal, observations: RunSteps.Observations)(
      using Creator
  ): Either[Problems, Boolean] =
    authorizer
      .lend(Grant.ResearchWrite, principal(run)) {
        approvals
          .propose(
            ApprovalService.Proposed(
              kind = proposal.kind,
              subject = proposal.citekey,
              run = Some(Text.run(run)),
              seq = None,
              payload = proposals.source(proposal),
              details = ApprovalService.Details(
                citekey = Some(proposal.citekey),
                status = proposal.status,
                current = None,
                edgeKind = proposal.edgeKind,
                target = proposal.target
              )
            ),
            if RunJobs.Origin.mode(run.row.specification.origin) == RunJobs.Origin.Mode.Manual then
              policy.current.modify(_.authority).setTo(Set(proposal.kind))
            else policy.current.modify(_.authority).setTo(Set.empty)
          )(settlement)
          .flatMap { record =>
            record.state match
              case DecisionState.Open     => observations.warning(Text.waiting(record, proposal)).map(_ => true)
              case DecisionState.Failed   => observations.warning(Text.failed(record)).map(_ => false)
              case DecisionState.Approved => Right(true)
              case DecisionState.Rejected => Right(false)
          }
      }
      .flatten

  def payload(proposal: ApprovalService.SourceProposal): Checkpoint.Output =
    Checkpoint.Output.lift.carried(proposals.source(proposal))

  def queue(run: RunService.Record, doi: Work.Doi, text: Worklist.Text, writes: RunSteps.Writes)(using
      creator: Creator
  ): Either[Problems, Boolean] = writing(run) {
    for
      all <- worklist.list(Worklist.Scope.All)
      known = Worklist.naming(all, doi)
      result <- writes.write(Text.document(text)) {
        for
          arrived <- worklist.acquire(
            doi,
            Worklist.Added(
              text = text,
              topic = Some(Worklist.Topic.lift.carried(Text.of(s"goal ${goalOf(run).shown}"))),
              status = Worklist.Status.Open,
              reason = None,
              created = None,
              goal = Some(Worklist.Goal.lift.carried(goalOf(run))),
              job = Some(Worklist.Job.lift.carried(Text.run(run))),
              creator = creator
            )
          )
          _ <- goalRecords.link(
            goalOf(run),
            Goal.Link.Kind.QueueItem,
            Text.item(arrived.item.id),
            Some(StoredGoal.Notes.lift.carried(doi))
          )
        yield arrived.arrival == Worklist.Arrival.Added
      }(known.isEmpty)
    yield result
  }

  def append(run: RunService.Record, progress: RunJobs.Progress)(using Creator): Either[Problems, Unit] =
    queues
      .addition(
        QueueItem.Addition(
          list = QueueItem.List.Log,
          text = QueueItem.Text.lift.carried(progress),
          topic = Some(QueueItem.Topic.day(clock)),
          status = QueueItem.Status.Open,
          reason = None,
          createdAt = None,
          goal = Some(goalOf(run)),
          job = Some(QueueItem.Job.lift.carried(Text.run(run)))
        )
      )
      .map(_ => ())

  def payload(progress: RunJobs.Progress): Checkpoint.Output = Text.document(progress)

  def failed(phase: CurrencyCheck.Phase, target: Citekey, problems: Problems): RunJobs.Warning =
    RunJobs.Warning.lift.carried(
      Text.of(
        s"${phase.toString.toLowerCase(Locale.ROOT)} ${target.shown}: ${problems.toVector.map(problem => answers.wire(problem).text.shown).mkString("; ")}"
      )
    )

  def retracted(target: Citekey, report: Assessment): RunJobs.Warning =
    RunJobs.Warning.lift.carried(
      Text.of(
        s"assess: [[${target.shown}]] is RETRACTED — ${DiscoveryControllers.assessed(report).recommendation.shown}"
      )
    )

  def closed(
      run: RunService.Record,
      targets: Vector[CurrencyCheck.Target],
      assessed: CurrencyCheck.Assessed,
      followed: CurrencyCheck.Followed
  ): RunJobs.Progress =
    RunJobs.Progress.lift.carried(
      Text.of(
        s"currency-check goal ${goalOf(run).shown}: ${targets.size} source(s), ${targets.count(_.doi.nonEmpty)} with a DOI; " +
          s"assess: ${assessed.checked.shown} checked, ${assessed.retracted.size} retracted" +
          assessed.retracted.map(key => s" [[${key.shown}]]").mkString +
          s"; followups: ${followed.citing.shown} citing paper(s), ${followed.proposed.shown} edge(s) proposed, " +
          s"${followed.queued.shown} paper(s) queued for acquisition (agent run ${run.row.id.shown.take(8)})"
      )
    )

  private def writing[A](run: RunService.Record)(
      work: Granted.LibraryWrite ?=> Either[Problems, A]
  ): Either[Problems, A] =
    authorizer.lend(Grant.LibraryWrite, principal(run))(work).flatten

  private def principal(run: RunService.Record): Principal = run.row.starter.getOrElse(Principal.Anonymous)

  private def goalOf(run: RunService.Record): Goal.Slug =
    Goal.Slug.lift.carried(run.row.target)

object CurrencyServices:
  private[workflows] def loaded(
      keys: Vector[Citekey],
      read: Citekey -> Either[Problems, Source]
  ): Either[Problems, Vector[CurrencyCheck.Target]] =
    keys
      .foldLeft[Either[Problems, Vector[CurrencyCheck.Target]]](Right(Vector.empty)) { (before, key) =>
        before.flatMap { held =>
          read(key) match
            case Right(source) =>
              Right(
                held :+ CurrencyCheck.Target(
                  source.citekey,
                  source.doi.flatMap(doi => Work.Doi.parsed(Work.Written.lift.carried(doi)))
                )
              )
            case Left(problems) if problems.toVector.forall(missing) => Right(held)
            case Left(problems)                                      => Left(problems)
        }
      }
      .map(_.distinct)

  private def missing(problem: Problem): Boolean = problem match
    case Source.Problem.Missing(_) => true
    case _                         => false

  private object Text extends Newtype[String, Pure]:
    def waiting(record: ApprovalService.Record, proposal: ApprovalService.SourceProposal): RunJobs.Warning =
      val description = if proposal.kind == Approval.Kind("status-change") then
        s"[[${proposal.citekey.shown}]] status → ${proposal.status.fold("?")(_.shown)}"
      else
        s"edge [[${proposal.citekey.shown}]] ${proposal.edgeKind.fold("?")(_.shown)} [[${proposal.target.fold("?")(_.shown)}]]"
      RunJobs.Warning.lift.carried(carry(s"approval ${record.id.shown} waits for a person: $description"))
    def failed(record: ApprovalService.Record): RunJobs.Warning =
      RunJobs.Warning.lift.carried(carry(s"proposal not applied: ${record.result.fold("failed")(_.shown)}"))
    def run(record: RunService.Record): AgentRun.Id = AgentRun.Id.lift.carried(carry(record.row.id.shown))
    private[CurrencyServices] def of(value: String): T = carry(value)
    private[CurrencyServices] def output(value: String): Checkpoint.Output =
      Checkpoint.Output.lift.carried(carry(value))
    def document[A, C](value: A)(using Newtype.Lift[A, String, C]): Checkpoint.Output =
      output(writeToString(unwrap(lift.carried(value))))
    def item(id: Worklist.Id): Subject = Subject.lift.carried(carry(id.shown))
    def edge(kind: Edge.Kind): OpenWork.Text = OpenWork.Text.lift.carried(
      carry(
        kind.toString.replaceAll("([a-z])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT)
      )
    )
