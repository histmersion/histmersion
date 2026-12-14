package com.histmersion
package upstreams.media

import hearth.kindlings.parser.{Grammar, Parser}

final class SafeGrammarAction:
  private def grammar: Parser[Option, Int] = Grammar.grammar[Int, Option] { g =>
    import g.*
    val number = nonTerminal[Int]
    val token = terminal("[0-9]+").map(_.toInt)
    number ::= all(token).pure(value => value)
    number
  }

  def parse(input: String): Option[Int] = grammar.parse(input)
