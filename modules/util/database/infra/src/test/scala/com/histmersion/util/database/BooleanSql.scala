package com.histmersion
package util.database

object BooleanSql:
  def evaluated(text: String): Option[Boolean] =
    disjunction(tokens(text)).collect { case (value, Nil) => value }

  private def tokens(text: String): List[String] =
    text.replace("(", " ( ").replace(")", " ) ").split("\\s+").toList.filter(_.nonEmpty)

  private def disjunction(input: List[String]): Option[(Boolean, List[String])] =
    conjunction(input).flatMap {
      case (first, "OR" :: tail) => disjunction(tail).map((next, rest) => (first || next, rest))
      case read                  => Some(read)
    }

  private def conjunction(input: List[String]): Option[(Boolean, List[String])] =
    negation(input).flatMap {
      case (first, "AND" :: tail) => conjunction(tail).map((next, rest) => (first && next, rest))
      case read                   => Some(read)
    }

  private def negation(input: List[String]): Option[(Boolean, List[String])] = input match
    case "NOT" :: tail => negation(tail).map((value, rest) => (!value, rest))
    case _             => primary(input)

  private def primary(input: List[String]): Option[(Boolean, List[String])] = input match
    case "TRUE" :: rest  => Some((true, rest))
    case "FALSE" :: rest => Some((false, rest))
    case "(" :: tail     =>
      disjunction(tail).flatMap {
        case (value, ")" :: rest) => Some((value, rest))
        case _                    => None
      }
    case _ => None
