package com.histmersion.domain.library.canary

final case class Span(start: Int, end: Int)

object Span:
  def firsts(asked: Option[Int]): Option[Span] = asked.map(_ => Span(1, 2))
