package com.histmersion

abstract class Newtype[A, C]:
  opaque type T = A
  def apply(value: A): T = value
  extension (wrapped: T) def value: A = wrapped

package lint:
  enum LintRule:
    case BooleanParam, UnnamedBoolean, G3Misplaced, G44, Copy

  final class tolerated(rule: LintRule, reason: String) extends scala.annotation.StaticAnnotation
