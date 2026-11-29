package com.histmersion
package plugins.events

import hearth.kindlings.sconfigderivation.ConfigReader

final case class WikidataEventsSettings(wikidata: WikidataSettings) derives ConfigReader
