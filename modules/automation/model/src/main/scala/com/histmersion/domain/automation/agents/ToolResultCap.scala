package com.histmersion
package domain.automation.agents

import domain.automation.agents.AgentTool.Contribution
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.regex.Matcher

final case class ToolResultCap(
    resultMaxChars: ToolResultCap.Chars,
    bodyChars: ToolResultCap.Chars,
    queryMaxRows: ToolResultCap.Rows
):
  import ToolResultCap.*

  def capped(answer: Contribution.Answer, hint: Hint): Contribution.Answer =
    wrapped(cut(text = raw(answer), max = resultMaxChars.count, hint = hint.text))

  def plain(answer: Contribution.Answer, hint: Hint): Contribution.Answer =
    wrapped(cut(text = plainLinks(raw(answer)), max = resultMaxChars.count, hint = hint.text))

  def source(answer: Contribution.Answer): Contribution.Answer =
    wrapped(shrunkSource(compactSource(raw(answer)), resultMaxChars.count))

  def body(asked: Option[Chars]): Option[Chars] =
    val limit = resultMaxChars.count
    val wanted = asked.map(_.count).filter(_ > 0).orElse(Option.when(bodyChars.count > 0)(bodyChars.count))
    val chars =
      if limit <= 0 then wanted else Some(wanted.getOrElse(limit).min(bodyFloor.max(limit - bodyRoom)))
    chars.map(Chars.of)

  def rows[A](all: Vector[A]): Vector[A] =
    if queryMaxRows.count > 0 && all.size > queryMaxRows.count then all.take(queryMaxRows.count) else all

object ToolResultCap:
  type Chars = Chars.T
  object Chars extends Newtype[Int, Pure]:
    private[ToolResultCap] def of(raw: Int): Chars = carry(raw)
    extension (chars: Chars) private[ToolResultCap] def count: Int = unwrap(chars)

  type Rows = Rows.T
  object Rows extends Newtype[Int, Pure]:
    extension (rows: Rows) private[ToolResultCap] def count: Int = unwrap(rows)

  type Hint = Hint.T
  object Hint extends Newtype[String, Pure]:
    extension (hint: Hint) private[ToolResultCap] def text: String = unwrap(hint)

  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    private[ToolResultCap] def of(raw: String): Text = carry(raw)
    private[ToolResultCap] def written(text: Text): String = unwrap(text)

  private def raw(answer: Contribution.Answer): String = Text.written(Text.lift.carried(answer))
  private def wrapped(text: String): Contribution.Answer = Contribution.Answer.lift.carried(Text.of(text))

  private def bodyFloor = 500
  private def bodyRoom = 300
  private def trailerRoom = 160
  private def notesRoom = 200
  private def chipLink = """\[([^\]\n]*)\]\(/#[^)\s]*\)""".r
  private def identityLine = """(?m)^\*\*(?:Uid|Provenance):\*\* [^\n]*\n?""".r
  private def notesHead = "\n\n## Notes\n\n"
  private def findingsHead = "\n\n## Findings ("
  private def mentionHead = "\n\n## Mentioned in articles ("
  private def notesHint = "the whole notes: get_source section=\"notes\"; a word in the source: passages"
  private def sourceHint = "the findings alone: get_source section=\"findings\"; a word in the source: passages"

  private def plainLinks(text: String): String =
    chipLink.replaceAllIn(text, found => Matcher.quoteReplacement(found.group(1)))

  private def compactSource(text: String): String =
    identityLine.replaceAllIn(plainLinks(text), "").replace("  \n\n", "\n\n")

  private def trailer(shown: Int, total: Int, hint: String): String =
    s"\n\n_…cut at ${shown.toString} of ${total.toString} characters — ${hint}_"

  private def cut(text: String, max: Int, hint: String): String =
    if max <= 0 || text.length <= max then text
    else
      val room = 1.max(max - trailerRoom - hint.length)
      val line = text.lastIndexOf('\n', room)
      val at = if line >= room / 2 then line else room
      text.substring(0, at).stripTrailing + trailer(shown = at, total = text.length, hint = hint)

  private def shrunkSource(text: String, limit: Int): String =
    if limit <= 0 || text.length <= limit then text
    else
      val notesAt = text.indexOf(notesHead)
      val shrunk =
        if notesAt < 0 then text
        else
          val start = notesAt + notesHead.length
          val end = Vector(text.indexOf(findingsHead, start), text.indexOf(mentionHead, start))
            .filter(_ >= 0)
            .minOption
            .getOrElse(text.length)
          val notes = text.substring(start, end)
          val room = limit - (text.length - notes.length) - notesRoom - notesHint.length
          if room >= notes.length then text
          else text.substring(0, start) + notesExcerpt(notes, room) + text.substring(end)
      val mentions = shrunk.indexOf(mentionHead)
      val lean =
        if shrunk.length <= limit || mentions < 0 then shrunk
        else shrunk.substring(0, mentions) + "\n\n_(the list of articles mentioning this source is left out)_"
      cut(text = lean, max = limit, hint = sourceHint)

  private def notesExcerpt(notes: String, room: Int): String =
    if room < notesRoom then s"_(${notes.length.toString} characters of notes left out — $notesHint)_"
    else
      val line = notes.lastIndexOf('\n', room)
      val at = if line >= room / 2 then line else room
      notes.substring(0, at).stripTrailing + trailer(shown = at, total = notes.length, hint = notesHint)
