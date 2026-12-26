package com.histmersion
package domain.automation.agents

import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Greater

import java.math.BigDecimal as Decimal
import java.time.Clock

trait RunService:
  def canonical(document: RunJobs.Document): Either[Problems, RunJobs.Document]
  def start(lease: Lease, request: RunService.Request)(using Creator): Either[Problems, RunService.Record]
  def found(id: Id[RunJobs.Row]): Either[Problems, RunService.Record]
  def listed: Either[Problems, Vector[RunService.Record]]
  def recent(states: Set[RunState], since: RunJobs.Stamp): Either[Problems, Vector[RunService.Record]]
  def previous(pipeline: RunJobs.Pipeline, target: RunJobs.Target): Either[Problems, Option[RunService.Record]]
  def observed(lease: Lease, id: Id[RunJobs.Row])(change: RunJobs.Observed -> RunJobs.Observed)(using
      Creator
  ): Either[Problems, RunService.Record]
  def queued(limit: RunJobs.Limit): Either[Problems, Vector[RunService.Record]]
  def queued(pipelines: Set[RunJobs.Pipeline], limit: RunJobs.Limit): Either[Problems, Vector[RunService.Record]]
  def due(pipelines: Set[RunJobs.Pipeline], at: RunJobs.Stamp): Either[Problems, RunService.Found]
  def counted(states: Set[RunState]): Either[Problems, Map[RunState, RunJobs.Count]]
  def transition(lease: Lease, id: Id[RunJobs.Row], expected: RunState, to: RunState)(using
      Creator
  ): Either[Problems, RunService.Record]
  def moved(lease: Lease, id: Id[RunJobs.Row], expected: RunState, to: RunState, change: RunService.Change)(using
      Creator
  ): Either[Problems, RunService.Record]
  def reconcile(lease: Lease)(using Creator): Either[Problems, Vector[RunService.Record]]
  def reconcile(lease: Lease, mark: RunService.Record -> RunJobs.Observed)(using
      Creator
  ): Either[Problems, Vector[RunService.Record]]
  def reconciled(lease: Lease, mark: RunService.Record -> RunJobs.Observed)(using
      Creator
  ): Either[Problems, RunService.Found]
  def publishing[C^, A](lease: Lease, id: Id[RunJobs.Row])(work: (RunService.Record -> Either[Problems, A])^{C})(using
      Creator
  ): Either[Problems, A]

object RunService:
  final case class Found(records: Vector[Record], unreadable: Vector[Problems]) derives CanEqual

  object Found:
    private[agents] def of(found: RunJobs.Found): Found =
      val read = found.rows.map(decoded)
      Found(
        records = read.collect { case Right(record) => record },
        unreadable = found.unreadable ++ read.collect { case Left(problems) => problems }
      )

  trait Documents:
    def canonical(document: RunJobs.Document): Either[Problems, RunJobs.Document]

  final case class DocumentLimits(
      integerDigits: IntegerDigits,
      fractionalDigits: FractionalDigits,
      maxBytes: DocumentBytes
  ):
    def scratch: Scratch.Limits = Scratch.Limits(
      Scratch.Digits.lift.carried(DocumentLimits.Count.combined(integerDigits, fractionalDigits)),
      Scratch.Bytes.lift.carried(DocumentLimits.Count.of(DocumentBytes.value(maxBytes)))
    )
    private[agents] def fits(number: Decimal): Boolean =
      number.scale <= FractionalDigits.value(fractionalDigits) &&
        number.precision.toLong - number.scale.toLong <= IntegerDigits.value(integerDigits).toLong

  object DocumentLimits:
    private object Count extends Newtype[Int, Pure]:
      private[DocumentLimits] def of(value: Int): T = carry(value)
      private[DocumentLimits] def combined(integer: IntegerDigits, fractional: FractionalDigits): T =
        carry(
          Math
            .min(Int.MaxValue.toLong, IntegerDigits.value(integer).toLong + FractionalDigits.value(fractional).toLong)
            .toInt
        )

  type IntegerDigits = IntegerDigits.T
  object IntegerDigits extends Newtype[Int, Greater[0]]:
    private[RunService] def value(digits: IntegerDigits): Int = unwrap(digits)

  type FractionalDigits = FractionalDigits.T
  object FractionalDigits extends Newtype[Int, Greater[-1]]:
    private[RunService] def value(digits: FractionalDigits): Int = unwrap(digits)

  type DocumentBytes = DocumentBytes.T
  object DocumentBytes extends Newtype[Int, Greater[0]]:
    private[RunService] def value(bytes: DocumentBytes): Int = unwrap(bytes)

  final case class Request(
      pipeline: RunJobs.Pipeline,
      target: RunJobs.Target,
      params: RunJobs.Document,
      dry: RunJobs.Dry,
      starter: Option[Principal] = None,
      specification: RunJobs.Specification = RunJobs.Specification.empty
  ) derives CanEqual

  final case class Record(row: RunJobs.Row, state: RunState) derives CanEqual

  final case class Change(specification: Option[RunJobs.Specification], observed: Option[RunJobs.Observed])
      derives CanEqual

  object Change:
    def unchanged: Change = Change(specification = None, observed = None)

  enum Refused extends Problem derives CanEqual:
    case Illegal(id: Id[RunJobs.Row], from: RunState, to: RunState)
    case Unreadable(id: Id[RunJobs.Row], status: RunJobs.Status)

    def outcome: Outcome = this match
      case Illegal(_, _, _) => Outcome.Conflict
      case Unreadable(_, _) => Outcome.Fault

  def apply(jobs: RunJobs, leases: LeaseService, clock: Clock, ids: IdSource, documents: Documents): RunService =
    Implementation(jobs, leases, clock, ids, documents)

  final private class Implementation(
      jobs: RunJobs,
      leases: LeaseService,
      clock: Clock,
      ids: IdSource,
      documents: Documents
  ) extends RunService:
    def canonical(document: RunJobs.Document): Either[Problems, RunJobs.Document] = documents.canonical(document)

    def publishing[C^, A](lease: Lease, id: Id[RunJobs.Row])(work: (Record -> Either[Problems, A])^{C})(using
        Creator
    ): Either[Problems, A] =
      leases.fenced(lease)(jobs.locked(id).flatMap(decoded).flatMap(work))
    def start(lease: Lease, request: Request)(using creator: Creator): Either[Problems, Record] = leases.fenced(lease) {
      val at = RunJobs.Stamp.now(clock)
      canonical(request.params).flatMap { params =>
        jobs
          .insert(
            RunJobs.Row(
              ids.next[RunJobs.Row](),
              RunJobs.Status.lift.carried(RunState.Queued.wire),
              request.pipeline,
              request.target,
              params,
              request.dry,
              creator,
              created = at,
              updated = at,
              starter = request.starter,
              specification = request.specification
            )
          )
          .flatMap(decoded)
      }
    }

    def found(id: Id[RunJobs.Row]): Either[Problems, Record] = jobs.found(id).flatMap(decoded)

    def observed(lease: Lease, id: Id[RunJobs.Row])(
        change: RunJobs.Observed -> RunJobs.Observed
    )(using Creator): Either[Problems, Record] =
      publishing(lease, id) { current =>
        canonicalObserved(change(current.row.observed)).flatMap { observed =>
          jobs
            .transition(
              current.row.modify(_.observed).setTo(observed).modify(_.updated).setTo(RunJobs.Stamp.now(clock)),
              current.row.status
            )
            .flatMap(decoded)
        }
      }

    def listed: Either[Problems, Vector[Record]] = jobs.listed.flatMap(decodedAll)

    def recent(states: Set[RunState], since: RunJobs.Stamp): Either[Problems, Vector[Record]] =
      jobs.recent(states.map(state => RunJobs.Status.lift.carried(state.wire)), since).flatMap(decodedAll)

    private def decodedAll(rows: Vector[RunJobs.Row]): Either[Problems, Vector[Record]] =
      rows.foldLeft[Either[Problems, Vector[Record]]](Right(Vector.empty)) { (prior, row) =>
        for
          records <- prior
          record <- decoded(row)
        yield records :+ record
      }

    def previous(pipeline: RunJobs.Pipeline, target: RunJobs.Target): Either[Problems, Option[Record]] =
      jobs
        .latest(
          pipeline,
          target,
          Set(RunState.Failed, RunState.Cancelled)
            .map(state => RunJobs.Status.lift.carried(state.wire)),
          RunJobs.Dry.No
        )
        .flatMap(_.fold[Either[Problems, Option[Record]]](Right(None))(row => decoded(row).map(Some(_))))

    def queued(limit: RunJobs.Limit): Either[Problems, Vector[Record]] =
      queuedIn(None, limit)

    def queued(pipelines: Set[RunJobs.Pipeline], limit: RunJobs.Limit): Either[Problems, Vector[Record]] =
      queuedIn(Some(pipelines), limit)

    private def queuedIn(
        pipelines: Option[Set[RunJobs.Pipeline]],
        limit: RunJobs.Limit
    ): Either[Problems, Vector[Record]] =
      jobs.matching(RunJobs.Status.lift.carried(RunState.Queued.wire), limit, pipelines).flatMap { rows =>
        rows.foldLeft[Either[Problems, Vector[Record]]](Right(Vector.empty)) { (before, row) =>
          for
            records <- before
            record <- decoded(row)
          yield records :+ record
        }
      }

    def due(pipelines: Set[RunJobs.Pipeline], at: RunJobs.Stamp): Either[Problems, Found] =
      jobs
        .due(
          RunJobs.Due(
            waiting = RunJobs.Status.lift.carried(RunState.Waiting.wire),
            paused = RunJobs.Status.lift.carried(RunState.Paused.wire),
            at = at,
            pipelines = pipelines
          )
        )
        .map(Found.of)

    def counted(states: Set[RunState]): Either[Problems, Map[RunState, RunJobs.Count]] =
      jobs
        .counted(states.map(state => RunJobs.Status.lift.carried(state.wire)))
        .map(found =>
          states.toVector
            .map(state => state -> found.getOrElse(RunJobs.Status.lift.carried(state.wire), RunJobs.Count.none))
            .toMap
        )

    def transition(lease: Lease, id: Id[RunJobs.Row], expected: RunState, to: RunState)(using
        Creator
    ): Either[Problems, Record] = moved(lease, id, expected = expected, to = to, Change.unchanged)

    def moved(lease: Lease, id: Id[RunJobs.Row], expected: RunState, to: RunState, change: Change)(using
        Creator
    ): Either[Problems, Record] = publishing(lease, id) { current =>
      for
        next <- RunState
          .moved(current = current.state, expected = expected, to = to)
          .toRight(
            NonEmptyVector.one(Refused.Illegal(id, from = current.state, to = to))
          )
        observed <- canonicalObserved(change.observed.getOrElse(current.row.observed))
        moved <- jobs.transition(
          current.row
            .modify(_.status)
            .setTo(RunJobs.Status.lift.carried(next.wire))
            .modify(_.specification)
            .using(previous => change.specification.getOrElse(previous))
            .modify(_.observed)
            .setTo(observed)
            .modify(_.updated)
            .setTo(RunJobs.Stamp.now(clock)),
          RunJobs.Status.lift.carried(expected.wire)
        )
        record <- decoded(moved)
      yield record
    }

    private def canonicalObserved(observed: RunJobs.Observed): Either[Problems, RunJobs.Observed] =
      observed.result
        .fold[Either[Problems, RunJobs.Observed]](Right(observed))(document =>
          canonical(document).map(value => observed.modify(_.result).setTo(Some(value)))
        )
        .flatMap(normalized =>
          normalized.continuation.fold[Either[Problems, RunJobs.Observed]](Right(normalized))(frame =>
            canonicalContinuation(frame).map(value => normalized.modify(_.continuation).setTo(Some(value)))
          )
        )

    private def canonicalContinuation(frame: RunJobs.Continuation): Either[Problems, RunJobs.Continuation] =
      for
        output <- canonical(frame.output)
        writes <- frame.writes.foldLeft[Either[Problems, Vector[RunJobs.Document]]](Right(Vector.empty))(
          (before, document) => for kept <- before; normalized <- canonical(document) yield kept :+ normalized
        )
        _ <- Checkpoint.Output
          .collected((output +: writes).map(Checkpoint.Output.lift.carried(_)))
          .fold[Either[Problems, Unit]](Right(()))(combined =>
            canonical(RunJobs.Document.lift.carried(combined)).map(_ => ())
          )
      yield frame.modify(_.output).setTo(output).modify(_.writes).setTo(writes)

    def reconcile(lease: Lease)(using Creator): Either[Problems, Vector[Record]] = reconcile(lease, _.row.observed)

    def reconcile(lease: Lease, mark: Record -> RunJobs.Observed)(using Creator): Either[Problems, Vector[Record]] =
      reconciled(lease, mark).map(_.records)

    def reconciled(lease: Lease, mark: Record -> RunJobs.Observed)(using Creator): Either[Problems, Found] =
      leases.fenced(lease) {
        jobs.every(RunJobs.Status.lift.carried(RunState.Running.wire)).map(Found.of).flatMap { found =>
          found.records
            .filter(_.state == RunState.Running)
            .foldLeft[Either[Problems, Vector[Record]]](Right(Vector.empty)) { (prior, record) =>
              for
                kept <- prior
                paused <- moved(
                  lease,
                  record.row.id,
                  expected = RunState.Running,
                  to = RunState.Paused,
                  Change(specification = None, observed = Some(mark(record)))
                )
              yield kept :+ paused
            }
            .map(paused => Found(paused, found.unreadable))
        }
      }

  final class InMemory(jobs: RunJobs, leases: LeaseService, clock: Clock, ids: IdSource, documents: Documents)
      extends RunService:
    private val service = Implementation(jobs, leases, clock, ids, documents)
    def canonical(document: RunJobs.Document): Either[Problems, RunJobs.Document] = service.canonical(document)
    def start(lease: Lease, request: Request)(using Creator): Either[Problems, Record] = service.start(lease, request)
    def found(id: Id[RunJobs.Row]): Either[Problems, Record] = service.found(id)
    def observed(lease: Lease, id: Id[RunJobs.Row])(change: RunJobs.Observed -> RunJobs.Observed)(using
        Creator
    ): Either[Problems, Record] =
      service.observed(lease, id)(change)
    def listed: Either[Problems, Vector[Record]] = service.listed
    def recent(states: Set[RunState], since: RunJobs.Stamp): Either[Problems, Vector[Record]] =
      service.recent(states, since)
    def previous(pipeline: RunJobs.Pipeline, target: RunJobs.Target): Either[Problems, Option[Record]] =
      service.previous(pipeline, target)
    def queued(limit: RunJobs.Limit): Either[Problems, Vector[Record]] = service.queued(limit)
    def queued(pipelines: Set[RunJobs.Pipeline], limit: RunJobs.Limit): Either[Problems, Vector[Record]] =
      service.queued(pipelines, limit)
    def due(pipelines: Set[RunJobs.Pipeline], at: RunJobs.Stamp): Either[Problems, Found] = service.due(pipelines, at)
    def counted(states: Set[RunState]): Either[Problems, Map[RunState, RunJobs.Count]] = service.counted(states)
    def transition(lease: Lease, id: Id[RunJobs.Row], expected: RunState, to: RunState)(using
        Creator
    ): Either[Problems, Record] = service.transition(lease, id, expected = expected, to = to)
    def moved(lease: Lease, id: Id[RunJobs.Row], expected: RunState, to: RunState, change: Change)(using
        Creator
    ): Either[Problems, Record] = service.moved(lease, id, expected = expected, to = to, change)
    def reconcile(lease: Lease)(using Creator): Either[Problems, Vector[Record]] = service.reconcile(lease)
    def reconcile(lease: Lease, mark: Record -> RunJobs.Observed)(using Creator): Either[Problems, Vector[Record]] =
      service.reconcile(lease, mark)
    def reconciled(lease: Lease, mark: Record -> RunJobs.Observed)(using Creator): Either[Problems, Found] =
      service.reconciled(lease, mark)
    def publishing[C^, A](lease: Lease, id: Id[RunJobs.Row])(work: (Record -> Either[Problems, A])^{C})(using
        Creator
    ): Either[Problems, A] =
      service.publishing(lease, id)(work)

  private def decoded(row: RunJobs.Row): Either[Problems, Record] =
    RunState
      .parsed(RunState.Wire.lift.carried(row.status))
      .map(Record(row, _))
      .toRight(
        NonEmptyVector.one(Refused.Unreadable(row.id, row.status))
      )
