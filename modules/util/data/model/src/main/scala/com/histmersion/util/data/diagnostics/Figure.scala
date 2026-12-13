package com.histmersion
package util.data.diagnostics

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class Figure(noun: Figure.Noun, count: Figure.Count) derives CanEqual

object Figure:
  type Noun = Noun.T
  object Noun extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Long, Pure]:
    def size[A](values: Iterable[A]): Count = carry(values.size.toLong)

  enum Scope derives CanEqual:
    case Corpus, Jobs
