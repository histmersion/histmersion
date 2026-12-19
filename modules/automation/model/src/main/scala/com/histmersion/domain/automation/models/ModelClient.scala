package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems

import scala.caps.SharedCapability

trait ModelClient extends SharedCapability:
  def ref: ModelRef
  def features: Set[ModelClient.Feature]
  def turn(request: ModelTurn.Request): Either[Problems, ModelTurn]

object ModelClient:
  enum Feature derives CanEqual:
    case Tools, IterationMarkers
