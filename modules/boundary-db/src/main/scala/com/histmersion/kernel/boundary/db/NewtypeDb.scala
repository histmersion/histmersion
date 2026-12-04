package com.histmersion.kernel.boundary.db

import com.augustnagro.magnum.DbCodec
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.sql.{PreparedStatement, ResultSet}
import scala.util.NotGiven

object NewtypeDb:
  given column: [T, A] => (lift: Newtype.Lift[T, A, Pure], base: DbCodec[A]) => DbCodec[T] =
    base.biMap(raw => lift.carry(raw), newtype => lift.raw(newtype))

  given checked
      : [T, A, C] => (lift: Newtype.Lift[T, A, C], base: DbCodec[A], constrained: NotGiven[C =:= Pure]) => DbCodec[T] =
    Checked(lift, base)

  final private class Checked[T, A, C](lift: Newtype.Lift[T, A, C], base: DbCodec[A]) extends DbCodec[T]:
    def queryRepr: String = base.queryRepr
    def cols: IArray[Int] = base.cols
    def readSingle(row: ResultSet, position: Int): T = parsed(row, position, base.readSingle(row, position))
    def readSingleOption(row: ResultSet, position: Int): Option[T] =
      base.readSingleOption(row, position).map(raw => parsed(row, position, raw))
    def writeSingle(value: T, statement: PreparedStatement, position: Int): Unit =
      base.writeSingle(lift.raw(value), statement, position)

    private def parsed(row: ResultSet, position: Int, raw: A): T =
      lift.parse(raw).fold(refusal => throw StoredRefusal.at(row, position, refusal), identity)
