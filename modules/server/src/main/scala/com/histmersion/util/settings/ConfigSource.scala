package com.histmersion
package util.settings
import com.histmersion.util.problem.{Problem, Problems}

import com.histmersion.config.{AppConfig, LoadedConfig}
import ox.{forkDiscard, useInScope}

import scala.concurrent.duration.*
import io.github.iltotore.iron.constraint.any.Pure

final case class ConfigSource(
    read: () => Either[Problems, LoadedConfig],
    adjust: AppConfig => AppConfig = identity,
    prepare: AppConfig => Either[Problem, Unit] = _ => Right(())
)
