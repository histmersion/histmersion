package com.histmersion
package domain.uses

import com.histmersion.api.{Paging, Plural, Write}

object Grouped:
  val pages: Paging.type = Paging
  val write: Write.type = Write
  def places(n: Int): String = Plural.count(Plural.CountN(n.toLong), Plural.CountSingular("place")).text
