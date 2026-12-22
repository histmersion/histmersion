package com.histmersion
package web.pages

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

object MatchNav:
  type Index = Index.T
  object Index extends Newtype[Int, Pure]:
    def at(position: Int): Index = carry(position)
    extension (index: Index) def position: Int = unwrap(index)

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of(marks: Int): Count = carry(marks.max(0))
    extension (count: Count) def marks: Int = unwrap(count)

  def next(current: Option[Index], count: Count): Option[Index] =
    Option.when(count.marks > 0)(
      Index.at(
        current
          .filter(index => index.position >= 0 && index.position < count.marks)
          .fold(0)(index => (index.position + 1) % count.marks)
      )
    )
