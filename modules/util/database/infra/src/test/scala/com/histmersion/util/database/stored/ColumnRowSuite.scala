package com.histmersion.util.database.stored

import com.histmersion.util.database.Schema
import munit.FunSuite

final class ColumnRowSuite extends FunSuite:
  private def row(table: String, tableType: String, column: String, nullable: String): ColumnRow =
    ColumnRow(
      table = Schema.Table.written(table),
      tableType = tableType,
      column = Schema.Column.written(column),
      dataType = Schema.DataType("text"),
      isNullable = nullable
    )

  test("rows ordered by table become one relation per table, its columns in their order"):
    val rows = List(
      row(table = "jobs", tableType = "BASE TABLE", column = "id", nullable = "NO"),
      row(table = "jobs", tableType = "BASE TABLE", column = "kind", nullable = "YES"),
      row(table = "source_view", tableType = "VIEW", column = "citekey", nullable = "YES")
    )
    assertEquals(
      ColumnRow.relations(rows),
      Vector(
        Schema.Relation(
          Schema.Table("jobs"),
          Schema.Kind.Table,
          Vector(
            Schema.Field(Schema.Column("id"), Schema.DataType("text"), Schema.Nullability.Required),
            Schema.Field(Schema.Column("kind"), Schema.DataType("text"), Schema.Nullability.Nullable)
          )
        ),
        Schema.Relation(
          Schema.Table("source_view"),
          Schema.Kind.View,
          Vector(Schema.Field(Schema.Column("citekey"), Schema.DataType("text"), Schema.Nullability.Nullable))
        )
      )
    )

  test("no rows are no relations"):
    assertEquals(ColumnRow.relations(Nil), Vector.empty)
