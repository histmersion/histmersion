package com.histmersion
package fixture

import io.github.iltotore.iron.constraint.any.Pure

type Year = Year.T
object Year extends Newtype[Int, Pure]
type Name = Name.T
object Name extends Newtype[String, Pure]
final case class Pair(a: Int)

object Uses:
  def parsed(raw: Option[String]): Option[Name] = raw.map(Name.apply)
  val year: Option[Year] = Some(Year(2014))
  val names: List[Name] = List(Name("A"), Name("B"))
  val none: List[Name] = Nil
  val absent: Option[Year] = None
  val signed: Set[Year] = Set(Year(-3300), Year(2))
  val computed: Option[Year] = (Some(1 + 1)).map(Year.apply)
  val rows: List[Pair] = (List(1)).map(Pair.apply)
