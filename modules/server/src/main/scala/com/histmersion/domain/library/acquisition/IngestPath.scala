package com.histmersion
package domain.library.acquisition

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.TwoCases

private[acquisition] enum IngestPath(val legalChain: IngestPath.LegalChain, val needsFile: IngestPath.NeedsFile)
    derives CanEqual:
  case Person extends IngestPath(IngestPath.LegalChain.AnySource, IngestPath.NeedsFile.Fetchable)

  case PersonLegal extends IngestPath(IngestPath.LegalChain.Legal, IngestPath.NeedsFile.Fetchable)

  case Watcher extends IngestPath(IngestPath.LegalChain.Legal, IngestPath.NeedsFile.NeedsFile)

private[acquisition] object IngestPath:
  enum LegalChain derives CanEqual:
    case Legal, AnySource
  object LegalChain extends TwoCases[LegalChain]:
    extension (legalChain: LegalChain) def legalChain: Boolean = legalChain == Legal
  enum NeedsFile derives CanEqual:
    case NeedsFile, Fetchable
  object NeedsFile extends TwoCases[NeedsFile]:
    extension (needsFile: NeedsFile) def needsFile: Boolean = needsFile == NeedsFile
