package com.histmersion
package util.ocr
import com.histmersion.util.problem.{Legacy, Problem}
import com.histmersion.util.problem.Text.sentence

import com.histmersion.config.*
import com.histmersion.domain.*

import scala.jdk.OptionConverters.*
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.util.jobs.Job
import com.histmersion.lint.{tolerated, LintRule}

enum ConverterState:
  case Ok

  case Busy(jobId: ConverterState.Busy.JobId)
  case Down(reason: Problem)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def render: ConverterState.Summary = this match
    case Ok           => ConverterState.Summary("ok")
    case Busy(id)     => ConverterState.Summary(s"converter busy: job $id")
    case Down(reason) => ConverterState.Summary(reason.sentence)

  def healthy: Boolean = this match
    case Down(_) => false
    case _       => true

object ConverterState:
  type Probe = Probe.T
  object Probe extends Newtype[String, Pure]
  type Summary = Summary.T
  object Summary extends Newtype[String, Pure]

  object Busy:
    export Job.Id as JobId

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def of(probe: Probe, busyJob: Option[Job.Id]): ConverterState =
    if probe.value == "ok" then Ok else busyJob.fold(Down(Problem.Unclassified(Legacy.Text(probe.value))))(Busy(_))
