package com.histmersion
package domain.uses

import com.histmersion.api.{Paging, Write}
import com.histmersion.domain.Plural

object Grouped:
  val pages: Paging.type = Paging
  val write: Write.type = Write
  def places(n: Int): String = Plural.Noun("place").counted(n.toLong).text
