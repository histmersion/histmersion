package com.histmersion
package util.jobs

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.database.{SharedState, SharedTransactor}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector
import util.runtime.Serial

import scala.caps.SharedCapability

trait MergeApplyRuns extends SharedCapability:
  def start(detail: Job.Detail, output: Job.Output, creator: Creator): Either[Problems, Job]
  def finish(
      job: Id[Job],
      detail: Job.Detail,
      summary: Option[Job.Progress],
      problems: Option[NonEmptyVector[Job.Entry]],
      output: Job.Output
  ): Either[Problems, Job]
  def status(job: Id[Job]): Either[Problems, Job]
  def status(job: Job.Written): Either[Problems, Job]
  def interrupted(): Either[Problems, Job.Count]

object MergeApplyRuns:
  def kind: Job.Kind = Job.Kind("merge-apply")

  private trait Transactions extends SharedCapability:
    def apply[A](work: => Either[Problems, A]): Either[Problems, A]

  private object Transactions:
    final class Database(shared: SharedTransactor) extends Transactions:
      def apply[A](work: => Either[Problems, A]): Either[Problems, A] = shared.atomically(work)
    final class Memory(state: SharedState[Unit]) extends Transactions:
      def apply[A](work: => Either[Problems, A]): Either[Problems, A] = state.atomically(work)

  def apply(jobs: JobService, shared: SharedTransactor): MergeApplyRuns =
    Implementation(jobs, Transactions.Database(shared))

  final private class Implementation(jobs: JobService, transactions: Transactions) extends MergeApplyRuns:
    private val admission = Serial()
    def start(detail: Job.Detail, output: Job.Output, creator: Creator): Either[Problems, Job] = admission {
      transactions {
        for
          active <- jobs.pending(kind)
          _ <- Either.cond(active.isEmpty, (), NonEmptyVector.one(Refused.Busy))
          created <- jobs.create(kind, creator, Some(detail))
          _ <- jobs.transition(created.id, expected = Stage.Queued, to = Stage.Running)
          running <- jobs.output(created.id, output)
        yield running
      }
    }

    def finish(
        job: Id[Job],
        detail: Job.Detail,
        summary: Option[Job.Progress],
        problems: Option[NonEmptyVector[Job.Entry]],
        output: Job.Output
    ): Either[Problems, Job] = admission {
      transactions {
        for
          current <- status(job)
          _ <- Either.cond(
            Stage.same(one = current.stage, other = Stage.Running),
            (),
            NonEmptyVector.one(Job.Problem.Moved(job))
          )
          _ <- jobs.detail(job, detail)
          _ <- jobs.output(job, output)
          finished <- jobs.finished(job, summary, problems)
        yield finished
      }
    }

    def status(job: Id[Job]): Either[Problems, Job] = jobs.find(job).flatMap { found =>
      Either.cond(found.kind == kind, found, NonEmptyVector.one(Job.Problem.Missing(job)))
    }

    def status(job: Job.Written): Either[Problems, Job] = jobs.findWritten(job).flatMap(found => status(found.id))

    def interrupted(): Either[Problems, Job.Count] = admission(transactions(jobs.interrupted(kind)))

  final class InMemory(jobs: JobService, state: SharedState[Unit]) extends MergeApplyRuns:
    private val service = Implementation(jobs, Transactions.Memory(state))
    def start(detail: Job.Detail, output: Job.Output, creator: Creator): Either[Problems, Job] =
      service.start(detail, output, creator)
    def finish(
        job: Id[Job],
        detail: Job.Detail,
        summary: Option[Job.Progress],
        problems: Option[NonEmptyVector[Job.Entry]],
        output: Job.Output
    ): Either[Problems, Job] = service.finish(job, detail, summary, problems, output)
    def status(job: Id[Job]): Either[Problems, Job] = service.status(job)
    def status(job: Job.Written): Either[Problems, Job] = service.status(job)
    def interrupted(): Either[Problems, Job.Count] = service.interrupted()

  enum Refused extends Problem derives CanEqual:
    case Busy
    def outcome: Outcome = Outcome.Conflict
