package com.histmersion.api.library.search

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.kernel.time.Year
import com.histmersion.api.library.Citekey
import com.histmersion.api.library.findings.Finding
import com.histmersion.api.library.sources.Source
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.kernel.boundary.text.Show.shown
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import java.util.Locale
import scala.annotation.tailrec

final case class Spot(
    citekey: Citekey,
    title: Source.Title,
    claim: Finding.Claim,
    regionName: Option[Finding.Region],
    lon: Option[Finding.Degrees],
    lat: Option[Finding.Degrees],
    periodStart: Option[Year],
    periodEnd: Option[Year],
    confidence: Option[Finding.Confidence],
    significance: Option[Finding.Significance],
    doi: Option[Source.Doi],
    sourceKind: Option[Spot.Kind]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Spot:
  final case class Asked(filter: Search.Asked, region: Option[Search.Place])

  final case class Page(total: Search.Count, hits: Vector[Spot], offset: Search.Count, next: Option[Search.Count])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Page:
    def of(total: Search.Count, hits: Vector[Spot], offset: Search.Count): Page =
      val onward = offset.number + hits.size
      Page(
        total = total,
        hits = hits,
        offset = offset,
        next = Option.when(hits.nonEmpty && onward < total.number)(Search.Count.counted(onward))
      )

  enum Kind derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("book") case Book
    @named("chapter") case Chapter
    @named("paper") case Paper
    @named("thesis") case Thesis
    @named("dataset") case Dataset
    @named("unknown") case Unknown

  private def dataDoiPrefixes: Vector[String] = Vector("10.5061/", "10.6084/", "10.17632/", "10.7910/")

  private def bookProvenances: Set[String] = Set("calibre", "external-file", "archive", "archive_org")

  def kindOf(
      doi: Option[Source.Doi],
      venue: Option[Source.Venue],
      provenance: Option[Source.Provenance],
      tags: Vector[Source.Tag],
      topics: Vector[Source.Topic]
  ): Kind =
    val words = (tags.map(_.shown) ++ topics.map(_.shown)).map(_.toLowerCase(Locale.ROOT))
    val where = venue.fold("")(_.shown.toLowerCase(Locale.ROOT))
    val id = doi.map(_.shown.trim.toLowerCase(Locale.ROOT)).filter(_.nonEmpty)
    def says(asked: Vector[String]): Boolean =
      words.exists(word => asked.exists(word.contains)) || asked.exists(where.contains)
    if says(Vector("thesis", "dissertation")) then Kind.Thesis
    else if words.exists(_.contains("dataset")) || id.exists(one => dataDoiPrefixes.exists(one.startsWith)) then
      Kind.Dataset
    else
      id.flatMap(isbn) match
        case Some(Isbn.Chapter)   => Kind.Chapter
        case Some(Isbn.Book)      => Kind.Book
        case None if id.isDefined => Kind.Paper
        case None                 =>
          if provenance.map(_.shown.trim.toLowerCase(Locale.ROOT)).exists(bookProvenances.contains) then Kind.Book
          else Kind.Unknown

  private enum Isbn derives CanEqual:
    case Book, Chapter

  private def isbn(doi: String): Option[Isbn] =
    val suffix = doi.dropWhile(_ != '/').drop(1).stripPrefix("cbo")
    @tailrec def end(at: Int, digits: Int): Option[Int] =
      if digits >= 13 then Some(at)
      else if at < suffix.length && suffix(at).isDigit then end(at = at + 1, digits = digits + 1)
      else if at < suffix.length && suffix(at) == '-' then end(at = at + 1, digits = digits)
      else None
    if !(suffix.startsWith("978") || suffix.startsWith("979")) then None
    else
      end(at = 0, digits = 0).map(at => if suffix.drop(at).exists(_.isLetterOrDigit) then Isbn.Chapter else Isbn.Book)
