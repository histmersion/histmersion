package com.histmersion.domain.library.canary

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.string.Match

type Citekey = Citekey.T
object Citekey extends Newtype[String, Match["[a-z][a-z0-9_-]*"]]
