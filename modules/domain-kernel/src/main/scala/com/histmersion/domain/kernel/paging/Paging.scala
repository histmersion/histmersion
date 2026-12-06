package com.histmersion.domain.kernel.paging

import com.histmersion.kernel.Newtype
import com.histmersion.kernel.verified.paging.Pages
import io.github.iltotore.iron.constraint.any.{Not, Pure}
import io.github.iltotore.iron.constraint.numeric.{Interval, Negative}

final case class Paging(size: Paging.Size, from: Paging.Offset)

object Paging:
  type Size = Size.T
  object Size extends Newtype[Int, Interval.Closed[1, 1000]]:
    def capped(size: Size, maximum: Size): Size = if unwrap(size) <= unwrap(maximum) then size else maximum

    extension (size: Size) def first[A](all: Vector[A]): Vector[A] = all.take(unwrap(size))
    private[paging] def rows(size: Size): BigInt = BigInt(unwrap(size))

  type Asked = Asked.T
  object Asked extends Newtype[Int, Pure]:
    def size(asked: Option[Asked], default: Size): Size =
      asked.fold(default)(limit => Size.lift.parsed(limit).getOrElse(if unwrap(limit) > 0 then Size(1000) else default))

  type Offset = Offset.T
  object Offset extends Newtype[Int, Not[Negative]]:
    extension (from: Offset) private[paging] def skipped[A](all: Vector[A]): Vector[A] = all.drop(unwrap(from))
    private[paging] def rows(from: Offset): BigInt = BigInt(unwrap(from))
    private[paging] def at(rows: Option[BigInt]): Option[Offset] =
      rows.filter(_.isValidInt).flatMap(found => refine(found.toInt).toOption)

  type Total = Total.T
  object Total extends Newtype[Int, Pure]:
    private[paging] def counted(all: Vector[?]): Total = carry(all.size)
    private[paging] def rows(total: Total): BigInt = BigInt(unwrap(total))

  def last(total: Total, size: Size): Offset =
    Offset.at(Some(Pages.last(total = Total.rows(total), size = Size.rows(size)))).getOrElse(Offset(0))

  final case class Paged[A](items: Vector[A], total: Total)

  def first(size: Size): Paging = Paging(size = size, from = Offset(0))

  extension (paging: Paging)
    def of[A](all: Vector[A]): Paged[A] = Paged(paging.size.first(paging.from.skipped(all)), Total.counted(all))
    def next(total: Total): Option[Paging] =
      val from = Offset.rows(paging.from)
      val size = Size.rows(paging.size)
      Offset
        .at(Option.when(Pages.follows(from = from, size = size, total = Total.rows(total)))(from + size))
        .map(following => Paging(size = paging.size, from = following))
