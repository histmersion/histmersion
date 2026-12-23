package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems

trait StepClient extends ModelClient:
  def step(request: ModelStep.Request): Either[Problems, ModelStep.Ran]
  override def observing(progress: ModelClient.Progress): StepClient = StepClient.Observed(this, progress)

object StepClient:
  final private class Observed(client: StepClient, progress: ModelClient.Progress) extends StepClient:
    def ref: ModelRef = client.ref
    def features: Set[ModelClient.Feature] = client.features
    def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
      progress.beat()
      val result = progress.measured(ModelClient.Cycle.Turn)(client.turn(request))
      progress.beat()
      result
    def step(request: ModelStep.Request): Either[Problems, ModelStep.Ran] =
      progress.beat()
      val result = progress.measured(ModelClient.Cycle.Step)(client.step(request))
      progress.beat()
      result
