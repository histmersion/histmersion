package com.histmersion
package domain.library.acquisition

import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.{Newtype, Secret}
import plugin.api.{Http as PluginHttp, Plugin, UpstreamBudget}
import util.http.{Header, Http, Request, Response, Status, Url}
import util.nonempty.NonEmptyVector
import util.runtime.Live

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, LocalDate}

import scala.util.Try

final class HttpCandidates(
    http: Http,
    scholarly: Scholarly.Settings,
    addresses: Searching.Addresses,
    coreKey: Live[Option[Secret[Header.Value]]],
    budgets: UpstreamBudget.Lender,
    clock: Clock
) extends Searching:
  import HttpCandidates.*

  def authors(doi: Work.Doi): Either[Problems, Vector[Candidate.Subject]] =
    record(doi).map(json =>
      Read
        .array(json, "authorships")
        .flatMap(authorship =>
          Read
            .at(authorship, "author")
            .flatMap(Read.text(_, "id"))
            .map(id => Candidate.Subject.lift.carried(Text.identifier(id)))
        )
        .distinct
    )

  def read(key: Candidate.WatchKey, since: LocalDate, limit: Searching.Limit): Either[Problems, Vector[Work]] =
    val size = Text.of(Searching.Limit.count(limit).toString)
    val date = Text.of(since.toString)
    val subject = Text.lift.carried(key.subject)
    key.kind match
      case Candidate.WatchKind.Citing =>
        Work.Doi
          .parsed(Work.Written.lift.carried(key.subject))
          .toRight(NonEmptyVector.one(Searching.Problem.Unreadable(key.index)))
          .flatMap(doi =>
            record(doi)
              .flatMap(found =>
                Read.text(found, "id").toRight(NonEmptyVector.one(Searching.Problem.Unreadable(key.index)))
              )
              .flatMap(id =>
                openalex(
                  key.index,
                  Vector("filter" -> Text.of(s"cites:${Text.tail(id)},from_publication_date:${Text.plain(date)}")),
                  size
                )
              )
          )
      case Candidate.WatchKind.Author =>
        openalex(
          key.index,
          Vector(
            "filter" -> Text.of(
              s"authorships.author.id:${Text.plain(subject)},from_publication_date:${Text.plain(date)}"
            )
          ),
          size
        )
      case Candidate.WatchKind.Query =>
        if key.index == Candidate.Index("openalex") then
          openalex(
            key.index,
            Vector(
              "search" -> subject,
              "filter" -> Text.of(s"from_publication_date:${Text.plain(date)},type:article|book|book-chapter")
            ),
            size
          )
        else if key.index == Candidate.Index("crossref") then
          json(
            key.index,
            scholarly.crossref,
            "/works",
            Vector(
              "query" -> subject,
              "rows" -> size,
              "sort" -> Text.of("created"),
              "order" -> Text.of("desc"),
              "filter" -> Text.of(
                s"from-created-date:${Text.plain(date)},type:journal-article,type:book,type:book-chapter,type:monograph,type:edited-book"
              ),
              "select" -> Text.of("DOI,title,author,issued,type,container-title,is-referenced-by-count,abstract")
            ) ++ mailto
          ).map(HttpScholarly.Read.crossrefWorks)
        else if key.index == Candidate.Index("europepmc") then
          json(
            key.index,
            addresses.europepmc,
            "/search",
            Vector(
              "query" -> Text.of(
                s"(${Text.plain(subject)}) AND FIRST_PDATE:[${Text.plain(date)} TO ${LocalDate.now(clock).toString}]"
              ),
              "format" -> Text.of("json"),
              "resultType" -> Text.of("core"),
              "pageSize" -> size,
              "sort" -> Text.of("FIRST_PDATE desc")
            )
          ).map(Read.europepmc)
        else if key.index == Candidate.Index("arxiv") then
          response(
            key.index,
            addresses.arxiv,
            "",
            Vector(
              "search_query" -> Text.of(s"all:\"${Text.plain(subject)}\""),
              "sortBy" -> Text.of("submittedDate"),
              "sortOrder" -> Text.of("descending"),
              "max_results" -> size
            ),
            Vector.empty
          ).map(answer => Read.arxiv(answer.body.text, since))
        else if key.index == Candidate.Index("core") then core(key.index, query = subject, since, size = size)
        else Left(NonEmptyVector.one(Searching.Problem.Unknown(key.index)))

  private def record(doi: Work.Doi): Either[Problems, Json] =
    json(
      Candidate.Index("openalex"),
      scholarly.openalex,
      s"/works/https://doi.org/${Text.plain(Text.lift.carried(doi))}",
      Vector("select" -> Text.of("id,authorships")) ++ mailto
    )

  private def openalex(
      index: Candidate.Index,
      parameters: Vector[(String, Text)],
      size: Text
  ): Either[Problems, Vector[Work]] =
    json(
      index,
      scholarly.openalex,
      "/works",
      parameters ++ Vector(
        "per-page" -> size,
        "sort" -> Text.of("publication_date:desc"),
        "select" -> Text.of(
          "id,doi,display_name,publication_year,authorships,open_access,primary_location,best_oa_location,locations,cited_by_count,is_retracted,type,abstract_inverted_index"
        )
      ) ++ mailto
    ).map(HttpScholarly.Read.works)

  private def mailto: Vector[(String, Text)] =
    scholarly.contact.flatMap(Scholarly.Contact.present).toVector.map(contact => "mailto" -> Text.lift.carried(contact))

  private def json(
      index: Candidate.Index,
      base: Scholarly.Address,
      path: String,
      parameters: Vector[(String, Text)]
  ): Either[Problems, Json] =
    response(index, base, path, parameters, Vector.empty).flatMap(answer => parsed(index, answer))

  private def parsed(index: Candidate.Index, response: Response): Either[Problems, Json] =
    Try(readFromString[Json](response.body.text)).toOption
      .toRight(NonEmptyVector.one(Searching.Problem.Unreadable(index)))

  private def response(
      index: Candidate.Index,
      base: Scholarly.Address,
      path: String,
      parameters: Vector[(String, Text)],
      hidden: Vector[Header.Hidden]
  ): Either[Problems, Response] =
    send(base, path, parameters, hidden).flatMap(answer => successful(index, answer))

  private def successful(index: Candidate.Index, answer: Response): Either[Problems, Response] =
    Either.cond(
      answer.status.family == Status.Family.Success,
      answer,
      NonEmptyVector.one(Searching.Problem.Answered(index, Scholarly.Status.lift.carried(answer.status)))
    )

  private def send(
      base: Scholarly.Address,
      path: String,
      parameters: Vector[(String, Text)],
      hidden: Vector[Header.Hidden]
  ): Either[Problems, Response] =
    http
      .send(
        Request
          .get(
            Url.lift.carried(
              HttpScholarly
                .address(base, path, parameters.map((key, value) => key -> HttpScholarly.Text.lift.carried(value)))
            )
          )
          .modify(_.hidden)
          .setTo(hidden)
      )

  private def core(index: Candidate.Index, query: Text, since: LocalDate, size: Text): Either[Problems, Vector[Work]] =
    coreKey.current.toRight(NonEmptyVector.one(Searching.Problem.Unconfigured(index))).flatMap { key =>
      val budget = budgets.budget(UpstreamBudget.Upstream("core"))
      budget
        .take(UpstreamBudget.Purpose.Search)
        .left
        .map(_ => NonEmptyVector.one(Searching.Problem.Unasked(index)))
        .flatMap { _ =>
          val answer = send(
            addresses.core,
            "/search/works",
            Vector(
              "q" -> Text.of(s"(${Text.plain(query)}) AND yearPublished>=${since.getYear.toString}"),
              "limit" -> size
            ),
            Vector(Header.Hidden(Header.Name("Authorization"), key.map(Header.Value.bearer)))
          )
          budget.observe(
            answer.fold(
              _ => Left(Plugin.Failure.Unreachable),
              response =>
                val headers = response.headers
                  .map(header =>
                    PluginHttp.Header.Name.lift.rewrapped(header.name.lowered) -> PluginHttp.Header.Value.Text.lift
                      .rewrapped(header.value)
                  )
                  .toMap
                if response.status == Status(429) || response.status == Status(503) then
                  Left(
                    Plugin.Failure
                      .RateLimited(response.retryAfter.map(Plugin.Failure.Seconds.lift.rewrapped(_)), headers)
                  )
                else if response.status.family != Status.Family.Success then Left(Plugin.Failure.Unreachable)
                else
                  Right(
                    PluginHttp.Answer(
                      PluginHttp.Answer.Status.lift.rewrapped(response.status),
                      headers,
                      PluginHttp.Answer.Body.of(response.body.toBytes)
                    )
                  )
            )
          )
          answer.flatMap(successful(index, _)).flatMap(parsed(index, _)).map(Read.core)
        }
    }

object HttpCandidates:
  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)
    def plain(text: T): String = unwrap(text)
    def tail(text: T): String = unwrap(text).split("/").lastOption.getOrElse(unwrap(text))
    def identifier(text: T): T = carry(tail(text))
    def xml(text: String): T = carry(
      text
        .replaceAll("\\s+", " ")
        .trim
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
    )

  private object Read:
    def at(json: Json, key: String): Option[Json] = json.asObject.flatMap(_(key)).filterNot(_.isNull)
    def array(json: Json, key: String): Vector[Json] = at(json, key).flatMap(_.asArray).getOrElse(Vector.empty)
    def text(json: Json, key: String): Option[Text.T] = at(json, key).flatMap(_.asString).map(Text.of)
    def year(json: Json, key: String): Option[Year] = at(json, key)
      .flatMap(value => value.asString.orElse(value.asNumber.map(_.toString)))
      .flatMap(_.toLongOption)
      .flatMap(value => Year.fromLong(value).toOption)

    def europepmc(json: Json): Vector[Work] = at(json, "resultList").toVector.flatMap(array(_, "result")).flatMap { row =>
      text(row, "doi").flatMap(value => Work.Doi.parsed(Work.Written.lift.carried(value))).map { doi =>
        Work
          .empty(doi)
          .modify(_.title)
          .setTo(text(row, "title").map(Work.Title.lift.carried(_)))
          .modify(_.year)
          .setTo(year(row, "pubYear"))
          .modify(_.authors)
          .setTo(
            text(row, "authorString").toVector.flatMap(value =>
              Text.plain(value).split(",\\s*").toVector.map(author => Work.Author.lift.carried(Text.of(author)))
            )
          )
          .modify(_.venue)
          .setTo(text(row, "journalTitle").map(Work.Venue.lift.carried(_)))
          .modify(_.access)
          .setTo(if text(row, "isOpenAccess").contains(Text.of("Y")) then Work.Access.Open else Work.Access.Closed)
      }
    }

    def core(json: Json): Vector[Work] = array(json, "results").flatMap { row =>
      text(row, "doi").flatMap(value => Work.Doi.parsed(Work.Written.lift.carried(value))).map { doi =>
        Work
          .empty(doi)
          .modify(_.title)
          .setTo(text(row, "title").map(Work.Title.lift.carried(_)))
          .modify(_.year)
          .setTo(year(row, "yearPublished"))
          .modify(_.authors)
          .setTo(array(row, "authors").flatMap(author => text(author, "name")).map(Work.Author.lift.carried(_)))
          .modify(_.summary)
          .setTo(text(row, "abstract").map(Work.Abstract.lift.carried(_)))
          .modify(_.access)
          .setTo(if text(row, "downloadUrl").isDefined then Work.Access.Open else Work.Access.Closed)
      }
    }

    def arxiv(xml: String, since: LocalDate): Vector[Work] =
      "(?s)<entry(?:\\s[^>]*)?>(.*?)</entry>".r.findAllMatchIn(xml).toVector.flatMap { entry =>
        val content = entry.group(1)
        def field(name: String): Option[Text.T] =
          ("(?s)<(?:[A-Za-z]+:)?" + name + "(?:\\s[^>]*)?>(.*?)</(?:[A-Za-z]+:)?" + name + ">").r
            .findFirstMatchIn(content)
            .map(found => Text.xml(found.group(1)))
        val authors = "(?s)<author>\\s*<name>(.*?)</name>".r
          .findAllMatchIn(content)
          .toVector
          .map(found => Work.Author.lift.carried(Text.xml(found.group(1))))
        val arxiv = field("id").flatMap(value => Work.ArxivId.landing(Work.Url.lift.carried(value)))
        val doi =
          field("doi").flatMap(value => Work.Doi.parsed(Work.Written.lift.carried(value))).orElse(arxiv.map(_.doi))
        val published = field("published").flatMap(value => Try(LocalDate.parse(Text.plain(value).take(10))).toOption)
        doi.filter(_ => published.forall(_.getYear >= since.getYear)).map { doi =>
          Work
            .empty(doi)
            .modify(_.arxiv)
            .setTo(arxiv)
            .modify(_.title)
            .setTo(field("title").map(Work.Title.lift.carried(_)))
            .modify(_.year)
            .setTo(published.flatMap(date => Year.fromLong(date.getYear.toLong).toOption))
            .modify(_.summary)
            .setTo(field("summary").map(Work.Abstract.lift.carried(_)))
            .modify(_.authors)
            .setTo(authors)
            .modify(_.venue)
            .setTo(Some(Work.Venue("arXiv")))
            .modify(_.access)
            .setTo(Work.Access.Open)
        }
      }
