package com.histmersion.util.process

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type ExitCode = ExitCode.T

object ExitCode extends Newtype[Int, Pure]:
  val Success: ExitCode = ExitCode(0)

  extension (code: ExitCode) def verdict: Verdict = if unwrap(code) == 0 then Verdict.Zero else Verdict.NonZero

  private[process] def of(code: Int): ExitCode = carry(code)

  enum Verdict derives CanEqual:
    case Zero, NonZero
