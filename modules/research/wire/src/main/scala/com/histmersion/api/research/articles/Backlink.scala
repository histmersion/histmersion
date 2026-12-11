package com.histmersion
package api.research.articles

import api.kernel.WireConfig.given
import kernel.boundary.json.NewtypeJson.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class Backlink(id: Slug, kind: Backlink.Referrer, title: Article.Title)
    derives KindlingsJsonValueCodec,
      KindlingsSchema

object Backlink:
  enum Referrer derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("article") case Article
