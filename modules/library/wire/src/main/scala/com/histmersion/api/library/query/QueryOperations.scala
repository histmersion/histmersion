package com.histmersion
package api.library.query

import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Projection,
  Rendered,
  Requires,
  Surfaces
}

sealed trait QueryOperations[I, O]

object QueryOperations extends Catalogue[QueryOperations], Rendered[QueryOperations]:
  def markdown[I, O](declared: QueryOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Run    => Query.markdown(answer)
    case Schema => Query.markdown(answer)

  case object Run extends QueryOperations[Query.Asked, Query] with Requires[Permission.LibraryRead]
  case object Schema extends QueryOperations[Unit, Query.Tables] with Requires[Permission.LibraryRead]

  def operations: Vector[Catalogue.Declared[QueryOperations, ?, ?]] =
    val run: Catalogue.Declared[QueryOperations, ?, ?] = declare(Run)
    val schema: Catalogue.Declared[QueryOperations, ?, ?] = declare(Schema)
    Vector(run, schema)

  override def projection[I, O](declared: QueryOperations[I, O]): Option[Projection] = declared match
    case Run =>
      Some(
        Projection(
          argument = Some(Command.Parameter.Name("sql")),
          argumentPresence = Command.Parameter.Presence.Optional,
          fields = Vector(
            Projection.Field(
              Command.Parameter.Name("file"),
              Vector(Command.Parameter.Name("sql")),
              Projection.Encoding.TextFile
            )
          ),
          confirmation = None,
          job = None
        )
      )
    case Schema => None

  override def guidance[I, O](declared: QueryOperations[I, O]): Option[Operation.Guidance] = declared match
    case Run =>
      Some(
        Operation.Guidance(
          "Run ONE read-only SQL statement against the Histmersion Postgres/PostGIS store and get columns + rows " +
            "back as a Markdown table. Use it for the questions `search`/`facets`/`histogram` cannot express — " +
            "cross-tabulations, counts by two dimensions, set differences. The statement runs in a READ ONLY " +
            "transaction under a role that can only read, with a statement timeout and caps on rows and cell " +
            "length, so INSERT/UPDATE/DELETE/CREATE/DROP are refused by Postgres itself; SELECT or WITH only, one " +
            "statement. Deep time is an int8range of SIGNED years (BCE negative) — read the inclusive upper bound " +
            "as `upper(period) - 1`. Geometry is PostGIS; use ST_X/ST_Y/ST_AsText. Call `schema` for the tables " +
            "and their columns."
        )
      )
    case Schema =>
      Some(
        Operation.Guidance(
          "List the tables, columns and types that `query` can read (from the live information_schema). Use to " +
            "check column names before writing SQL — not for searching the corpus."
        )
      )

  def operation[I, O](declared: QueryOperations[I, O]): Operation[I, O] = declared match
    case Run =>
      Operation(
        id = Operation.Id("query"),
        summary = Operation.Summary("the rows one read-only SQL statement answers"),
        surfaces = Surfaces.All,
        exchange =
          Exchange.post(Input.body(Operation.json[Query.Asked]).at("api", "query"), Output.body(Operation.json[Query]))
      )
    case Schema =>
      Operation(
        id = Operation.Id("schema"),
        summary = Operation.Summary("the tables and views a query may read, with their columns"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(Input.empty.at("api", "schema", "tables"), Output.body(Operation.json[Query.Tables]))
      )
