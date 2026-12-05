package com.histmersion.util.database

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.kernel.boundary.faults.Faults
import java.sql.{Connection, ResultSet}
import javax.sql.DataSource
import scala.annotation.tailrec

final class ReadOnlyStatements(source: DataSource, limits: Statement.Limits):
  def run(statement: Statement): Either[Problems, Statement.Result] =
    try
      val connection = source.getConnection
      try
        connection.setAutoCommit(false)
        try answered(connection, statement)
        finally connection.rollback()
      finally connection.close()
    catch case Faults.Caught(fault) => Left(NonEmptyVector.one(Statement.Problem.Failed(fault)))

  private def answered(connection: Connection, statement: Statement): Either[Problems, Statement.Result] =
    val control = connection.createStatement()
    try
      control.execute("SET TRANSACTION READ ONLY")
      control.execute(s"SET LOCAL statement_timeout = ${Statement.Timeout.millis(limits.timeout)}")
    finally control.close()
    val asked = connection.createStatement()
    try
      asked.setMaxRows(Statement.Rows.count(limits.rows) + 1)
      if asked.execute(Statement.text(statement)) then Right(read(asked.getResultSet))
      else Right(Statement.Result(Vector.empty, Vector.empty, Statement.Completeness.Complete))
    finally asked.close()

  private def read(rows: ResultSet): Statement.Result =
    val described = rows.getMetaData
    val columns = (1 to described.getColumnCount).toVector.map(index => described.getColumnLabel(index))
    val wanted = Statement.Rows.count(limits.rows)
    val kept = collected(rows, width = columns.length, wanted = wanted, Vector.empty)
    Statement.Result(
      columns.map(Statement.Column.of),
      kept.take(wanted),
      if kept.length > wanted then Statement.Completeness.Truncated else Statement.Completeness.Complete
    )

  @tailrec private def collected(
      rows: ResultSet,
      width: Int,
      wanted: Int,
      found: Vector[Vector[Option[Statement.Cell]]]
  ): Vector[Vector[Option[Statement.Cell]]] =
    if found.length > wanted || !rows.next() then found
    else collected(rows, width = width, wanted = wanted, found :+ (1 to width).toVector.map(index => cell(rows, index)))

  private def cell(rows: ResultSet, index: Int): Option[Statement.Cell] =
    val most = Statement.CellChars.count(limits.cellChars)
    Option(rows.getString(index)).map(text =>
      Statement.Cell.of(
        if text.length > most then s"${text.take(most)}… (+${text.length - most} chars)" else text
      )
    )
