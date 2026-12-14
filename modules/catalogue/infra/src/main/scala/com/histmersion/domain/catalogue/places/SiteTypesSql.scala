package com.histmersion
package domain.catalogue.places

import domain.catalogue.places.refinement.SiteType
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given

import com.augustnagro.magnum.{sql, Frag}

private[catalogue] object SiteTypesSql:
  private def best(input: Frag, vocabulary: SiteType.Kind => Vector[String]): Frag =
    val clauses = SiteType.Kind.classifications.toVector
      .filter(t => vocabulary(t).nonEmpty)
      .map { kind =>
        val tokens = vocabulary(kind).map(SiteType.Token.lifted)
        val wire = SiteType.Token.lift.carried(kind.wire)
        sql"WHEN parsed.tokens && $tokens::text[] THEN $wire"
      }
      .foldLeft(sql"")((all, next) => sql"$all $next")
    sql"(SELECT CASE $clauses END FROM (SELECT $input AS tokens OFFSET 0) parsed)"

  def expr(p: Frag): Frag =
    val known = SiteType.Kind.classifications.toVector.map(t => SiteType.Token.lift.carried(t.wire))
    val stored = sql"CASE WHEN $p.site_type = ANY($known::text[]) THEN $p.site_type END"
    val types =
      sql"regexp_split_to_array(btrim(regexp_replace(lower($p.properties->>'feature_types'), '-[0-9]+\\s*(,|$$)', '\\1', 'g')), '\\s*,\\s*')"
    val pleiades = sql"CASE WHEN $p.properties->>'feature_types' IS NOT NULL THEN ${best(types, _.pleiades)} END"
    val code = sql"upper(btrim($p.properties->>'fcode'))"
    val geonames = sql"CASE WHEN $p.properties->>'fcode' IS NOT NULL THEN ${best(sql"ARRAY[$code]", _.geonames)} END"
    val settled = sql"CASE WHEN $code LIKE 'P.%' THEN ${SiteType.Token("settlement")} END"
    val classes =
      sql"ARRAY(SELECT btrim(x) FROM jsonb_array_elements_text(CASE WHEN jsonb_typeof($p.properties->'p31') = 'array' THEN $p.properties->'p31' ELSE '[]'::jsonb END) x)"
    val own = sql"CASE WHEN jsonb_typeof($p.properties->'p31') = 'array' THEN ${best(classes, _.wikidata)} END"
    val imported =
      sql"CASE WHEN $p.properties->>'class' IS NOT NULL THEN ${best(sql"ARRAY[btrim($p.properties->>'class')]", _.wikidata)} END"
    sql"CASE WHEN $p.kind IN ('site', 'feature') THEN coalesce($stored, $pleiades, $geonames, $settled, $own, $imported) END"
