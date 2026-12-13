package com.histmersion
package kernel.boundary.db

import kernel.boundary.db.BinaryDb.given

import com.augustnagro.magnum.DbCodec
import munit.FunSuite

import java.sql.{ResultSet, SQLException, Types}
import javax.sql.rowset.{RowSetMetaDataImpl, RowSetProvider}

final class BinaryDbSuite extends FunSuite:
  private val codec = summon[DbCodec[Binary]]

  private def read[A](bytes: Option[Array[Byte]])(use: ResultSet => A): A =
    val row = RowSetProvider.newFactory().nn.createCachedRowSet().nn
    val metadata = RowSetMetaDataImpl()
    metadata.setColumnCount(1)
    metadata.setColumnType(1, Types.BINARY)
    row.setMetaData(metadata)
    try
      row.moveToInsertRow()
      bytes match
        case None          => row.updateNull(1)
        case Some(present) => row.updateBytes(1, present)
      row.insertRow()
      row.moveToCurrentRow()
      row.beforeFirst()
      assert(row.next())
      use(row)
    finally row.close()

  test("bytea is one binary argument"):
    assertEquals(codec.queryRepr, "?")
    assertEquals(codec.cols.toVector, Vector(Types.BINARY))

  test("reading copies all byte values out of the row"):
    val expected = (-128 to 127).map(_.toByte).toVector
    val source = expected.toArray
    val copied = read(Some(source))(codec.readSingle(_, 1))
    source(0) = 42
    assertEquals(Binary.vector(copied), expected)

  test("an empty bytea is a present empty value"):
    read(Some(Array.emptyByteArray)) { row =>
      assertEquals(codec.readSingle(row, 1), Binary.from(Vector.empty))
      assertEquals(codec.readSingleOption(row, 1), Some(Binary.from(Vector.empty)))
    }

  test("SQL NULL stays absent and is refused for a required value"):
    read(None) { row =>
      assertEquals(codec.readSingleOption(row, 1), None)
      intercept[SQLException](codec.readSingle(row, 1))
    }
