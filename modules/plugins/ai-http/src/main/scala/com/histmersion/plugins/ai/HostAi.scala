package com.histmersion
package plugins.ai

import hearth.kindlings.sconfigderivation.ConfigReader

final case class HostAi(agents: HostAgents) derives ConfigReader
