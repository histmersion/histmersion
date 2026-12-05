package com.histmersion.util.database

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

object Schema:
  type Version = Version.T
  object Version extends Newtype[String, Pure]:
    private[database] def written(text: String): Version = carry(text)

  type Table = Table.T
  object Table extends Newtype[String, Pure]:
    private[database] def written(text: String): Table = carry(text)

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
