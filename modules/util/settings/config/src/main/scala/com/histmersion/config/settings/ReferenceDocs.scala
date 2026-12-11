package com.histmersion
package config.settings

import scala.annotation.tailrec

final class ReferenceDocs private (lines: IndexedSeq[String]):
  import ReferenceDocs.*

  def doc(line: Int, leaf: String): Option[String] =
    val index = line - 1
    Option
      .when(index >= 0 && index < lines.size) {
        val indent = indentOf(lines(index))
        val trailing =
          (index :: envLines(index, leaf))
            .flatMap(at => trailingComment(lines(at)).toList ++ continuations(index = at, indent = indent))
        clean(leading(index = index, indent = indent) ++ trailing)
      }
      .filter(_.nonEmpty)

  def variable(line: Int, leaf: String): Option[String] =
    ((line - 1) :: envLines(line - 1, leaf))
      .filter(at => at >= 0 && at < lines.size)
      .flatMap(at =>
        EnvLine
          .findFirstMatchIn(content(lines(at)))
          .filter(found => Option(found.group(1)).contains(leaf))
          .flatMap(found => Option(found.group(2)))
      )
      .headOption

  private def envLines(index: Int, leaf: String): List[Int] =
    @tailrec def loop(at: Int, found: List[Int]): List[Int] =
      if at >= lines.size then found.reverse
      else
        EnvLine.findFirstMatchIn(content(lines(at))) match
          case Some(matched) if Option(matched.group(1)).contains(leaf) => loop(at + 1, at :: found)
          case _
              if isCommentOnly(lines(at)) &&
                commentColumn(lines(at)) > indentOf(lines(index)) + ContinuationIndent =>
            loop(at + 1, found)
          case _ => found.reverse
    loop(afterValue(index), Nil)

  private def afterValue(index: Int): Int =
    @tailrec def loop(at: Int, opened: Int): Int =
      if at >= lines.size then at
      else
        val remaining = opened + brackets(content(lines(at)))
        if remaining <= 0 then at + 1 else loop(at = at + 1, opened = remaining)
    loop(at = index, opened = 0)

  private def leading(index: Int, indent: Int): List[String] =
    @tailrec def loop(at: Int, found: List[String]): List[String] =
      if at < 0 || !isCommentOnly(lines(at)) || commentColumn(lines(at)) > indent + ContinuationIndent then found
      else loop(at - 1, commentText(lines(at)) :: found)
    loop(index - 1, Nil)

  private def continuations(index: Int, indent: Int): List[String] =
    @tailrec def loop(at: Int, found: List[String]): List[String] =
      if at >= lines.size || !isCommentOnly(lines(at)) || commentColumn(lines(at)) <= indent + ContinuationIndent then
        found.reverse
      else loop(at + 1, commentText(lines(at)) :: found)
    loop(index + 1, Nil)

object ReferenceDocs:
  def of(text: String): ReferenceDocs = ReferenceDocs(text.split("\n", -1).toIndexedSeq)

  private val ContinuationIndent = 8

  private def brackets(text: String): Int =
    @tailrec def loop(at: Int, opened: Int, quoted: Boolean): Int =
      if at >= text.length then opened
      else
        text.charAt(at) match
          case '\\' if quoted       => loop(at = at + 2, opened = opened, quoted = quoted)
          case '"'                  => loop(at = at + 1, opened = opened, quoted = !quoted)
          case '[' | '{' if !quoted => loop(at = at + 1, opened = opened + 1, quoted = quoted)
          case ']' | '}' if !quoted => loop(at = at + 1, opened = opened - 1, quoted = quoted)
          case _                    => loop(at = at + 1, opened = opened, quoted = quoted)
    loop(at = 0, opened = 0, quoted = false)

  private def EnvLine = """^\s*([A-Za-z0-9_-]+)\s*[=:]\s*\$\{\?([A-Za-z_][A-Za-z0-9_]*)\}\s*$""".r.unanchored

  private def indentOf(line: String): Int = line.takeWhile(_ == ' ').length

  private def commentStart(line: String): Option[Int] =
    @tailrec def loop(at: Int, quoted: Boolean): Option[Int] =
      if at >= line.length then None
      else
        line.charAt(at) match
          case '"' if at == 0 || line.charAt(at - 1) != '\\'                        => loop(at + 1, !quoted)
          case '#' if !quoted                                                       => Some(at)
          case '/' if !quoted && at + 1 < line.length && line.charAt(at + 1) == '/' => Some(at)
          case _                                                                    => loop(at + 1, quoted)
    loop(0, quoted = false)

  private def content(line: String): String = commentStart(line).fold(line)(line.take(_))

  private def isCommentOnly(line: String): Boolean = commentStart(line).exists(at => line.take(at).trim.isEmpty)

  private def commentColumn(line: String): Int = commentStart(line).getOrElse(0)

  private def commentText(line: String): String =
    commentStart(line).fold("")(at => line.drop(at).dropWhile(char => char == '#' || char == '/').trim)

  private def trailingComment(line: String): Option[String] =
    commentStart(line).filter(at => line.take(at).trim.nonEmpty).map(_ => commentText(line)).filter(_.nonEmpty)

  private def clean(parts: List[String]): String =
    parts.map(_.replaceAll("─+", "").trim).filter(_.nonEmpty).mkString(" ").replaceAll("\\s+", " ").trim
