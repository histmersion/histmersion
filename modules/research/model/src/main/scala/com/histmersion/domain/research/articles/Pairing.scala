package com.histmersion
package domain.research.articles

import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.citations.Cited
import domain.library.sources.Source
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.text.Normalizer
import java.util.Locale
import java.util.regex.Pattern
import scala.annotation.tailrec
import scala.util.matching.Regex

final case class Pairing(hits: Vector[Pairing.Hit]):
  def repaired(body: Article.Body): Pairing.Repair =
    val mechanical = hits.filter(_.fix == Pairing.Fix.Mechanical)
    val paragraphs = mechanical.map(_.paragraph).distinct.sortBy(paragraph => (paragraph.first, paragraph.last))
    @tailrec
    def loop(rest: List[Article.Paragraph], text: Article.Body, applied: Vector[Pairing.Hit]): Pairing.Repair =
      rest match
        case Nil               => Pairing.Repair(text, applied.sortBy(hit => (hit.paragraph.first, hit.missing)))
        case paragraph :: tail =>
          val here = mechanical.filter(_.paragraph == paragraph)
          text.citing(paragraph, here.map(_.missing).distinct) match
            case None          => loop(tail, text, applied)
            case Some(written) => loop(tail, written, applied ++ here.distinctBy(_.missing))
    loop(paragraphs.toList, body, Vector.empty)

object Pairing:
  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    private[articles] def of(text: String): Name = carry(text)

  type Where = Where.T
  object Where extends Newtype[String, Pure]:
    private[articles] def of(text: String): Where = carry(text)

  enum Mention derives CanEqual:
    case Strong, Weak, Conflict

  enum Fix derives CanEqual:
    case Mechanical, Judged

  final case class Work(citekey: Citekey, names: Vector[Name], year: Option[Year])

  object Work:
    def of(source: Source): Work =
      Work(citekey = source.citekey, names = Prose.names(source.citekey, source.authors), year = source.year)

  final case class Hit(
      paragraph: Article.Paragraph,
      where: Where,
      cited: Citekey,
      missing: Citekey,
      edges: Vector[Cited.Graph.Link],
      named: Name,
      fix: Fix
  )

  final case class Repair(body: Article.Body, applied: Vector[Hit])

  def of(
      body: Article.Body,
      resolve: Article.Target -> Option[Citekey],
      edges: Vector[Cited.Graph.Link],
      works: Map[Citekey, Work]
  ): Pairing =
    val disagreeing = edges.filter(edge => Critique.kinds.contains(edge.kind) && edge.from != edge.to)
    val paragraphs = body.paragraphs
    val citedAnywhere = paragraphs.flatMap(_.text.targets.flatMap(resolve)).toSet
    Pairing(paragraphs.flatMap { paragraph =>
      val cited = paragraph.text.targets.flatMap(resolve).distinct
      val prose = Prose.read(paragraph.text)
      val touching = cited
        .flatMap(critic =>
          disagreeing
            .filter(edge => edge.from == critic || edge.to == critic)
            .map(edge => (critic, if edge.from == critic then edge.to else edge.from, edge))
        )
        .filterNot((_, partner, _) => cited.contains(partner))
      val partners = touching
        .map((critic, partner, _) => (critic, partner))
        .distinct
        .sorted
        .map((critic, partner) =>
          (critic, partner, touching.filter((one, other, _) => one == critic && other == partner).map(_._3))
        )
      val citedNames = cited.flatMap(works.get).flatMap(_.names).toSet
      val candidates = partners.flatMap { (critic, partner, links) =>
        works.get(partner).toVector.flatMap { work =>
          work.names
            .flatMap(name =>
              Prose
                .mention(prose, name, work.year)
                .filterNot(_ == Mention.Conflict)
                .map(mention => Candidate(critic, partner, links, name, mention))
            )
            .headOption
        }
      }
      candidates.map(_.partner).distinct.sorted.flatMap { partner =>
        val found = candidates.filter(_.partner == partner)
        found.headOption.map { first =>
          val shared = candidates.filter(_.name == first.name).map(_.partner).distinct.size > 1 ||
            citedNames.contains(first.name)
          val mechanical = citedAnywhere.contains(partner) && (first.mention == Mention.Strong || !shared)
          Hit(
            paragraph = paragraph,
            where = Prose.where(prose),
            cited = first.critic,
            missing = partner,
            edges = found.flatMap(_.links).distinct,
            named = first.name,
            fix = if mechanical then Fix.Mechanical else Fix.Judged
          )
        }
      }
    })

  final private case class Candidate(
      critic: Citekey,
      partner: Citekey,
      links: Vector[Cited.Graph.Link],
      name: Name,
      mention: Mention
  )

  type Prose = Prose.T
  object Prose extends Newtype[String, Pure]:
    private def link: Regex = """!?\\?\[\\?\[[^\[\]\n]+?\\?\]\\?\]""".r
    private def yearShaped: Regex = """(?<!\d)(1[0-9]\d\d|20\d\d)(?!\d)""".r
    private def separators: Regex = "[\\s,]+".r
    private def folded: Map[Char, String] =
      Map(
        'ø' -> "o",
        'Ø' -> "O",
        'æ' -> "ae",
        'Æ' -> "AE",
        'ß' -> "ss",
        'ł' -> "l",
        'Ł' -> "L",
        'đ' -> "d",
        'þ' -> "th"
      )

    private def spelled[F, D](from: F)(using Newtype.Lift[F, String, D]): String = unwrap(lift.carried(from))

    private[articles] def read(body: Article.Body): Prose = carry(link.replaceAllIn(spelled(body), " "))

    private def words(prose: Prose): Vector[String] =
      unwrap(prose).split("\\s+").toVector.filter(_.exists(_.isLetterOrDigit))

    private[articles] def where(prose: Prose): Where = Where.of(words(prose).take(8).mkString(" "))

    private def letters(text: String): String =
      Normalizer
        .normalize(text.flatMap(character => folded.getOrElse(character, character.toString)), Normalizer.Form.NFD)
        .toLowerCase(Locale.ROOT)
        .filter(character => character >= 'a' && character <= 'z')

    private def ascii(text: String): String =
      text.toLowerCase(Locale.ROOT).filter(character => character >= 'a' && character <= 'z')

    private def named(word: String): Boolean = word.length >= 3 && word.headOption.exists(_.isUpper)

    private[articles] def names(citekey: Citekey, authors: Vector[Source.Author]): Vector[Name] =
      val lead = spelled(citekey).takeWhile(_.isLetter).toLowerCase(Locale.ROOT)
      val written = authors.map(spelled(_))
      val words = written
        .flatMap(author => separators.split(author).toVector)
        .map(_.trim.stripSuffix("."))
        .filter(named)
      val byKey = words.filter(word => lead.nonEmpty && (letters(word) == lead || ascii(word) == lead))
      val first = written.headOption
        .map(_.trim)
        .filter(_.nonEmpty)
        .map(author =>
          if author.contains(",") then author.takeWhile(_ != ',').trim
          else author.split("\\s+").lastOption.getOrElse(author).trim
        )
      (if byKey.nonEmpty then byKey else first.toVector).filter(named).distinct.map(Name.of)

    private[articles] def mention(prose: Prose, name: Name, year: Option[Year]): Option[Mention] =
      val text = unwrap(prose)
      val matches = s"(?<!\\p{L})${Pattern.quote(spelled(name))}(?!\\p{L})".r.findAllMatchIn(text).toVector
      Option.when(matches.nonEmpty) {
        val near = matches.map(found =>
          yearShaped
            .findAllMatchIn(text.substring(found.end, (found.end + 25).min(text.length)))
            .flatMap(digits => Option(digits.group(1)).flatMap(_.toLongOption).flatMap(Year.fromLong(_).toOption))
            .toSet
        )
        if year.exists(written => near.exists(_.contains(written))) then Mention.Strong
        else if near.forall(_.nonEmpty) then Mention.Conflict
        else Mention.Weak
      }
