package com.histmersion
package domain.library.search

import com.histmersion.util.database.given
import com.histmersion.util.database.joined
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.domain.library.Citekey
import com.augustnagro.magnum.{sql, Frag}
import com.histmersion.util.database.NewtypeColumns.given
import com.histmersion.lint.{tolerated, LintRule}

object Search:
  type Query = Query.T
  object Query extends Newtype[String, Pure]
  type SnippetWords = SnippetWords.T
  object SnippetWords extends Newtype[Int, Pure]

  @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
  type FtsPredicateQ = Query
  val FtsPredicateQ: Query.type = Query
  @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
  type RankExprQ = Query
  val RankExprQ: Query.type = Query
  @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
  type BestChunkJoinQ = Query
  val BestChunkJoinQ: Query.type = Query
  @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
  type BestChunkCteQ = Query
  val BestChunkCteQ: Query.type = Query
  @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
  type RankExprCteQ = Query
  val RankExprCteQ: Query.type = Query
  @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
  type SnippetsQueryQ = Query
  val SnippetsQueryQ: Query.type = Query

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def tsQuery(q: Query): Frag = sql"websearch_to_tsquery('english', $q)"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def ftsPredicate(q: FtsPredicateQ, alias: Frag = sql"s"): Frag =
    sql"($alias.tsv @@ ${tsQuery(q)} OR EXISTS (SELECT 1 FROM source_chunks fts_p WHERE fts_p.citekey = $alias.citekey AND fts_p.tsv @@ ${tsQuery(q)}))"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def rankExpr(q: RankExprQ, alias: Frag = sql"s"): Frag =
    sql"(ts_rank_cd($alias.tsv, ${tsQuery(q)}) + coalesce((SELECT max(ts_rank_cd(fts_r.tsv, ${tsQuery(q)})) FROM source_chunks fts_r WHERE fts_r.citekey = $alias.citekey AND fts_r.tsv @@ ${tsQuery(q)}), 0))"

  val BoilerplateHeading: Frag = sql"references|bibliography|notes|index|acknowledg"

  private val Boilerplate = BoilerplateHeading

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def bestChunkJoin(q: BestChunkJoinQ, maxWords: SnippetWords, alias: Frag = sql"s"): Frag =
    val maxW = math.max(2, maxWords.value)
    val minW = math.max(1, math.min(8, maxW - 1))
    val opts = s"MaxFragments=1, MaxWords=$maxW, MinWords=$minW, StartSel=**, StopSel=**, HighlightAll=false"
    sql"LEFT JOIN LATERAL (SELECT fts_b.heading AS heading, ts_headline('english', fts_b.body, ${tsQuery(q)}, $opts) AS snippet FROM source_chunks fts_b WHERE fts_b.citekey = $alias.citekey AND fts_b.tsv @@ ${tsQuery(q)} ORDER BY CASE WHEN fts_b.heading ~* '$Boilerplate' THEN ts_rank_cd(fts_b.tsv, ${tsQuery(q)}) * 0.001 ELSE ts_rank_cd(fts_b.tsv, ${tsQuery(q)}) END DESC, fts_b.ord LIMIT 1) fts ON true"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def bestChunkCte(q: BestChunkCteQ): Frag =
    sql"WITH fts_m AS MATERIALIZED (SELECT citekey, ord, heading, ts_rank_cd(tsv, ${tsQuery(q)}) AS r FROM source_chunks WHERE tsv @@ ${tsQuery(q)}), best_chunks AS (SELECT DISTINCT ON (citekey) citekey, r AS rank FROM fts_m ORDER BY citekey, CASE WHEN heading ~* '$Boilerplate' THEN r * 0.001 ELSE r END DESC, ord) "

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def rankExprCte(q: RankExprCteQ, alias: Frag = sql"s"): Frag =
    sql"(ts_rank_cd($alias.tsv, ${tsQuery(q)}) + coalesce(bc.rank, 0))"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def snippetsQuery(q: SnippetsQueryQ, maxWords: SnippetWords, citekeys: List[Citekey]): Frag =
    if citekeys.isEmpty then return sql"SELECT NULL::text, NULL::text, NULL::text WHERE FALSE"
    val maxW = math.max(2, maxWords.value)
    val minW = math.max(1, math.min(8, maxW - 1))
    val opts = s"MaxFragments=1, MaxWords=$maxW, MinWords=$minW, StartSel=**, StopSel=**, HighlightAll=false"
    val keys = citekeys.map(c => sql"$c").joined(sql", ")
    val inner =
      sql"SELECT DISTINCT ON (citekey) citekey, ord FROM source_chunks WHERE citekey IN ($keys) AND tsv @@ ${tsQuery(q)} ORDER BY citekey, CASE WHEN heading ~* '$Boilerplate' THEN ts_rank_cd(tsv, ${tsQuery(q)}) * 0.001 ELSE ts_rank_cd(tsv, ${tsQuery(q)}) END DESC, ord"
    sql"SELECT sc.citekey, sc.heading, ts_headline('english', sc.body, ${tsQuery(q)}, $opts) AS snippet FROM source_chunks sc INNER JOIN ($inner) best ON best.citekey = sc.citekey AND best.ord = sc.ord"
