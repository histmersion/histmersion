package com.histmersion
package util.database

import domain.kernel.database.ReadTx
import kernel.boundary.db.Binary
import kernel.boundary.db.BinaryDb.given
import util.database.Sql.rows

import com.augustnagro.magnum.{sql, DbCodec}
import munit.FunSuite

final class BinaryDbRoundTripSuite extends FunSuite:
  test("immutable bytes round trip through a bound bytea, including empty and absent values"):
    TestDatabase.scratch("binary_codec", start = TestDatabase.Start.Empty) { settings =>
      TestDatabase.opened(settings, Instance.Holder("binary-codec-suite")) { database =>
        Vector(Vector.empty[Byte], (-128 to 127).map(_.toByte).toVector).foreach { expected =>
          val source = expected.toArray
          val value = Binary.from(source.iterator)
          val result = database.transactor.read { (transaction: ReadTx) ?=>
            val statement = Connected.of(transaction).connection.prepareStatement("SELECT ?::bytea").nn
            try
              val codec = summon[DbCodec[Binary]]
              codec.writeSingle(value, statement, 1)
              if source.nonEmpty then source(0) = 42
              val row = statement.executeQuery().nn
              try
                assert(row.next())
                Right(Vector(codec.readSingle(row, 1)))
              finally row.close()
            finally statement.close()
          }
          assertEquals(result, Right(Vector(value)))
          assertEquals(result.map(_.map(Binary.vector)), Right(Vector(expected)))
          val present = Some(value)
          assertEquals(
            database.transactor.read(sql"SELECT $present::bytea".query[Option[Binary]].rows),
            Right(Vector(present))
          )
        }
        val absent = Option.empty[Binary]
        assertEquals(
          database.transactor.read(sql"SELECT $absent::bytea".query[Option[Binary]].rows),
          Right(Vector(None))
        )
      }
    }
