package com.histmersion
package domain

object Plural:
  final case class Count(n: Long):
    def value: Long = n
  final case class Noun(text: String):
    def form(count: Long, plural: Noun = Noun("")): Noun = if count == 1 then this else plural
    def counted(count: Long, plural: Noun = Noun("")): Noun = Noun(s"$count ${form(count, plural).text}")
