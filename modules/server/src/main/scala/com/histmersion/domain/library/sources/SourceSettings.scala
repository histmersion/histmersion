package com.histmersion
package domain.library.sources

import com.histmersion.util.ocr.Chunker
import io.github.iltotore.iron.constraint.any.Pure

final case class SourceSettings(chunkChars: SourceSettings.ChunkChars, toleranceKm: SourceSettings.ToleranceKm)

object SourceSettings:
  type ChunkChars = ChunkChars.T
  object ChunkChars extends Newtype[Int, Pure]:
    extension (chunkChars: ChunkChars) def maxChars: Chunker.ChunkMaxChars = Chunker.ChunkMaxChars(chunkChars.value)
  type ToleranceKm = ToleranceKm.T
  object ToleranceKm extends Newtype[Double, Pure]
