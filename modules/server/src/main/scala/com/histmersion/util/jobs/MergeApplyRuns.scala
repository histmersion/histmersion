package com.histmersion
package util.jobs
import com.histmersion.util.problem.Problems

import com.histmersion.util.database.Transactor

import com.histmersion.api.jobs.JobState
import com.histmersion.api.exchange.{Bundle, MergeApplyJob, MergeApplyResult, MergePlan}
import com.histmersion.util.data.exchange.{MergeRepo, MergeRow}

import hearth.kindlings.optics.syntax.*

import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import javax.sql.DataSource
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.api.exchange.MergeJobState
import com.histmersion.util.database.WritePermit
import com.histmersion.domain.Creator
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Repository, "pending G11 (a repository stays inside its feature)")
trait MergeApplyRuns:
  def running: Boolean

  def start(bundle: Sha256, planHash: MergeRow.PlanHash)(using WritePermit)(using Creator.New): Job.Id

  def finish(id: Job.Id, outcome: Either[Problems, MergeApplyResult])(using WritePermit): Unit

  def status(id: Job.Id): Option[MergeApplyJob]

object MergeApplyRuns:

  def apply(ds: DataSource): MergeApplyRuns = Implementation(ds)

  final private class Implementation(ds: DataSource) extends MergeApplyRuns:
    def running: Boolean = Transactor(ds).read(JobRepo.mergeApplyRunning)
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def start(bundle: Sha256, planHash: MergeRow.PlanHash)(using WritePermit)(using Creator.New): Job.Id =
      Transactor(ds).write(JobRepo.startMergeApply(MergeRepo.BundleName(bundle.value), planHash))
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def finish(id: Job.Id, outcome: Either[Problems, MergeApplyResult])(using WritePermit): Unit =
      if !Transactor(ds).write(JobRepo.finishMergeApply(id, outcome)) then
        scribe.warn(s"merge apply $id ended, but its row was no longer running (a restart failed it): left as it is")
    def status(id: Job.Id): Option[MergeApplyJob] = Transactor(ds).read(JobRepo.mergeApply(id))

  final case class Run(bundle: Sha256, planHash: MergeRow.PlanHash, outcome: Option[Either[Problems, MergeApplyResult]])

  final class InMemory(state: AtomicReference[Map[Job.Id, Run]] = AtomicReference(Map.empty[Job.Id, Run]))
      extends MergeApplyRuns:
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    private def idOf(n: Int): Job.Id = Job.Id.assume(UUID(0L, n.toLong).toString)

    def running: Boolean = state.get().values.exists(_.outcome.isEmpty)

    def start(bundle: Sha256, planHash: MergeRow.PlanHash)(using WritePermit)(using Creator.New): Job.Id =
      val next = state.updateAndGet(m => m + (idOf(m.size + 1) -> Run(bundle, planHash, None)))
      idOf(next.size)

    def finish(id: Job.Id, outcome: Either[Problems, MergeApplyResult])(using WritePermit): Unit =
      val _ = state.updateAndGet(m =>
        m.get(id).filter(_.outcome.isEmpty).fold(m)(r => m + (id -> r.modify(_.outcome).setTo(Some(outcome))))
      )

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def status(id: Job.Id): Option[MergeApplyJob] =
      state.get().get(id).map { r =>
        val job = MergeApplyJob.Job(id.value)
        val bundle = Bundle.Name(r.bundle.value)
        val plan = MergePlan.PlanHash(r.planHash.value)
        r.outcome match
          case None           => MergeApplyJob(job, MergeJobState.Running, bundle, plan, MergeApplyJob.ElapsedMs(0L))
          case Some(Right(a)) =>
            MergeApplyJob.of(job, JobState.Done, bundle, plan, MergeApplyJob.ElapsedMs(0L), None, Some(a))
          case Some(Left(e)) =>
            MergeApplyJob.of(
              job,
              JobState.Failed,
              bundle,
              plan,
              MergeApplyJob.ElapsedMs(0L),
              Some(MergeApplyJob.Failure.Other(e.toNonEmpty)),
              None
            )
      }
