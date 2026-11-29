package com.histmersion
package util.ocr

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

object Chunker:

  type ChunkMarkdown = ChunkMarkdown.T
  @tolerated(LintRule.G9PrefixRole, "pending G9 (namespaces, not prefixes)")
  object ChunkMarkdown extends Newtype[String, Pure]
  type ChunkMaxChars = ChunkMaxChars.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object ChunkMaxChars extends Newtype[Int, Pure]

  private val Heading = """^(#{1,6})\s+(.*?)\s*#*\s*$""".r

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def chunk(markdown: ChunkMarkdown, maxChars: ChunkMaxChars): List[Chunk] =
    val max = math.max(1, maxChars.value)
    val text = Option(markdown.value).getOrElse("").replace("\u0000", "").replace("\r\n", "\n").replace('\r', '\n')
    if text.isBlank then Nil
    else
      val out = List.newBuilder[Chunk]
      var ord = 0
      var stack = List.empty[(Int, String)]
      val buf = new StringBuilder

      def breadcrumb: Option[Chunk.Heading] =
        val path = stack.reverse.map(_._2).filter(_.nonEmpty)
        if path.isEmpty then None else Some(Chunk.Heading(path.mkString(" > ")))

      def emit(heading: Option[Chunk.Heading]): Unit =
        val section = buf.toString
        buf.clear()
        split(section, max).foreach { body =>
          out += Chunk(Chunk.Ord(ord), heading, body)
          ord += 1
        }

      text.linesIterator.foreach {
        case Heading(hashes, title) =>
          emit(breadcrumb)
          val level = hashes.length
          stack = (level, title) :: stack.dropWhile(_._1 >= level)
        case line =>
          buf.append(line).append('\n')
      }
      emit(breadcrumb)
      out.result()

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def split(section: String, max: Int): List[Chunk.Body] =
    val paragraphs = section.split("\n[ \t]*\n").toList.map(_.trim).filter(_.nonEmpty)
    val out = List.newBuilder[String]
    val cur = new StringBuilder

    def flush(): Unit =
      val s = cur.toString.trim
      cur.clear()
      if s.nonEmpty then out += s

    paragraphs.foreach { p =>
      if p.length > max then
        flush()
        hardSplit(p, max).foreach(out += _)
      else
        if cur.nonEmpty && cur.length + 2 + p.length > max then flush()
        if cur.nonEmpty then cur.append("\n\n")
        cur.append(p)
    }
    flush()
    out.result().map(Chunk.Body(_))

  private def hardSplit(p: String, max: Int): List[String] =
    val out = List.newBuilder[String]
    var start = 0
    while start < p.length do
      while start < p.length && p.charAt(start).isWhitespace do start += 1
      if start < p.length then
        var end = math.min(p.length, start + max)
        if end < p.length then
          var back = end
          while back > start && !p.charAt(back).isWhitespace do back -= 1
          if back > start then end = back
        val piece = p.substring(start, end).trim
        if piece.nonEmpty then out += piece
        start = end
    out.result()
