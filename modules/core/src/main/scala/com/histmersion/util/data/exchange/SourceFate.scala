package com.histmersion
package util.data.exchange

import java.util.UUID
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.TwoCases

enum SourceFate:
  case Same(local: UUID, byLedger: SourceFate.Same.ByLedger)
  case Deleted
  case Auto(pair: SourcePair)
  case Gate(pair: SourcePair, issue: SourceFate.Gate.Issue)
  case New

object SourceFate:
  object Same:
    enum ByLedger derives CanEqual:
      case ByLedger, ByMatch
    object ByLedger extends TwoCases[ByLedger]:
      extension (byLedger: ByLedger) def byLedger: Boolean = byLedger == ByLedger
  object Gate:
    type Issue = Issue.T
    object Issue extends Newtype[String, Pure]
