package com.histmersion
package util.database

import domain.kernel.capability.Authority
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

object Writes:
  abstract class Quiet private[database] () extends Authority:
    def apply[A](work: => A): Either[Problems, A]

  trait Lease:
    def apply[A](work: => A): Either[Problems, A]

  trait Admission extends SharedCapability:
    def lease(): Either[Problems, Lease]

  def open: Admission = new Admission:
    def lease(): Either[Problems, Lease] = Right(new Lease:
      def apply[A](work: => A): Either[Problems, A] = Right(work))

  type Outstanding = Outstanding.T
  object Outstanding extends Newtype[Int, Pure]:
    private[database] def counted(writes: Int): Outstanding = carry(writes)
