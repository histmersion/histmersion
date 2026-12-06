package com.histmersion.config.catalogue

import com.histmersion.domain.catalogue.periods.HistoricalPeriod
import com.histmersion.domain.kernel.time.Year
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.http.Url
import com.histmersion.util.storage.Key
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.{Config, ConfigValue, ConfigValueFactory}

final case class PeriodsConfig(
    periodoUrl: Url,
    periodoCollections: Vector[HistoricalPeriod.Id],
    seedFile: Key,
    minYear: Year,
    maxYear: Year
) derives ConfigReader

object PeriodsConfig:
  final case class Block(periods: PeriodsConfig) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, PeriodsConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.periods)

  private given collections: ConfigReader[Vector[HistoricalPeriod.Id]] = (value: ConfigValue) =>
    ConfigReader[String].from(value).flatMap { raw =>
      raw
        .split(",")
        .toVector
        .map(_.trim)
        .filter(_.nonEmpty)
        .foldLeft[Either[ConfigDecodingError, Vector[HistoricalPeriod.Id]]](Right(Vector.empty)) { (held, id) =>
          held.flatMap(ids =>
            ConfigReader[HistoricalPeriod.Id].from(ConfigValueFactory.fromAnyRef(id)).map(found => ids :+ found)
          )
        }
    }
