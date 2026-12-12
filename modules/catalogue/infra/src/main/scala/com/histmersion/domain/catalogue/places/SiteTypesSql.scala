package com.histmersion
package domain.catalogue.places

import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given

import com.augustnagro.magnum.{sql, Frag}

private[catalogue] object SiteTypesSql:
  private def best(input: Frag, vocabulary: SiteType => Vector[String]): Frag =
    val clauses = SiteType.values.toVector
      .filter(t => vocabulary(t).nonEmpty)
      .map { kind =>
        val tokens = vocabulary(kind).map(SiteType.Token.lifted)
        val wire = SiteType.Token.lifted(kind.wire)
        sql"WHEN $input && $tokens::text[] THEN $wire"
      }
      .foldLeft(sql"")((all, next) => sql"$all $next")
    sql"CASE $clauses END"

  def expr(p: Frag): Frag =
    val known = SiteType.values.toVector.map(t => SiteType.Token.lifted(t.wire))
    val stored = sql"CASE WHEN $p.site_type = ANY($known::text[]) THEN $p.site_type END"
    val types =
      sql"regexp_split_to_array(btrim(regexp_replace(lower($p.properties->>'feature_types'), '-[0-9]+\\s*(,|$$)', '\\1', 'g')), '\\s*,\\s*')"
    val pleiades = best(types, _.pleiades)
    val code = sql"upper(btrim($p.properties->>'fcode'))"
    val geonames = best(sql"ARRAY[$code]", _.geonames)
    val settled = sql"CASE WHEN $code LIKE 'P.%' THEN ${SiteType.Token("settlement")} END"
    val classes =
      sql"ARRAY(SELECT btrim(x) FROM jsonb_array_elements_text(CASE WHEN jsonb_typeof($p.properties->'p31') = 'array' THEN $p.properties->'p31' ELSE '[]'::jsonb END) x)"
    val own = best(classes, _.wikidata)
    val imported = best(sql"ARRAY[btrim($p.properties->>'class')]", _.wikidata)
    sql"CASE WHEN $p.kind IN (${Place.Kind("site")}, ${Place.Kind("feature")}) THEN coalesce($stored, $pleiades, $geonames, $settled, $own, $imported) END"
