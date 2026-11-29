package com.histmersion
package util.jobs
import com.histmersion.util.problem.Problem

import com.histmersion.util.database.Transactor
import com.histmersion.api.log.LogEvent
import com.augustnagro.magnum.DbCon
import com.histmersion.domain.automation.{Pipeline, Run}

import com.histmersion.util.database.NewtypeColumns.given
import hearth.kindlings.optics.syntax.*

import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import com.histmersion.util.database.WritePermit
import com.histmersion.domain.Creator
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
@tolerated(LintRule.Prefix, "pending G9 (namespaces, not prefixes)")
trait JobRuns:
  def create(run: RunRow)(using WritePermit)(using Creator.New): Run.Id

  def createIn(run: RunRow)(using DbCon)(using WritePermit)(using Creator.New): Run.Id

  def pipelineVersion(id: Run.Id): Option[Pipeline.Version]

  def trace(id: Run.Id): Option[LogEvent.Trace]
  def heartbeat(kind: Job.Kind, id: Run.Id)(using WritePermit): Unit

  def count(kind: Job.Kind, statuses: (RunRow.Status, RunRow.Status)): RowCount

  def move(
      kind: Job.Kind,
      id: Run.Id,
      from: RunRow.Status,
      to: RunRow.Status,
      error: Option[Problem],
      progress: Option[JobRow.Progress],
      resumeAt: Option[Instant]
  )(using WritePermit): Boolean

  def due(kind: Job.Kind, paused: RunRow.Status, now: Instant): Vector[Run.Id]

  def pausedWaiting(
      kind: Job.Kind,
      paused: RunRow.Status,
      now: Instant
  ): Vector[(Run.Id, Pipeline.Wire, Option[RunRow.Model], Option[Problem], Option[JobRepo.ResumeAt])]

  def progress(kind: Job.Kind, id: Run.Id, text: JobRow.Progress)(using WritePermit): Unit
  def warn(kind: Job.Kind, id: Run.Id, warning: JobRepo.WarningText)(using WritePermit): Unit
  def budget(kind: Job.Kind, id: Run.Id, usd: Option[BigDecimal], tokens: Option[JobRepo.TokenBudget])(using
      WritePermit
  ): Unit

  def reconcile(
      kind: Job.Kind,
      running: RunRow.Status,
      paused: RunRow.Status,
      error: Problem,
      queued: RunRow.Status,
      except: List[Run.Id]
  )(using WritePermit): (Vector[(Run.Id, Option[RunRow.Origin])], Vector[Run.Id])

  def resumeAt(kind: Job.Kind, id: Run.Id, paused: RunRow.Status, at: Instant)(using WritePermit): Boolean

object JobRuns:
  def apply(db: Transactor): JobRuns = Implementation(db)

  final private class Implementation(db: Transactor) extends JobRuns:
    def create(run: RunRow)(using WritePermit)(using Creator.New): Run.Id = db.write(JobRepo.insertRun(run))
    def createIn(run: RunRow)(using DbCon)(using WritePermit)(using Creator.New): Run.Id = JobRepo.insertRun(run)
    def pipelineVersion(id: Run.Id): Option[Pipeline.Version] = db.read(JobRepo.runPipelineVersion(id))
    def trace(id: Run.Id): Option[LogEvent.Trace] = db.read(JobRepo.traceOf(id))
    def heartbeat(kind: Job.Kind, id: Run.Id)(using WritePermit): Unit = db.write(JobRepo.runHeartbeat(kind, id))
    def count(kind: Job.Kind, statuses: (RunRow.Status, RunRow.Status)): RowCount =
      db.read(JobRepo.runsIn(kind, statuses))
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def move(
        kind: Job.Kind,
        id: Run.Id,
        from: RunRow.Status,
        to: RunRow.Status,
        error: Option[Problem],
        progress: Option[JobRow.Progress],
        resumeAt: Option[Instant]
    )(using WritePermit): Boolean =
      db.write(JobRepo.moveRun(kind, id, from, to, error, progress, resumeAt.map(t => JobRepo.ResumeAt(t.toString))))
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def due(kind: Job.Kind, paused: RunRow.Status, now: Instant): Vector[Run.Id] =
      db.read(JobRepo.runsDue(kind, paused, JobRepo.DueAt(now.toString)))
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def pausedWaiting(
        kind: Job.Kind,
        paused: RunRow.Status,
        now: Instant
    ): Vector[(Run.Id, Pipeline.Wire, Option[RunRow.Model], Option[Problem], Option[JobRepo.ResumeAt])] =
      db.read(JobRepo.runsPausedUntil(kind, paused, JobRepo.DueAt(now.toString)))
    def progress(kind: Job.Kind, id: Run.Id, text: JobRow.Progress)(using WritePermit): Unit =
      db.write(JobRepo.runProgress(kind, id, text))
    def warn(kind: Job.Kind, id: Run.Id, warning: JobRepo.WarningText)(using WritePermit): Unit =
      db.write(JobRepo.runWarning(kind, id, warning))
    def budget(kind: Job.Kind, id: Run.Id, usd: Option[BigDecimal], tokens: Option[JobRepo.TokenBudget])(using
        WritePermit
    ): Unit =
      db.write(JobRepo.runBudget(kind, id, usd, tokens))
    def reconcile(
        kind: Job.Kind,
        running: RunRow.Status,
        paused: RunRow.Status,
        error: Problem,
        queued: RunRow.Status,
        except: List[Run.Id]
    )(using WritePermit): (Vector[(Run.Id, Option[RunRow.Origin])], Vector[Run.Id]) =
      db.write(JobRepo.runsReconciled(kind, running, paused, error, queued, except))
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def resumeAt(kind: Job.Kind, id: Run.Id, paused: RunRow.Status, at: Instant)(using WritePermit): Boolean =
      db.write(JobRepo.runResumesAt(kind, id, paused, JobRepo.ResumeAt(at.toString)))

  final class InMemory(state: AtomicReference[Map[Run.Id, JobRunState]], now: () => Instant) extends JobRuns:
    private val stamp = java.util.concurrent.atomic.AtomicLong(0L)
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    private def touched(r: JobRunState): JobRunState =
      r.modify(_.updated).setTo(JobRunState.Updated(stamp.incrementAndGet())).modify(_.updatedAt).setTo(now())
    private def change(kind: Job.Kind, id: Run.Id)(f: JobRunState => JobRunState): Boolean = changeIf(id, of(kind))(f)
    private def changeIf(id: Run.Id, p: JobRunState => Boolean)(f: JobRunState => JobRunState): Boolean =
      val before = state.get
      val after = state.updateAndGet(m => m.get(id).filter(p).fold(m)(r => m.updated(id, f(r))))
      before.get(id) != after.get(id)

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    private def of(kind: Job.Kind)(r: JobRunState): Boolean = r.row.kind.value == kind.value

    def get(id: Run.Id): Option[JobRunState] = state.get.get(id)

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def all: List[JobRunState] = state.get.values.toList.sortBy[Long](_.created.value)

    def stamped(id: Run.Id): Unit = changeIf(id, _ => true)(touched): Unit

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def create(run: RunRow)(using WritePermit)(using Creator.New): Run.Id =
      val id = Run.Id.applyUnsafe(java.util.UUID.randomUUID().toString)
      val n = stamp.incrementAndGet()
      val _ = state.updateAndGet(
        _.updated(
          id, {
            val at = now()
            JobRunState(
              JobRunState.Id(id.value),
              run,
              None,
              None,
              None,
              Nil,
              None,
              JobRunState.Created(n),
              JobRunState.Updated(n),
              at,
              at
            )
          }
        )
      )
      id
    def createIn(run: RunRow)(using DbCon)(using WritePermit)(using Creator.New): Run.Id = create(run)
    def pipelineVersion(id: Run.Id): Option[Pipeline.Version] = get(id).map(_.row.pipelineVersion)
    def trace(id: Run.Id): Option[LogEvent.Trace] = None
    def heartbeat(kind: Job.Kind, id: Run.Id)(using WritePermit): Unit =
      val _ = change(kind, id)(_.modify(_.heartbeatAt).setTo(Some(now())))
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def count(kind: Job.Kind, statuses: (RunRow.Status, RunRow.Status)): RowCount =
      RowCount(
        state.get.values.count(r => of(kind)(r) && (r.row.status == statuses._1 || r.row.status == statuses._2))
      )
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def move(
        kind: Job.Kind,
        id: Run.Id,
        from: RunRow.Status,
        to: RunRow.Status,
        error: Option[Problem],
        progress: Option[JobRow.Progress],
        resumeAt: Option[Instant]
    )(using WritePermit): Boolean =
      get(id).exists(_.row.status == from) && change(kind, id) { r =>
        if r.row.status != from then r
        else
          touched(
            r.modify(_.row.status)
              .setTo(to)
              .modify(_.error)
              .setTo(error)
              .modify(_.progress)
              .setTo(progress.map(p => JobRunState.Progress(p.value)))
              .modify(_.resumeAt)
              .setTo(resumeAt)
          )
      }
    private def mine(kind: Job.Kind): List[(Run.Id, JobRunState)] =
      state.get.toList.filter((_, r) => of(kind)(r))
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def due(kind: Job.Kind, paused: RunRow.Status, now: Instant): Vector[Run.Id] =
      mine(kind)
        .filter((_, r) => r.row.status == paused && r.resumeAt.exists(!_.isAfter(now)))
        .sortBy[(Instant, Long)]((_, r) => (r.resumeAt.get, r.created.value))
        .map(_._1)
        .toVector
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def pausedWaiting(
        kind: Job.Kind,
        paused: RunRow.Status,
        now: Instant
    ): Vector[(Run.Id, Pipeline.Wire, Option[RunRow.Model], Option[Problem], Option[JobRepo.ResumeAt])] =
      mine(kind)
        .filter((_, r) => r.row.status == paused && r.resumeAt.forall(_.isAfter(now)))
        .sortBy[(Long, Long)]((_, r) => (r.updated.value, r.created.value))
        .map((id, r) =>
          (
            id,
            Pipeline.Wire(r.row.pipeline.value),
            r.row.model,
            r.error,
            r.resumeAt.map(JobRepo.ResumeAt.of)
          )
        )
        .toVector
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def progress(kind: Job.Kind, id: Run.Id, text: JobRow.Progress)(using WritePermit): Unit =
      val _ = change(kind, id)(r => touched(r.modify(_.progress).setTo(Some(JobRunState.Progress(text.value)))))
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def warn(kind: Job.Kind, id: Run.Id, warning: JobRepo.WarningText)(using WritePermit): Unit =
      val _ = change(kind, id)(r => touched(r.modify(_.warnings).using(_ :+ JobRunState.Warnings(warning.value))))
    def budget(kind: Job.Kind, id: Run.Id, usd: Option[BigDecimal], tokens: Option[JobRepo.TokenBudget])(using
        WritePermit
    ): Unit =
      val _ = change(kind, id)(r =>
        touched(
          r.modify(_.row.budgetUsd)
            .using(b => usd.getOrElse(b))
            .modify(_.row.budgetTokens)
            .using(t => tokens.getOrElse(t))
        )
      )
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def reconcile(
        kind: Job.Kind,
        running: RunRow.Status,
        paused: RunRow.Status,
        error: Problem,
        queued: RunRow.Status,
        except: List[Run.Id]
    )(using WritePermit): (Vector[(Run.Id, Option[RunRow.Origin])], Vector[Run.Id]) =
      val moving = mine(kind)
        .filter((id, r) => r.row.status == running && !except.contains(id))
        .sortBy[Long]((_, r) => r.created.value)
      moving.foreach((id, _) =>
        change(kind, id)(x => touched(x.modify(_.row.status).setTo(paused).modify(_.error).setTo(Some(error)))): Unit
      )
      val waiting = mine(kind)
        .filter((id, r) => r.row.status == queued && !except.contains(id))
        .sortBy[Long]((_, r) => r.created.value)
      (moving.map((id, r) => (id, Some(r.row.origin))).toVector, waiting.map(_._1).toVector)
    def resumeAt(kind: Job.Kind, id: Run.Id, paused: RunRow.Status, at: Instant)(using WritePermit): Boolean =
      get(id).exists(_.row.status == paused) && change(kind, id)(r => touched(r.modify(_.resumeAt).setTo(Some(at))))
