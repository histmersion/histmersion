package com.histmersion
package domain.automation.approvals

import domain.automation.agents.Checkpoint
import domain.automation.subjects.{AgentRun, Approval, OpenWork, Proposal, Subject}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.database.{Savepoints, SharedMemory, SharedState, SharedTransactor}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Duration, Instant}
import java.time.temporal.ChronoUnit

trait ApprovalService:
  def open(proposed: ApprovalService.Proposed)(using Creator): Either[Problems, ApprovalService.Record]
  def propose(proposed: ApprovalService.Proposed, policy: DecisionPolicy)(effects: ApprovalService.Effects)(using
      Granted[Permission.ResearchWrite],
      Creator
  ): Either[Problems, ApprovalService.Record]
  def found(id: Approval.Id): Either[Problems, ApprovalService.Record]
  def snapshot: Either[Problems, Vector[ApprovalService.Record]]
  def outlines: Either[Problems, Vector[ApprovalService.Outline]]
  def chosen(ids: Set[Approval.Id]): Either[Problems, Vector[ApprovalService.Record]]
  def pending(since: ApprovalService.At): Either[Problems, Vector[ApprovalService.Record]]
  def tally: Either[Problems, ApprovalService.Tally]
  def forRun(run: AgentRun.Id): Either[Problems, Vector[ApprovalService.Record]]
  def forStep(run: AgentRun.Id, seq: Checkpoint.Seq): Either[Problems, Option[ApprovalService.Record]]
  def decide(id: Approval.Id, decision: ApprovalService.Decision, note: Option[ApprovalService.Note])(
      effects: ApprovalService.Effects
  )(using Granted[Permission.ResearchWrite], Creator): Either[Problems, ApprovalService.Record]
  def closeForRun(run: AgentRun.Id, why: ApprovalService.Result)(using
      Creator
  ): Either[Problems, Vector[ApprovalService.Record]]

object ApprovalService:
  type Payload = Payload.T
  object Payload extends Newtype[String, Pure]
  type Note = Note.T
  object Note extends Newtype[String, Pure]:
    def cleaned(note: Note): Option[Note] = Option.when(unwrap(note).trim.nonEmpty)(carry(unwrap(note).trim))
    private[approvals] def byAutopilot(note: Note): Boolean = unwrap(note).startsWith("autopilot:")

  enum Decider(val wire: Decider.Wire) derives CanEqual:
    case Person extends Decider(Decider.Wire("person"))
    case Auto extends Decider(Decider.Wire("auto"))
    case Autopilot extends Decider(Decider.Wire("autopilot"))

  object Decider:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

    def of(outline: Outline): Option[Decider] =
      if outline.state == DecisionState.Open then None
      else if outline.note.exists(Note.byAutopilot) then Some(Autopilot)
      else if outline.note.isEmpty && Result.actor(outline.result) == OpenWork.Actor.Agents then Some(Auto)
      else Some(Person)
  type Result = Result.T
  object Result extends Newtype[String, Pure]:
    private[approvals] def automatic(result: Result): Result =
      carry("applied automatically: " + unwrap(result).stripPrefix("applied: "))
    private[approvals] def automaticFailure(result: Result): Result =
      carry("automatic decision failed: " + unwrap(result))
    def actor(result: Option[Result]): OpenWork.Actor =
      if result.exists(value =>
          unwrap(value).startsWith("applied automatically") || unwrap(value).startsWith("approved automatically") ||
            unwrap(value).startsWith("automatic decision failed:")
        )
      then OpenWork.Actor.Agents
      else OpenWork.Actor.Owner
  type At = At.T
  object At extends Newtype[Instant, Pure]:
    def now(clock: Clock): At = carry(clock.instant().truncatedTo(ChronoUnit.MICROS))
    def after(at: At, wait: Duration): At = carry(unwrap(at).plus(wait))

  type Size = Size.T
  object Size extends Newtype[Int, Pure]:
    def bounded(asked: Option[Size], page: Size, most: Size): Size = carry(
      asked.fold(unwrap(page))(unwrap).max(1).min(unwrap(most).max(1))
    )
    private[approvals] def count(size: Size): Int = unwrap(size)

  final case class Tally(open: Tally.Open, latest: Option[At]) derives CanEqual

  object Tally:
    type Open = Open.T
    object Open extends Newtype[Int, Pure]:
      private[approvals] def counted(records: Int): Open = carry(records)

    def of(records: Vector[Record]): Tally =
      Tally(
        open = Open.counted(records.count(_.state == DecisionState.Open)),
        latest = records.flatMap(record => record.created +: record.decided.toVector).maxOption
      )

  final case class Limits(page: Size, most: Size, note: Size)
  final case class Settings(limits: Limits, autoWait: Option[Duration])

  enum Decision derives CanEqual:
    case Approve, Reject

  final case class Proposed(
      kind: Approval.Kind,
      subject: Subject,
      run: Option[AgentRun.Id],
      seq: Option[Checkpoint.Seq],
      payload: Payload,
      details: Details = Details.empty
  ) derives CanEqual

  final case class Details(
      citekey: Option[Subject],
      status: Option[OpenWork.Text],
      current: Option[OpenWork.Text],
      edgeKind: Option[OpenWork.Text],
      target: Option[Subject]
  ) derives CanEqual

  object Details:
    def empty: Details = Details(citekey = None, status = None, current = None, edgeKind = None, target = None)

  final case class Record(
      id: Approval.Id,
      proposed: Proposed,
      state: DecisionState,
      creator: Creator,
      created: At,
      decided: Option[At],
      note: Option[Note],
      result: Option[Result]
  ) derives CanEqual:
    def outline: Outline = Outline(
      id = id,
      kind = proposed.kind,
      subject = proposed.subject,
      run = proposed.run,
      seq = proposed.seq,
      details = proposed.details,
      state = state,
      creator = creator,
      created = created,
      decided = decided,
      note = note,
      result = result
    )

  final case class Outline(
      id: Approval.Id,
      kind: Approval.Kind,
      subject: Subject,
      run: Option[AgentRun.Id],
      seq: Option[Checkpoint.Seq],
      details: Details,
      state: DecisionState,
      creator: Creator,
      created: At,
      decided: Option[At],
      note: Option[Note],
      result: Option[Result]
  ) derives CanEqual

  trait Effects:
    def validate(record: Record): Either[Problems, Unit]
    def apply(record: Record)(using Granted[Permission.ResearchWrite], Creator): Either[Problems, Result]
    def failed(problems: Problems): Result
    def continuation: Result = Result("approved — the run that proposed it continues and applies it")

  enum Content:
    case Source(value: SourceProposal)
    case Plan(value: OpenWork.Plan)
    case Subject(value: Proposal)

  final case class SourceProposal(
      kind: Approval.Kind,
      citekey: Subject,
      status: Option[OpenWork.Text],
      edgeKind: Option[OpenWork.Text],
      target: Option[Subject],
      evidence: Option[OpenWork.Text],
      quote: Option[OpenWork.Text]
  ) derives CanEqual

  trait Proposals:
    def read(record: Record): Either[Problems, Content]
    def source(value: SourceProposal): Payload
    def plan(value: OpenWork.Plan): Payload
    def subject(value: Proposal): Payload

  final case class RunContext(goal: Option[Subject], manager: Option[Subject])
  trait Runs:
    def facts(runs: Set[AgentRun.Id]): Either[Problems, Map[AgentRun.Id, RunContext]]

  object Runs:
    def unavailable: Runs = Unavailable()
    final private class Unavailable extends Runs:
      def facts(runs: Set[AgentRun.Id]): Either[Problems, Map[AgentRun.Id, RunContext]] =
        if runs.isEmpty then Right(Map.empty) else refused(Refused.RunsUnavailable)

  enum Refused extends Problem derives CanEqual:
    case Missing(id: Approval.Id)
    case Decided(id: Approval.Id)
    case Unreadable(id: Approval.Id)
    case Unsupported(kind: Approval.Kind)
    case MissingRun
    case RunsUnavailable

    def outcome: Outcome = this match
      case Missing(_)      => Outcome.NotFound
      case Decided(_)      => Outcome.Conflict
      case Unreadable(_)   => Outcome.Fault
      case Unsupported(_)  => Outcome.Unavailable
      case MissingRun      => Outcome.Usage
      case RunsUnavailable => Outcome.Unavailable

  trait Repository:
    def insert(proposed: Proposed, at: At)(using WriteTx, Creator): Either[Problems, Record]
    def found(id: Approval.Id)(using ReadTx): Either[Problems, Record]
    def locked(id: Approval.Id)(using WriteTx): Either[Problems, Record]
    def snapshot(using ReadTx): Either[Problems, Vector[Record]]
    def outlines(using ReadTx): Either[Problems, Vector[Outline]]
    def chosen(ids: Set[Approval.Id])(using ReadTx): Either[Problems, Vector[Record]]
    def pending(since: At)(using ReadTx): Either[Problems, Vector[Record]]
    def tally(using ReadTx): Either[Problems, Tally]
    def forRun(run: AgentRun.Id)(using ReadTx): Either[Problems, Vector[Record]]
    def forStep(run: AgentRun.Id, seq: Checkpoint.Seq)(using ReadTx): Either[Problems, Option[Record]]
    def settle(record: Record, to: DecisionState, at: At, note: Option[Note], result: Result)(using
        WriteTx
    ): Either[Problems, Record]

  private[approvals] def blocking(kind: Approval.Kind): Boolean =
    kind == Approval.Kind("goal-plan") || kind == Approval.Kind("article-publish")

  private def refused[A](problem: Refused): Either[Problems, A] = Left(NonEmptyVector.one(problem))

  private def openable(proposed: Proposed): Either[Problems, Unit] =
    if proposed.seq.nonEmpty && proposed.run.isEmpty || blocking(
        proposed.kind
      ) && (proposed.run.isEmpty || proposed.seq.isEmpty)
    then refused(Refused.MissingRun)
    else Right(())

  def apply(
      transactor: Transactor,
      shared: SharedTransactor & Savepoints,
      repository: Repository,
      clock: Clock
  ): ApprovalService =
    Implementation(transactor, shared, repository, clock)

  final private class Implementation(
      transactor: Transactor,
      shared: SharedTransactor & Savepoints,
      repository: Repository,
      clock: Clock
  ) extends ApprovalService:
    def open(proposed: Proposed)(using Creator): Either[Problems, Record] =
      openable(proposed).flatMap(_ => transactor.write(repository.insert(proposed, At.now(clock))))
    def propose(proposed: Proposed, policy: DecisionPolicy)(effects: Effects)(using
        Granted[Permission.ResearchWrite],
        Creator
    ): Either[Problems, Record] = shared.atomically(ApprovalService.propose(this, proposed, policy, effects))
    def found(id: Approval.Id): Either[Problems, Record] = transactor.read(repository.found(id))
    def snapshot: Either[Problems, Vector[Record]] = transactor.read(repository.snapshot)
    def outlines: Either[Problems, Vector[Outline]] = transactor.read(repository.outlines)
    def chosen(ids: Set[Approval.Id]): Either[Problems, Vector[Record]] =
      if ids.isEmpty then Right(Vector.empty) else transactor.read(repository.chosen(ids))
    def pending(since: At): Either[Problems, Vector[Record]] = transactor.read(repository.pending(since))
    def tally: Either[Problems, Tally] = transactor.read(repository.tally)
    def forRun(run: AgentRun.Id): Either[Problems, Vector[Record]] = transactor.read(repository.forRun(run))
    def forStep(run: AgentRun.Id, seq: Checkpoint.Seq): Either[Problems, Option[Record]] =
      transactor.read(repository.forStep(run, seq))

    def decide(id: Approval.Id, decision: Decision, note: Option[Note])(
        effects: Effects
    )(using Granted[Permission.ResearchWrite], Creator): Either[Problems, Record] =
      shared.atomically {
        for
          record <- transactor.write(repository.locked(id))
          _ <- if record.state == DecisionState.Open then Right(()) else refused(Refused.Decided(id))
          outcome <- shared.attempt(effect(record, decision, effects))
          settled <- transactor.write(
            repository.settle(
              record,
              DecisionState.settled(record.state, decision, outcome.isRight),
              At.now(clock),
              note.flatMap(Note.cleaned),
              outcome.fold(effects.failed, identity)
            )
          )
        yield settled
      }

    def closeForRun(run: AgentRun.Id, why: Result)(using Creator): Either[Problems, Vector[Record]] =
      shared.atomically {
        forRun(run).flatMap(
          _.filter(record =>
            record.proposed.run.contains(run) && record.proposed.seq.nonEmpty && record.state == DecisionState.Open
          ).sortBy(_.id).foldLeft[Either[Problems, Vector[Record]]](Right(Vector.empty)) { (before, record) =>
            before.flatMap(done =>
              transactor.write(repository.locked(record.id)).flatMap { locked =>
                if locked.state != DecisionState.Open then Right(done)
                else
                  transactor
                    .write(repository.settle(locked, DecisionState.Rejected, At.now(clock), None, why))
                    .map(done :+ _)
              }
            )
          }
        )
      }

  final class InMemory(memory: SharedMemory, state: SharedState[Vector[Record]], clock: Clock) extends ApprovalService:
    def propose(proposed: Proposed, policy: DecisionPolicy)(effects: Effects)(using
        Granted[Permission.ResearchWrite],
        Creator
    ): Either[Problems, Record] = memory.atomically(ApprovalService.propose(this, proposed, policy, effects))

    def open(proposed: Proposed)(using creator: Creator): Either[Problems, Record] = memory.atomically {
      openable(proposed).map { _ =>
        val before = state.get()
        before
          .find(row => conflicts(row, proposed))
          .getOrElse {
            val id = next(before)
            val row = Record(id, proposed, DecisionState.Open, creator, At.now(clock), None, None, None)
            state.set(before :+ row)
            row
          }
      }
    }
    def found(id: Approval.Id): Either[Problems, Record] =
      state.get().find(_.id == id).toRight(NonEmptyVector.one(Refused.Missing(id)))
    def snapshot: Either[Problems, Vector[Record]] = Right(ordered(state.get()))
    def outlines: Either[Problems, Vector[Outline]] = Right(ordered(state.get()).map(_.outline))
    def chosen(ids: Set[Approval.Id]): Either[Problems, Vector[Record]] =
      Right(ordered(state.get().filter(row => ids(row.id))))
    def pending(since: At): Either[Problems, Vector[Record]] =
      Right(ordered(state.get().filter(row => ApprovalService.pending(row, since))))
    def tally: Either[Problems, Tally] = Right(Tally.of(state.get()))
    def forRun(run: AgentRun.Id): Either[Problems, Vector[Record]] =
      Right(ordered(state.get().filter(_.proposed.run.contains(run))).reverse)
    def forStep(run: AgentRun.Id, seq: Checkpoint.Seq): Either[Problems, Option[Record]] = Right(
      state.get().find(row => row.proposed.run.contains(run) && row.proposed.seq.contains(seq))
    )
    def decide(id: Approval.Id, decision: Decision, note: Option[Note])(
        effects: Effects
    )(using Granted[Permission.ResearchWrite], Creator): Either[Problems, Record] =
      memory.atomically {
        for
          record <- found(id)
          _ <- if record.state == DecisionState.Open then Right(()) else refused(Refused.Decided(id))
          outcome <- memory.attempt(effect(record, decision, effects))
        yield kept(
          record,
          DecisionState.settled(record.state, decision, outcome.isRight),
          note.flatMap(Note.cleaned),
          outcome.fold(effects.failed, identity)
        )
      }
    def closeForRun(run: AgentRun.Id, why: Result)(using Creator): Either[Problems, Vector[Record]] = memory.atomically {
      Right(
        state
          .get()
          .filter(record =>
            record.proposed.run.contains(run) && record.proposed.seq.nonEmpty && record.state == DecisionState.Open
          )
          .sortBy(_.id)
          .map(record => kept(record, DecisionState.Rejected, None, why))
      )
    }
    private def kept(record: Record, to: DecisionState, note: Option[Note], result: Result): Record =
      val settled = record
        .modify(_.state)
        .setTo(to)
        .modify(_.decided)
        .setTo(Some(At.now(clock)))
        .modify(_.note)
        .setTo(note)
        .modify(_.result)
        .setTo(Some(result))
      state.set(state.get().map(row => if row.id == record.id then settled else row))
      settled

  private object Sequence extends Newtype[Long, Pure]:
    def after(ids: Vector[Approval.Id]): Approval.Id =
      Approval.Id.lift.carried(carry(ids.map(id => unwrap(lift.carried(id))).maxOption.getOrElse(0L) + 1L))

  private def next(rows: Vector[Record]): Approval.Id = Sequence.after(rows.map(_.id))
  private def conflicts(row: Record, proposed: Proposed): Boolean =
    val before = row.proposed.details
    val asked = proposed.details
    proposed.seq.nonEmpty && row.proposed.run == proposed.run && row.proposed.seq == proposed.seq ||
    row.state == DecisionState.Open && row.proposed.kind == proposed.kind && asked.citekey.nonEmpty &&
    before.citekey == asked.citekey && before.status.getOrElse(OpenWork.Text("")) == asked.status.getOrElse(
      OpenWork.Text("")
    ) &&
    before.edgeKind.getOrElse(OpenWork.Text("")) == asked.edgeKind.getOrElse(OpenWork.Text("")) && before.target
      .getOrElse(Subject("")) == asked.target.getOrElse(Subject(""))
  def ordered(rows: Vector[Record]): Vector[Record] =
    rows.sortBy(row => (row.created, row.id))(using summon[Ordering[(At, Approval.Id)]].reverse)

  private def pending(row: Record, since: At): Boolean =
    row.state == DecisionState.Open || row.decided.exists(at => summon[Ordering[At]].gteq(at, since))

  private def effect(record: Record, decision: Decision, effects: Effects)(using
      Granted[Permission.ResearchWrite]
  ): Either[Problems, Result] =
    if decision == Decision.Reject then Right(Result("rejected"))
    else
      effects.validate(record).flatMap { _ =>
        if blocking(record.proposed.kind) then Right(effects.continuation)
        else effects(record)(using summon[Granted[Permission.ResearchWrite]], record.creator)
      }

  private def propose(service: ApprovalService, proposed: Proposed, policy: DecisionPolicy, effects: Effects)(using
      Granted[Permission.ResearchWrite],
      Creator
  ): Either[Problems, Record] =
    service.open(proposed).flatMap { record =>
      if record.state != DecisionState.Open || policy.actor(record.proposed.kind) != OpenWork.Actor.Agents then
        Right(record)
      else
        val automatic = new Effects:
          def validate(record: Record): Either[Problems, Unit] = effects.validate(record)
          def apply(record: Record)(using Granted[Permission.ResearchWrite], Creator): Either[Problems, Result] =
            effects(record).map(Result.automatic)
          def failed(problems: Problems): Result = Result.automaticFailure(effects.failed(problems))
          override def continuation: Result = Result("approved automatically (agents.approvals)")
        service.decide(record.id, Decision.Approve, None)(automatic)
    }
