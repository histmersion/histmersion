package com.histmersion
package api.personal

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Instant

object Seen:
  type Board = Board.T
  object Board extends Newtype[String, Pure]

  type At = At.T
  object At extends Newtype[Instant, Pure]

  final case class Mark(at: Option[At]) derives KindlingsJsonValueCodec, KindlingsSchema

  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  type Fresh = Fresh.T
  object Fresh extends Newtype[Boolean, Pure]

  final case class Counter(key: Board, count: Option[Count], latest: Option[At], seen: Option[At], fresh: Fresh)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Counters(boards: Vector[Counter]) derives KindlingsJsonValueCodec, KindlingsSchema
