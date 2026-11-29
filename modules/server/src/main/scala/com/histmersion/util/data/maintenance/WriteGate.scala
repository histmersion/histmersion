package com.histmersion
package util.data.maintenance

import com.histmersion.api.backup.Backup
import com.histmersion.api.Api
import com.histmersion.util.database.WritePermit
import com.histmersion.util.jobs.{Quiescent, Workers}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.problem.Problem

import java.util.concurrent.atomic.AtomicBoolean
import scala.concurrent.duration.FiniteDuration
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.domain.Creator
import com.histmersion.lint.{tolerated, LintRule}

final class WriteGate(val permits: WritePermit.Gate = WritePermit.Gate()):
  import WriteGate.{refusal, undrained, OperationName, Quiet}

  val workers: Workers = Workers(permits)

  def active: Boolean = permits.active

  def guard[A](op: OperationName)(f: WritePermit ?=> Either[Api.Error, A]): Either[Api.Error, A] =
    permits.permit(f).fold(r => Left(refusal(op, r)), identity)

  def writing[A](f: WritePermit ?=> A): A = permits.writing(f)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def exclusively[A](
      op: OperationName,
      drain: FiniteDuration = FiniteDuration(0L, java.util.concurrent.TimeUnit.SECONDS),
      refused: => Option[Api.Error] = None
  )(f: Quiet ?=> WritePermit ?=> Either[Api.Error, A])(using Creator.New): Either[Api.Error, A] =
    if !permits.drain() then Left(refusal(op, WritePermit.Refusal.Restoring))
    else
      try
        refused match
          case Some(no) => Left(no)
          case None     =>
            permits.holding:
              workers.quiesceAll()
              val deadline = drain.fromNow
              val restless = workers.awaitRest(deadline)
              val out = permits.awaitPermits(deadline)
              if !out.none then Left(undrained(Problem.Raw(s"$out guarded write(s) in flight"), restless, drain))
              else
                permits.close()
                val lent = permits.awaitIdle(deadline)
                if !lent.none then Left(undrained(Problem.Raw(s"$lent database connection(s) in use"), restless, drain))
                else
                  permits.fence()
                  val ran = new Quiet(restless, workers)
                  try f(using ran)
                  finally { val _ = ran.reconcile() }
      finally
        permits.reopen()
        workers.resumeAll()

object WriteGate:
  type OperationName = OperationName.T
  object OperationName extends Newtype[String, Pure]

  final class Quiet private[WriteGate] (val restless: Vector[(Quiescent.Name, Quiescent.Busy)], workers: Workers):
    private val reconciled = AtomicBoolean(false)

    def reconcile()(using WritePermit)(using Creator.New): List[Problem] =
      if reconciled.compareAndSet(false, true) then workers.reconcileAll() else Nil

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def refusal(op: OperationName, why: WritePermit.Refusal): Api.Error = why match
    case WritePermit.Refusal.Restoring => Backup.maintenance(s"$op")
    case WritePermit.Refusal.Stale     => Api.Error(why.problem, Some(Api.Error.Code(Backup.CodeMaintenance)))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def undrained(
      first: Problem.Raw,
      restless: Vector[(Quiescent.Name, Quiescent.Busy)],
      drain: FiniteDuration
  ): Api.Error =
    Api.Error(
      Problem.Conflict.Undrained(
        NonEmptyVector.of(first, restless.map((name, busy) => Problem.Raw(s"$name: $busy"))*),
        Problem.Count(drain.toSeconds)
      ),
      Some(Api.Error.Code(Backup.CodeMaintenance))
    )
