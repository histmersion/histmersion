package com.histmersion
package domain.automation.agents

import domain.kernel.entity.Id
import kernel.Newtype
import util.jobs.RunJobs

import io.github.iltotore.iron.constraint.any.Pure

trait OutputComparison:
  def pipeline: RunJobs.Pipeline
  def compare(runs: Vector[OutputComparison.Run]): OutputComparison.Compared

object OutputComparison:
  final case class Run(id: Id[RunJobs.Row], label: Label, attempts: Vector[StepAttempt]) derives CanEqual:
    def output[A](name: Checkpoint.Name, codec: RunSteps.Codec[A]): Option[A] =
      attempts
        .filter(attempt => attempt.checkpoint.name == name && attempt.checkpoint.state == StepState.Done)
        .sortBy(_.attempt)
        .lastOption
        .flatMap(attempt => codec.read(attempt.checkpoint.output).toOption)

    def names: Vector[Checkpoint.Name] =
      StepAttempt.ordered(attempts).map(_.checkpoint.name).distinct

  type Label = Label.T
  object Label extends Newtype[String, Pure]

  type Cell = Cell.T
  object Cell extends Newtype[String, Pure]

  final case class Row(label: Label, cells: Vector[Cell]) derives CanEqual

  final case class Section(title: Label, lines: Vector[Cell]) derives CanEqual

  final case class Compared(rows: Vector[Row], sections: Vector[Section]) derives CanEqual

  object Compared:
    def none: Compared = Compared(Vector.empty, Vector.empty)

  def of(comparisons: Vector[OutputComparison], pipeline: RunJobs.Pipeline, runs: Vector[Run]): Option[Compared] =
    comparisons.find(_.pipeline == pipeline).map(_.compare(runs))
