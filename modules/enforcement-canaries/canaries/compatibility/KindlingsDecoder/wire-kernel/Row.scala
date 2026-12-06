package com.histmersion.api.kernel.canary

import hearth.kindlings.jsoniterderivation.{JsoniterConfig, KindlingsJsonValueCodec}

final case class Row(values: Vector[String]) derives KindlingsJsonValueCodec

object Row:
  given JsoniterConfig = JsoniterConfig.default.withCirceLikeObjectEncoding.withRequireCollectionFields
