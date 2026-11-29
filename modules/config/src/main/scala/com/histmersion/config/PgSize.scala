package com.histmersion
package config

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.UtilDatabase)
enum PgSize derives CanEqual:
  case Auto
  case Unset
  case Exactly(bytes: PgBytes)

  def on(parameter: PgParameter, ram: Option[ByteCount]): Option[PgBytes] = this match
    case Auto           => ram.map(parameter.auto)
    case Unset          => None
    case Exactly(bytes) => Some(bytes)

object PgSize:

  type Written = Written.T
  object Written extends Newtype[String, Pure]:
    private val Size = "([0-9]+)\\s*([A-Za-z]+)".r

    def of(count: Long, scale: PgBytes.Scale): Written = Written(s"$count${scale.productPrefix}")

    extension (w: Written)
      def size: Option[PgSize] = w.value.trim match
        case ""                              => Some(Unset)
        case a if a.equalsIgnoreCase("auto") => Some(Auto)
        case Size(digits, unit)              =>
          for
            count <- digits.toLongOption
            scale <- PgBytes.Scale.values.find(_.productPrefix == unit)
            bytes <- PgBytes.of(count, scale)
          yield Exactly(bytes)
        case _ => None
