package com.histmersion
package util.data.exchange

import java.util.UUID
import io.github.iltotore.iron.constraint.any.Pure

/** What became of one of the bundle's sources in a plan: the same record as one here (by its uid, or by the ledger),
  * deleted here, one with a source here by itself, one with a source here if a person says so, or new.
  */
enum ImportFate:
  case Same(local: UUID, byLedger: ImportFate.Same.ByLedger)
  case Deleted
  case Auto(pair: MatchedPair)
  case Gate(pair: MatchedPair, issue: ImportFate.Gate.Issue)
  case New

object ImportFate:
  object Same:
    type ByLedger = ByLedger.T
    object ByLedger extends Newtype[Boolean, Pure]
  object Gate:
    type Issue = Issue.T
    object Issue extends Newtype[String, Pure]
