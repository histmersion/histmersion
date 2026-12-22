package com.histmersion
package upstreams.media

import plugin.api.{Period, Plugin, Year}

import hearth.kindlings.parser.{Grammar, Parser}

import scala.language.experimental.safe

object MapDates:
  type Phrase = Phrase.T
  object Phrase extends Plugin.Value[String]:
    def period(phrase: Phrase): Option[Period] =
      grammar
        .parse(phrase.plain)
        .flatMap(found =>
          val years = found.flatten
          years.minOption
            .zip(years.maxOption)
            .flatMap((first, last) => Period.from(start = Year.of(first), end = Year.of(last)).toOption)
        )

  private val year: String -> Option[Int] = digits => Option.when(digits.length == 4)(digits.toInt)
  private val text: String -> Option[Int] = _ => None

  private def grammar: Parser[Option, List[Option[Int]]] = Grammar.grammar[List[Option[Int]], Option] { g =>
    import g.*
    val pieces = nonTerminal[List[Option[Int]]]
    val piece = nonTerminal[Option[Int]]
    val digits = terminal("[0-9]+").map(year)
    val other = terminal("[^0-9]+").map(text)
    pieces ::= rep(piece)
    piece ::= digits || other
    pieces
  }
