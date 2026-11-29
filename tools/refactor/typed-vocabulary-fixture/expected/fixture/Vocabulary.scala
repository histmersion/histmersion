package com.histmersion
package fixture

import io.github.iltotore.iron.constraint.any.Pure

object Status:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  val Planned: Wire = Wire("planned")
  val Done: Wire = Wire("done")
  val all: List[Wire] = List(Planned, Done)

object Other:
  type Label = Label.T
  object Label extends Newtype[String, Pure]

  val Plain = "plain"

final case class Row(status: Status.Wire, label: Other.Label)

object Uses:
  def initial: Status.Wire = Status.Done
  def applied: Status.Wire = Status.Planned
  def finished(r: Row): Boolean = r.status == Status.Done
  def open(r: Row): Boolean = Status.Planned != r.status
  def counted(rs: List[Row]): Int = rs.count(_.status == Status.Planned)
  def parsed(s: String): Status.Wire = Status.Wire(s)
  def plain: Other.Label = Other.Label(Other.Plain)
  def labelled(r: Row): Boolean = r.label.value == Other.Plain
