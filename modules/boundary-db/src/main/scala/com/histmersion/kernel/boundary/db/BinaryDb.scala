package com.histmersion
package kernel.boundary.db

import com.augustnagro.magnum.DbCodec

import java.sql.{PreparedStatement, ResultSet, SQLException, Types}

object BinaryDb:
  given bytes: DbCodec[Binary]:
    def queryRepr: String = "?"
    def cols: IArray[Int] = IArray(Types.BINARY)

    def readSingle(row: ResultSet, position: Int): Binary =
      readSingleOption(row, position).getOrElse(throw SQLException("NULL where binary bytes are required"))

    def readSingleOption(row: ResultSet, position: Int): Option[Binary] =
      Option(row.getBytes(position)).map(bytes => Binary.from(bytes.iterator))

    def writeSingle(bytes: Binary, statement: PreparedStatement, position: Int): Unit =
      statement.setBytes(position, Binary.lift.raw(bytes).toArray)
