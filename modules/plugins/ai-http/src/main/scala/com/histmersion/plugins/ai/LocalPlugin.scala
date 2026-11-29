package com.histmersion
package plugins.ai

import com.histmersion.plugin.AiProvider

final class LocalPlugin extends AiHttpPlugin("ai-local", "local"):
  def settings(providers: HostProviders): Option[ProviderSettings] = providers.local
  def provider(settings: ProviderSettings): AiProvider = ChatCompletionsProvider.local(settings)
