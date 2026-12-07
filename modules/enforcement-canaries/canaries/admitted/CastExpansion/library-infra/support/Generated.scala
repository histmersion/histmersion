package org.acme.derivation

import scala.quoted.*

object Generated:
  inline def value(inline raw: Any): Any = ${ valueImpl('raw) }

  private def valueImpl(raw: Expr[Any])(using Quotes): Expr[Any] = '{ $raw.asInstanceOf[String] }
