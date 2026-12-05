package com.histmersion.util.database.stored

import com.augustnagro.magnum.DbCodec
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.Schema
import java.util.Locale
import scala.annotation.tailrec

final case class ColumnRow(
    table: Schema.Table,
    tableType: String,
    column: Schema.Column,
    dataType: Schema.DataType,
    isNullable: String
) derives DbCodec:
  def field: Schema.Field =
    Schema.Field(
      name = column,
      dataType = dataType,
      nullability =
        if isNullable.toUpperCase(Locale.ROOT) == "YES" then Schema.Nullability.Nullable
        else Schema.Nullability.Required
    )

  def kind: Schema.Kind = if tableType.toUpperCase(Locale.ROOT) == "VIEW" then Schema.Kind.View else Schema.Kind.Table

object ColumnRow:
  def relations(ordered: List[ColumnRow]): Vector[Schema.Relation] = grouped(ordered, Vector.empty)

  @tailrec private def grouped(rest: List[ColumnRow], done: Vector[Schema.Relation]): Vector[Schema.Relation] =
    rest match
      case Nil        => done
      case first :: _ =>
        val (own, others) = rest.span(_.table == first.table)
        grouped(
          others,
          done :+ Schema.Relation(name = first.table, kind = first.kind, fields = own.toVector.map(_.field))
        )
