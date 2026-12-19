package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems

trait StepClient extends ModelClient:
  def step(request: ModelStep.Request): Either[Problems, ModelStep.Ran]
