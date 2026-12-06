package com.histmersion.api.personal

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import java.time.Instant

final case class ReadMark(
    kind: Target.Kind,
    id: Target.Key,
    title: Target.Title,
    read: ReadMark.Read,
    readAt: Option[ReadMark.At],
    openedAt: Option[ReadMark.At]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object ReadMark:
  type Read = Read.T
  object Read extends Newtype[Boolean, Pure]

  type At = At.T
  object At extends Newtype[Instant, Pure]

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]

  enum Show derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("read") case Read
    @named("opened") case Opened
    @named("all") case All

  final case class Set(kind: Target.Kind, id: Target.Key, read: Read, title: Option[Target.Title])
      derives KindlingsJsonValueCodec,
        KindlingsSchema
