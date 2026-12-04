package com.histmersion
package domain.research.workflows

import hearth.kindlings.optics.syntax.*
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.Source
import com.histmersion.domain.research.Slug

final case class Corpus(
    isCitekey: Citekey => Boolean,
    isTarget: Slug => Boolean,
    statusOf: Citekey => Option[Source.Status]
)
