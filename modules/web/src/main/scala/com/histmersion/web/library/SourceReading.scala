package com.histmersion
package web.library

import com.histmersion.api.library.Source
final case class SourceReading(source: Source.WithFindings, counts: CitationCounts)
