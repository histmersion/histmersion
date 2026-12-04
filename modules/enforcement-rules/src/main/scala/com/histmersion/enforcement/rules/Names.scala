package com.histmersion.enforcement.rules

import dotty.tools.dotc.core.Contexts.Context
import dotty.tools.dotc.core.Symbols.Symbol

object Names:
  private val packageObject = """\.[^.]*\$package\$?(?=\.|$)""".r

  def qualified(symbol: Symbol)(using Context): String =
    normalise(symbol.fullName.toString)

  def normalise(raw: String): String =
    packageObject.replaceAllIn(raw, "").replace("$", "").replace(".package.", ".").stripSuffix(".package")

  def isPrefixOf(prefix: String, name: String): Boolean =
    name == prefix || name.startsWith(prefix + ".")
