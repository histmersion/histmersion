package com.histmersion.kernel.boundary.db

import com.augustnagro.magnum.DbCodec
import com.histmersion.kernel.{Newtype, Refusal}
import java.sql.{PreparedStatement, ResultSet, Types}
import java.util.UUID

object UuidArrayDb:
  given uuids: [T, C] => (lift: Newtype.Lift[T, UUID, C]) => DbCodec[Vector[T]] = Uuids(lift)

  final private class Uuids[T, C](lift: Newtype.Lift[T, UUID, C]) extends DbCodec[Vector[T]]:
    def queryRepr: String = "?"
    def cols: IArray[Int] = IArray(Types.ARRAY)

    def readSingle(row: ResultSet, position: Int): Vector[T] =
      readSingleOption(row, position).getOrElse(throw refused(row, position, "NULL where an array is required"))

    def readSingleOption(row: ResultSet, position: Int): Option[Vector[T]] =
      Option(row.getArray(position)).map { stored =>
        try
          stored.getArray match
            case elements: Array[AnyRef] => elements.toVector.map(element => parsed(row, position, element))
            case other                   => throw refused(row, position, s"${String.valueOf(other)} is not an array")
        finally stored.free()
      }

    def writeSingle(values: Vector[T], statement: PreparedStatement, position: Int): Unit =
      val elements: Array[AnyRef] = values.map(value => lift.raw(value): AnyRef).toArray
      statement.setArray(position, statement.getConnection.nn.createArrayOf("uuid", elements))

    private def parsed(row: ResultSet, position: Int, element: AnyRef | Null): T =
      element match
        case uuid: UUID => lift.parse(uuid).fold(refusal => throw StoredRefusal.at(row, position, refusal), identity)
        case _          => throw refused(row, position, "NULL or a non-uuid element in a uuid array")

    private def refused(row: ResultSet, position: Int, reason: String): StoredRefusal =
      StoredRefusal.at(row, position, Refusal[T](lift.typeName, Refusal.Reason(reason)))
