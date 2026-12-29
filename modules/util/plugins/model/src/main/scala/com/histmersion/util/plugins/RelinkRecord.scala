package com.histmersion
package util.plugins

import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}

import scala.caps.SharedCapability

trait RelinkRecord extends SharedCapability:
  def linked(): Either[Problems, Option[LinkedPlugins]]

object RelinkRecord:
  enum Problem extends KernelProblem derives CanEqual:
    case Unreadable

    def outcome: Outcome = Outcome.Fault

  final class InMemory(recorded: Option[LinkedPlugins.Recorded]) extends RelinkRecord:
    def linked(): Either[Problems, Option[LinkedPlugins]] = Right(recorded.map(LinkedPlugins.of))
