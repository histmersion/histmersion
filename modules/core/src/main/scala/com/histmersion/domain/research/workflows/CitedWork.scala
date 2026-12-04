package com.histmersion
package domain.research.workflows

import hearth.kindlings.optics.syntax.*
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.Source
import com.histmersion.Year
import com.histmersion.domain.Title

final case class CitedWork(citekey: Citekey, title: Title, year: Option[Year], status: Source.Status)
