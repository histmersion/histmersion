package com.histmersion
package operations.registry

import api.kernel.operation.Operation
import domain.kernel.problem.Problems

import scala.caps.SharedCapability

trait Admission extends SharedCapability:
  def apply[A](operation: Operation.Id)(work: => Either[Problems, A]): Either[Problems, A]

object Admission:
  def open: Admission = new Admission:
    def apply[A](operation: Operation.Id)(work: => Either[Problems, A]): Either[Problems, A] =
      val _ = operation
      work
