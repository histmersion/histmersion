package safety.library.ironprobe

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.numeric.Positive

object IronProbe:
  val literal: Int :| Positive = 1
  def refine(value: Int): Either[String, Int :| Positive] = value.refineEither[Positive]
