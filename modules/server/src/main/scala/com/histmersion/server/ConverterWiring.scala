package com.histmersion
package server

import com.histmersion.config.ConverterConfig
import com.histmersion.util.ocr.{
  ConverterClient,
  ConverterSettings,
  ConverterUrl,
  Dpi,
  HttpConverterClient,
  JatsConverter,
  Pixels,
  Seconds
}

import java.net.http.HttpClient
import java.time.Duration
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.Server)
object ConverterWiring:

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def settings(c: ConverterConfig): ConverterSettings =
    ConverterSettings(
      ConverterUrl(c.url.value),
      Seconds(c.timeoutSeconds.value),
      Dpi(c.dpi.value),
      Pixels(c.maxImagePx.value),
      Seconds(c.secondsPerPage.value),
      Seconds(c.secondsPerPageQuality.value),
      Seconds(c.secondsPerScannedPage.value)
    )

  def http(): HttpClient =
    HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(10)).build()

  def client(cfg: => ConverterConfig): ConverterClient = JatsConverter(HttpConverterClient(settings(cfg), http()))
