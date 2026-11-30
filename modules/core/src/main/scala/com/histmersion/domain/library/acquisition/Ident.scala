package com.histmersion
package domain.library.acquisition
import com.histmersion.util.problem.Problem
import com.histmersion.util.problem.Problem.{Invalid, Raw}

import com.histmersion.domain.library.{ArxivId, Doi as DoiValue}
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

enum Ident:
  case Doi(value: DoiValue)

  case Arxiv(value: ArxivId)

  case Citekey(value: Ident.Citekey.Value)

object Ident:

  object Citekey:
    type Value = Value.T
    object Value extends Newtype[String, Pure]

  type Written = Written.T
  object Written extends Newtype[String, Pure]

  private val ArxivNew = """^(?:arxiv:)?(\d{4}\.\d{4,5})(?:v\d+)?$""".r
  private val ArxivOld = """^(?:arxiv:)?([a-z-]+(?:\.[A-Z]{2})?/\d{7})(?:v\d+)?$""".r

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
  def doi(raw: Written): Option[domain.library.Doi] = DoiValue.normalize(raw.value)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def arxiv(raw: Written): Option[ArxivId] =
    Option(raw.value).map(_.trim).filter(_.nonEmpty).flatMap { s =>
      s.toLowerCase(java.util.Locale.ROOT) match
        case ArxivNew(id) => Some(ArxivId(id))
        case _            =>
          s match
            case ArxivOld(id) => Some(ArxivId(id))
            case _            => None
    }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def parse(raw: Written): Either[Problem, Ident] =
    val s = Option(raw.value).getOrElse("").trim
    if s.isEmpty then Left(Invalid.Broken.here(Invalid.Rule.IdentifierGiven))
    else
      doi(Written(s))
        .map(Doi(_))
        .orElse(arxiv(Written(s)).map(Arxiv(_)))
        .orElse(Option.when(isCitekey(Citekey.Value(s)))(Citekey(Citekey.Value(s))))
        .toRight(Invalid.Broken.here(Invalid.Rule.IdentifierKind(Raw.of(raw))))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def isCitekey(s: Citekey.Value): Boolean =
    s.value.nonEmpty && s.value.head.isLetter && !s.value.exists(_.isWhitespace) && !s.value.contains("/")
