package com.histmersion.api.personal

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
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

  final case class Counter(key: Board, seen: Option[At]) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Counters(boards: Vector[Counter]) derives KindlingsJsonValueCodec, KindlingsSchema
