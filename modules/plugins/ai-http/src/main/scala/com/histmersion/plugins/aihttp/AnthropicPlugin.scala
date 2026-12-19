package com.histmersion
package plugins.aihttp

import plugin.api.AiProvider

import scala.language.experimental.captureChecking

final class AnthropicPlugin extends AiHttpPlugin:
  def provider: ProviderSettings.Provider = ProviderSettings.Provider("anthropic")
  def built(settings: ProviderSettings): AiProvider = AnthropicProvider(settings)
