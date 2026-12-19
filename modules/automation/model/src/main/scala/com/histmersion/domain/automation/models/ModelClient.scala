package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems

trait ModelClient:
  def ref: ModelRef
  def features: Set[ModelClient.Feature]
  def turn(request: ModelTurn.Request): Either[Problems, ModelTurn]

object ModelClient:
  enum Feature derives CanEqual:
    case Tools, IterationMarkers
