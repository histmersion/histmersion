package com.histmersion.domain.catalogue.places

import com.augustnagro.magnum.sql
import com.histmersion.domain.catalogue.CatalogueState
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.WriteTx
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.Sql.written
import com.histmersion.util.database.stored.StoredCreator

object PlaceSeed:
  def written(catalogue: CatalogueState)(using WriteTx): Int =
    catalogue.places.values.toVector.map(place => inserted(catalogue, place)).sum +
      catalogue.renamed.toVector.map((former, current) => alias(former = former, current = current)).sum +
      catalogue.relations.map(related).sum +
      catalogue.names.toVector.flatMap((place, names) => names.map(name => named(place, name))).sum

  private def named(place: Place.Id, name: Place.Name)(using WriteTx): Int =
    sql"INSERT INTO place_names (place_id, name) VALUES ($place, $name)".update.written

  private def inserted(catalogue: CatalogueState, place: Place)(using WriteTx): Int =
    val importSource = place.provenance match
      case Place.Provenance.Curated  => None
      case Place.Provenance.Imported => Some("wikidata")
    val contested = catalogue.contested.contains(place.id)
    val withdrawn = catalogue.withdrawn.contains(place.id)
    val properties = s"""{"contested": ${contested.toString}, "withdrawn": ${withdrawn.toString}}"""
    val kind = catalogue.kinds.getOrElse(place.id, Place.Kind.region)
    val span = catalogue.spans.getOrElse(place.id, Place.Span.open)
    sql"""INSERT INTO places (id, label, kind, import_source, creator, properties, period)
          VALUES (${place.id}, ${place.label}, $kind, $importSource,
                  ${StoredCreator.written(Creator.Unknown(None))}::jsonb, $properties::jsonb,
                  int8range(${span.start}::bigint, ${span.end}::bigint, '[]'))""".update.written

  private def alias(former: Place.Id, current: Place.Id)(using WriteTx): Int =
    sql"INSERT INTO place_aliases (alias, place_id) VALUES ($former, $current)".update.written

  private def related(relation: Place.Relation)(using WriteTx): Int =
    sql"""INSERT INTO place_relations (child_id, parent_id, period)
          VALUES (${relation.child}, ${relation.parent},
                  int8range(${relation.span.start}::bigint, ${relation.span.end}::bigint, '[]'))""".update.written
