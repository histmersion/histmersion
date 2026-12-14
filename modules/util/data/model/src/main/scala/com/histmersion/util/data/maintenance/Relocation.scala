package com.histmersion
package util.data.maintenance

import domain.kernel.problem.{Outcome, Problem}
import kernel.Newtype
import util.process.ExitCode

import io.github.iltotore.iron.constraint.any.Pure

object Relocation:
  enum Mode derives CanEqual:
    case Portable, MacOs

  enum Capacity derives CanEqual:
    case Fits, Exceeded

  type Files = Files.T
  object Files extends Newtype[Int, Pure]:
    private[maintenance] def total(values: Vector[Files]): Files = carry(values.map(unwrap).sum)

  type Signed = Signed.T
  object Signed extends Newtype[Int, Pure]:
    private[maintenance] def total(values: Vector[Signed]): Signed = carry(values.map(unwrap).sum)

  type TooLong = TooLong.T
  object TooLong extends Newtype[Int, Pure]:
    private[maintenance] def counted(value: Int): TooLong = carry(value)
    private[maintenance] def total(values: Vector[TooLong]): TooLong = carry(values.map(unwrap).sum)
    def capacity(value: TooLong): Capacity = if unwrap(value) > 0 then Capacity.Exceeded else Capacity.Fits

  final case class Report(files: Files, signed: Signed, tooLong: TooLong) derives CanEqual
  object Report:
    private[maintenance] def total(values: Vector[Report]): Report =
      Report(Files.total(values.map(_.files)), Signed.total(values.map(_.signed)), TooLong.total(values.map(_.tooLong)))

  enum Refused extends Problem derives CanEqual:
    case InvalidMarker
    case SigningFailed(exit: ExitCode)
    def outcome: Outcome = Outcome.Unavailable
