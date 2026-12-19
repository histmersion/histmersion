package com.histmersion.kernel.boundary.db

import com.histmersion.domain.kernel.time.Year
import com.histmersion.kernel.Refusal
import java.sql.ResultSet

final class StoredRefusal private[db] (
    val table: String,
    val column: String,
    val refusal: Refusal[?],
    val historical: Boolean
) extends RuntimeException(s"$table.$column holds a value ${refusal.newtype.text} refuses", null, false, false)

object StoredRefusal:
  def at(row: ResultSet, position: Int, refusal: Refusal[?]): StoredRefusal =
    located(row, position, refusal, historical = refusal.newtype.text == Year.lift.typeName.text)

  def historicalAt(row: ResultSet, position: Int, refusal: Refusal[?]): StoredRefusal =
    located(row, position, refusal, historical = true)

  private def located(row: ResultSet, position: Int, refusal: Refusal[?], historical: Boolean): StoredRefusal =
    val described = row.getMetaData.nn
    StoredRefusal(
      table = Option(described.getTableName(position)).filter(_.nonEmpty).getOrElse("a computed value"),
      column = Option(described.getColumnName(position)).getOrElse(position.toString),
      refusal = refusal,
      historical = historical
    )

  def within(failure: Throwable): Option[StoredRefusal] =
    failure match
      case refused: StoredRefusal => Some(refused)
      case other                  => Option(other.getCause).flatMap(within)
