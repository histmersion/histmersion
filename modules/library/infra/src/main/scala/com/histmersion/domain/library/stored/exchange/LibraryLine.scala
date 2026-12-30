package com.histmersion
package domain.library.stored.exchange

import domain.kernel.entity.Id
import domain.library.Citekey
import domain.library.acquisition.{Assessment, Work}
import domain.library.citations.Edge
import domain.library.citations.stored.KindWord
import domain.library.sources.Source
import domain.library.sources.exchange.SourceExchange
import domain.library.stored.StoredNotices
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.Bundle
import util.database.stored.StoredCreator
import util.identity.Record

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.scalaland.chimney.dsl.*

object LibraryLine:
  final case class Resolved(srcUid: Id[Record], dstUid: Id[Record], kind: KindWord) derives KindlingsJsonValueCodec

  object Resolved:
    def of(edge: Edge, source: Id[Record], target: Id[Record]): Resolved = edge
      .into[Resolved]
      .withFieldConst(_.srcUid, source)
      .withFieldConst(_.dstUid, target)
      .withFieldComputed(_.kind, value => KindWord.of(value.kind))
      .transform

  final case class Unresolved(srcUid: Id[Record], dst: Edge.Name, kind: KindWord) derives KindlingsJsonValueCodec

  object Unresolved:
    def of(edge: Edge.Unresolved, source: Id[Record]): Unresolved = edge
      .into[Unresolved]
      .withFieldConst(_.srcUid, source)
      .withFieldRenamed(_.to, _.dst)
      .withFieldComputed(_.kind, value => KindWord.of(value.kind))
      .transform

  final case class Alias(alias: Citekey, sourceUid: Id[Record], createdAt: Bundle.Time) derives KindlingsJsonValueCodec

  object Alias:
    def of(alias: SourceExchange.Alias): Alias = alias
      .into[Alias]
      .withFieldComputed(_.alias, _.value.former)
      .withFieldRenamed(_.uid, _.sourceUid)
      .withFieldRenamed(_.created, _.createdAt)
      .transform

  final case class Checked(
      sourceUid: Id[Record],
      checkedAt: Assessment.Checked,
      retracted: Boolean,
      notices: StoredNotices,
      citedBy: Option[Work.Count],
      influential: Option[Source.Count],
      verdict: Assessment.Verdict.Wire,
      creator: Option[StoredCreator]
  ) derives KindlingsJsonValueCodec

  final case class Clock(updatedAt: Option[Bundle.Time], createdAt: Option[Bundle.Time], checkedAt: Option[Bundle.Time])
      derives KindlingsJsonValueCodec:
    def latest: Option[Bundle.Time] = (updatedAt.toVector ++ createdAt ++ checkedAt).maxOption
