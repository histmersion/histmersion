package com.histmersion
package web.library

final case class ArticleOpening(text: String)

object ArticleOpening:
  def of(body: String, limit: Int): Option[ArticleOpening] =
    body
      .split("\n\\s*\n")
      .toVector
      .map(_.trim)
      .filter(_.nonEmpty)
      .find(prose)
      .map(paragraph => cut(plain(paragraph), limit))
      .filter(_.nonEmpty)
      .map(ArticleOpening(_))

  private def prose(paragraph: String): Boolean =
    !Vector("#", "|", ">", "- ", "* ", "```", "<", "_").exists(paragraph.startsWith) &&
      !paragraph.matches("""(?s)^\d+\.\s.*""")

  def plain(text: String): String =
    text
      .replaceAll("""\[\[[^\]|]+\|([^\]]+)\]\]""", "$1")
      .replaceAll("""\s*\[\[[^\]]+\]\]""", "")
      .replaceAll("""\[([^\]]+)\]\([^)]+\)""", "$1")
      .replaceAll("""[*_`]+""", "")
      .replaceAll("""\s+""", " ")
      .replaceAll(""" ([.,;:])""", "$1")
      .trim

  private def cut(text: String, limit: Int): String =
    if text.length <= limit then text
    else
      val head = text.take(limit)
      val at = head.lastIndexOf(' ')
      (if at > limit / 2 then head.take(at) else head).stripSuffix(",").stripSuffix(";") + "…"
