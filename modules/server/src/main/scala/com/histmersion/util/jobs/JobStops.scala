package com.histmersion
package util.jobs
import com.histmersion.util.problem.{Legacy, Problem, Problems}

import java.util.concurrent.ConcurrentHashMap
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.util.database.WritePermit
import com.histmersion.domain.Creator
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Prefix, "pending G9 (namespaces, not prefixes)")
final class JobStops:
  private val requested = ConcurrentHashMap[Job.Id, JobStop]()
  private val resumers = ConcurrentHashMap[Job.Id, () => Either[Problems, Unit]]()

  def request(id: Job.Id, stop: JobStop): Unit = { val _ = requested.put(id, stop) }

  def requestedFor(id: Job.Id): Option[JobStop] = Option(requested.get(id))

  def answered(id: Job.Id): Unit = { val _ = requested.remove(id) }

  def pausedWith(id: Job.Id, resume: () => Either[Problems, Unit]): Unit = { val _ = resumers.put(id, resume) }

  def canResume(id: Job.Id): Boolean = resumers.containsKey(id)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def resume(id: Job.Id): Either[Problems, Unit] =
    Option(resumers.remove(id))
      .toRight(Problem.Unclassified(Legacy.Text(s"job $id cannot be resumed by this server")))
      .flatMap(_())

  def forget(id: Job.Id): Unit =
    val _ = resumers.remove(id)
    answered(id)

  val quiescent: Quiescent = new Quiescent:
    val name: Quiescent.Name = Quiescent.Name("the paused background jobs")
    def quiesce(): Unit = ()
    def busy: Vector[Quiescent.Busy] = Vector.empty
    def restored()(using WritePermit)(using Creator.New): Unit =
      resumers.clear()
      requested.clear()
    def resume(): Unit = ()
