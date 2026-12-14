package com.histmersion
package domain.catalogue.places

import domain.kernel.database.WriteTx
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.{rows, written}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final private[histmersion] class PostgresPictureCategories extends PictureCategoryService.Repository:
  def add(category: PictureCategoryService.Category)(using WriteTx): Either[Problems, PictureCategoryService.Change] =
    for
      found <- sql"SELECT id FROM places WHERE id = ${category.place} ORDER BY id COLLATE \"C\" FOR UPDATE"
        .query[Place.Id]
        .rows
      _ <- found.headOption.toRight(NonEmptyVector.one(Place.Problem.Missing(category.place)))
      inserted = sql"""INSERT INTO place_links (place_id, scheme, external_id, relation, import_source, import_ref)
        VALUES (${category.place}, 'commons', ${category.name}, 'see_also', 'media:wikidata', ${category.qid})
        ON CONFLICT (place_id, scheme, external_id) DO NOTHING""".update.written
    yield if inserted == 1 then PictureCategoryService.Change.Added else PictureCategoryService.Change.Existing
