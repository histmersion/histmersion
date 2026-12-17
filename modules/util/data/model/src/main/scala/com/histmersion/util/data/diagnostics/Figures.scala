package com.histmersion
package util.data.diagnostics

import domain.kernel.problem.Problems
import util.data.registry.Contribution

trait Figures:
  def owner: Contribution.Owner
  def counted(): Either[Problems, Vector[Figure]]
