package com.histmersion
package domain.media.assets

import domain.kernel.database.Transactor

object ReadStore:
  def apply(transactor: Transactor): ReadService = ReadService(transactor, MediaRepo())
