package com.histmersion
package plugins.fetchers

import hearth.kindlings.sconfigderivation.ConfigReader

final case class LandingPeers(oaUnpaywall: UnpaywallPeer = UnpaywallPeer()) derives ConfigReader
