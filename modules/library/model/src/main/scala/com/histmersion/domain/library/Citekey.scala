package com.histmersion.domain.library

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.string.Match

type Citekey = Citekey.T
object Citekey extends Newtype[String, Citekey.Rule]:
  type Rule = Match["(?!.*\\.\\.)[a-z][a-z0-9_.-]{1,120}"]
