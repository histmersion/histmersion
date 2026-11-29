package com.histmersion
package util.text

object SearchSyntax:

  def quoted(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
