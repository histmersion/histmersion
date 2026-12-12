package com.histmersion
package domain.library.acquisition

import domain.kernel.time.Year
import domain.library.Citekey
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.text.Normalizer
import java.util.Locale

final case class Work(
    doi: Option[Work.Doi],
    openalex: Option[Work.OpenalexId],
    arxiv: Option[Work.ArxivId],
    title: Option[Work.Title],
    year: Option[Year],
    authors: Vector[Work.Author],
    venue: Option[Work.Venue],
    citedBy: Option[Work.Count],
    access: Work.Access,
    oaStatus: Option[Work.OaStatus],
    oaUrl: Option[Work.Url],
    standing: Work.Standing,
    kind: Option[Work.Kind],
    summary: Option[Work.Abstract],
    referenced: Vector[Work.OpenalexId],
    locations: Vector[Work.Url],
    licence: Option[Work.Licence]
):
  def proposed: Option[Citekey] = Work.Proposal.citekey(authors, year, title, Work.Folding.Folded)

  def candidates: Vector[Citekey] = Work.Proposal.candidates(authors, year, title)

  def candidateDoi: Option[Work.Doi] = doi.orElse(arxiv.map(_.doi))

object Work:
  def richer(first: Work, next: Work): Work = first
    .modify(_.title)
    .setTo(first.title.orElse(next.title))
    .modify(_.year)
    .setTo(first.year.orElse(next.year))
    .modify(_.authors)
    .setTo(if first.authors.nonEmpty then first.authors else next.authors)
    .modify(_.venue)
    .setTo(first.venue.orElse(next.venue))
    .modify(_.access)
    .setTo(if first.access == Access.Open || next.access == Access.Open then Access.Open else Access.Closed)
    .modify(_.summary)
    .setTo(first.summary.orElse(next.summary))
    .modify(_.arxiv)
    .setTo(first.arxiv.orElse(next.arxiv))
    .modify(_.openalex)
    .setTo(first.openalex.orElse(next.openalex))

  def propose(authors: Vector[Author], year: Option[Year], title: Option[Title]): Option[Citekey] =
    Proposal.citekey(authors, year, title, Folding.Folded)

  type Written = Written.T
  object Written extends Newtype[String, Pure]:
    extension (written: Written)
      def present: Option[Written] = Some(unwrap(written).trim).filter(_.nonEmpty).map(carry)
      private[acquisition] def text: String = unwrap(written)

  type Doi = Doi.T
  object Doi extends Newtype[String, Pure]:
    private val core = "10\\.\\d{4,9}/[-._;()/:A-Za-z0-9<>\\[\\]]+".r

    def parsed(written: Written): Option[Doi] =
      val stripped = written.text.trim
        .replaceFirst("(?i)^https?://(dx\\.)?doi\\.org/", "")
        .replaceFirst("(?i)^doi:\\s*", "")
        .trim
      core.findFirstIn(stripped).map(found => carry(Doi.trimmed(found).toLowerCase(Locale.ROOT)))

    def within(written: Written): Vector[Doi] =
      core.findAllIn(written.text).toVector.flatMap(found => parsed(Written.lift.carried(carry(found))))

    private def trimmed(found: String): String =
      found
        .stripSuffix(".")
        .stripSuffix(",")
        .stripSuffix(";")
        .stripSuffix(")")
        .stripSuffix("}")
        .stripSuffix("|")

  type ArxivId = ArxivId.T
  object ArxivId extends Newtype[String, Pure]:
    private val modern = "^(?:arxiv:)?(\\d{4}\\.\\d{4,5})(?:v\\d+)?$".r
    private val legacy = "^(?:arxiv:)?([a-z-]+(?:\\.[A-Z]{2})?/\\d{7})(?:v\\d+)?$".r
    private val cited = "(?i)arxiv\\s*[:=]\\s*([0-9]{4}\\.[0-9]{4,5})".r

    def parsed(written: Written): Option[ArxivId] =
      val text = written.text.trim
      text.toLowerCase(Locale.ROOT) match
        case modern(id) => Option(id).map(carry)
        case _          =>
          text match
            case legacy(id) => Option(id).map(carry)
            case _          => None

    def within(written: Written): Vector[ArxivId] =
      cited.findAllMatchIn(written.text).flatMap(found => Option(found.group(1)).map(carry)).toVector

    def landing(url: Url): Option[ArxivId] =
      val text: Written = Written.lift.carried(url)
      if !text.text.toLowerCase(Locale.ROOT).contains("arxiv.org") then None
      else
        text.text
          .split("/")
          .lastOption
          .flatMap(last => parsed(Written.lift.carried(carry(last.stripSuffix(".pdf")))))

    extension (id: ArxivId)
      def doi: Doi = Doi.lift.carried(carry(s"10.48550/arxiv.${unwrap(id)}".toLowerCase(Locale.ROOT)))

  type OpenalexId = OpenalexId.T
  object OpenalexId extends Newtype[String, Pure]:
    def tail(written: Written): OpenalexId = carry(written.text.split("/").lastOption.getOrElse(written.text))

  type Title = Title.T
  object Title extends Newtype[String, Pure]:
    def inline(written: Written): Title = carry(written.text.replaceAll("<[^>]+>", "").replaceAll("\\s+", " ").trim)
    def unglued(title: Title): Title = carry(unwrap(title).replaceFirst("^\\d{1,4}(?=\\p{Lu}\\p{Ll})", ""))

  type Author = Author.T
  object Author extends Newtype[String, Pure]

  type Venue = Venue.T
  object Venue extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    extension (count: Count) private[acquisition] def number: Int = unwrap(count)

  type OaStatus = OaStatus.T
  object OaStatus extends Newtype[String, Pure]

  type Url = Url.T
  object Url extends Newtype[String, Pure]

  type Licence = Licence.T
  object Licence extends Newtype[String, Pure]

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]

  type Abstract = Abstract.T
  object Abstract extends Newtype[String, Pure]:
    def inverted(words: Vector[(Written, Int)]): Option[Abstract] =
      Some(words.sortBy(_._2).map(_._1.text).mkString(" ").trim).filter(_.nonEmpty).map(carry)
    def stripped(written: Written): Abstract =
      carry(written.text.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim)

  enum Access derives CanEqual:
    case Open, Closed

  enum Standing derives CanEqual:
    case Retracted, Standing

  enum Folding derives CanEqual:
    case Folded, Legacy

  final case class Found(work: Work, held: Option[Citekey]):
    def citekey: Option[Citekey] = held.orElse(work.proposed)

  object Found:
    def marked(work: Work, byDoi: Map[Doi, Citekey], citekeys: Set[Citekey]): Found =
      Found(
        work,
        work.doi.flatMap(byDoi.get).orElse(work.proposed.toVector.flatMap(_ => work.candidates).find(citekeys.contains))
      )

  def empty(doi: Doi): Work = Work(
    doi = Some(doi),
    openalex = None,
    arxiv = None,
    title = None,
    year = None,
    authors = Vector.empty,
    venue = None,
    citedBy = None,
    access = Access.Closed,
    oaStatus = None,
    oaUrl = None,
    standing = Standing.Standing,
    kind = None,
    summary = None,
    referenced = Vector.empty,
    locations = Vector.empty,
    licence = None
  )

  private[acquisition] type Proposal = Proposal.T
  private[acquisition] object Proposal extends Newtype[String, Pure]:
    private val stop = Set("the", "a", "an", "of", "on", "and", "in", "to", "for", "study", "new")
    private val earliest = 1000L
    private val word = "[A-Za-z]+".r
    private val multi: Map[Char, String] = Map(
      'Æ' -> "AE",
      'æ' -> "ae",
      'Œ' -> "OE",
      'œ' -> "oe",
      'ß' -> "ss",
      'ẞ' -> "SS",
      'Þ' -> "TH",
      'þ' -> "th",
      'Ø' -> "O",
      'ø' -> "o",
      'Ł' -> "L",
      'ł' -> "l",
      'Đ' -> "D",
      'đ' -> "d",
      'ı' -> "i",
      'ʿ' -> "",
      'ʾ' -> ""
    )

    def candidates(authors: Vector[Author], year: Option[Year], title: Option[Title]): Vector[Citekey] =
      Vector(
        citekey(authors, year, title, Folding.Folded),
        citekey(authors, year, title, Folding.Legacy)
      ).flatten.distinct

    def citekey(authors: Vector[Author], year: Option[Year], title: Option[Title], folding: Folding): Option[Citekey] =
      def folded(text: String): String = folding match
        case Folding.Legacy => text
        case Folding.Folded =>
          Normalizer
            .normalize(text.flatMap(character => multi.getOrElse(character, character.toString)), Normalizer.Form.NFD)
            .filterNot(character => Character.getType(character) == Character.NON_SPACING_MARK)
      val surname = authors
        .map(author => unwrap(lift.carried(author)).trim)
        .find(_.nonEmpty)
        .map(first =>
          if first.contains(",") then first.takeWhile(_ != ',')
          else first.split("\\s+").filter(_.nonEmpty).lastOption.getOrElse(first)
        )
        .map(name => folded(name).toLowerCase(Locale.ROOT).replaceAll("[^a-z]", ""))
        .filter(_.nonEmpty)
        .getOrElse("anon")
      val written = year.map(_.rawValue).filter(_ >= earliest).map(_.toString).getOrElse("nd")
      val keyword = word
        .findAllIn(title.fold("")(found => folded(unwrap(lift.carried(found)))))
        .map(_.toLowerCase(Locale.ROOT))
        .find(candidate => candidate.length > 3 && !stop.contains(candidate))
      val proposal: Proposal = carry(s"$surname$written" + keyword.fold("")("_" + _))
      Citekey.lift.parsed(proposal).toOption
