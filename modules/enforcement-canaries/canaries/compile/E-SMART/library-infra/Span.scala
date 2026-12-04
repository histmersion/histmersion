package com.histmersion.domain.library.canary

final case class Span(first: Int, last: Int)

object Span:
  def from(first: Int, last: Int): Either[Unit, Span] = Either.cond(first <= last, Span(first = first, last = last), ())
