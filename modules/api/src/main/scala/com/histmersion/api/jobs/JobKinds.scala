package com.histmersion
package api.jobs

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.api.Wording

final class JobKinds(val entries: List[JobKindEntry], val details: List[JobDetail.Field[?]] = Nil):
  private val byWire: Map[JobKinds.Wire, JobKindEntry] = entries.map(e => e.kind -> e).toMap

  def kinds: List[JobInfo.Kind] = entries.map(_.kind)

  def get(kind: JobInfo.Kind): Option[JobKindEntry] = byWire.get(kind)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def parse(wire: JobKinds.Wire): Option[JobKindEntry] =
    byWire.get(JobKinds.Wire((wire).value.trim.toLowerCase(java.util.Locale.ROOT)))

  def stoppable(wire: JobKinds.Wire): Boolean = (byWire
    .get(wire)
    .exists((refactorCallback2 => ((refactorCallback2.stoppable) == JobKindEntry.Stoppable.Stoppable))))

  def ownControl(wire: JobKinds.Wire): Boolean = (byWire
    .get(wire)
    .exists((refactorCallback2 => ((refactorCallback2.ownControl) == JobKindEntry.OwnControl.OwnControl))))

  def stoppableKinds: Set[JobKinds.Wire] = entries
    .filter((refactorCallback => ((refactorCallback.stoppable) == JobKindEntry.Stoppable.Stoppable)))
    .map(_.kind)
    .toSet

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def subject(job: JobInfo): Option[JobKinds.Subject] =
    job.citekey
      .map(c => JobKinds.Subject(c.value.toString))
      .orElse(job.detail.flatMap(d => entries.iterator.flatMap(_.subject(d)).nextOption()))

object JobKinds:
  type Subject = Subject.T
  object Subject extends Newtype[String, Pure]:
    given Display[T] = Display(_.value)
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]:
    given Display[T] = Display(Wording.jobKindOf)
