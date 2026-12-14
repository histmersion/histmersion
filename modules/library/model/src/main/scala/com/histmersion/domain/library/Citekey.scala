package com.histmersion
package domain.library

import kernel.Newtype

import io.github.iltotore.iron.constraint.string.Match

import java.util.regex.Pattern

type Citekey = Citekey.T
object Citekey extends Newtype[String, Citekey.Rule]:
  type Rule = Match["(?!.*\\.\\.)[a-z][a-z0-9_.-]{1,120}"]

  private[library] def from(text: String): Option[Citekey] = refine(text).toOption

  private val linkShape: Pattern = Pattern.compile("(?=.*(?:_|\\d{4}))[a-z][a-z0-9_]*")

  private[library] def rawOf(citekey: Citekey): String = unwrap(citekey)

  extension (citekey: Citekey)
    private[library] def linkShaped: Boolean = linkShape.matcher(unwrap(citekey)).matches()

    def shortForms: Vector[Citekey] =
      val text = unwrap(citekey)
      text.indices.toVector
        .filter(index => index > 0 && text.charAt(index) == '_')
        .flatMap(index => refine(text.take(index)).toOption)

    private[library] def prefixedBy(guess: Citekey): Boolean =
      val stem = unwrap(guess).takeWhile(_ != '_')
      unwrap(citekey) == stem || unwrap(citekey).startsWith(stem + "_")

    private[library] def continues(name: Citekey): Boolean =
      val pattern = unwrap(name).split("_", -1).map(part => Pattern.quote(part)).mkString(".") + "_.*"
      unwrap(citekey).matches(pattern)
