package com.histmersion
package domain.research.data

import domain.kernel.problem.Problems
import domain.kernel.time.Period
import domain.research.articles.{Article, ArticleExchange}
import domain.research.stored.ResearchLine
import kernel.Newtype
import util.data.exchange.{Bundle, Carried, Entry, Kind}
import util.data.registry.Contribution
import util.database.SharedTransactor
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import io.github.iltotore.iron.constraint.any.Pure

import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.atomic.AtomicReference

final class ResearchExchange(
    articles: ArticleExchange,
    shared: SharedTransactor,
    codec: Bundle.Codec,
    chunk: Bundle.Chunk
) extends Carried:
  def owner: Contribution.Owner = ResearchProtocol.contribution.owner
  def entries: Vector[Entry] = ResearchProtocol.contribution.carried
  private def aliases: Entry.Name = Entry.Name("entities/article-aliases.ndjson")

  def metadata(scope: Bundle.Scope): Either[Problems, Carried.Metadata] = shared.readOnly {
    articles.snapshot.map { snapshot =>
      val clocks = snapshot.articles.map(value => Bundle.Time.lift.carried(value.updated)) ++
        snapshot.versions.map(_.mark.updated) ++ snapshot.aliases.map(value =>
          Bundle.Time.lift.carried(value.createdAt)
        )
      Carried.Metadata(clocks.filter(at => Bundle.Time.newer(at, at, scope.since).nonEmpty).maxOption, None)
    }
  }

  def page(
      entry: Entry.Name,
      scope: Bundle.Scope,
      after: Option[Bundle.Cursor],
      size: Bundle.PageSize
  ): Either[Problems, Bundle.Page] =
    shared.readOnly {
      articles.snapshot.flatMap { snapshot =>
        val rows =
          if entry == Kind.Article.entry then
            Some(
              snapshot.articles
                .filter(value =>
                  Bundle.Time.newer(value, Bundle.Time.lift.carried(value.updated), scope.since).nonEmpty
                )
                .map(value =>
                  Bundle.Row(
                    Text.cursor(value.uid.toString),
                    Text.payload(writeToString(ResearchLine.Article.of(value))),
                    Vector.empty
                  )
                )
            )
          else if entry == Kind.ArticleVersion.entry then
            Some(
              snapshot.versions
                .filter(value => Bundle.Time.newer(value, value.mark.updated, scope.since).nonEmpty)
                .map { value =>
                  val bytes = Text.bytes(value.saved.version.body)
                  val digest = codec.sha256(bytes)
                  Bundle.Row(
                    Text.cursor(value.mark.uid.toString),
                    Text.payload(writeToString(ResearchLine.Version.of(value, digest))),
                    Vector(Bundle.Blob(digest, Count.bytes(bytes.size.toLong)))
                  )
                }
            )
          else if entry == aliases then
            Some(
              snapshot.aliases
                .filter(value =>
                  Bundle.Time.newer(value, Bundle.Time.lift.carried(value.createdAt), scope.since).nonEmpty
                )
                .map(value =>
                  Bundle.Row(
                    Bundle.Cursor.lift.carried(value.alias),
                    Text.payload(writeToString(ResearchLine.Alias.of(value))),
                    Vector.empty
                  )
                )
            )
          else None
        rows.toRight(NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(entry))).map { found =>
          val selected =
            Bundle.PageSize.first(size, found.filter(row => after.forall(Bundle.Cursor.codepoint.lt(_, row.cursor))))
          Bundle.Page(selected, selected.lastOption.map(_.cursor).filter(_ => selected.size == Number.page(size)))
        }
      }
    }

  def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.References] =
    def invalid: Problems = NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line))
    try
      if entry.name == Kind.Article.entry then
        val value = readFromString[ResearchLine.Article](Text.raw(payload))
        for
          _ <- Article.Kind.of(value.kind).toRight(invalid)
          _ <- value.period.fold[Either[Problems, Unit]](Right(()))(span =>
            Period.from(start = span.start, end = span.end).map(_ => ())
          )
          _ <- Either.cond(value.creator.forall(_.creator.nonEmpty), (), invalid)
        yield Bundle.References(Some(Bundle.Uid.lift.carried(value.uid)), Vector.empty, Vector.empty)
      else if entry.name == Kind.ArticleVersion.entry then
        val value = readFromString[ResearchLine.Version](Text.raw(payload))
        Either.cond(
          value.creator.forall(_.creator.nonEmpty),
          Bundle.References(
            Some(Bundle.Uid.lift.carried(value.uid)),
            Vector(Bundle.Uid.lift.carried(value.articleUid)),
            Vector(value.bodySha256)
          ),
          invalid
        )
      else if entry.name == aliases then
        val value = readFromString[ResearchLine.Alias](Text.raw(payload))
        Right(Bundle.References(None, Vector(Bundle.Uid.lift.carried(value.articleUid)), Vector.empty))
      else Left(NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(entry.name)))
    catch case _: JsonReaderException => Left(invalid)

  def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, Option[A]] =
    shared.readOnly(articles.snapshot).flatMap { snapshot =>
      snapshot.versions.iterator
        .map(value => Text.bytes(value.saved.version.body))
        .find(bytes => codec.sha256(bytes) == blob.sha256) match
        case None        => Right(None)
        case Some(bytes) =>
          if Count.bytes(bytes.size.toLong) != blob.bytes then
            Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
          else
            val remaining = AtomicReference(bytes.grouped(Number.chunk(chunk)).toList)
            val input = new Bundle.Input:
              def next(): Either[Problems, Option[Vector[Byte]]] = Right(remaining.getAndUpdate(_.drop(1)).headOption)
            work(input).map(Some(_))
    }

  private object Text extends Newtype[String, Pure]:
    def cursor(value: String): Bundle.Cursor = Bundle.Cursor.lift.carried(carry(value))
    def payload(value: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(value))
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
    def bytes(value: Article.Body): Vector[Byte] = unwrap(lift.carried(value)).getBytes(UTF_8).toVector

  private object Number extends Newtype[Int, Pure]:
    def page(value: Bundle.PageSize): Int = unwrap(lift.carried(value))
    def chunk(value: Bundle.Chunk): Int = unwrap(lift.carried(value))

  private object Count extends Newtype[Long, Pure]:
    def bytes(value: Long): Bundle.Bytes = Bundle.Bytes.lift
      .parsed(carry(value))
      .fold(refusal => throw IllegalStateException(refusal.toString), identity)
