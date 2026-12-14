package com.histmersion
package upstreams.media

import hearth.kindlings.parser.{Grammar, Parser}

import scala.language.experimental.safe

final class SafeMediaParser:
  private def grammar: Parser[Option, Long] = Grammar.grammar[Long, Option] { g =>
    import g.*
    val year = nonTerminal[Long]
    val number = terminal("[0-9]{1,5}").map(_.toLong)
    year ::= number
    year
  }

  def parse(input: String): Option[Long] = grammar.parse(input)
