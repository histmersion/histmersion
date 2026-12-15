package com.histmersion
package api.research.exchange

import api.kernel.time.Year
import api.research.articles.{Article as Record, Slug}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

import java.util.UUID

object Payload:
  type Origin = Origin.T
  object Origin extends Newtype[UUID, Pure]

  type Digest = Digest.T
  object Digest extends Newtype[String, Pure]

  final case class Span(start: Option[Year], end: Option[Year]) derives KindlingsJsonValueCodec

  final case class Article(
      uid: Record.Uid,
      origin: Origin,
      slug: Slug,
      title: Record.Title,
      kind: Record.Kind,
      body: Record.Body,
      summary: Option[Record.Summary],
      tags: Vector[Record.Tag],
      regions: Vector[Record.Region],
      period: Option[Span],
      updatedAt: Record.At,
      rev: Digest,
      creator: Option[Json]
  ) derives KindlingsJsonValueCodec

  final case class Version(
      uid: Record.Uid,
      origin: Origin,
      articleUid: Record.Uid,
      bodySha256: Digest,
      summary: Option[Record.Summary],
      versionOf: Record.At,
      updatedAt: Record.At,
      rev: Digest,
      creator: Option[Json]
  ) derives KindlingsJsonValueCodec

  final case class Alias(alias: Slug, articleUid: Record.Uid, createdAt: Record.At) derives KindlingsJsonValueCodec
