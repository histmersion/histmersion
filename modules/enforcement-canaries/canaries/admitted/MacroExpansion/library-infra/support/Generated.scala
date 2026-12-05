package org.acme.derivation

import scala.quoted.*

trait Checked[A]

object Checked:
  inline def derived[A]: Checked[A] = ${ derivedImpl[A] }

  private def derivedImpl[A: Type](using Quotes): Expr[Checked[A]] =
    '{
      import scala.annotation.nowarn
      @nowarn val checked = (null: @unchecked)
      val _ = checked
      new Checked[A] {}
    }

object Generated:
  inline def count(value: Any): Int = ${ countImpl('value) }

  private def countImpl(value: Expr[Any])(using Quotes): Expr[Int] =
    '{
      import scala.annotation.nowarn
      @nowarn val checked = ($value: @unchecked)
      checked match
        case _: Int => 1
    }
