package com.histmersion
package operations.registry

import domain.kernel.problem.Problems

trait Presentation[A]:
  def read(load: => Either[Problems, A]): Either[Problems, A]
  def write(load: => Either[Problems, A]): Either[Problems, A]

object Presentation:
  def unchanged[A]: Presentation[A] = new Presentation[A]:
    def read(load: => Either[Problems, A]): Either[Problems, A] = load
    def write(load: => Either[Problems, A]): Either[Problems, A] = load
