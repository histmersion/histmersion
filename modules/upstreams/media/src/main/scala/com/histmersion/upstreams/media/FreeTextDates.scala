package com.histmersion
package upstreams.media

import plugin.api.{Period, Plugin, Text, Year}

import hearth.kindlings.parser.{Grammar, Parser}

import scala.language.experimental.safe

object FreeTextDates:
  type Phrase = Phrase.T
  object Phrase extends Plugin.Value[String]:
    def period(phrase: Phrase): Option[Period] =
      val lowered = Text.lower(phrase.plain).trim
      if lowered.isEmpty || lowered.contains("?") then None
      else grammar.parse(Spelling.normalized(lowered))

  enum Form derives CanEqual:
    case Cardinal, Ordinal

  enum Measure derives CanEqual:
    case Year, Century, Millennium

  object Measure:
    val read: String -> Measure = word => if word.startsWith("cent") then Century else Millennium

  enum Era derives CanEqual:
    case BeforeCommon, Common

  object Era:
    val read: String -> Era = word => if word.startsWith("b") then BeforeCommon else Common

  final case class Numeral(number: Long, form: Form)

  object Numeral:
    val read: String -> Numeral = token =>
      val digits = token.takeWhile(_.isDigit)
      Numeral(digits.toLong, if digits.length == token.length then Form.Cardinal else Form.Ordinal)

  final case class Bound(number: Long, form: Form, measure: Option[Measure], era: Option[Era]):
    def years: Option[(Long, Long)] =
      val before = era.contains(Era.BeforeCommon)
      Option
        .when(number > 0)(measure.getOrElse(Measure.Year) -> form)
        .flatMap {
          case (Measure.Year, Form.Ordinal)  => None
          case (Measure.Year, Form.Cardinal) => Some(if before then (-number, -number) else (number, number))
          case (Measure.Century, _)          =>
            Some(if before then (-number * 100, -(number * 100 - 99)) else ((number - 1) * 100 + 1, number * 100))
          case (Measure.Millennium, _) =>
            Some(
              if before then (-number * 1000, -((number - 1) * 1000 + 1))
              else ((number - 1) * 1000 + 1, number * 1000)
            )
        }

    def carrying(end: Bound): Bound =
      Bound(
        number,
        form,
        measure.orElse(if form == Form.Ordinal then end.measure else None),
        era.orElse(end.era)
      )

  object Bound:
    val read: (Option[String], Option[String], Numeral, Option[Measure], Option[Era]) -> Bound =
      (_, _, numeral, measure, era) => Bound(numeral.number, numeral.form, measure, era)

    val range: (Option[String], List[Bound], Option[String]) -> Option[Period] = (_, bounds, _) =>
      bounds match
        case List(only)       => only.years.flatMap((first, last) => span(first = first, last = last))
        case List(start, end) =>
          for
            (first, _) <- start.carrying(end).years
            (_, last) <- end.years
            if first <= last
            period <- span(first = first, last = last)
          yield period
        case _ => None

    private def span(first: Long, last: Long): Option[Period] =
      Option
        .when(first.isValidInt && last.isValidInt)(
          Period.from(start = Year.of(first.min(last).toInt), end = Year.of(first.max(last).toInt)).toOption
        )
        .flatten

  private object Spelling:
    private val rules: Vector[(String, String)] = Vector(
      "b\\.c\\.e\\." -> "bce",
      "b\\.c\\." -> "bc",
      "a\\.d\\." -> "ad",
      "c\\.e\\." -> "ce",
      "\\b(ca\\.|circa|c\\.|about|approx\\.|approximately)\\s*" -> "",
      "–" -> "-",
      "—" -> "-",
      "\\b(late|early|mid)-" -> "$1 ",
      "\\s+or\\s+" -> "-",
      "\\s+to\\s+" -> "-",
      "\\s+" -> " "
    )

    def normalized(lowered: String): String =
      rules.foldLeft(lowered)((text, rule) => text.replaceAll(rule._1, rule._2)).trim

  private def grammar: Parser[Option, Period] = Grammar.grammar[Period, Option] { g =>
    import g.*
    val dates = nonTerminal[Period]
    val bound = nonTerminal[Bound]
    val modifier =
      terminal("(late|early|mid|middle|first half of|second half of|end of|beginning of) ")
    val article = terminal("the ")
    val numeral = terminal("[0-9]{1,5}(st|nd|rd|th)?").map(Numeral.read)
    val measure = terminal("century|centuries|millennium|millennia").map(Measure.read)
    val era = terminal("bce|bc|ce|ad").map(Era.read)
    val dash = terminal("-( *-)*")
    skip(" ")
    dates ::= all(opt(dash), sepBy1(bound, dash), opt(dash))(Bound.range)
    bound ::= all(opt(modifier), opt(article), numeral, opt(measure), opt(era)).pure(Bound.read)
    dates
  }
