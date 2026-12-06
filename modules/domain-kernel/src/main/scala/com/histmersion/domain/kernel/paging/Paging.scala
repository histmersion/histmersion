package com.histmersion.domain.kernel.paging

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.{Not, Pure}
import io.github.iltotore.iron.constraint.numeric.{Interval, Negative}

final case class Paging(size: Paging.Size, from: Paging.Offset)

object Paging:
  type Size = Size.T
  object Size extends Newtype[Int, Interval.Closed[1, 1000]]:
    def capped(size: Size, maximum: Size): Size = if unwrap(size) <= unwrap(maximum) then size else maximum

    extension (size: Size) def first[A](all: Vector[A]): Vector[A] = all.take(unwrap(size))

  type Asked = Asked.T
  object Asked extends Newtype[Int, Pure]:
    def size(asked: Option[Asked], default: Size): Size =
      asked.fold(default)(limit => Size.lift.parsed(limit).getOrElse(if unwrap(limit) > 0 then Size(1000) else default))

  type Offset = Offset.T
  object Offset extends Newtype[Int, Not[Negative]]:
    extension (from: Offset) private[paging] def skipped[A](all: Vector[A]): Vector[A] = all.drop(unwrap(from))

  type Total = Total.T
  object Total extends Newtype[Int, Pure]:
    private[paging] def counted(all: Vector[?]): Total = carry(all.size)

  final case class Paged[A](items: Vector[A], total: Total)

  def first(size: Size): Paging = Paging(size = size, from = Offset(0))

  extension (paging: Paging)
    def of[A](all: Vector[A]): Paged[A] = Paged(paging.size.first(paging.from.skipped(all)), Total.counted(all))
