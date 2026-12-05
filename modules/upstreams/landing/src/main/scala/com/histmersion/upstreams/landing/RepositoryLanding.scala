package com.histmersion.upstreams.landing

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromArray, JsonReaderException}
import com.histmersion.plugin.api.{Http, Plugin, SourceFetcher}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import java.net.{URI, URISyntaxException}
import java.nio.charset.StandardCharsets
import java.util.Locale

final class RepositoryLanding(rules: RepositoryLanding.Rules, maxHead: RepositoryLanding.Limit):
  import RepositoryLanding.*

  def admitted(candidate: Candidate): Boolean =
    publisher(candidate) || (candidate.kind != Kind.Publisher && !host(candidate.url).exists(rules.denied))

  def publisher(candidate: Candidate): Boolean =
    candidate.open == Openness.Open && host(candidate.url).exists(rules.publisher)

  def pdfs(candidate: Candidate, body: Http.Answer.Body): Vector[SourceFetcher.Copy] =
    val page = String(body.plain.iterator.take(maxHead.plain.max(0)).toArray, StandardCharsets.UTF_8)
    val tags = attributes(page = page, tag = "meta")
    val generators = tags
      .flatMap(tag =>
        tag
          .get("name")
          .orElse(tag.get("property"))
          .filter(_.equalsIgnoreCase("generator"))
          .flatMap(_ => tag.get("content"))
      )
      .map(_.toLowerCase(Locale.ROOT))
    val isPublisher = publisher(candidate)
    val repository = host(candidate.url).exists(h =>
      !rules.denied(h) && !generators.exists(g => rules.denyGenerators.exists(word => g.contains(word.plain))) &&
        (candidate.kind == Kind.Repository || rules.allowed(h) || rules.academic(h) ||
          generators.exists(g => rules.generators.exists(word => g.contains(word.plain))))
    )
    if !admitted(candidate) || (!isPublisher && !repository) then Vector.empty
    else
      val citation = tags.flatMap(tag =>
        tag
          .get("name")
          .orElse(tag.get("property"))
          .filter(_.equalsIgnoreCase("citation_pdf_url"))
          .flatMap(_ => tag.get("content"))
      )
      val galleys = if !isPublisher then Vector.empty
      else
        val anchors = attributes(page = page, tag = "a")
          .filter(tag =>
            val classes = tag.getOrElse("class", "").toLowerCase(Locale.ROOT).split("\\s+").toSet
            classes.contains("obj_galley_link") && classes.contains("pdf")
          )
          .flatMap(_.get("href"))
        val json = decode(page).replace("\\u0022", "\"").replace("\\/", "/")
        val listed = """(?is)"label"\s*:\s*"PDF"\s*,\s*"href"\s*:\s*"([^"]+)"""".r
          .findAllMatchIn(json)
          .flatMap(found => Option(found.group(1)))
          .toVector
        anchors ++ listed
      (citation ++ galleys)
        .flatMap(link => absolute(link, candidate.url))
        .map(url => if isPublisher then Http.Url.of(ojs.replaceFirstIn(url.plain, "/article/download/$1/$2")) else url)
        .distinct
        .filter(url =>
          host(url).exists(h =>
            if isPublisher then host(candidate.url).contains(h) || rules.publisher(h) else !rules.denied(h)
          )
        )
        .map(url =>
          SourceFetcher.Copy(
            SourceFetcher.File.Source.of(if isPublisher then "publisher" else "repository"),
            SourceFetcher.File.Url.of(url.plain),
            SourceFetcher.File.Extension("pdf"),
            None
          )
        )

object RepositoryLanding:
  enum Kind derives CanEqual:
    case Repository, Publisher, Unknown

  enum Openness derives CanEqual:
    case Open, Unknown

  final case class Candidate(url: Http.Url, kind: Kind, open: Openness)

  type Limit = Limit.T
  object Limit extends Plugin.Value[Int]

  type Word = Word.T
  object Word extends Plugin.Value[String]

  type Host = Host.T
  object Host extends Plugin.Value[String]

  type Locator = Locator.T
  object Locator extends Plugin.Value[String]

  type RecordId = RecordId.T
  object RecordId extends Plugin.Value[String]

  final case class Rules(
      allowHosts: Vector[Host],
      denyHosts: Vector[Host],
      academicWords: Vector[Word],
      generators: Vector[Word],
      denyGenerators: Vector[Word],
      denyWords: Vector[Word],
      publisherHosts: Vector[Host]
  ):
    def allowed(host: Host): Boolean = allowHosts.exists(matches(host, _))
    def publisher(host: Host): Boolean = publisherHosts.exists(matches(host, _))
    def denied(host: Host): Boolean =
      denyHosts.exists(matches(host, _)) || (!allowed(host) && labels(host)
        .dropRight(1)
        .exists(label => denyWords.exists(word => wordMatches(label, word.plain))))
    def academic(host: Host): Boolean =
      val parts = labels(host)
      parts.contains("edu") || parts.dropRight(1).lastOption.contains("ac") ||
      parts.dropRight(1).exists(label => academicWords.exists(word => wordMatches(label, word.plain)))

  def words(listed: Word): Vector[Word] =
    listed.plain.split(",").toVector.map(_.trim.toLowerCase(Locale.ROOT)).filter(_.nonEmpty).distinct.map(Word.of)

  def host(url: Http.Url): Option[Host] =
    uri(url.plain)
      .filter(allowedScheme)
      .flatMap(address => Option(address.getHost))
      .map(_.toLowerCase(Locale.ROOT).stripPrefix("www."))
      .map(Host.of)

  def openAlex(body: Http.Answer.Body): Either[Plugin.Failure, Vector[Candidate]] =
    parsed(body).map { document =>
      val locations = field(document, "best_oa_location").toVector ++ array(document, "locations")
      distinct(locations.flatMap { entry =>
        val source = field(entry, "source").flatMap(text(_, "type")).map(_.toLowerCase(Locale.ROOT))
        val kind = source match
          case Some("repository")                                                => Kind.Repository
          case Some("journal" | "conference" | "ebook platform" | "book series") => Kind.Publisher
          case _                                                                 => Kind.Unknown
        val open = if field(entry, "is_oa").flatMap(_.asBoolean).contains(true) then Openness.Open else Openness.Unknown
        candidates(entry, "pdf_url", "landing_page_url", kind, open)
      })
    }

  def unpaywall(body: Http.Answer.Body): Either[Plugin.Failure, Vector[Candidate]] =
    parsed(body).map(document =>
      distinct((field(document, "best_oa_location").toVector ++ array(document, "oa_locations")).flatMap { entry =>
        val kind = text(entry, "host_type") match
          case Some("repository") => Kind.Repository
          case Some("publisher")  => Kind.Publisher
          case _                  => Kind.Unknown
        candidates(entry, "url_for_pdf", "url_for_landing_page", kind, Openness.Open)
      })
    )

  def datacite(body: Http.Answer.Body): Option[Http.Url] =
    parsed(body).toOption
      .flatMap(field(_, "data"))
      .flatMap(field(_, "attributes"))
      .flatMap(text(_, "url"))
      .map(Http.Url.of)
      .filter(url => host(url).isDefined)

  def handle(body: Http.Answer.Body): Option[Http.Url] =
    parsed(body).toOption.toVector
      .flatMap(array(_, "values"))
      .filter(entry => text(entry, "type").contains("URL"))
      .flatMap(field(_, "data"))
      .flatMap(text(_, "value"))
      .map(Http.Url.of)
      .find(url => host(url).isDefined)

  def distinct(candidates: Vector[Candidate]): Vector[Candidate] =
    candidates.filter(candidate => host(candidate.url).isDefined).map(_.url).distinct.map { url =>
      val same = candidates.filter(_.url == url)
      val kind = if same.exists(_.kind == Kind.Repository) then Kind.Repository
      else if same.exists(_.kind == Kind.Publisher) then Kind.Publisher
      else Kind.Unknown
      Candidate(url, kind, if same.exists(_.open == Openness.Open) then Openness.Open else Openness.Unknown)
    }

  def zenodoId(locator: Locator): Option[RecordId] =
    val record = """(?i)^https?://(?:www\.)?zenodo\.org/(?:records?|api/records)/(\d+)(?=$|[/?#])""".r
    val doi = """(?i)^(?:https?://(?:dx\.)?doi\.org/)?10\.5281/zenodo\.(\d+)$""".r
    record
      .findFirstMatchIn(locator.plain.trim)
      .orElse(doi.findFirstMatchIn(locator.plain.trim))
      .flatMap(found => Option(found.group(1)))
      .map(RecordId.of)

  def zenodoFiles(body: Http.Answer.Body): Either[Plugin.Failure, Vector[SourceFetcher.Copy]] =
    parsed(body).map { document =>
      val legacy = field(document, "metadata").flatMap(text(_, "access_right")).map(_.toLowerCase(Locale.ROOT))
      val access = field(document, "access").flatMap(text(_, "files")).map(_.toLowerCase(Locale.ROOT))
      if legacy.forall(_ == "open") && access.forall(_ == "public") && (legacy.isDefined || access.isDefined) then
        array(document, "files").flatMap(file(_, Vector("self", "content", "download"), "zenodo"))
      else Vector.empty
    }

  def invenioFiles(body: Http.Answer.Body): Either[Plugin.Failure, Vector[SourceFetcher.Copy]] =
    parsed(body).map { document =>
      if !field(document, "enabled").flatMap(_.asBoolean).contains(true) then Vector.empty
      else
        array(document, "entries")
          .filter(entry => text(entry, "status").forall(_.equalsIgnoreCase("completed")))
          .flatMap(file(_, Vector("content"), "repository"))
    }

  private def file(entry: Json, linkNames: Vector[String], source: String): Option[SourceFetcher.Copy] =
    val name = text(entry, "key").orElse(text(entry, "filename"))
    val pdf = name.exists(_.toLowerCase(Locale.ROOT).endsWith(".pdf")) || text(entry, "mimetype").exists(
      _.equalsIgnoreCase("application/pdf")
    )
    if !pdf then None
    else
      field(entry, "links")
        .flatMap(links => linkNames.flatMap(text(links, _)).headOption)
        .map(url =>
          SourceFetcher.Copy(
            SourceFetcher.File.Source.of(source),
            SourceFetcher.File.Url.of(url),
            SourceFetcher.File.Extension("pdf"),
            None,
            text(entry, "checksum")
              .filter(_.toLowerCase(Locale.ROOT).startsWith("md5:"))
              .map(sum => SourceFetcher.Copy.Md5.of(sum.drop(4).toLowerCase(Locale.ROOT)))
          )
        )

  private def candidates(entry: Json, pdf: String, landing: String, kind: Kind, open: Openness): Vector[Candidate] =
    (text(entry, pdf)
      .filterNot(url => url.takeWhile(c => c != '?' && c != '#').toLowerCase(Locale.ROOT).endsWith(".pdf"))
      .toVector ++
      text(entry, landing).toVector).filter(document).map(url => Candidate(Http.Url.of(url), kind, open))

  private def document(url: String): Boolean =
    !url.trim
      .takeWhile(c => c != '?' && c != '#')
      .matches("(?i).*\\.(?:jpe?g|png|gif|tiff?|webp|svg|bmp|ico|mp3|mp4|m4a|wav|avi|mov)$")

  private def field(entry: Json, name: String): Option[Json] = entry.asObject.flatMap(_(name))
  private def text(entry: Json, name: String): Option[String] =
    field(entry, name).flatMap(_.asString).map(_.trim).filter(_.nonEmpty)
  private def array(entry: Json, name: String): Vector[Json] =
    field(entry, name).flatMap(_.asArray).getOrElse(Vector.empty).toVector

  private def parsed(body: Http.Answer.Body): Either[Plugin.Failure, Json] =
    try
      val json = readFromArray[Json](body.plain.iterator.toArray)
      json.asObject.toRight(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)).map(_ => json)
    catch case _: JsonReaderException => Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))

  private def attributes(page: String, tag: String): Vector[Map[String, String]] =
    val element = ("(?is)<" + tag + "\\s+([^>]*)>").r
    val attribute = """(?is)([a-z_:][a-z0-9_:.-]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""".r
    element
      .findAllMatchIn(page)
      .flatMap(found => Option(found.group(1)))
      .map { inside =>
        attribute
          .findAllMatchIn(inside)
          .flatMap { pair =>
            for
              name <- Option(pair.group(1))
              content <- Option(pair.group(2)).orElse(Option(pair.group(3))).orElse(Option(pair.group(4)))
            yield name.toLowerCase(Locale.ROOT) -> decode(content)
          }
          .toMap
      }
      .toVector

  private def decode(text: String): String =
    Vector(
      "&quot;" -> "\"",
      "&#39;" -> "'",
      "&apos;" -> "'",
      "&lt;" -> "<",
      "&gt;" -> ">",
      "&#x2F;" -> "/",
      "&#47;" -> "/",
      "&amp;" -> "&"
    )
      .foldLeft(text)((decoded, entity) => decoded.replace(entity._1, entity._2))

  private def absolute(link: String, page: Http.Url): Option[Http.Url] =
    for
      base <- uri(page.plain)
      reference <- uri(link.trim).filter(_ => link.trim.nonEmpty)
      resolved = base.resolve(reference).normalize()
      if allowedScheme(resolved) && Option(resolved.getHost).isDefined && Option(resolved.getRawUserInfo).isEmpty
    yield Http.Url.of(resolved.toASCIIString)

  private def uri(text: String): Option[URI] =
    try Some(URI(text.trim))
    catch case _: URISyntaxException => None

  private def allowedScheme(address: URI): Boolean =
    Option(address.getScheme).exists(scheme =>
      scheme.equalsIgnoreCase("https") || scheme.equalsIgnoreCase("http")
    ) && Option(address.getRawUserInfo).isEmpty

  private def matches(host: Host, entry: Host): Boolean =
    val pattern = entry.plain.trim.toLowerCase(Locale.ROOT).stripPrefix(".")
    pattern.nonEmpty && (host.plain == pattern || host.plain.endsWith("." + pattern))

  private def labels(host: Host): Vector[String] = host.plain.split('.').toVector

  private def wordMatches(label: String, word: String): Boolean =
    word.nonEmpty && (label == word || (word.endsWith("-") && label.startsWith(word)) ||
      (label.startsWith(word) && label.drop(word.length).headOption.exists(c => c == '-' || c.isDigit)))

  private def ojs = "(?i)/article/view/(\\d+)/(\\d+)(?=$|[?#])".r
