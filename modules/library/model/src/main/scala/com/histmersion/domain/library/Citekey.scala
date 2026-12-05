package com.histmersion.domain.library

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.string.Match
import java.util.regex.Pattern

type Citekey = Citekey.T
object Citekey extends Newtype[String, Citekey.Rule]:
  type Rule = Match["(?!.*\\.\\.)[a-z][a-z0-9_.-]{1,120}"]

  extension (citekey: Citekey)
    private[library] def continues(name: Citekey): Boolean =
      val pattern = unwrap(name).split("_", -1).map(part => Pattern.quote(part)).mkString(".") + "_.*"
      unwrap(citekey).matches(pattern)
