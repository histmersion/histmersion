package com.histmersion
package domain.library.sources

import domain.catalogue.evidence.Attestation
import domain.catalogue.evidence.passages.Passage
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.net.URLDecoder
import java.util.Locale
import java.util.regex.Matcher

import scala.annotation.tailrec
import scala.util.matching.Regex

final case class Body(chunks: Vector[Body.Chunk]):
  def reanchored(attestation: Attestation, original: Body.Text = text): Option[Attestation] =
    attestation.reanchored(Passage.Text.lift.carried(original)).map { anchored =>
      val whole = original.plain
      val start = Body.Offset.lift.carried(anchored.charStart.get).index
      val end = Body.Offset.lift.carried(anchored.charEnd.get).index
      val quote = whole.substring(start, end)
      val before = Body.Text.occurrences(body = whole.take(start), needle = quote).size
      val chunk = chunks.iterator
        .flatMap(piece => Body.Text.occurrences(body = piece.text.plain, needle = quote).map(_ => piece.ord))
        .drop(before)
        .nextOption()
      anchored.modify(_.chunkOrd).setTo(chunk.map(Attestation.ChunkOrd.lift.carried(_)))
    }

  def text: Body.Text = Body.Text.joined(chunks.map(_.text))

  def toc: Vector[Body.Entry] =
    chunks
      .flatMap(chunk => chunk.heading.map(heading => heading -> chunk))
      .groupBy(_._1)
      .toVector
      .map((heading: Body.Heading, headed: Vector[(Body.Heading, Body.Chunk)]) =>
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

  def cut(scan: Text, size: Length): Body =
    val text = scan.plain.replace("\u0000", "").replace("\r\n", "\n").replace('\r', '\n')
    if text.isBlank then empty
    else
      val cutting = Cutting(Length.of(size.units.max(1)))
      val pieces = sections(text.linesIterator.toList, Nil, Vector.empty, Vector.empty, cutting)
      Body(pieces.zipWithIndex.map { case ((heading, piece), ord) =>
        Chunk(ord = Chunk.Ord.of(ord), heading = heading, text = Text.of(piece))
      })

  final private class Cutting(val size: Length):
    val heading: Regex = """^(#{1,6})\s+(.*?)\s*#*\s*$""".r

  @tailrec private def sections(
      lines: List[String],
      open: List[(Int, Option[String])],
      section: Vector[String],
      done: Vector[(Option[Heading], String)],
      cutting: Cutting
  ): Vector[(Option[Heading], String)] =
    lines match
      case cutting.heading(hashes, title) :: rest =>
        val level = Option(hashes).fold(0)(_.length)
        val pieces = split(open, section, cutting.size)
        sections(rest, (level, Option(title)) :: open.dropWhile(_._1 >= level), Vector.empty, done ++ pieces, cutting)
      case line :: rest => sections(rest, open, section :+ line, done, cutting)
      case Nil          => done ++ split(open, section, cutting.size)

  private def split(
      open: List[(Int, Option[String])],
      section: Vector[String],
      size: Length
  ): Vector[(Option[Heading], String)] =
    val path = open.reverse.flatMap(_._2).filter(_.nonEmpty)
    val heading = Option.when(path.nonEmpty)(Heading.of(path.mkString(" > ")))
    val paragraphs = section.map(_ + "\n").mkString.split("\n[ \t]*\n").toList.map(_.trim).filter(_.nonEmpty)
    gathered(paragraphs, "", Vector.empty, size).map(heading -> _)

  @tailrec private def gathered(
      paragraphs: List[String],
      current: String,
      done: Vector[String],
      size: Length
  ): Vector[String] =
    paragraphs match
      case paragraph :: rest if paragraph.length > size.units =>
        val hard = hardSplit(paragraph = paragraph, start = 0, done = Vector.empty, size = size)
        gathered(rest, "", flushed(done, current) ++ hard, size)
      case paragraph :: rest if current.nonEmpty && current.length + 2 + paragraph.length > size.units =>
        gathered(rest, paragraph, flushed(done, current), size)
      case paragraph :: rest =>
        gathered(rest, if current.isEmpty then paragraph else current + "\n\n" + paragraph, done, size)
      case Nil => flushed(done, current)

  private def flushed(done: Vector[String], current: String): Vector[String] =
    if current.trim.isEmpty then done else done :+ current.trim

  @tailrec private def hardSplit(paragraph: String, start: Int, done: Vector[String], size: Length): Vector[String] =
    val from = paragraph.indexWhere(!_.isWhitespace, start)
    if from < 0 then done
    else
      val limit = (from + size.units).min(paragraph.length)
      val back = if limit < paragraph.length then paragraph.lastIndexWhere(_.isWhitespace, limit) else -1
      val end = if back > from then back else limit
      val piece = paragraph.substring(from, end).trim
      hardSplit(paragraph = paragraph, start = end, done = if piece.isEmpty then done else done :+ piece, size = size)

  final case class Chunk(ord: Chunk.Ord, heading: Option[Heading], text: Text)

  object Chunk:
    type Ord = Ord.T
    object Ord extends Newtype[Int, Pure]:
      private[sources] def of(index: Int): Ord = carry(index)

  final case class Entry(heading: Heading, first: Chunk.Ord, chars: Chars)

  type Heading = Heading.T
  object Heading extends Newtype[String, Pure]:
    private[sources] def of(raw: String): Heading = carry(raw)

    extension (heading: Heading)
      private[sources] def opensWith(prefix: Heading): Boolean =
        unwrap(heading).toLowerCase(Locale.ROOT).startsWith(unwrap(prefix).trim.toLowerCase(Locale.ROOT))

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[Body] def occurrences(body: String, needle: String): Vector[Int] =
      if needle.isEmpty then Vector.empty
      else Iterator.iterate(body.indexOf(needle))(start => body.indexOf(needle, start + 1)).takeWhile(_ >= 0).toVector

    def joined(texts: Vector[Text]): Text = carry(texts.map(text => unwrap(text): String).mkString(separator))

    private[sources] def separator: String = "\n\n"
    private[sources] def of(raw: String): Text = carry(raw)

    extension (text: Text)
      def reanchored(attestation: Attestation, chunk: Length): Option[Attestation] =
        Body.cut(text, chunk).reanchored(attestation, text)

      def written: Option[Text] = Some(unwrap(text).filterNot(_ == '\u0000')).filter(_.nonEmpty).map(carry)
      def converted: Option[Text] = Option.when(unwrap(text).trim.nonEmpty)(text)
      def trimmed: Text = carry(unwrap(text).trim)
      def chars: Chars = Chars.counted(unwrap(text))
      def length: Length = Length.of(unwrap(text).length)
      private[sources] def isEmpty: Boolean = unwrap(text).isEmpty
      private[sources] def plain: String = unwrap(text)

      def normalized(title: Source.Title): Text =
        carry(withoutBoilerplate(raw = collapsed(figures(unwrap(text).filterNot(_ == '\u0000'))), title = title.plain))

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

    private def image: Regex =
      """!\[([^\]]*)\]\(\s*<?([^)>\s]+)>?(\s+"[^"]*")?\s*\)""".r

    private def figure: Regex = """^(?:[a-z]+:)?(?:[^?#]*[/\\])?figures[/\\]([^/\\?#]+)$""".r

    private def figures(raw: String): String = image.replaceAllIn(
      raw,
      found =>
        val target = Option(found.group(2)).fold("")(identity)
        val rewritten = target match
          case figure(encoded) =>
            val decoded = URLDecoder.decode(Option(encoded).fold("")(identity), "UTF-8")
            val base = decoded.replace('\\', '/').split('/').lastOption.fold("")(identity)
            val safe = base
              .map(char => if char.isLetterOrDigit || "._-".contains(char) then char else '-')
              .mkString
              .replaceAll("^-+|-+$", "")
            "assets/" + (if safe.isEmpty then "image.png" else safe)
          case _ => target
        val alt = Option(found.group(1)).fold("")(identity)
        val title = Option(found.group(3)).fold("")(identity)
        Matcher.quoteReplacement(s"![$alt]($rewritten$title)")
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
