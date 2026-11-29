package com.histmersion
package fixture

import io.github.iltotore.iron.constraint.any.Pure

object Noun:
  type Singular = Singular.T
  object Singular extends Newtype[String, Pure]
  type Plural = Plural.T
  object Plural extends Newtype[String, Pure]
  type Rank = Rank.T
  object Rank extends Newtype[Int, Pure]

object Uses:
  def rows(rank: Noun.Rank | Int, label: String): String = label
  val ranked = rows(Noun.Rank(42), "goals")
  val below = rows(Noun.Rank(-7), "goals")
  val negated = rows(-ranked.length, "goals")
  def counted(n: Int, singular: Noun.Singular | String, plural: Noun.Plural | String = ""): String = s"$n"
  def other(n: Int, word: String): String = s"$n $word"
  val word = "item"
  val one = counted(1, Noun.Singular("article"))
  val two = counted(2, Noun.Singular("query"), Noun.Plural("queries"))
  val named = counted(3, Noun.Singular("goal"), plural = Noun.Plural("goals"))
  val computed = counted(4, word)
  val untouched = other(5, "article")
