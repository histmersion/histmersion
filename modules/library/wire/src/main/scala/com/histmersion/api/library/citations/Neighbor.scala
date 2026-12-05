package com.histmersion.api.library.citations

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.kernel.creator.Creation
import com.histmersion.api.library.sources.Source
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import java.time.Instant

final case class Neighbor(
    direction: Edge.Direction,
    kind: Edge.Kind,
    citekey: Edge.Name,
    title: Option[Neighbor.Title],
    status: Option[Source.Status],
    target: Neighbor.Target,
    creator: Option[Creation],
    createdAt: Option[Neighbor.At]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Neighbor:
  type Title = Title.T
  object Title extends Newtype[String, Pure]

  type At = At.T
  object At extends Newtype[Instant, Pure]

  enum Target derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("source") case Source
    @named("article") case Article
    @named("unresolved") case Unresolved
