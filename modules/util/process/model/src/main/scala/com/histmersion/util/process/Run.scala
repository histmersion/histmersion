package com.histmersion
package util.process

import kernel.{Newtype, Refusal}

import io.github.iltotore.iron.constraint.any.{Not, Pure}
import io.github.iltotore.iron.constraint.numeric.{Negative, Positive}

import java.time.Duration

object Run:
  enum Capture derives CanEqual:
    case Combined, Diagnostics

  final case class Limits(time: Time, output: Output, grace: Grace) derives CanEqual

  type Time = Time.T
  object Time extends Newtype[Long, Positive]:
    def from(period: Duration): Either[Refusal[Time], Time] = refine(period.toMillis)
    extension (time: Time) def period: Duration = Duration.ofMillis(unwrap(time))

  type Output = Output.T
  object Output extends Newtype[Int, Positive]:
    extension (output: Output)
      private[process] def bytes: Int = unwrap(output)
      private[process] def exceededBy(read: Int): Boolean = read > unwrap(output)

  type Variable = Variable.T
  object Variable extends Newtype[String, Pure]

  type Grace = Grace.T
  object Grace extends Newtype[Long, Not[Negative]]:
    extension (grace: Grace) def period: Duration = Duration.ofMillis(unwrap(grace))
