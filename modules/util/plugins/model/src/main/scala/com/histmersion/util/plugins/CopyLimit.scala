package com.histmersion.util.plugins

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type CopyLimit = CopyLimit.T

object CopyLimit extends Newtype[Long, Pure]:
  extension (limit: CopyLimit)
    def admits(copy: IArray[Byte]): CopyLimit.Fit =
      if copy.length.toLong <= unwrap(limit) then Fit.Within else Fit.Larger

  enum Fit derives CanEqual:
    case Within, Larger
