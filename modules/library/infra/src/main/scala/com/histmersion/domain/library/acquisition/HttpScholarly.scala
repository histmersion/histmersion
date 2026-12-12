package com.histmersion.domain.library.acquisition

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.Year
import com.histmersion.kernel.Newtype
import com.histmersion.util.http.{Http, Request, Response, Status, Url}
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import java.nio.charset.StandardCharsets
import scala.annotation.tailrec
import scala.util.Try

final class HttpScholarly(http: Http, settings: Scholarly.Settings) extends Scholarly:
  import HttpScholarly.*

  def search(asked: Scholarly.Search): Either[Problems, Vector[Work]] =
    val perPage = Text.number(asked.limit.count.min(pageCap).max(1))
    val since = Text.number(asked.since.rawValue)
    val sorted = asked.sort match
      case Scholarly.Sort.Cited     => "cited_by_count:desc"
      case Scholarly.Sort.Relevance => "relevance_score:desc"
    val query = Text.lift.carried(asked.query)
    json(
      Scholarly.Upstream.Openalex,
      settings.openalex,
      "/works",
      Vector(
        "search" -> query,
        "per-page" -> perPage,
        "sort" -> Text.of(sorted),
        "filter" -> Text.of(s"from_publication_date:${Text.plain(since)}-01-01,type:article|book|book-chapter"),
        "select" -> Text.of(workFields)
      ) ++ mailto
    ).map(Read.works).orElse {
      val cited = asked.sort match
        case Scholarly.Sort.Cited     => Vector("sort" -> Text.of("is-referenced-by-count"), "order" -> Text.of("desc"))
        case Scholarly.Sort.Relevance => Vector.empty
      json(
        Scholarly.Upstream.Crossref,
        settings.crossref,
        "/works",
        Vector(
          "query" -> query,
          "rows" -> perPage,
          "filter" -> Text.of(
            s"from-pub-date:${Text.plain(since)}-01-01,type:journal-article,type:book,type:book-chapter,type:monograph,type:edited-book"
          ),
          "select" -> Text.of("DOI,title,author,issued,type,container-title,is-referenced-by-count,abstract")
        ) ++ mailto ++ cited
      ).map(Read.crossrefWorks)
    }

  def work(doi: Work.Doi): Either[Problems, Work] =
    json(
      Scholarly.Upstream.Openalex,
      settings.openalex,
      openalexWork(doi),
      Vector("select" -> Text.of(workFields)) ++ mailto
    )
      .map(Read.work)
      .orElse(
        crossrefRecord(doi).map(found => Read.crossrefWork(found).fold(Work.empty(doi))(unpaywalled(doi, _)))
      )

  def references(doi: Work.Doi): Either[Problems, Deposited.Listed] =
    crossrefRecord(doi).map(Read.references) match
      case Right(found) if found.nonEmpty => Right(Deposited.Listed(Deposited.Backend.Crossref, found))
      case Right(_) | Left(_)             =>
        json(
          Scholarly.Upstream.Openalex,
          settings.openalex,
          openalexWork(doi),
          Vector("select" -> Text.of("referenced_works")) ++ mailto
        ).map { record =>
          val listed =
            Read.work(record).referenced.take(referencedCap).grouped(referencedChunk).toVector.flatMap { chunk =>
              json(
                Scholarly.Upstream.Openalex,
                settings.openalex,
                "/works",
                Vector(
                  "filter" -> Text
                    .of("openalex_id:" + chunk.map(id => Text.plain(Text.lift.carried(id))).mkString("|")),
                  "select" -> Text.of("doi,display_name,publication_year"),
                  "per-page" -> Text.number(referencedChunk)
                ) ++ mailto
              ).map(Read.works).getOrElse(Vector.empty)
            }
          Deposited.Listed(
            Deposited.Backend.Openalex,
            listed.map(found => Deposited(found.title, Vector.empty, found.year, found.doi, None))
          )
        }

  def updates(doi: Work.Doi): Either[Problems, Vector[Assessment.Update]] = crossrefRecord(doi).map(Read.updates)

  def citing(work: Work, since: Option[Year], limit: Scholarly.Limit): Either[Problems, Followup.Listed] =
    work.doi.map(doi => semantic(doi, since, limit)) match
      case Some(Right(found)) if found.nonEmpty  => Right(Followup.Listed(Followup.Backend.SemanticScholar, found))
      case Some(Right(_)) | Some(Left(_)) | None =>
        openalexCiting(work, since, limit).map(Followup.Listed(Followup.Backend.Openalex, _))

  def article(page: Wikirefs.Page): Either[Problems, Wikirefs.Article] =
    json(
      Scholarly.Upstream.Wikipedia,
      settings.wikipedia,
      "",
      Vector(
        "action" -> Text.of("parse"),
        "page" -> Text.lift.carried(page),
        "prop" -> Text.of("wikitext"),
        "format" -> Text.of("json"),
        "redirects" -> Text.of("1")
      )
    ).flatMap(found =>
      Read.article(found).toRight(NonEmptyVector.one(Scholarly.Problem.Missing(Scholarly.Upstream.Wikipedia, page)))
    )

  def retractions(): Either[Problems, Retraction.Csv] =
    fetched(Scholarly.Upstream.RetractionWatch, settings.retractions, "", Vector.empty)
      .map(response => Retraction.Csv.lift.carried(Text.of(response.body.text)))

  private def crossrefRecord(doi: Work.Doi): Either[Problems, Json] =
    json(Scholarly.Upstream.Crossref, settings.crossref, "/works/" + Text.plain(Text.lift.carried(doi)), mailto)

  private def unpaywalled(doi: Work.Doi, found: Work): Work =
    settings.contact
      .flatMap(Scholarly.Contact.present)
      .flatMap(contact =>
        json(
          Scholarly.Upstream.Openalex,
          settings.unpaywall,
          "/" + Text.plain(Text.lift.carried(doi)),
          Vector("email" -> Text.lift.carried(contact))
        ).toOption
      )
      .fold(found)(Read.unpaywall(found, _))

  private def semantic(doi: Work.Doi, since: Option[Year], limit: Scholarly.Limit): Either[Problems, Vector[Followup]] =
    @tailrec def page(offset: Int, kept: Vector[Followup]): Either[Problems, Vector[Followup]] =
      if kept.size >= limit.count then Right(kept)
      else
        json(
          Scholarly.Upstream.SemanticScholar,
          settings.semantic,
          "/paper/DOI:" + Text.plain(Text.lift.carried(doi)) + "/citations",
          Vector(
            "fields" -> Text.of(citationFields),
            "limit" -> Text.number((limit.count - kept.size).min(semanticPage)),
            "offset" -> Text.number(offset)
          )
        ) match
          case Left(problems) => Left(problems)
          case Right(found)   =>
            val rows = Read.citations(found)
            val more = kept ++ Followup.since(rows, since)
            Read.next(found) match
              case Some(next) if rows.nonEmpty && next > offset => page(next, more)
              case Some(_) | None                               => Right(more)
    page(0, Vector.empty)

  private def openalexCiting(
      work: Work,
      since: Option[Year],
      limit: Scholarly.Limit
  ): Either[Problems, Vector[Followup]] =
    work.openalex match
      case None     => Right(Vector.empty)
      case Some(id) =>
        val filter = (Vector("cites:" + Text.plain(Text.lift.carried(id))) ++
          since.map(year => s"from_publication_date:${Text.plain(Text.number(year.rawValue))}-01-01")).mkString(",")
        json(
          Scholarly.Upstream.Openalex,
          settings.openalex,
          "/works",
          Vector(
            "filter" -> Text.of(filter),
            "per-page" -> Text.number(limit.count.min(pageCap).max(1)),
            "sort" -> Text.of("cited_by_count:desc"),
            "select" -> Text.of("id,doi,display_name,publication_year,authorships,cited_by_count,locations")
          ) ++ mailto
        ).map(found =>
          Read
            .works(found)
            .map(cited =>
              Followup(
                title = cited.title,
                year = cited.year,
                doi = cited.doi,
                arxiv = cited.arxiv,
                citedBy = cited.citedBy,
                influence = Followup.Influence.Background,
                intents = Vector.empty,
                contexts = Vector.empty
              )
            )
        )

  private def mailto: Vector[(String, Text)] =
    settings.contact.flatMap(Scholarly.Contact.present).map(contact => "mailto" -> Text.lift.carried(contact)).toVector

  private def openalexWork(doi: Work.Doi): String = "/works/https://doi.org/" + Text.plain(Text.lift.carried(doi))

  private def json(
      upstream: Scholarly.Upstream,
      base: Scholarly.Address,
      path: String,
      parameters: Vector[(String, Text)]
  ): Either[Problems, Json] =
    fetched(upstream, base, path, parameters).flatMap(response =>
      Try(readFromString[Json](response.body.text)).toOption
        .toRight(NonEmptyVector.one(Scholarly.Problem.Unreadable(upstream, address(base, path, parameters))))
    )

  private def fetched(
      upstream: Scholarly.Upstream,
      base: Scholarly.Address,
      path: String,
      parameters: Vector[(String, Text)]
  ): Either[Problems, Response] =
    val asked = address(base, path, parameters)
    @tailrec def follow(url: Url, hops: Int): Either[Problems, Response] =
      http.send(Request.get(url)) match
        case Left(problems)  => Left(problems)
        case Right(response) =>
          response.redirect(url) match
            case Some(next) if hops < redirects => follow(next, hops + 1)
            case Some(_) | None                 =>
              if response.status.family == Status.Family.Success then Right(response)
              else
                Left(
                  NonEmptyVector.one(
                    Scholarly.Problem.Answered(
                      upstream,
                      asked,
                      Scholarly.Status.lift.carried(response.status),
                      Scholarly.Said.lift.carried(Text.of(response.body.text.take(saidChars)))
                    )
                  )
                )
    follow(Url.lift.carried(asked), 0)

object HttpScholarly:
  private val pageCap = 50
  private val semanticPage = 100
  private val referencedCap = 100
  private val referencedChunk = 50
  private val redirects = 5
  private val saidChars = 300
  private def workFields: String =
    "id,doi,display_name,publication_year,authorships,open_access,primary_location,best_oa_location,locations," +
      "cited_by_count,is_retracted,type,abstract_inverted_index,referenced_works"
  private val citationFields =
    "intents,isInfluential,contexts,citingPaper.title,citingPaper.year,citingPaper.externalIds,citingPaper.citationCount"

  private[acquisition] type Text = Text.T
  private[acquisition] object Text extends Newtype[String, Pure]:
    def of(text: String): Text = carry(text)
    def number(value: Long): Text = carry(value.toString)
    def plain(text: Text): String = unwrap(text)
    def written(text: Work.Written): String = unwrap(lift.carried(text))

  private[acquisition] def address(
      base: Scholarly.Address,
      path: String,
      parameters: Vector[(String, Text)]
  ): Scholarly.Address =
    val query = parameters
      .filter((_, value) => Text.plain(value).nonEmpty)
      .map((name, value) => s"${encoded(name)}=${encoded(Text.plain(value))}")
    val whole =
      Text.plain(Text.lift.carried(base)) + path + (if query.isEmpty then "" else query.mkString("?", "&", ""))
    Scholarly.Address.lift.carried(Text.of(whole))

  private def kept(character: Char): Boolean =
    (character >= 'a' && character <= 'z') || (character >= 'A' && character <= 'Z') ||
      (character >= '0' && character <= '9') || "-._~!$'()*,;:@/?".contains(character)

  private def encoded(text: String): String =
    text
      .getBytes(StandardCharsets.UTF_8)
      .toVector
      .map { byte =>
        val character = (byte & 0xff).toChar
        if byte >= 0 && kept(character) then character.toString
        else if character == ' ' then "+"
        else f"%%${byte & 0xff}%02X"
      }
      .mkString

  private object Read:
    def works(json: Json): Vector[Work] = Field.elements(json, "results").map(work)

    def work(json: Json): Work =
      val best = Field.at(json, "best_oa_location")
      val open = Field.elements(json, "locations").filter(location => Field.flag(location, "is_oa"))
      Work(
        doi = Field.text(json, "doi").flatMap(Work.Doi.parsed),
        openalex = Field.text(json, "id").map(Work.OpenalexId.tail),
        arxiv = (best.flatMap(Field.text(_, "landing_page_url")).toVector ++
          Field.at(json, "open_access").flatMap(Field.text(_, "oa_url")).toVector ++
          Field.elements(json, "locations").flatMap(Field.text(_, "landing_page_url")))
          .flatMap(url => Work.ArxivId.landing(Work.Url.lift.carried(url)))
          .headOption,
        title = Field.text(json, "display_name").map(Work.Title.inline),
        year = Field.number(json, "publication_year").flatMap(year => Year.fromLong(year).toOption),
        authors = Field
          .elements(json, "authorships")
          .flatMap(authorship => Field.at(authorship, "author").flatMap(Field.text(_, "display_name")))
          .map(Work.Author.lift.carried(_)),
        venue = Field
          .at(json, "primary_location")
          .flatMap(Field.at(_, "source"))
          .flatMap(Field.text(_, "display_name"))
          .map(Work.Venue.lift.carried(_)),
        citedBy = Field.number(json, "cited_by_count").map(Field.count),
        access =
          if Field.at(json, "open_access").exists(Field.flag(_, "is_oa")) then Work.Access.Open else Work.Access.Closed,
        oaStatus = Field.at(json, "open_access").flatMap(Field.text(_, "oa_status")).map(Work.OaStatus.lift.carried(_)),
        oaUrl = Field.at(json, "open_access").flatMap(Field.text(_, "oa_url")).map(Work.Url.lift.carried(_)),
        standing = if Field.flag(json, "is_retracted") then Work.Standing.Retracted else Work.Standing.Standing,
        kind = Field.text(json, "type").map(Work.Kind.lift.carried(_)),
        summary = Field.at(json, "abstract_inverted_index").flatMap(Field.inverted),
        referenced = Field.texts(json, "referenced_works").map(Work.OpenalexId.tail),
        locations = (best.toVector.flatMap(location =>
          Vector(Field.text(location, "landing_page_url"), Field.text(location, "pdf_url")).flatten
        ) ++ open.flatMap(location =>
          Vector(Field.text(location, "landing_page_url"), Field.text(location, "pdf_url")).flatten
        )).distinct.map(Work.Url.lift.carried(_)),
        licence = best
          .flatMap(Field.text(_, "license"))
          .orElse(open.flatMap(Field.text(_, "license")).headOption)
          .map(Work.Licence.lift.carried(_))
      )

    def crossrefWorks(json: Json): Vector[Work] =
      Field.at(json, "message").toVector.flatMap(Field.elements(_, "items")).flatMap(crossrefWork)

    def crossrefWork(json: Json): Option[Work] =
      val message = Field.at(json, "message").getOrElse(json)
      Field.text(message, "DOI").flatMap(Work.Doi.parsed) match
        case None      => None
        case Some(doi) =>
          Some(
            Work(
              doi = Some(doi),
              openalex = None,
              arxiv = None,
              title = Field.texts(message, "title").headOption.map(Work.Title.inline).map(Work.Title.unglued),
              year = Field
                .elements(message, "issued")
                .headOption
                .orElse(Field.at(message, "issued").flatMap(issued => Field.elements(issued, "date-parts").headOption))
                .flatMap(_.asArray)
                .flatMap(_.headOption)
                .flatMap(_.asNumber)
                .flatMap(_.toLong)
                .flatMap(year => Year.fromLong(year).toOption),
              authors = Field
                .elements(message, "author")
                .map(author =>
                  Vector(Field.text(author, "given"), Field.text(author, "family")).flatten
                    .map(Text.written)
                    .mkString(" ")
                    .trim
                )
                .filter(_.nonEmpty)
                .map(name => Work.Author.lift.carried(Text.of(name))),
              venue = Field.texts(message, "container-title").headOption.map(Work.Venue.lift.carried(_)),
              citedBy = Field.number(message, "is-referenced-by-count").map(Field.count),
              access = Work.Access.Closed,
              oaStatus = None,
              oaUrl = None,
              standing = Work.Standing.Standing,
              kind = Field.text(message, "type").map(Work.Kind.lift.carried(_)),
              summary = Field.text(message, "abstract").map(Work.Abstract.stripped),
              referenced = Vector.empty,
              locations = Vector.empty,
              licence = None
            )
          )

    def unpaywall(found: Work, json: Json): Work =
      val best = Field.at(json, "best_oa_location")
      Work(
        doi = found.doi,
        openalex = found.openalex,
        arxiv = found.arxiv,
        title = found.title,
        year = found.year,
        authors = found.authors,
        venue = found.venue,
        citedBy = found.citedBy,
        access = if Field.flag(json, "is_oa") then Work.Access.Open else Work.Access.Closed,
        oaStatus = Field.text(json, "oa_status").map(Work.OaStatus.lift.carried(_)),
        oaUrl = best
          .flatMap(location =>
            Field
              .text(location, "url_for_pdf")
              .orElse(Field.text(location, "url"))
              .orElse(Field.text(location, "url_for_landing_page"))
          )
          .map(Work.Url.lift.carried(_)),
        standing = found.standing,
        kind = found.kind,
        summary = found.summary,
        referenced = found.referenced,
        locations = found.locations,
        licence = found.licence
      )

    def references(json: Json): Vector[Deposited] =
      val message = Field.at(json, "message").getOrElse(json)
      Field.elements(message, "reference").map { entry =>
        Deposited(
          title = Field
            .text(entry, "article-title")
            .orElse(Field.text(entry, "volume-title"))
            .map(Work.Title.lift.carried(_)),
          authors = Field.text(entry, "author").toVector.map(Work.Author.lift.carried(_)),
          year = Field
            .text(entry, "year")
            .map(Text.written)
            .filter(_.forall(_.isDigit))
            .flatMap(_.toLongOption)
            .flatMap(year => Year.fromLong(year).toOption),
          doi = Field.text(entry, "DOI").flatMap(Work.Doi.parsed),
          raw = Field.text(entry, "unstructured").map(Deposited.Raw.cut(_, Deposited.Length(300)))
        )
      }

    def updates(json: Json): Vector[Assessment.Update] =
      val message = Field.at(json, "message").getOrElse(json)
      Field
        .elements(message, "update-to")
        .map(update =>
          Assessment.Update(
            kind = Field.text(update, "type").map(Assessment.Update.Kind.lift.carried(_)),
            label = Field.text(update, "label").map(Assessment.Update.Label.lift.carried(_)),
            doi = Field.text(update, "DOI").flatMap(Work.Doi.parsed)
          )
        )

    def citations(json: Json): Vector[Followup] =
      Field.elements(json, "data").map { entry =>
        val citing = Field.at(entry, "citingPaper")
        val identifiers = citing.flatMap(Field.at(_, "externalIds"))
        Followup(
          title = citing.flatMap(Field.text(_, "title")).map(Work.Title.lift.carried(_)),
          year = citing.flatMap(Field.number(_, "year")).flatMap(year => Year.fromLong(year).toOption),
          doi = identifiers.flatMap(Field.text(_, "DOI")).flatMap(Work.Doi.parsed),
          arxiv = identifiers.flatMap(Field.text(_, "ArXiv")).flatMap(Work.ArxivId.parsed),
          citedBy = citing.flatMap(Field.number(_, "citationCount")).map(Field.count),
          influence = if Field.flag(entry, "isInfluential") then Followup.Influence.Influential
          else Followup.Influence.Background,
          intents = Field.texts(entry, "intents").map(Followup.Intent.lift.carried(_)),
          contexts = Field.texts(entry, "contexts").take(3).map(Followup.Context.cut(_, Deposited.Length(400)))
        )
      }

    def next(json: Json): Option[Int] = Field.number(json, "next").map(_.toInt)

    def article(json: Json): Option[Wikirefs.Article] =
      Field.at(json, "parse").flatMap { parsed =>
        Field
          .at(parsed, "wikitext")
          .flatMap(Field.at(_, "*"))
          .flatMap(_.asString)
          .map(text =>
            Wikirefs.Article(
              Field.text(parsed, "title").map(Wikirefs.Page.lift.carried(_)),
              Wikirefs.Text.lift.carried(Text.of(text))
            )
          )
      }

  private object Field:
    def at(json: Json, key: String): Option[Json] = json.asObject.flatMap(_(key)).filterNot(_.isNull)

    def text(json: Json, key: String): Option[Work.Written] =
      at(json, key)
        .flatMap(_.asString)
        .map(_.trim)
        .filter(_.nonEmpty)
        .map(found => Work.Written.lift.carried(Text.of(found)))

    def texts(json: Json, key: String): Vector[Work.Written] =
      elements(json, key)
        .flatMap(_.asString)
        .map(_.trim)
        .filter(_.nonEmpty)
        .map(found => Work.Written.lift.carried(Text.of(found)))

    def number(json: Json, key: String): Option[Long] = at(json, key).flatMap(_.asNumber).flatMap(_.toLong)

    def flag(json: Json, key: String): Boolean = at(json, key).flatMap(_.asBoolean).contains(true)

    def elements(json: Json, key: String): Vector[Json] = at(json, key).flatMap(_.asArray).getOrElse(Vector.empty)

    def count(value: Long): Work.Count = Work.Count.lift.carried(Whole.of(value.toInt))

    def inverted(json: Json): Option[Work.Abstract] =
      json.asObject.flatMap(found =>
        Work.Abstract.inverted(
          found.fields.flatMap((word, positions) =>
            positions.asArray
              .getOrElse(Vector.empty)
              .flatMap(_.asNumber)
              .flatMap(_.toInt)
              .map(position => Work.Written.lift.carried(Text.of(word)) -> position)
          )
        )
      )

  private type Whole = Whole.T
  private object Whole extends Newtype[Int, Pure]:
    def of(value: Int): Whole = carry(value)
