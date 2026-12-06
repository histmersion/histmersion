package com.histmersion.config.library

import com.histmersion.domain.library.ingest.Converter
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.numeric.Positive
import org.ekrich.config.Config

final case class OcrConfig(converter: OcrConfig.ConverterConfig) derives ConfigReader

object OcrConfig:
  type Parallelism = Parallelism.T
  object Parallelism extends Newtype[Int, Positive]:
    def workers(parallelism: Parallelism): Range = 0 until unwrap(parallelism)

  final case class ConverterConfig(
      url: Converter.Url,
      timeoutSeconds: Converter.Seconds,
      secondsPerPage: Converter.Seconds,
      secondsPerPageQuality: Converter.Seconds,
      secondsPerScannedPage: Converter.Seconds,
      dpi: Converter.Dpi,
      maxImagePx: Converter.Pixels,
      parallelism: Parallelism
  ) derives ConfigReader:
    def settings: Converter.Settings = Converter.Settings(
      url = url,
      timeoutSeconds = timeoutSeconds,
      secondsPerPage = secondsPerPage,
      secondsPerPageQuality = secondsPerPageQuality,
      secondsPerScannedPage = secondsPerScannedPage,
      dpi = dpi,
      maxImagePx = maxImagePx
    )

  final case class Root(histmersion: OcrConfig) derives ConfigReader
  def settings(config: Config): Either[ConfigDecodingError, OcrConfig] =
    ConfigReader[Root].from(config.root).map(_.histmersion)
