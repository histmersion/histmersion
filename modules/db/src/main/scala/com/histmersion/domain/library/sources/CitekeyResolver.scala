package com.histmersion
package domain.library.sources

import com.augustnagro.magnum.DbCon
import com.histmersion.domain.library.Citekey

trait CitekeyResolver:

  def canonical(ids: List[Citekey])(using DbCon): Map[Citekey, Citekey]

object CitekeyResolver:

  val stored: CitekeyResolver = new CitekeyResolver:
    def canonical(ids: List[Citekey])(using DbCon): Map[Citekey, Citekey] = SourceRepo.canonicalAll(ids)
