package com.histmersion
package api

object Plural:
  object Noun:
    final case class Singular(text: String)
    final case class Plural(text: String)
  final case class Count(n: Long)
  final case class Phrase(text: String)
  val CountN: Count.type = Count
  export Noun.{Plural as CountPlural, Singular as CountSingular}
  def noun(n: Count, singular: Noun.Singular, plural: Noun.Plural = Noun.Plural("")): String = singular.text
  def count(n: Count, singular: CountSingular, plural: CountPlural = CountPlural("")): Phrase =
    Phrase(s"${n.n} ${noun(n, singular, plural)}")

object Paging

object Write
