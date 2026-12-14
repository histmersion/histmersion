package com.histmersion
package plugins.fetchers

import hearth.kindlings.parser.{Grammar, Parser}

final class TrustedParser:
  private def grammar: Parser[Option, Int] = Grammar.grammar[Int, Option] { g =>
    import g.*
    val number = nonTerminal[Int]
    number ::= terminal("[0-9]+").map(_.toInt)
    number
  }

  def parse(input: String): Option[Int] = grammar.parse(input)
