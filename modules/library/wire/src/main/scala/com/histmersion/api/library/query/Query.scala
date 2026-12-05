package com.histmersion.api.library.query

import com.histmersion.api.kernel.Markdown
import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.kernel.boundary.text.Show.shown
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Query(
    columns: Vector[Query.Column],
    rows: Vector[Vector[Option[Query.Cell]]],
    rowCount: Query.Count,
    truncated: Query.Truncated,
    elapsedMs: Query.Millis
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Query:
  final case class Asked(sql: Sql) derives KindlingsJsonValueCodec, KindlingsSchema

  type Sql = Sql.T
  object Sql extends Newtype[String, Pure]

  type Column = Column.T
  object Column extends Newtype[String, Pure]

  type Cell = Cell.T
  object Cell extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  type Truncated = Truncated.T
  object Truncated extends Newtype[Boolean, Pure]:
    def truncated: Truncated = Truncated(true)
    def complete: Truncated = Truncated(false)

    extension (truncated: Truncated) private[query] def cut: Boolean = unwrap(truncated)

  type Millis = Millis.T
  object Millis extends Newtype[Long, Pure]

  final case class Tables(tables: Vector[Table]) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Table(name: Table.Name, kind: Table.Kind, columns: Vector[Field])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Table:
    type Name = Name.T
    object Name extends Newtype[String, Pure]

    type Kind = Kind.T
    object Kind extends Newtype[String, Pure]:
      def table: Kind = Kind("table")
      def view: Kind = Kind("view")

  final case class Field(name: Field.Name, dataType: Field.DataType, nullable: Field.Nullable)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Field:
    type Name = Name.T
    object Name extends Newtype[String, Pure]

    type DataType = DataType.T
    object DataType extends Newtype[String, Pure]

    type Nullable = Nullable.T
    object Nullable extends Newtype[Boolean, Pure]:
      def nullable: Nullable = Nullable(true)
      def required: Nullable = Nullable(false)

  def markdown(answer: Query): Markdown =
    val cut = if answer.truncated.cut then " (truncated by the row cap)" else ""
    val head = s"### ${answer.rowCount.shown} row(s)$cut · ${answer.elapsedMs.shown} ms"
    Markdown.lines(
      Vector(
        if answer.rows.isEmpty then s"$head\n\n_no rows_" else s"$head\n\n${table(answer.columns, answer.rows)}"
      )
    )

  def markdown(tables: Tables): Markdown =
    if tables.tables.isEmpty then Markdown.lines(Vector("_(no tables)_"))
    else
      val rows = tables.tables.map { table =>
        val fields = table.columns.map(field => s"${field.name.shown} ${field.dataType.shown}").mkString(", ")
        s"- **${table.name.shown}** (${table.kind.shown}) — $fields"
      }
      Markdown.lines(Vector(s"### ${tables.tables.size.toString} table(s)\n\n${rows.mkString("\n")}"))

  private def table(columns: Vector[Column], rows: Vector[Vector[Option[Cell]]]): String =
    if columns.isEmpty then "_(no columns)_"
    else
      val header = columns.map(_.shown.replace("|", "\\|")).mkString("| ", " | ", " |")
      val rule = columns.map(_ => "---").mkString("|", "|", "|")
      val body =
        rows.map(row => columns.indices.map(index => cell(row.lift(index).flatten)).mkString("| ", " | ", " |"))
      (Vector(header, rule) ++ body).mkString("\n")

  private def cell(value: Option[Cell]): String =
    value.fold("NULL")(_.shown).replace("|", "\\|").linesIterator.mkString(" ").trim
