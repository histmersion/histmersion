package com.histmersion
package domain.automation.agents

import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import java.time.Clock

trait RunService:
  def start(lease: Lease, request: RunService.Request)(using Creator): Either[Problems, RunService.Record]
  def found(id: Id[RunJobs.Row]): Either[Problems, RunService.Record]
  def listed: Either[Problems, Vector[RunService.Record]]
  def observed(lease: Lease, id: Id[RunJobs.Row])(change: RunJobs.Observed -> RunJobs.Observed)(using
      Creator
  ): Either[Problems, RunService.Record]
  def queued(limit: RunJobs.Limit): Either[Problems, Vector[RunService.Record]]
  def queued(pipelines: Set[RunJobs.Pipeline], limit: RunJobs.Limit): Either[Problems, Vector[RunService.Record]]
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
  def publishing[C^, A](lease: Lease, id: Id[RunJobs.Row])(work: (RunService.Record -> Either[Problems, A])^{C})(using
      Creator
  ): Either[Problems, A]

object RunService:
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

  def apply(jobs: RunJobs, leases: LeaseService, clock: Clock, ids: IdSource): RunService =
    Implementation(jobs, leases, clock, ids)

  final private class Implementation(jobs: RunJobs, leases: LeaseService, clock: Clock, ids: IdSource)
      extends RunService:
    def publishing[C^, A](lease: Lease, id: Id[RunJobs.Row])(work: (Record -> Either[Problems, A])^{C})(using
        Creator
    ): Either[Problems, A] =
      leases.fenced(lease)(jobs.locked(id).flatMap(decoded).flatMap(work))
    def start(lease: Lease, request: Request)(using creator: Creator): Either[Problems, Record] = leases.fenced(lease) {
      val at = RunJobs.Stamp.now(clock)
      jobs
        .insert(
          RunJobs.Row(
            ids.next[RunJobs.Row](),
            RunJobs.Status.lift.carried(RunState.Queued.wire),
            request.pipeline,
            request.target,
            request.params,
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

    def found(id: Id[RunJobs.Row]): Either[Problems, Record] = jobs.found(id).flatMap(decoded)

    def observed(lease: Lease, id: Id[RunJobs.Row])(
        change: RunJobs.Observed -> RunJobs.Observed
    )(using Creator): Either[Problems, Record] =
      publishing(lease, id) { current =>
        jobs
          .transition(
            current.row.modify(_.observed).using(change).modify(_.updated).setTo(RunJobs.Stamp.now(clock)),
            current.row.status
          )
          .flatMap(decoded)
      }

    def listed: Either[Problems, Vector[Record]] = jobs.listed.flatMap { rows =>
      rows.foldLeft[Either[Problems, Vector[Record]]](Right(Vector.empty)) { (prior, row) =>
        for
          records <- prior
          record <- decoded(row)
        yield records :+ record
      }
    }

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
        moved <- jobs.transition(
          current.row
            .modify(_.status)
            .setTo(RunJobs.Status.lift.carried(next.wire))
            .modify(_.specification)
            .using(previous => change.specification.getOrElse(previous))
            .modify(_.observed)
            .using(previous => change.observed.getOrElse(previous))
            .modify(_.updated)
            .setTo(RunJobs.Stamp.now(clock)),
          RunJobs.Status.lift.carried(expected.wire)
        )
        record <- decoded(moved)
      yield record
    }

    def reconcile(lease: Lease)(using Creator): Either[Problems, Vector[Record]] = reconcile(lease, _.row.observed)

    def reconcile(lease: Lease, mark: Record -> RunJobs.Observed)(using Creator): Either[Problems, Vector[Record]] =
      leases.fenced(lease) {
        listed.flatMap { records =>
          records.filter(_.state == RunState.Running).foldLeft[Either[Problems, Vector[Record]]](Right(Vector.empty)) {
            (prior, record) =>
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
        }
      }

  final class InMemory(jobs: RunJobs, leases: LeaseService, clock: Clock, ids: IdSource) extends RunService:
    private val service = Implementation(jobs, leases, clock, ids)
    def start(lease: Lease, request: Request)(using Creator): Either[Problems, Record] = service.start(lease, request)
    def found(id: Id[RunJobs.Row]): Either[Problems, Record] = service.found(id)
    def observed(lease: Lease, id: Id[RunJobs.Row])(change: RunJobs.Observed -> RunJobs.Observed)(using
        Creator
    ): Either[Problems, Record] =
      service.observed(lease, id)(change)
    def listed: Either[Problems, Vector[Record]] = service.listed
    def queued(limit: RunJobs.Limit): Either[Problems, Vector[Record]] = service.queued(limit)
    def queued(pipelines: Set[RunJobs.Pipeline], limit: RunJobs.Limit): Either[Problems, Vector[Record]] =
      service.queued(pipelines, limit)
    def transition(lease: Lease, id: Id[RunJobs.Row], expected: RunState, to: RunState)(using
        Creator
    ): Either[Problems, Record] = service.transition(lease, id, expected = expected, to = to)
    def moved(lease: Lease, id: Id[RunJobs.Row], expected: RunState, to: RunState, change: Change)(using
        Creator
    ): Either[Problems, Record] = service.moved(lease, id, expected = expected, to = to, change)
    def reconcile(lease: Lease)(using Creator): Either[Problems, Vector[Record]] = service.reconcile(lease)
    def reconcile(lease: Lease, mark: Record -> RunJobs.Observed)(using Creator): Either[Problems, Vector[Record]] =
      service.reconcile(lease, mark)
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
