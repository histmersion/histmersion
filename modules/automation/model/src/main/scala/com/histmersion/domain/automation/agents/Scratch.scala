package com.histmersion
package domain.automation.agents

import kernel.Newtype
import util.data.exchange.Bundle

import io.github.iltotore.iron.constraint.any.Pure

import java.nio.charset.StandardCharsets.UTF_8
import java.util.Arrays

final case class Scratch(key: Scratch.Key, value: Scratch.Value, updated: Bundle.Time)

object Scratch:
  type Key = Key.T
  object Key extends Newtype[String, Pure]:
    val listed: Ordering[Key] = (a, b) => Arrays.compareUnsigned(unwrap(a).getBytes(UTF_8), unwrap(b).getBytes(UTF_8))

  type Value = Value.T
  object Value extends Newtype[String, Pure]

  type Digits = Digits.T
  object Digits extends Newtype[Int, Pure]:
    extension (most: Digits) private[agents] def admitsDigits(written: Long): Boolean = written <= unwrap(most)

  type Bytes = Bytes.T
  object Bytes extends Newtype[Int, Pure]:
    extension (most: Bytes) private[agents] def admitsBytes(written: Long): Boolean = written <= unwrap(most)

  final case class Limits(digits: Digits, bytes: Bytes)
