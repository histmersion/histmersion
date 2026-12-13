package com.histmersion
package domain.research.articles.stored

import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.research.articles.{Article, Slug}
import kernel.boundary.yaml.Document
import kernel.boundary.yaml.Yaml.{Field, Key, Mapping}
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

final class Yaml extends Article.Note.Format:
  import Yaml.*

  def read(
      text: Article.Note.Text,
      slug: Slug.Asked,
      kind: Article.Kind.Word
  ): Either[Problems, Option[Article.Note.Read]] =
    Document
      .note[Article.Note.Text, Article.Body](text)
      .map { note =>
        val front = note.front
        val body = note.body.getOrElse(Article.Body("")).withoutGenerated
        val named = scalar[Slug.Asked](front, Key("slug")).getOrElse(slug)
        span(front).map { period =>
          Article.Note.Read(
            slug = named,
            put = Article.Put.Asked(
              title = scalar[Article.Title](front, Key("title"))
                .orElse(body.title)
                .getOrElse(Article.Title.lift.carried(Slug.Asked.normalized(named))),
              kind = scalar[Article.Kind.Word](front, Key("type"))
                .orElse(scalar[Article.Kind.Word](front, Key("kind")))
                .getOrElse(kind),
              body = body,
              summary = scalar[Article.Summary](front, Key("summary"))
                .orElse(scalar[Article.Summary](front, Key("question")))
                .orElse(body.lede),
              tags = listed[Article.Tag](front, Key("tags")) ++ listed[Article.Tag](front, Key("topics")) ++ listed[
                Article.Tag
              ](
                front,
                Key("cultures")
              ),
              regions = listed[Article.Region](front, Key("regions")),
              start = period.map(_._1),
              end = period.map(_._2),
              filter = front.mapping(Key("filter")).flatMap(filter),
              reasons = front
                .mapping(Key("reasons"))
                .toVector
                .flatMap(_.entries[Article.Rationale])
                .map((key, text) => Article.Put.Reason(Article.Put.Reason.Name.lift.carried(key), text))
            )
          )
        }
      }
      .fold[Either[Problems, Option[Article.Note.Read]]](Right(None))(_.map(Some(_)))

  def written(note: Article.Note): Article.Note.Text =
    val article = note.article
    val fields = Vector(
      Field.of(Key("type"), Article.Kind.word(article.kind)),
      Field.of(Key("slug"), article.slug),
      Field.of(Key("title"), article.title),
      Field.of(Key("summary"), article.summary),
      Field.of(Key("regions"), article.regions),
      Field.of(Key("tags"), article.tags),
      Field.of(Key("period_start"), article.period.map(_.start)),
      Field.of(Key("period_end"), article.period.map(_.end))
    ) ++ article.filter.map(filter => Field.of(Key("filter"), mapping(filter))) ++
      Option.when(article.reasons.nonEmpty)(
        Field.of(
          Key("reasons"),
          Mapping(
            article.reasons.toVector.sortBy(_._1).map((target, reason) => Field.of(Key.lift.carried(target), reason))
          )
        )
      )
    Mapping(fields).note[Article.Note.Text, Article.Body, Pure](note.body)

object Yaml:
  private def span(front: Document): Either[Problems, Option[(Year, Year)]] =
    front.get[Long](Key("period_start")).zip(front.get[Long](Key("period_end"))) match
      case None               => Right(None)
      case Some((one, other)) =>
        for
          start <- Year.fromLong(one.min(other)).left.map(_ => NonEmptyVector.one(Article.Problem.InvalidNoteYear))
          end <- Year.fromLong(one.max(other)).left.map(_ => NonEmptyVector.one(Article.Problem.InvalidNoteYear))
        yield Some((start, end))

  private def scalar[A](front: Document, key: Key)(using from: Document.From[A]): Option[A] =
    front.get[String](key).map(_.trim).filter(value => value.nonEmpty && value != "null").flatMap(from.read)

  private def listed[A](front: Document, key: Key)(using
      from: Document.From[A]
  ): Vector[A] =
    val sequence = summon[Document.From[Vector[A]]]
    val legacy: Document.From[Vector[A]] = value =>
      value match
        case text: String => Some(text.split(',').toVector.map(_.trim).filter(_.nonEmpty).flatMap(from.read))
        case other        => sequence.read(other)
    front.get[Vector[A]](key)(using legacy).getOrElse(Vector.empty)

  private def year(front: Document, key: Key): Either[Problems, Option[Year]] =
    front
      .get[Long](key)
      .fold[Either[Problems, Option[Year]]](Right(None))(raw =>
        Year.fromLong(raw).map(Some(_)).left.map(_ => NonEmptyVector.one(Article.Problem.InvalidNoteYear))
      )

  private def filter(front: Document): Option[Article.Filter] =
    (for
      from <- year(front, Key("from"))
      to <- year(front, Key("to"))
      normalized <- Article.Filter.normalised(
        Article.Filter(
          query = front.get[Article.Filter.Query](Key("query")),
          topics = listed[Article.Filter.Topic](front, Key("topics")),
          tags = listed[Article.Tag](front, Key("tags")),
          status = listed[Article.Filter.Status](front, Key("status")),
          places = listed[Article.Filter.Place](front, Key("places")),
          authors = listed[Article.Filter.Author](front, Key("authors")),
          from = from,
          to = to,
          extraQueries = listed[Article.Filter.Query](front, Key("extra_queries"))
        )
      )
    yield normalized).toOption.flatten

  private def mapping(filter: Article.Filter): Mapping =
    Mapping(
      filter.query.map(query => Field.of(Key("query"), query)).toVector ++
        Option.when(filter.topics.nonEmpty)(Field.of(Key("topics"), filter.topics)) ++
        Option.when(filter.tags.nonEmpty)(Field.of(Key("tags"), filter.tags)) ++
        Option.when(filter.status.nonEmpty)(Field.of(Key("status"), filter.status)) ++
        Option.when(filter.places.nonEmpty)(Field.of(Key("places"), filter.places)) ++
        Option.when(filter.authors.nonEmpty)(Field.of(Key("authors"), filter.authors)) ++
        filter.from.map(from => Field.of(Key("from"), from)) ++
        filter.to.map(to => Field.of(Key("to"), to)) ++
        Option.when(filter.extraQueries.nonEmpty)(Field.of(Key("extra_queries"), filter.extraQueries))
    )
