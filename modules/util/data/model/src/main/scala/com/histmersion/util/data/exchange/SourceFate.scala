package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import util.identity.Record

enum SourceFate derives CanEqual:
  case Same(local: Id[Record], via: SourceFate.Via)
  case Deleted
  case Auto(pair: SourcePair)
  case Gate(pair: SourcePair, issue: PlanQuestions.Id)
  case New

object SourceFate:
  enum Via derives CanEqual:
    case Uid, Ledger
