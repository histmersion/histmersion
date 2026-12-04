package com.histmersion.domain.library.canary

import scala.caps.SharedCapability

final class Cursor(rows: Iterator[String]) extends SharedCapability:
  def raw: Iterator[String] = rows
