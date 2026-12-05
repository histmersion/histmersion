package com.histmersion.util.settings

import com.histmersion.domain.kernel.problem.{Problem as KernelProblem, Problems}
import com.histmersion.kernel.Newtype
import com.histmersion.util.runtime.{Generation as RunningGeneration, Graph}
import io.github.iltotore.iron.constraint.any.{Not, Pure}
import io.github.iltotore.iron.constraint.numeric.{Negative, Positive}
import java.time.Duration

final case class Reload(watching: Reload.Watching, drain: Reload.Drain)

object Reload:
  enum Watching derives CanEqual:
    case Off
    case On(debounce: Debounce)

  type Debounce = Debounce.T
  object Debounce extends Newtype[Long, Positive]:
    extension (debounce: Debounce) def period: Duration = Duration.ofMillis(unwrap(debounce))

  type Drain = Drain.T
  object Drain extends Newtype[Long, Not[Negative]]:
    extension (drain: Drain) def period: Duration = Duration.ofSeconds(unwrap(drain))

  type Generation = Generation.T
  object Generation extends Newtype[Long, Pure]:
    def of(number: RunningGeneration.Number): Generation = lift.carried(number)

  type Part = Part.T
  object Part extends Newtype[String, Pure]

  final case class Changes(applied: Vector[Setting.Key], restartOnly: Vector[Setting.Key]) derives CanEqual

  object Changes:
    def of(catalogue: Catalogue, changed: Vector[Setting.Key]): Changes =
      val (restartOnly, applied) = changed.partition(key =>
        catalogue.setting(key).map(_.change) match
          case Some(Setting.Change.SetOnce(_))     => true
          case Some(Setting.Change.Rebuilt) | None => false
      )
      Changes(applied = applied, restartOnly = restartOnly)

  enum Result derives CanEqual:
    case Published(rebuilt: Vector[Part], draining: Vector[Part], notes: Vector[KernelProblem])
    case Unchanged
    case Refused(problems: Problems)

  object Result:
    def of(reloaded: Graph.Reload): Published =
      Published(
        rebuilt = reloaded.rebuilt.map(name => Part.lift.carried(name)),
        draining = reloaded.draining.map(_.node).distinct.map(name => Part.lift.carried(name)),
        notes = reloaded.notes
      )

  final case class Report(generation: Generation, file: Page.File, changes: Changes, result: Result) derives CanEqual
