package com.histmersion
package util.text

import io.github.iltotore.iron.RefinedType
import io.github.iltotore.iron.constraint.any.Pure

object ArticleText:

  val Kinds: List[String] = List("concept", "myth", "culture", "region", "timeline", "report", "index")

  val GeneratedStart = "<!-- generated from the article's filter: edits here are not kept -->"
  val GeneratedEnd = "<!-- end of generated sections -->"

  type Body = Body.T
  object Body extends Newtype[String, Pure]:
    def stored[W](wire: W)(using RefinedType.Mirror[W]): Body = Body(s"$wire")

    private val LedeHeadings = Set("## summary", "## lede", "## abstract")

    extension (body: Body)
      def withoutGenerated: Body =
        val text = body.value
        val s = text.indexOf(GeneratedStart)
        if s < 0 then body
        else
          val e = text.indexOf(GeneratedEnd, s)
          val tail = if e < 0 then "" else text.substring(e + GeneratedEnd.length)
          val after = if tail.trim.isEmpty then "" else "\n\n" + tail.dropWhile(_.isWhitespace)
          Body((text.substring(0, s).stripTrailing + after).trim)

      def heading: Option[Line] =
        Line.nonEmpty(
          body.value.linesIterator
            .map(_.trim)
            .find(_.nonEmpty)
            .filter(_.startsWith("# "))
            .map(_.drop(2).trim)
        )

      def lede: Option[Line] =
        val lines = body.value.linesIterator.toList.dropWhile(_.trim.isEmpty)
        val rest0 = lines.headOption.filter(_.trim.startsWith("# ")).fold(lines)(_ => lines.tail)
        val rest = rest0.dropWhile(_.trim.isEmpty) match
          case h :: tail if LedeHeadings.contains(h.trim.toLowerCase) => tail
          case other                                                  => other
        val para = rest.dropWhile(_.trim.isEmpty).takeWhile(_.trim.nonEmpty)
        val text = para.map(_.trim).mkString(" ").trim
        val plain = List("**", "__", "*", "_")
          .foldLeft(text) { (s, mark) =>
            if s.length > 2 * mark.length && s.startsWith(mark) && s.endsWith(mark) then
              s.drop(mark.length).dropRight(mark.length)
            else s
          }
          .trim
        Line.nonEmpty(Some(plain).filter(s => !s.startsWith("#") && !s.startsWith("!")))

  type Line = Line.T
  object Line extends Newtype[String, Pure]:
    def stored[W](wire: W)(using RefinedType.Mirror[W]): Line = Line(s"$wire")

    private val StandIns =
      Set("placeholder", "todo", "tbd", "tba", "fixme", "xxx", "summary", "tk", "na", "n a", "none", "wip")

    private[text] def nonEmpty(raw: Option[String]): Option[Line] = raw.filter(_.nonEmpty).map(Line(_))

    extension (line: Line)
      def isStandIn: Boolean =
        val norm = line.value.toLowerCase.replaceAll("[^a-z]+", " ").trim
        StandIns.contains(norm) || norm.startsWith("lorem ipsum")
