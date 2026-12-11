package com.histmersion
package api.kernel

final case class Html(markup: String)

object Html:
  extension (context: StringContext) def html(splices: String*): Html = Html(context.s(splices*))
