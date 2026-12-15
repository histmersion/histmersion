package com.histmersion
package api.research.articles

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Backlink(id: Backlink.Id, kind: Backlink.Referrer, title: Article.Title)
    derives KindlingsJsonValueCodec,
      KindlingsSchema

object Backlink:
  type Id = Id.T
  object Id extends Newtype[String, Pure]

  enum Referrer derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("article") case Article
    @named("source") case Source
