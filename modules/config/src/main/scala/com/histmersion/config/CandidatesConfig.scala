package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.LibraryAcquisition)
final case class CandidatesConfig(
    indexes: List[IndexName],
    lookbackDays: Days,
    perWatch: ItemCount,
    sources: ItemCount,
    authorsPerSource: ItemCount,
    arxivApiUrl: ServiceUrl
) derives ConfigReader
