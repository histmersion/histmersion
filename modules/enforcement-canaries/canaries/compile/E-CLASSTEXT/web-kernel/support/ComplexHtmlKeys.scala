package com.raquo.laminar.defs.complex

final class CompositeKey:
  def apply(items: String): String = items

trait ComplexHtmlKeys:
  val cls: CompositeKey = CompositeKey()
