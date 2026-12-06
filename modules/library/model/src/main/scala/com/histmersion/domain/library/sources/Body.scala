package com.histmersion.domain.library.sources

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Locale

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

object Body:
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
