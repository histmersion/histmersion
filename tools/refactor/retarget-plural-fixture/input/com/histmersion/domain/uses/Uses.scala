package com.histmersion
package domain.uses

import com.histmersion.api.Plural

object Uses:
  final case class GaveUp(tries: Plural.Count)

  def findings(n: Int): String =
    s"it has ${Plural.count(Plural.CountN(n.toLong), Plural.CountSingular("finding"))}"

  def regions(n: Int): String =
    s"${Plural.count(Plural.Count(n.toLong), Plural.Noun.Singular("conflicting region"))}"

  def tries(g: GaveUp): Plural.Phrase = Plural.count(g.tries, Plural.CountSingular("try"), Plural.CountPlural("tries"))

  def gaveUp(n: Int): GaveUp = GaveUp(Plural.CountN(n.toLong))

  def majors(n: Int): String = s"${Plural.noun(Plural.Count(n.toLong), Plural.Noun.Singular("MAJOR"))}"

  def wrapped(a: Int, b: Int): Plural.Phrase =
    Plural.count(
      Plural.CountN((a + b).toLong),
      Plural.CountSingular("article")
    )
