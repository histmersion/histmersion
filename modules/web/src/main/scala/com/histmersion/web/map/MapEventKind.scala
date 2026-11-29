package com.histmersion
package web.map

import org.scalajs.dom

import scala.scalajs.js
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
enum MapEventKind derives CanEqual:
  case MoveStart, Move, MoveEnd, ZoomStart, ZoomEnd, Resize

  case Click

  case PointerMove, PointerOut

  case BaseMapReady
