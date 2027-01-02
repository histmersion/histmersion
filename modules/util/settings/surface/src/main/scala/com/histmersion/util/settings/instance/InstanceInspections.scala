package com.histmersion
package util.settings.instance

import api.settings.instance.About
import domain.kernel.problem.Problems

import scala.caps.SharedCapability

trait InstanceInspections extends SharedCapability:
  def read: Either[Problems, About.Inspections]
  def converter: Option[InstanceInspections.Converter]
  def notices: Vector[About.Problem] = Vector.empty

object InstanceInspections:
  enum Converter derives CanEqual:
    case Reachable, Unreachable

  def none: InstanceInspections = new InstanceInspections:
    def read: Either[Problems, About.Inspections] = Right(About.Inspections.none)
    def converter: Option[Converter] = None
