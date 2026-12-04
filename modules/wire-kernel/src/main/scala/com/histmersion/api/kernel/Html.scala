package com.histmersion.api.kernel

final case class Html private (markup: String) derives CanEqual:
  def ++(next: Html): Html = new Html(markup + next.markup)

object Html:
  type Splice = String | Html

  val empty: Html = new Html("")

  def joined(parts: Seq[Html], separator: Html): Html = new Html(parts.map(_.markup).mkString(separator.markup))

  def escaped(text: String): String =
    text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")

  extension (context: StringContext)
    def html(splices: Splice*): Html =
      val rendered = splices.map {
        case markup: Html => markup.markup
        case text: String => escaped(text)
      }
      new Html(context.parts.zipAll(rendered, "", "").map(_ + _).mkString)
