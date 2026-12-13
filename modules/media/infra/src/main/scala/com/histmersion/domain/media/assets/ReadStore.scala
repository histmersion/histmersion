package com.histmersion
package domain.media.assets

import domain.kernel.database.Transactor

object ReadStore:
  def apply(transactor: Transactor, sources: SourceFacts): ReadService = ReadService(transactor, MediaRepo(), sources)
