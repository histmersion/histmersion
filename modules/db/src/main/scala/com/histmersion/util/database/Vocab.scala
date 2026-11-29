package com.histmersion
package util.database
import com.augustnagro.magnum.*

import java.sql.{PreparedStatement, ResultSet, Types}
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}

@atBoundary(BoundaryKind.Sql, "reads and writes vocabularies as their wire strings in columns")
object Vocab:

  def codec[E](parse: WireEnumValues.Wire => Option[E], wire: E => WireEnumValues.Wire, unknown: E): DbCodec[E] =
    new DbCodec[E]:
      val cols: IArray[Int] = IArray(Types.VARCHAR)
      def queryRepr: String = "?"
      def readSingle(rs: ResultSet, pos: Int): E = readSingleOption(rs, pos).getOrElse(unknown)
      def readSingleOption(rs: ResultSet, pos: Int): Option[E] =
        Option(rs.getString(pos)).map(v => parse(WireEnumValues.Wire(v.trim)).getOrElse(unknown))
      @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
      def writeSingle(e: E, ps: PreparedStatement, pos: Int): Unit = ps.setString(pos, wire(e).value)
