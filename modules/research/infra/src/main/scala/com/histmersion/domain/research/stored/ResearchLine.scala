package com.histmersion
package domain.research.stored

import domain.kernel.entity.Id
import domain.kernel.time.{Period, Year}
import domain.research.articles.{Article as Record, ArticleExchange, Slug}
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.Bundle
import util.database.stored.StoredCreator
import util.identity.{Origin, Record as Identity}

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.scalaland.chimney.dsl.*

sealed trait ResearchLine

object ResearchLine:
  final case class Span(start: Year, end: Year) derives KindlingsJsonValueCodec

  object Span:
    def of(period: Period): Span = period.transformInto[Span]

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
  ) derives KindlingsJsonValueCodec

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
      versionOf: Record.Time,
      updatedAt: Record.Time,
      rev: Option[Bundle.Digest],
      creator: Option[StoredCreator]
  ) derives KindlingsJsonValueCodec

  object Version:
    def of(version: ArticleExchange.Version, digest: Bundle.Digest): Version =
      version.saved.version
        .into[Version]
        .withFieldConst(_.uid, version.mark.uid)
        .withFieldConst(_.origin, version.mark.origin)
        .withFieldConst(_.articleUid, version.articleUid)
        .withFieldConst(_.bodySha256, digest)
        .withFieldRenamed(_.updated, _.versionOf)
        .withFieldRenamed(_.replaced, _.updatedAt)
        .withFieldComputed(_.creator, value => Some(StoredCreator.of(value.creator)))
        .withFieldConst(_.rev, None)
        .transform

  final case class Alias(alias: Slug, articleUid: Id[Identity], createdAt: Record.Time) derives KindlingsJsonValueCodec

  object Alias:
    def of(alias: ArticleExchange.Alias): Alias = alias.transformInto[Alias]
