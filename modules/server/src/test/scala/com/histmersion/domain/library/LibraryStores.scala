package com.histmersion
package domain.library

import com.histmersion.domain.library.citations.CitationService
import com.histmersion.domain.library.sources.SourceService

trait LibraryStores:
  def sources: SourceService
  def citations: CitationService
