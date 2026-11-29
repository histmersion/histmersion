package com.histmersion
package domain.library.acquisition

import com.histmersion.domain.research.Slug
import com.histmersion.domain.library.Citekey

trait ArticleCitations:
  def cited(slug: Slug): List[Citekey]
