package com.histmersion
package web.library

import java.util.Locale

import scala.annotation.tailrec
import scala.math.max

final case class ItemReference(authors: Vector[String], title: Option[String], year: Option[Int], doi: Option[String]):
  def citekey: Option[String] =
    val surname = authors.headOption.flatMap(_.split("""\s+""").lastOption).map(_.replace(".", ""))
    val word = title.flatMap(text =>
      ItemReference.words(text).find(w => w.length > 2 && !ItemReference.stop(w.toLowerCase(Locale.ROOT)))
    )
    val raw = Vector(surname.map(_ + year.fold("")(_.toString)), word).flatten.mkString(" ")
    Option.when(raw.nonEmpty)(raw).flatMap(ItemReference.suggested)

object ItemReference:
  private def authorYear = """^(.+?)\s+((?:1[5-9]|20)\d\d)[a-z]?\.\s+['‘"“](.+?)['’"”][,.]\s*(.*)$""".r
  private def paren = """\(([^()]*)\)""".r
  private def edMark = """(?i)\s*\((?:eds?|hrsg)\.?\)\s*"""
  private def yearIn = """(?:^|[^\d/.])((?:1[5-9]|20)\d\d)(?![\d/])""".r
  private def doiLead = """(?i)^(?:doi|jstor)[:\s]+"""
  private def doiIn = """10\.\d{4,9}/[^\s,;()]+""".r
  private def initials = """^(?:[A-ZÀ-ÖØ-Þ]\.\s?)+$"""

  private[library] def stop(word: String): Boolean = Set(
    "the",
    "a",
    "an",
    "of",
    "on",
    "in",
    "and",
    "und",
    "der",
    "die",
    "das",
    "le",
    "la",
    "les",
    "for",
    "to",
    "with",
    "from",
    "at",
    "by"
  ).contains(word)

  def parse(text: String): ItemReference =
    val line = text.linesIterator.nextOption().fold("")(_.replace("**", "").trim)
    authorYear
      .findFirstMatchIn(line)
      .map(found => Vector(1, 2, 3, 4).flatMap(index => Option(found.group(index))))
      .collect { case Vector(who, year, title, venue) =>
        ItemReference(
          authors = authorsOf(who.split(""",\s+""").toVector)._1,
          title = clean(title),
          year = year.toIntOption,
          doi = doiIn.findFirstIn(venue).map(trimmed)
        )
      }
      .getOrElse(usual(line))

  private def usual(line: String): ItemReference =
    val cited = line.take(topLevelDash(line))
    val publication = paren.findAllMatchIn(cited).find(found => !Option(found.matched).exists(_.matches(edMark)))
    val head = publication.fold(cited)(found => cited.substring(0, found.start)).trim.stripSuffix(",").trim
    val (pub, slot) = publication
      .flatMap(found => Option(found.group(1)))
      .fold(("", "")) { inside =>
        inside.indexOf(';') match
          case -1 => (inside, inside)
          case at => (inside.take(at), inside.drop(at + 1))
      }
    val parts = head.split(""",\s+""").toVector.filter(_.nonEmpty)
    val (authors, rest) = if parts.size < 2 then (Vector.empty, parts) else authorsOf(parts)
    ItemReference(
      authors = authors,
      title = clean(rest.mkString(", ")),
      year = yearIn.findFirstMatchIn(pub).flatMap(found => Option(found.group(1))).flatMap(_.toIntOption),
      doi = leadingDoi(slot)
    )

  def suggested(name: String): Option[String] =
    val stem = name.reverse.dropWhile(_ != '.').drop(1).reverse match
      case ""   => name
      case kept => kept
    val slug = stem
      .toLowerCase(Locale.ROOT)
      .map(c => if c.isLetterOrDigit && c < 128 then c else '_')
      .replaceAll("_+", "_")
      .stripPrefix("_")
      .stripSuffix("_")
      .dropWhile(!_.isLetter)
      .take(60)
      .stripSuffix("_")
    Option.when(slug.length >= 2)(slug)

  def label(id: String, text: String, max: Int): String =
    val line = text.linesIterator.nextOption().fold("")(_.replace("**", "").trim)
    s"#$id " + (if line.length > max then line.take(max - 1).trim + "…" else line)

  def picked(typed: String): Option[Int] =
    """^\s*#(\d+)\b""".r.findFirstMatchIn(typed).flatMap(found => Option(found.group(1))).flatMap(_.toIntOption)

  private def trimmed(doi: String): String = doi.stripSuffix(".")

  private def topLevelDash(text: String): Int =
    @tailrec def loop(at: Int, depth: Int): Int =
      if at >= text.length then text.length
      else
        text(at) match
          case '('                                           => loop(at = at + 1, depth = depth + 1)
          case ')'                                           => loop(at = at + 1, depth = max(0, depth - 1))
          case _ if depth == 0 && text.startsWith(" — ", at) => at
          case _                                             => loop(at = at + 1, depth = depth)
    loop(at = 0, depth = 0)

  private def authorsOf(parts: Vector[String]): (Vector[String], Vector[String]) =
    def names(group: String): Vector[String] =
      group.replaceAll(edMark, " ").split("""\s+&\s+""").toVector.map(_.trim).filter(_.nonEmpty)
    def isGroup(part: String): Boolean =
      part.contains(" & ") && !part.contains(":") &&
        part.replaceAll(edMark, " ").split("""\s+""").forall(w => w == "&" || w.headOption.exists(_.isUpper))
    @tailrec def loop(found: Vector[String], left: Vector[String]): (Vector[String], Vector[String]) =
      left.headOption.map(_.trim) match
        case Some(part) if part.matches(initials) && found.nonEmpty =>
          loop(found = found.init :+ s"$part ${found.last}", left = left.tail)
        case Some(part) if isGroup(part) => loop(found = found ++ names(part), left = left.tail)
        case Some(_) | None              => (found, left)
    parts.headOption.fold((Vector.empty[String], Vector.empty[String]))(first =>
      loop(found = names(first), left = parts.tail)
    )

  private def clean(text: String): Option[String] =
    Some(text.trim.stripPrefix("*").stripSuffix("*").trim).filter(_.nonEmpty)

  private def leadingDoi(slot: String): Option[String] =
    doiIn.findPrefixOf(slot.trim.replaceFirst(doiLead, "")).map(trimmed)

  private[library] def words(text: String): Vector[String] =
    text.map(c => if c.isLetter then c else ' ').split(' ').toVector.filter(_.nonEmpty)
