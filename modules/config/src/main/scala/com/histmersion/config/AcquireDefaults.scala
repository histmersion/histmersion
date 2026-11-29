package com.histmersion
package config

import com.histmersion.Year
import hearth.kindlings.sconfigderivation.ConfigReader
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.LibraryAcquisition)
final case class AcquireDefaults(
    searchLimit: ItemCount,
    minYear: Year,
    followupsLimit: ItemCount,
    archiveRows: ItemCount,
    wellCitedAt: CitationCount,
    lowCitedAt: CitationCount,
    staleBefore: Year,
    titleMatchAt: MatchScore
) derives ConfigReader
