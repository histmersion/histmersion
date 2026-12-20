package com.histmersion
package web.library

import api.kernel.Html
import kernel.boundary.dom.DomValue
import web.kernel.request.Call

final class NoteMarkup private ():
  private val heading = "^(#{1,6}) (.*)$".r
  private val bullet = "^[-*+] (.*)$".r
  private val numbered = "^[0-9]+[.)] (.*)$".r
  private val quote = "^> ?(.*)$".r
  private val token =
    """\[\[([^\]\n]+)\]\]|\[([^\]\n]+)\]\(([^)\s]+)\)|`([^`\n]+)`|\*\*([^*\n]+)\*\*|\*([^*\n]+)\*|_([^_\n]+)_""".r

  def of[T](text: T)(using dom: DomValue[T]): Html =
    Html.sanitised(blocks(dom.write(text).replace("\r\n", "\n").linesIterator.toVector))

  private def blocks(lines: Vector[String]): String =
    Iterator.unfold(lines)(remaining => Option.when(remaining.nonEmpty)(block(remaining))).mkString

  private def block(lines: Vector[String]): (String, Vector[String]) =
    lines.headOption.fold(("", Vector.empty[String])) { line =>
      val rest = lines.drop(1)
      if line.trim.isEmpty then ("", rest)
      else if line.startsWith("```") then
        val (code, after) = rest.span(!_.startsWith("```"))
        (s"<pre><code>${Html.escaped(code.mkString("\n"))}</code></pre>", after.drop(1))
      else
        line match
          case heading(level, text) =>
            Option(level).zip(Option(text)).fold((Html.escaped(line), rest)) { (level, text) =>
              (s"<h${level.length}>${inlines(text)}</h${level.length}>", rest)
            }
          case bullet(_)   => items(lines, ordered = false)
          case numbered(_) => items(lines, ordered = true)
          case quote(_)    =>
            val (group, after) = lines.span(quote.matches)
            val text =
              group.flatMap(text => quote.findFirstMatchIn(text).flatMap(found => Option(found.group(1)))).mkString(" ")
            (s"<blockquote>${inlines(text)}</blockquote>", after)
          case _ =>
            val (group, after) = lines.span(text => text.trim.nonEmpty && !structural(text))
            (s"<p>${inlines(group.mkString(" "))}</p>", after)
    }

  private def structural(text: String): Boolean =
    text.startsWith("```") || heading.matches(text) || bullet.matches(text) || numbered.matches(text) || quote.matches(
      text
    )

  private def items(lines: Vector[String], ordered: Boolean): (String, Vector[String]) =
    val pattern = if ordered then numbered else bullet
    val (group, after) = lines.span(pattern.matches)
    val tag = if ordered then "ol" else "ul"
    val items =
      group
        .map(text =>
          s"<li>${inlines(pattern.findFirstMatchIn(text).flatMap(found => Option(found.group(1))).getOrElse(text))}</li>"
        )
        .mkString
    (s"<$tag>$items</$tag>", after)

  private def inlines(text: String): String =
    val pieces = new StringBuilder
    var at = 0
    token.findAllMatchIn(text).foreach { found =>
      val matched = text.substring(found.start, found.end)
      val styled = Option(found.group(1))
        .map(key => s"<a href=\"/source/${Call.component(key)}\">${Html.escaped(key)}</a>")
        .orElse(
          Option(found.group(2)).map(label =>
            Option(found.group(3))
              .map(url => s"<a href=\"${Html.escaped(url)}\">${Html.escaped(label)}</a>")
              .getOrElse(Html.escaped(matched))
          )
        )
        .orElse(Option(found.group(4)).map(code => s"<code>${Html.escaped(code)}</code>"))
        .orElse(Option(found.group(5)).map(strong => s"<strong>${Html.escaped(strong)}</strong>"))
        .orElse(
          Option(found.group(6)).orElse(Option(found.group(7))).map(emphasis => s"<em>${Html.escaped(emphasis)}</em>")
        )
        .getOrElse(Html.escaped(matched))
      val _ = pieces.append(Html.escaped(text.substring(at, found.start))).append(styled)
      at = found.end
    }
    pieces.append(Html.escaped(text.substring(at))).result()

object NoteMarkup:
  def of[T](text: T)(using DomValue[T]): Html = new NoteMarkup().of(text)
