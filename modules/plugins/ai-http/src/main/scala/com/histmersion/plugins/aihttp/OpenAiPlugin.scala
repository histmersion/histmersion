package com.histmersion
package plugins.aihttp

import plugin.api.AiProvider

import scala.language.experimental.captureChecking

final class OpenAiPlugin extends AiHttpPlugin:
  def provider: ProviderSettings.Provider = ProviderSettings.Provider("openai")
  def built(settings: ProviderSettings): AiProvider =
    ChatProvider(settings, AiProvider.Title("OpenAI API"), ChatProvider.Keys.Required)
