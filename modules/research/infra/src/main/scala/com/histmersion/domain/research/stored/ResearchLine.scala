package com.histmersion
package domain.research.stored

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import domain.research.articles.{Article as Record, ArticleExchange, Slug}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.{Bundle, Entry, Kind}
import util.database.stored.StoredCreator
import util.identity.{Origin, Record as Identity}
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import java.time.{Instant, ZoneOffset}
import java.time.format.DateTimeFormatter
import java.util.Locale

import scala.util.Try

sealed trait ResearchLine

object ResearchLine:
  final case class Span(start: Option[Year], end: Option[Year]) derives KindlingsJsonValueCodec:
    def model(entry: Entry.Name, line: Bundle.File.Lines): Either[Problems, Period] =
      start
        .zip(end)
        .toRight(NonEmptyVector.one(Bundle.Refused.OpenSpan(entry, line, Bundle.Corrected.Field("period"))))
        .flatMap((first, last) => Period.from(start = first, end = last))

  object Span:
    def of(period: Period): Span = Span(start = Some(period.start), end = Some(period.end))

  final case class Article(
      uid: Id[Identity],
      origin: Id[Origin],
      slug: Slug,
      title: Record.Title,
      kind: Record.Kind.Word,
      body: Record.Body,
      summary: Option[Record.Summary],
      tags: Vector[Record.Tag],
      regions: Vector[Record.Region],
      period: Option[Span],
      updatedAt: Record.Time,
      rev: Option[Bundle.Digest],
      creator: Option[StoredCreator]
  ) derives KindlingsJsonValueCodec:
    def model(line: Bundle.File.Lines): Either[Problems, Record] =
      val invalid = NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Article.entry, line))
      for
        known <- Record.Kind.of(kind).toRight(invalid)
        by <- creator.fold(Some(Creator.unrecorded))(_.creator).toRight(invalid)
        span <- period.fold[Either[Problems, Option[Period]]](Right(None))(
          _.model(Kind.Article.entry, line).map(Some(_))
        )
      yield this
        .into[Record]
        .withFieldConst(_.kind, known)
        .withFieldConst(_.creator, by)
        .withFieldConst(_.period, span)
        .withFieldRenamed(_.updatedAt, _.updated)
        .withFieldConst(_.filter, None)
        .withFieldConst(_.reasons, Map.empty)
        .withFieldConst(_.created, None)
        .transform

  object Article:
    def of(article: Record): Article = article
      .into[Article]
      .withFieldComputed(_.kind, value => Record.Kind.word(value.kind))
      .withFieldComputed(_.period, _.period.map(Span.of))
      .withFieldRenamed(_.updated, _.updatedAt)
      .withFieldComputed(_.creator, value => Some(StoredCreator.of(value.creator)))
      .withFieldConst(_.rev, None)
      .transform

  final case class Version(
      uid: Id[Identity],
      origin: Id[Origin],
      articleUid: Id[Identity],
      bodySha256: Bundle.Digest,
      summary: Option[Record.Summary],
      versionOf: Version.Time,
      updatedAt: Record.Time,
      rev: Option[Bundle.Digest],
      creator: Option[StoredCreator]
  ) derives KindlingsJsonValueCodec

  object Version:
    type Time = Time.T
    object Time extends Newtype[String, Pure]:
      extension (value: Time)
        def time: Option[Record.Time] = Try(Instant.parse(unwrap(value))).toOption.map(Moment.time)
      def of(value: Record.Time): Time = carry(Moment.written(value))

    private object Moment extends Newtype[Instant, Pure]:
      def time(value: Instant): Record.Time = Record.Time.lift.carried(carry(value))
      def written(value: Record.Time): String = DateTimeFormatter
        .ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSS'Z'", Locale.ROOT)
        .withZone(ZoneOffset.UTC)
        .format(unwrap(lift.carried(value)))

    def of(version: ArticleExchange.Version, digest: Bundle.Digest): Version =
      version.saved.version
        .into[Version]
        .withFieldConst(_.uid, version.mark.uid)
        .withFieldConst(_.origin, version.mark.origin)
        .withFieldConst(_.articleUid, version.articleUid)
        .withFieldConst(_.bodySha256, digest)
        .withFieldComputed(_.versionOf, value => Time.of(value.updated))
        .withFieldRenamed(_.replaced, _.updatedAt)
        .withFieldComputed(_.creator, value => Some(StoredCreator.of(value.creator)))
        .withFieldConst(_.rev, None)
        .transform

  final case class Alias(alias: Slug, articleUid: Id[Identity], createdAt: Record.Time) derives KindlingsJsonValueCodec

  object Alias:
    def of(alias: ArticleExchange.Alias): Alias = alias.transformInto[Alias]
