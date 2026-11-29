package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.LibrarySearch)
final case class QueryConfig(
    user: QueryConfig.User,
    password: QueryConfig.Password,
    timeoutMs: QueryConfig.TimeoutMs,
    maxRows: QueryConfig.MaxRows,
    maxCellChars: QueryConfig.MaxCellChars
) derives ConfigReader

object QueryConfig:
  type User = User.T
  object User extends Newtype[String, Pure]
  type Password = Password.T
  object Password extends Newtype[String, Pure]
  type TimeoutMs = TimeoutMs.T
  object TimeoutMs extends Newtype[Int, Pure]
  type MaxRows = MaxRows.T
  object MaxRows extends Newtype[Int, Pure]
  type MaxCellChars = MaxCellChars.T
  object MaxCellChars extends Newtype[Int, Pure]
