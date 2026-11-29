package com.histmersion
package plugins.ai

import hearth.kindlings.sconfigderivation.ConfigReader

final case class HostAgents(providers: HostProviders) derives ConfigReader
