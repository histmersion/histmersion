package com.histmersion
package util.settings.instance

import api.settings.instance.About
import domain.kernel.problem.Problems

import scala.caps.SharedCapability

trait InstanceInspections extends SharedCapability:
  def read: Either[Problems, About.Inspections]

object InstanceInspections:
  def none: InstanceInspections = new InstanceInspections:
    def read: Either[Problems, About.Inspections] = Right(About.Inspections.none)
