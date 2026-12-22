package com.histmersion
package domain.library.workflows.acquire

import api.library.acquisition.Candidate as WireCandidate
import api.library.agents.{AcquisitionAnswer, AcquisitionWrites}
import domain.automation.agents.Checkpoint
import domain.library.acquisition.{Candidate, Worklist}
import domain.library.workflows.AcquisitionSweep
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.jobs.RunJobs

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import io.github.iltotore.iron.constraint.any.Pure

private[library] object Documents:
  def seen(queued: Vector[Candidate.Id], seen: Vector[Candidate.Id]): Checkpoint.Output = Text.output(
    writeToString(
      AcquisitionWrites.Seen(
        queued = queued.map(WireCandidate.Id.lift.carried(_)),
        seen = seen.map(WireCandidate.Id.lift.carried(_))
      )
    )
  )
  def work(pick: AcquisitionSweep.Picked): Checkpoint.Output = Text.output(
    writeToString(
      AcquisitionWrites.Work(
        WireCandidate.Doi.lift.carried(pick.candidate.doi),
        WireCandidate.Title.lift.carried(pick.candidate.title),
        AcquisitionAnswer.Text.lift.carried(pick.why)
      )
    )
  )
  def queued(text: Worklist.Text): Checkpoint.Output = Text.output(writeToString(text))
  def closed(progress: RunJobs.Progress): Checkpoint.Output = Text.output(writeToString(progress))

  private object Text extends Newtype[String, Pure]:
    private[Documents] def output(text: String): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(text))
