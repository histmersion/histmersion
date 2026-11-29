package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.UtilDatabase)
final case class DbPoolConfig(max: DbPoolConfig.Max) derives ConfigReader

object DbPoolConfig:
  type Max = Max.T
  object Max extends Newtype[Int, Pure]:
    private val QueryMost = 4

    extension (m: Max)
      def application: Max = Max(math.max(1, m.value))

      def query: Max = Max(math.min(QueryMost, m.application.value))

      def peak: Int = 2 * (m.application.value + m.query.value)

    def most(room: Int): Option[Max] =
      val whole = (room - 2 * QueryMost) / 2
      (if whole >= QueryMost then Some(whole) else Some(math.min(QueryMost - 1, room / 4)).filter(_ >= 1)).map(Max(_))
