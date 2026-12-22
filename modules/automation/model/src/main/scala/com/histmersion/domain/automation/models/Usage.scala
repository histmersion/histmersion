package com.histmersion
package domain.automation.models

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

final case class Usage(
    input: Usage.Tokens,
    output: Usage.Tokens,
    cacheRead: Usage.Tokens,
    cacheWrite: Usage.Tokens,
    reasoning: Usage.Tokens
) derives CanEqual:
  def +(other: Usage): Usage =
    Usage(
      input + other.input,
      output + other.output,
      cacheRead + other.cacheRead,
      cacheWrite + other.cacheWrite,
      reasoning + other.reasoning
    )

object Usage:
  def total(usages: Vector[Usage]): Usage =
    @tailrec
    def added(left: List[Usage], sum: Usage): Usage = left match
      case head :: tail => added(tail, sum + head)
      case Nil          => sum
    added(usages.toList, none)

  type Tokens = Tokens.T
  object Tokens extends Newtype[Long, Pure]:
    def none: Tokens = Tokens(0L)
    private[models] def of(count: Long): Tokens = carry(count)
    extension (tokens: Tokens)
      def +(other: Tokens): Tokens = carry(unwrap(tokens) + unwrap(other))
      private[models] def count: Long = unwrap(tokens)

  def none: Usage = Usage(
    input = Tokens.none,
    output = Tokens.none,
    cacheRead = Tokens.none,
    cacheWrite = Tokens.none,
    reasoning = Tokens.none
  )
