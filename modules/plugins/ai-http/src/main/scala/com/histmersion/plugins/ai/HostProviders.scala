package com.histmersion
package plugins.ai

import hearth.kindlings.sconfigderivation.ConfigReader

final case class HostProviders(
    anthropic: Option[ProviderSettings] = None,
    openai: Option[ProviderSettings] = None,
    local: Option[ProviderSettings] = None
) derives ConfigReader
