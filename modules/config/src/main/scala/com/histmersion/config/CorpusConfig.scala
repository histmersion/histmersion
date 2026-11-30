package com.histmersion
package config

import com.histmersion.util.problem.Problem
import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.Config)
final case class CorpusConfig(dir: CorpusConfig.Dir) derives ConfigReader

object CorpusConfig:
  type Dir = Dir.T
  object Dir extends Newtype[String, Pure]:
    val Unset: Problem =
      Problem.Config.Setting(Problem.SettingKey("histmersion.corpus.dir"), Problem.Config.Fault.Empty)

    extension (dir: Dir)
      def configured: Either[Problem, Dir] =
        Option(dir).map(_.value.trim).filter(_.nonEmpty).map(Dir(_)).toRight(Unset)
