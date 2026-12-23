package com.histmersion
package domain.automation.models

import domain.kernel.problem.{Outcome, Problem, Problems}

import java.time.Duration

import scala.caps.SharedCapability

trait ModelClient extends SharedCapability:
  def ref: ModelRef
  def features: Set[ModelClient.Feature]
  def turn(request: ModelTurn.Request): Either[Problems, ModelTurn]
  def observing(progress: ModelClient.Progress): ModelClient = ModelClient.Observed(this, progress)

object ModelClient:
  final case class Charged(usage: Usage) extends Problem derives CanEqual:
    def outcome: Outcome = Outcome.Unavailable

  object Charged:
    def reported(answer: Either[Problems, ModelTurn]): Option[Usage] = answer match
      case Right(turn)    => turn.usage
      case Left(problems) =>
        problems.toVector.collect { case Charged(usage) => usage } match
          case Vector() => None
          case found    => Some(Usage.total(found))

  enum Cycle derives CanEqual:
    case Turn, Step

  final case class Span(cycle: Cycle, elapsed: Duration) derives CanEqual

  trait Progress:
    def beat(): Unit
    def spans: Vector[Span] = Vector.empty
    def measured[A](cycle: Cycle)(work: => A): A =
      val _ = cycle
      work

  object Progress:
    def silent: Progress = new Progress:
      def beat(): Unit = ()

  final private class Observed(client: ModelClient, progress: Progress) extends ModelClient:
    def ref: ModelRef = client.ref
    def features: Set[Feature] = client.features
    def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
      progress.beat()
      val result = progress.measured(Cycle.Turn)(client.turn(request))
      progress.beat()
      result

  enum Feature derives CanEqual:
    case Tools, IterationMarkers
