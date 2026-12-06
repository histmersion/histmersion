package com.histmersion.api.library.sources

import com.histmersion.kernel.Newtype
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

object Source:
  type Title = Title.T
  object Title extends Newtype[String, Pure]

  enum Status derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("foundational") case Foundational
    @named("current") case Current
    @named("contested") case Contested
    @named("superseded") case Superseded
    @named("debunked") case Debunked
    @named("retracted") case Retracted
    @named("unassessed") case Unassessed
