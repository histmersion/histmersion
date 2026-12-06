package com.histmersion.domain.library.sources

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Locale
import java.util.regex.Matcher
import scala.util.matching.Regex

final case class Body(chunks: Vector[Body.Chunk]):
  def text: Body.Text = Body.Text.joined(chunks.map(_.text))

  def toc: Vector[Body.Entry] =
    chunks
      .flatMap(chunk => chunk.heading.map(heading => heading -> chunk))
      .groupBy(_._1)
      .toVector
      .map((heading, headed) =>
        Body.Entry(
          heading = heading,
          first = headed.map(_._2.ord).min,
          chars = Body.Chars.total(headed.map(_._2.text.chars))
        )
      )
      .sortBy(_.first)

  def under(prefix: Body.Heading): Body =
    Body(chunks.filter(_.heading.exists(_.opensWith(prefix))))

  def read(asked: Body.Asked, cap: Body.Length): Body.Slice =
    asked.heading
      .fold(this)(under)
      .text
      .sliced(from = asked.from.getOrElse(Body.Offset.at(0)), size = asked.size.flatMap(_.positive).getOrElse(cap))

object Body:
  final case class Asked(heading: Option[Heading], from: Option[Offset], size: Option[Length])

  def empty: Body = Body(chunks = Vector.empty)

  def whole(text: Text): Body =
    if text.isEmpty then empty else Body(Vector(Chunk(ord = Chunk.Ord(0), heading = None, text = text)))

  final case class Chunk(ord: Chunk.Ord, heading: Option[Heading], text: Text)

  object Chunk:
    type Ord = Ord.T
    object Ord extends Newtype[Int, Pure]

  final case class Entry(heading: Heading, first: Chunk.Ord, chars: Chars)

  type Heading = Heading.T
  object Heading extends Newtype[String, Pure]:
    private[sources] def of(raw: String): Heading = carry(raw)

    extension (heading: Heading)
      private[sources] def opensWith(prefix: Heading): Boolean =
        unwrap(heading).toLowerCase(Locale.ROOT).startsWith(unwrap(prefix).trim.toLowerCase(Locale.ROOT))

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def joined(texts: Vector[Text]): Text = carry(texts.map(text => unwrap(text): String).mkString(separator))

    private[sources] def separator: String = "\n\n"
    private[sources] def of(raw: String): Text = carry(raw)

    extension (text: Text)
      def chars: Chars = Chars.counted(unwrap(text))
      def length: Length = Length.of(unwrap(text).length)
      private[sources] def isEmpty: Boolean = unwrap(text).isEmpty
      private[sources] def plain: String = unwrap(text)

      def cleaned(title: Source.Title): Text =
        carry(withoutBoilerplate(raw = collapsed(unwrap(text)), title = title.plain))

      def sliced(from: Offset, size: Length): Slice =
        val whole = unwrap(text)
        val start = from.index.max(0).min(whole.length)
        val end = start + size.units.max(0).min(whole.length - start)
        Slice(
          text = carry(whole.substring(start, end)),
          from = Offset.at(start),
          next = Offset.at(end),
          rest = Length.of(whole.length - end)
        )

    private def pictureText: Regex =
      ("(?s)\\*\\*-+\\s*Start of picture text\\s*-+\\*\\*(?:<br\\s*/?>)?\\s*(.*?)\\s*" +
        "\\*\\*-+\\s*End of picture text\\s*-+\\*\\*(?:<br\\s*/?>)?").r

    private def boilerplate: Regex =
      "(?i)^(original\\s+|research\\s+|review\\s+|short\\s+)?(article|paper|research|communication|report)$".r

    private def collapsed(raw: String): String =
      pictureText.replaceAllIn(
        raw,
        found =>
          val inner = Option(found.group(1))
            .fold("")(picture => picture.replaceAll("(?s)\\R\\s*\\R", "<br>").replaceAll("\\R", " "))
            .trim
          Matcher.quoteReplacement(
            s"""<details class="figtext"><summary>figure text</summary><div>$inner</div></details>"""
          )
      )

    private def flattened(raw: String): String =
      raw.toLowerCase(Locale.ROOT).filter(char => char.isLetterOrDigit || char == ' ').replaceAll("\\s+", " ").trim

    private def withoutBoilerplate(raw: String, title: String): String =
      val wanted = flattened(title)
      raw.linesIterator
        .filterNot { line =>
          val trimmed = line.trim
          val words = flattened(trimmed.dropWhile(_ == '#'))
          trimmed.startsWith("#") && words.nonEmpty && (boilerplate.matches(words) || words == wanted)
        }
        .mkString("\n")

  final case class Slice private[sources] (text: Text, from: Offset, next: Offset, rest: Length):
    def more: Option[Length] = rest.positive

  type Offset = Offset.T
  object Offset extends Newtype[Int, Pure]:
    private[sources] def at(index: Int): Offset = carry(index)
    extension (offset: Offset) private[sources] def index: Int = unwrap(offset)

  type Length = Length.T
  object Length extends Newtype[Int, Pure]:
    private[sources] def of(units: Int): Length = carry(units)
    extension (length: Length)
      private[sources] def units: Int = unwrap(length)
      def positive: Option[Length] = Option.when(unwrap(length) > 0)(length)

  type Chars = Chars.T
  object Chars extends Newtype[Int, Pure]:
    private[Body] def counted(text: String): Chars = carry(text.codePointCount(0, text.length))
    def total(counts: Vector[Chars]): Chars = carry(counts.map(count => unwrap(count): Int).sum)
