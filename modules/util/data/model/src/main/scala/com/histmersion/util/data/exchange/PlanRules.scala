package com.histmersion
package util.data.exchange

import domain.kernel.problem.Problems
import util.data.registry.Contribution

import scala.caps.SharedCapability

trait PlanRules extends SharedCapability:
  def owner: Contribution.Owner
  def entries: Vector[Entry]
  def texts(request: MergePlanner.Request): Either[Problems, Set[Bundle.Digest]] =
    val _ = request
    Right(Set.empty)
  def detached(request: MergePlanner.Request): Either[Problems, PlanRules.Detached]
  def materialized(request: MergePlanner.Request, detached: PlanRules.Detached): Either[Problems, PlanRun]

object PlanRules:
  trait Detached derives CanEqual
