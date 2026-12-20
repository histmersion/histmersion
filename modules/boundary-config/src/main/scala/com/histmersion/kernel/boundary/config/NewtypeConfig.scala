package com.histmersion
package kernel.boundary.config

import kernel.{Newtype, Refusal}

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigKeyReader, ConfigReader, ConfigWriter}

object NewtypeConfig:
  given setting: [T, A, C] => (lift: Newtype.Lift[T, A, C], base: ConfigReader[A]) => ConfigReader[T] =
    value => base.from(value).flatMap(raw => lift.parse(raw).left.map(refused))

  given written: [T, A, C] => (lift: Newtype.Lift[T, A, C], base: ConfigWriter[A]) => ConfigWriter[T] =
    value => base.to(lift.raw(value))

  given key: [T, A, C] => (lift: Newtype.Lift[T, A, C], base: ConfigKeyReader[A]) => ConfigKeyReader[T] =
    ConfigKeyReader.instance(text => base.fromKey(text).flatMap(raw => lift.parse(raw).left.map(refused)))

  private def refused[T](refusal: Refusal[T]): ConfigDecodingError =
    ConfigDecodingError.CannotConvert(Nil, s"${refusal.newtype.text}: ${refusal.reason.text}")
