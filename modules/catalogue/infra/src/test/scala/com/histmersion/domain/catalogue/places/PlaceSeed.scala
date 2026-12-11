package com.histmersion
package domain.catalogue.places

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.written
import util.database.stored.StoredCreator

import com.augustnagro.magnum.sql

object PlaceSeed:
  def written(catalogue: CatalogueState)(using WriteTx): Int =
    catalogue.places.values.toVector.map(inserted).sum +
      catalogue.renamed.toVector.map((former, current) => alias(former = former, current = current)).sum +
      catalogue.scopeRelations.map(related).sum + catalogue.names.map(named).sum

  private def named(name: Place.Name)(using WriteTx): Int =
    sql"INSERT INTO place_names (place_id, name) VALUES (${name.placeId}, ${name.name})".update.written

  private def inserted(place: Place)(using WriteTx): Int =
    val importSource = place.provenance match
      case Place.Provenance.Curated  => None
      case Place.Provenance.Imported => Some("wikidata")
    sql"""INSERT INTO places (id, label, kind, import_source, properties, period, creator)
          VALUES (${place.id}, ${place.label}, ${place.kind}, $importSource, ${place.properties}::jsonb,
                  int8range(${place.period.start}::bigint, ${place.period.end}::bigint, '[]'),
                  ${StoredCreator.written(Creator.Unknown(None))}::jsonb)""".update.written

  private def alias(former: Place.Id, current: Place.Id)(using WriteTx): Int =
    sql"INSERT INTO place_aliases (alias, place_id) VALUES ($former, $current)".update.written

  private def related(relation: Place.ScopeRelation)(using WriteTx): Int =
    sql"""INSERT INTO place_relations (child_id, parent_id, period)
          VALUES (${relation.child}, ${relation.parent},
                  int8range(${relation.span.start}::bigint, ${relation.span.end}::bigint, '[]'))""".update.written
