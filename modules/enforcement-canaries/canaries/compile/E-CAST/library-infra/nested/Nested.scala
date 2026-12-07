package com.histmersion.domain.library.canary

final class Nested:
  def value(raw: Option[Matchable]): Int = raw match
    case Some(values: List[String]) => values.size
    case _                          => 0
