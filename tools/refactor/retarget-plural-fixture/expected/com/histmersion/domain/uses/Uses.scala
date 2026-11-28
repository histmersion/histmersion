package com.histmersion
package domain.uses

import com.histmersion.domain.Plural

object Uses:
  final case class GaveUp(tries: Plural.Count)

  def findings(n: Int): String =
    s"it has ${Plural.Noun("finding").counted(n.toLong)}"

  def regions(n: Int): String =
    s"${Plural.Noun("conflicting region").counted(n.toLong)}"

  def tries(g: GaveUp): Plural.Noun = Plural.Noun("try").counted(g.tries.value, Plural.Noun("tries"))

  def gaveUp(n: Int): GaveUp = GaveUp(Plural.Count(n.toLong))

  def majors(n: Int): String = s"${Plural.Noun("MAJOR").form(n.toLong)}"

  def wrapped(a: Int, b: Int): Plural.Noun =
    Plural.Noun("article").counted((a + b).toLong)
