package com.histmersion.domain.kernel.page

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.{Not, Pure}
import io.github.iltotore.iron.constraint.numeric.{Interval, Negative}

final case class Page(size: Page.Size, from: Page.Offset)

object Page:
  type Size = Size.T
  object Size extends Newtype[Int, Interval.Closed[1, 1000]]:
    extension (size: Size) def first[A](all: Vector[A]): Vector[A] = all.take(unwrap(size))

  type Offset = Offset.T
  object Offset extends Newtype[Int, Not[Negative]]:
    extension (from: Offset) private[page] def skipped[A](all: Vector[A]): Vector[A] = all.drop(unwrap(from))

  type Total = Total.T
  object Total extends Newtype[Int, Pure]:
    private[page] def counted(all: Vector[?]): Total = carry(all.size)

  final case class Of[A](items: Vector[A], total: Total)

  def first(size: Size): Page = Page(size = size, from = Offset(0))

  extension (page: Page)
    def of[A](all: Vector[A]): Of[A] = Of(page.size.first(page.from.skipped(all)), Total.counted(all))
