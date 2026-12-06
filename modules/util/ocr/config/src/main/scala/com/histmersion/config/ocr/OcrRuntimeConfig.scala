package com.histmersion.config.ocr

import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.http.Url
import com.histmersion.util.ocr.ConverterRuntime
import com.histmersion.util.process.{Argument, Run}
import com.histmersion.util.storage.Root
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.Config

final case class OcrRuntimeConfig(
    enabled: OcrRuntimeConfig.Enabled,
    home: Root,
    dataDir: Root,
    converterPort: OcrRuntimeConfig.Port
) derives ConfigReader:
  def runtime(fallbackHome: Root, fallbackData: Root, detected: Option[Root] = None): Option[ConverterRuntime] =
    Option.when(enabled.running || detected.nonEmpty)(
      ConverterRuntime(
        home = home.orElse(detected.getOrElse(fallbackHome)),
        data = dataDir.orElse(fallbackData),
        converterPort.argument,
        converterPort.url,
        Run.Output(8192),
        Run.Grace(10000L)
      )
    )

object OcrRuntimeConfig:
  type Enabled = Enabled.T
  object Enabled extends Newtype[Boolean, Pure]:
    extension (enabled: Enabled) private[ocr] def running: Boolean = unwrap(enabled)
  type Port = Port.T
  object Port extends Newtype[Int, Pure]:
    extension (port: Port)
      private[ocr] def argument: Argument = Argument.lift.carried(Text.of(unwrap(port).toString))
      private[ocr] def url: Url = Url.lift.carried(Text.of(s"http://127.0.0.1:${unwrap(port).toString}"))
  private object Text extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)
  def settings(config: Config): Either[ConfigDecodingError, OcrRuntimeConfig] =
    ConfigReader[OcrRuntimeConfig].from(config.getConfig("histmersion.runtime").root)
