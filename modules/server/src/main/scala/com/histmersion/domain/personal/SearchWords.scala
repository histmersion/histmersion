package com.histmersion
package domain.personal

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final private[personal] case class SearchWords(words: List[SearchWords.Words]):
  def isEmpty: Boolean = words.isEmpty

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def matches(texts: String*): Boolean =
    val all = texts.mkString(" ").toLowerCase(java.util.Locale.ROOT)
    words.forall(w => all.contains(w.value))

private[personal] object SearchWords:
  type Query = Query.T
  object Query extends Newtype[String, Pure]

  type Words = Words.T
  object Words extends Newtype[String, Pure]

  val Everything: SearchWords = SearchWords(Nil)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def of(q: Option[Query]): SearchWords =
    SearchWords(
      q.toList
        .flatMap(_.value.toLowerCase(java.util.Locale.ROOT).split("\\s+").toList)
        .map(_.trim)
        .filter(_.nonEmpty)
        .map(Words(_))
    )
