package com.histmersion
package api.research.workflows

import com.histmersion.api.WireEnumValues
import com.histmersion.api.json.WireCases

enum LedgerStatus(val wire: WireEnumValues.Wire) derives CanEqual:
  case Open extends LedgerStatus(WireEnumValues.Wire("open"))
  case Fixed extends LedgerStatus(WireEnumValues.Wire("fixed"))
  case Rejected extends LedgerStatus(WireEnumValues.Wire("rejected"))
  case WontFix extends LedgerStatus(WireEnumValues.Wire("wont-fix"))
  case SetAside extends LedgerStatus(WireEnumValues.Wire("set-aside"))

object LedgerStatus extends WireCases[LedgerStatus]:
  def spelled(e: LedgerStatus): WireEnumValues.Wire = e.wire
  def folded(w: WireEnumValues.Wire): WireEnumValues.Wire = w.lowered
