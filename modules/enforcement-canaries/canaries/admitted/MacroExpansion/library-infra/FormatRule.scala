package com.histmersion.domain.library.canary

import org.acme.derivation.{Checked, Generated}

enum FormatRule(val wire: FormatRule.Word) derives CanEqual, Checked:
  case Plain extends FormatRule(FormatRule.Word.Plain)

object FormatRule:
  enum Word derives CanEqual:
    case Plain

  def count(value: Any): Int = Generated.count(value)
