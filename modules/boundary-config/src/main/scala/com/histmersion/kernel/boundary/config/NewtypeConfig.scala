package com.histmersion.kernel.boundary.config

import com.histmersion.kernel.{Newtype, Refusal}
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader, ConfigWriter}

object NewtypeConfig:
  given setting: [T, A, C] => (lift: Newtype.Lift[T, A, C], base: ConfigReader[A]) => ConfigReader[T] =
    value => base.from(value).flatMap(raw => lift.parse(raw).left.map(refused))

  given written: [T, A, C] => (lift: Newtype.Lift[T, A, C], base: ConfigWriter[A]) => ConfigWriter[T] =
    value => base.to(lift.raw(value))

  private def refused[T](refusal: Refusal[T]): ConfigDecodingError =
    ConfigDecodingError.CannotConvert(Nil, s"${refusal.newtype.text}: ${refusal.reason.text}")
