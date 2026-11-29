package com.histmersion
package web

import com.raquo.laminar.api.L.*
import com.histmersion.api.Span
import com.histmersion.api.VocabularyCodecs.given
import org.scalajs.dom
import org.scalajs.dom.window

import scala.scalajs.js
import com.histmersion.api.library.Filter

enum Role derives CanEqual:
  case Filter

  case Span

  case View
