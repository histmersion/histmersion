package com.histmersion.api.research.articles

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type Slug = Slug.T
object Slug extends Newtype[String, Pure]
