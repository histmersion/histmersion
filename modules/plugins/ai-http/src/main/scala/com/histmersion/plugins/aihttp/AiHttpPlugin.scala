package com.histmersion
package plugins.aihttp

import plugin.api.{AiCapabilities, AiProvider, Http, Plugin, Registry, Settings}

import scala.language.experimental.captureChecking

trait AiHttpPlugin extends Plugin:
  def provider: ProviderSettings.Provider
  def built(settings: ProviderSettings): AiProvider

  def info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id.of(s"ai-${provider.plain}"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    ProviderSettings
      .read(settings, provider)
      .flatMap(read => context.aiProviders.add(Registry.Id.of(provider.plain), built(read)))

object AiHttpPlugin:
  def capabilities: AiCapabilities =
    AiCapabilities(
      Set(
        AiCapabilities.Feature.Tools,
        AiCapabilities.Feature.StructuredOutput,
        AiCapabilities.Feature.IterationMarkers,
        AiCapabilities.Feature.VerbatimFailures
      )
    )

  def json: Http.Header.Value.Text = Http.Header.Value.Text("application/json")
