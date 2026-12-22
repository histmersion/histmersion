package com.histmersion
package domain.automation.agents

import domain.automation.stored.ApprovalDecision

import io.scalaland.chimney.dsl.*

object ApprovalCheckpoint:
  def codec: RunSteps.Codec[RunApprovals.Decided] =
    val stored = JsonCheckpoint.of[ApprovalDecision]
    new RunSteps.Codec[RunApprovals.Decided]:
      def read(output: Checkpoint.Output): Either[RunSteps.Feedback, RunApprovals.Decided] =
        stored.read(output).map(_.transformInto[RunApprovals.Decided])
      def write(value: RunApprovals.Decided): Checkpoint.Output = stored.write(value.transformInto[ApprovalDecision])
