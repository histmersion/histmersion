package com.histmersion.domain.library.canary

final case class Span(start: Int, end: Int)

object Span:
  def first(): Span = Span(1, 2)
