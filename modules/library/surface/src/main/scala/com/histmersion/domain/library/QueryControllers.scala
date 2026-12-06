package com.histmersion.domain.library

import com.histmersion.api.library.query.Query
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.query.QueryService
import com.histmersion.util.database.{Schema, Statement}

final class QueryControllers(query: QueryService):
  def run(asked: Query.Asked): Either[Problems, Query] =
    query
      .run(Statement.Asked.lift.carried(asked.sql))
      .map(answered =>
        Query(
          columns = answered.result.columns.map(Query.Column.lift.carried(_)),
          rows = answered.result.rows.map(_.map(_.map(Query.Cell.lift.carried(_)))),
          rowCount = Query.Count.lift.carried(answered.count),
          truncated = answered.result.completeness match
            case Statement.Completeness.Truncated => Query.Truncated.truncated
            case Statement.Completeness.Complete  => Query.Truncated.complete
          ,
          elapsedMs = Query.Millis.lift.carried(answered.elapsed)
        )
      )

  def tables: Either[Problems, Query.Tables] =
    query.relations.map(relations =>
      Query.Tables(
        relations.map(relation =>
          Query.Table(
            name = Query.Table.Name.lift.carried(relation.name),
            kind = relation.kind match
              case Schema.Kind.Table => Query.Table.Kind.table
              case Schema.Kind.View  => Query.Table.Kind.view
            ,
            columns = relation.fields.map(field =>
              Query.Field(
                name = Query.Field.Name.lift.carried(field.name),
                dataType = Query.Field.DataType.lift.carried(field.dataType),
                nullable = field.nullability match
                  case Schema.Nullability.Nullable => Query.Field.Nullable.nullable
                  case Schema.Nullability.Required => Query.Field.Nullable.required
              )
            )
          )
        )
      )
    )
