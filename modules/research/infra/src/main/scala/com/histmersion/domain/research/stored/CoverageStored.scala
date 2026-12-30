package com.histmersion.domain.research.stored

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.research.articles.Article
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec

final private[research] case class CoverageStored(
    query: Option[Article.Filter.Query],
    topics: Vector[Article.Filter.Topic],
    tags: Vector[Article.Tag],
    status: Vector[Article.Filter.Status],
    places: Vector[Article.Filter.Place],
    authors: Vector[Article.Filter.Author],
    from: Option[Year],
    to: Option[Year],
    extraQueries: Vector[Article.Filter.Query]
) derives KindlingsJsonValueCodec:
  def filter: Article.Filter =
    Article.Filter(query, topics, tags, status, places, authors, from = from, to = to, extraQueries = extraQueries)

private[research] object CoverageStored:
  def filter(document: String): Option[Article.Filter] =
    try Option(readFromString[CoverageStored](document)).map(_.filter)
    catch case _: JsonReaderException => None

  def reasons(document: String): Option[Map[Article.Target, Article.Rationale]] =
    try
      readFromString(document)(using JsonCodec.jsonValueCodec).asObject.flatMap(_ =>
        KindlingsJsonValueCodec.readFromString[Map[Article.Target, Article.Rationale]](document).toOption
      )
    catch case _: JsonReaderException => None

  def of(filter: Article.Filter): CoverageStored =
    CoverageStored(
      filter.query,
      filter.topics,
      filter.tags,
      filter.status,
      filter.places,
      filter.authors,
      from = filter.from,
      to = filter.to,
      extraQueries = filter.extraQueries
    )

  def written(filter: Article.Filter): String =
    val stored = writeToString(of(filter))
    readFromString(stored)(using JsonCodec.jsonValueCodec) match
      case Json.Obj(fields) =>
        val present = fields.fields.filter {
          case (_, Json.Null) => false
          case _              => true
        }
        writeToString(Json.Obj(JsonObject(present)))(using
          JsonCodec.jsonValueCodec
        )
      case _ => stored

  def written(reasons: Map[Article.Target, Article.Rationale]): String =
    KindlingsJsonValueCodec.writeToString(reasons)
