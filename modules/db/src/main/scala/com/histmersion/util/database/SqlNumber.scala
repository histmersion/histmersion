package com.histmersion
package util.database

import com.augustnagro.magnum.SqlLiteral
import io.github.iltotore.iron.RefinedType
import com.histmersion.lint.{tolerated, LintRule}

trait SqlNumber[A]:
  def text(a: A): String

object SqlNumber:
  given SqlNumber[Int] = _.toString
  given SqlNumber[Long] = _.toString
  given SqlNumber[Double] = _.toString
  given [T] => (m: RefinedType.Mirror[T]) => (base: SqlNumber[m.BaseType]) => SqlNumber[T] =
    t => base.text(t.asInstanceOf[m.BaseType])

extension [A](a: A)(using n: SqlNumber[A])
  @tolerated(LintRule.G58Raw, "pending G58 (SQL text only through the codecs)")
  def literal: SqlLiteral = SqlLiteral(n.text(a))
