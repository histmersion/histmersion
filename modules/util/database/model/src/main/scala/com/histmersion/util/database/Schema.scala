package com.histmersion
package util.database

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

object Schema:
  type DeadRows = DeadRows.T
  object DeadRows extends Newtype[Long, Pure]

  type Bytes = Bytes.T
  object Bytes extends Newtype[Long, Pure]:
    def total(sizes: Vector[Bytes]): Bytes = carry(sizes.foldLeft(0L)((sum, size) => sum + unwrap(size)))

  final case class Statistics(deadRows: DeadRows, bytes: Bytes) derives CanEqual

  type Version = Version.T
  object Version extends Newtype[String, Pure]:
    private[database] def written(text: String): Version = carry(text)
    private[database] def text(version: Version): String = unwrap(version)

  type Table = Table.T
  object Table extends Newtype[String, Pure]:
    private[database] def written(text: String): Table = carry(text)
    def excludedRows(table: Table): PgTarget.Argument =
      PgTarget.Argument.of(s"--exclude-table-data=public.${unwrap(table)}")

    private[database] def vacuum(table: Table, analyze: Analyze): String =
      val qualified = "public.\"" + unwrap(table).replace("\"", "\"\"") + "\""
      analyze match
        case Analyze.Refresh => s"VACUUM (ANALYZE) $qualified"
        case Analyze.Keep    => s"VACUUM $qualified"

  enum Analyze derives CanEqual:
    case Refresh, Keep

  type Column = Column.T
  object Column extends Newtype[String, Pure]:
    private[database] def written(text: String): Column = carry(text)

  type DataType = DataType.T
  object DataType extends Newtype[String, Pure]:
    private[database] def written(text: String): DataType = carry(text)

  enum Kind derives CanEqual:
    case Table, View

  enum Nullability derives CanEqual:
    case Nullable, Required

  final case class Field(name: Column, dataType: DataType, nullability: Nullability)

  final case class Relation(name: Table, kind: Kind, fields: Vector[Field])
