package com.histmersion
package domain.media.imports

import domain.kernel.database.Transactor

import java.time.Clock

object ImportStore:
  def apply(transactor: Transactor, clock: Clock): ImportService = ImportService(transactor, ImportRepo(), clock)
