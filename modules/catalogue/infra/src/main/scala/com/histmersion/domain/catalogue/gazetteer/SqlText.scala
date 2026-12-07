package com.histmersion.domain.catalogue.gazetteer

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type SqlText = SqlText.T
object SqlText extends Newtype[String, Pure]
