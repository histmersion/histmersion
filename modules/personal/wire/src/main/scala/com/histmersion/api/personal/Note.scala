package com.histmersion.api.personal

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import java.time.Instant
import java.util.UUID

final case class Note(
    id: Note.Id,
    target: Target,
    text: Note.Text,
    title: Target.Title,
    createdAt: Note.At,
    updatedAt: Note.At
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Note:
  type Id = Id.T
  object Id extends Newtype[UUID, Pure]

  type Text = Text.T
  object Text extends Newtype[String, Pure]

  type At = At.T
  object At extends Newtype[Instant, Pure]

  type Words = Words.T
  object Words extends Newtype[String, Pure]

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]

  final case class New(target: Target, text: Text, title: Option[Target.Title])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Edit(text: Text, ifUpdatedAt: Option[At]) derives KindlingsJsonValueCodec, KindlingsSchema
