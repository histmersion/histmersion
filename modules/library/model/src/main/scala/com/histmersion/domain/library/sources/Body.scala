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
    extension (heading: Heading)
      private[sources] def opensWith(prefix: Heading): Boolean =
        unwrap(heading).toLowerCase(Locale.ROOT).startsWith(unwrap(prefix).trim.toLowerCase(Locale.ROOT))

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def joined(texts: Vector[Text]): Text = carry(texts.map(text => unwrap(text): String).mkString("\n\n"))

    extension (text: Text)
      def chars: Chars = Chars.counted(unwrap(text))
      private[sources] def isEmpty: Boolean = unwrap(text).isEmpty

  type Chars = Chars.T
  object Chars extends Newtype[Int, Pure]:
    private[Body] def counted(text: String): Chars = carry(text.codePointCount(0, text.length))
    def total(counts: Vector[Chars]): Chars = carry(counts.map(count => unwrap(count): Int).sum)
