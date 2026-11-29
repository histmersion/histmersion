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
  val year: Option[Year] = (Some(2014)).map(Year.apply)
  val names: List[Name] = (List("A", "B")).map(Name.apply)
  val none: List[Name] = (Nil).map(Name.apply)
  val absent: Option[Year] = (None).map(Year.apply)
  val signed: Set[Year] = (Set(-3300, 2)).map(Year.apply)
  val computed: Option[Year] = (Some(1 + 1)).map(Year.apply)
  val rows: List[Pair] = (List(1)).map(Pair.apply)
