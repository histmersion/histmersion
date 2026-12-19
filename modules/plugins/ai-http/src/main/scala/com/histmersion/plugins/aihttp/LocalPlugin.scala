package com.histmersion
package plugins.aihttp

import plugin.api.AiProvider

import scala.language.experimental.captureChecking

final class LocalPlugin extends AiHttpPlugin:
  def provider: ProviderSettings.Provider = ProviderSettings.Provider("local")
  def built(settings: ProviderSettings): AiProvider =
    ChatProvider(settings, AiProvider.Title("OpenAI-compatible local server"), ChatProvider.Keys.Optional)
