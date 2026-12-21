package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems

import scala.caps.SharedCapability

trait ModelClient extends SharedCapability:
  def ref: ModelRef
  def features: Set[ModelClient.Feature]
  def turn(request: ModelTurn.Request): Either[Problems, ModelTurn]
  def observing(progress: ModelClient.Progress): ModelClient = ModelClient.Observed(this, progress)

object ModelClient:
  trait Progress:
    def beat(): Unit

  object Progress:
    def silent: Progress = new Progress:
      def beat(): Unit = ()

  final private class Observed(client: ModelClient, progress: Progress) extends ModelClient:
    def ref: ModelRef = client.ref
    def features: Set[Feature] = client.features
    def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
      progress.beat()
      val result = client.turn(request)
      progress.beat()
      result

  enum Feature derives CanEqual:
    case Tools, IterationMarkers
